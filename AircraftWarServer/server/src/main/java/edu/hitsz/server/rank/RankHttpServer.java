package edu.hitsz.server.rank;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * 云端排行榜 HTTP 接口，基于 JDK 自带 HttpServer：
 * POST /api/ranks 上传一条成绩；GET /api/ranks?difficulty=xxx 拉取服务端排序后的榜单。
 */
public final class RankHttpServer {

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int MAX_ROWS = 50;

    private final HttpServer server;
    private final RankStore store;
    private final Gson gson = new Gson();

    public RankHttpServer(int port, RankStore store) throws IOException {
        this.store = store;
        server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/api/ranks", this::handleRanks);
        server.createContext("/api/health",
                exchange -> respondJson(exchange, 200, "{\"status\":\"ok\"}"));
        server.setExecutor(Executors.newFixedThreadPool(4));
    }

    public void start() {
        server.start();
        System.out.println("[排行] HTTP 服务已启动，监听 0.0.0.0:" + server.getAddress().getPort());
    }

    public void stop() {
        server.stop(0);
    }

    private void handleRanks(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            if ("GET".equalsIgnoreCase(method)) {
                handleGet(exchange);
            } else if ("POST".equalsIgnoreCase(method)) {
                handlePost(exchange);
            } else if ("OPTIONS".equalsIgnoreCase(method)) {
                addCommonHeaders(exchange);
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            } else {
                respondError(exchange, 405, "仅支持 GET / POST");
            }
        } catch (Exception ex) {
            respondError(exchange, 500, "服务器内部错误：" + ex.getMessage());
        }
    }

    private void handleGet(HttpExchange exchange) throws IOException {
        String difficulty = sanitizeDifficulty(
                queryParam(exchange.getRequestURI().getRawQuery(), "difficulty"));
        List<CloudRank> ranks;
        try {
            ranks = store.queryTop(difficulty, MAX_ROWS);
        } catch (Exception ex) {
            respondError(exchange, 500, "查询排行榜失败");
            return;
        }
        respondJson(exchange, 200, gson.toJson(ranks));
    }

    private void handlePost(HttpExchange exchange) throws IOException {
        byte[] body;
        try (InputStream input = exchange.getRequestBody()) {
            body = readLimited(input, MAX_BODY_BYTES);
        }
        if (body == null) {
            respondError(exchange, 413, "请求体过大");
            return;
        }
        CloudRank rank;
        try {
            rank = gson.fromJson(new String(body, StandardCharsets.UTF_8), CloudRank.class);
        } catch (JsonSyntaxException ex) {
            respondError(exchange, 400, "JSON 格式错误");
            return;
        }
        String error = validate(rank);
        if (error != null) {
            respondError(exchange, 400, error);
            return;
        }
        rank.name = rank.name.trim();
        rank.difficulty = sanitizeDifficulty(rank.difficulty);
        if (rank.time == null || rank.time.trim().isEmpty()) {
            rank.time = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    .format(new Date());
        }
        try {
            long id = store.insert(rank);
            respondJson(exchange, 200, "{\"code\":0,\"id\":" + id + "}");
        } catch (Exception ex) {
            respondError(exchange, 500, "写入排行榜失败");
        }
    }

    private static String validate(CloudRank rank) {
        if (rank == null) {
            return "缺少请求体";
        }
        String name = rank.name == null ? "" : rank.name.trim();
        if (name.isEmpty()) {
            return "姓名不能为空";
        }
        if (name.length() > 16) {
            return "姓名不能超过 16 个字符";
        }
        if (rank.score < 0) {
            return "分数不能为负数";
        }
        if (rank.score > 10_000_000) {
            return "分数超出合理范围";
        }
        return null;
    }

    private static byte[] readLimited(InputStream input, int max) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > max) {
                return null;
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String queryParam(String rawQuery, String key) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return null;
        }
        for (String pair : rawQuery.split("&")) {
            int index = pair.indexOf('=');
            if (index <= 0) {
                continue;
            }
            String name = URLDecoder.decode(pair.substring(0, index), StandardCharsets.UTF_8);
            if (key.equals(name)) {
                return URLDecoder.decode(pair.substring(index + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static String sanitizeDifficulty(String raw) {
        String value = raw == null ? "NORMAL" : raw.trim().toUpperCase(Locale.ROOT);
        if ("EASY".equals(value) || "HARD".equals(value) || "NORMAL".equals(value)) {
            return value;
        }
        return "NORMAL";
    }

    private void respondJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        addCommonHeaders(exchange);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, data.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(data);
        }
    }

    private void respondError(HttpExchange exchange, int status, String message) throws IOException {
        respondJson(exchange, status,
                "{\"code\":" + status + ",\"message\":" + gson.toJson(message) + "}");
    }

    private void addCommonHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }
}
