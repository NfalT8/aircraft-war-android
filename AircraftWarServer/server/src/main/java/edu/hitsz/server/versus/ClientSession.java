package edu.hitsz.server.versus;

import com.google.gson.Gson;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import edu.hitsz.server.protocol.Message;

/**
 * 一个客户端连接。读线程持续按行读取 JSON 报文并交给服务端处理。
 */
public final class ClientSession implements Runnable {

    private final Socket socket;
    private final VersusServer server;
    private final Gson gson;
    private final BufferedReader in;
    private final PrintWriter out;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile String name = "玩家";
    private volatile String difficulty = "NORMAL";
    private volatile MatchRoom room;

    ClientSession(Socket socket, VersusServer server, Gson gson) throws IOException {
        this.socket = socket;
        this.server = server;
        this.gson = gson;
        this.in = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        this.out = new PrintWriter(new BufferedWriter(
                new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)), true);
    }

    @Override
    public void run() {
        try {
            String line;
            while (!closed.get() && (line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                Message message;
                try {
                    message = gson.fromJson(line, Message.class);
                } catch (RuntimeException ex) {
                    sendError("报文格式错误");
                    continue;
                }
                if (message == null || message.type == null) {
                    continue;
                }
                server.handle(this, message);
            }
        } catch (IOException ex) {
            // 客户端异常断开，按退出处理
        } finally {
            close();
        }
    }

    public void send(Message message) {
        if (closed.get()) {
            return;
        }
        String json = gson.toJson(message);
        synchronized (out) {
            if (closed.get()) {
                return;
            }
            out.println(json);
            out.flush();
        }
    }

    public void sendError(String text) {
        Message message = Message.of(Message.ERROR);
        message.message = text;
        send(message);
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关闭失败无需处理
        }
        server.onDisconnected(this);
    }

    public boolean isClosed() {
        return closed.get();
    }

    public String getName() {
        return name;
    }

    void setName(String name) {
        this.name = name;
    }

    public String getDifficulty() {
        return difficulty;
    }

    void setDifficulty(String difficulty) {
        this.difficulty = difficulty;
    }

    public MatchRoom getRoom() {
        return room;
    }

    void setRoom(MatchRoom room) {
        this.room = room;
    }
}
