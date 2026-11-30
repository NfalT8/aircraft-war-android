package edu.hitsz.net;

import android.os.Handler;
import android.os.Looper;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import edu.hitsz.application.GameDifficulty;
import edu.hitsz.dao.RankRecord;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 云端排行榜 HTTP 客户端：OkHttp 异步请求，回调统一切回主线程。
 * 上传走 POST /api/ranks，查询走 GET /api/ranks?difficulty=xxx。
 */
public final class CloudRankApi {

    public interface ResultCallback<T> {
        void onSuccess(T data);

        void onFailure(String message);
    }

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final Gson GSON = new Gson();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build();

    private final String host;

    public CloudRankApi(String host) {
        this.host = host;
    }

    public void fetch(GameDifficulty difficulty, ResultCallback<List<RankRecord>> callback) {
        String url = "http://" + host + ":" + NetConfig.HTTP_PORT
                + "/api/ranks?difficulty=" + difficulty.name();
        Request request = new Request.Builder().url(url).get().build();
        CLIENT.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postFailure(callback, "无法连接排行服务器：" + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        postFailure(callback, "排行榜查询失败：HTTP " + resp.code());
                        return;
                    }
                    String body = resp.body().string();
                    Type type = new TypeToken<List<CloudRankDto>>() {
                    }.getType();
                    List<CloudRankDto> remote = GSON.fromJson(body, type);
                    List<RankRecord> records = new ArrayList<>();
                    if (remote != null) {
                        for (CloudRankDto dto : remote) {
                            if (dto == null) {
                                continue;
                            }
                            records.add(new RankRecord(
                                    dto.id,
                                    dto.name == null ? "玩家" : dto.name,
                                    dto.score,
                                    dto.time == null ? "" : dto.time,
                                    parseDifficulty(dto.difficulty, difficulty)));
                        }
                    }
                    MAIN.post(() -> callback.onSuccess(records));
                } catch (IOException | RuntimeException ex) {
                    postFailure(callback, "排行榜响应解析失败");
                }
            }
        });
    }

    public void upload(String name, int score, String time, GameDifficulty difficulty,
                       ResultCallback<Boolean> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("name", name);
        body.addProperty("score", score);
        body.addProperty("time", time);
        body.addProperty("difficulty", difficulty.name());
        Request request = new Request.Builder()
                .url("http://" + host + ":" + NetConfig.HTTP_PORT + "/api/ranks")
                .post(RequestBody.create(JSON, body.toString()))
                .build();
        CLIENT.newCall(request).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                postFailure(callback, "上传成绩失败：" + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (Response resp = response) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        postFailure(callback, "上传成绩失败：HTTP " + resp.code());
                        return;
                    }
                    JsonObject result = GSON.fromJson(resp.body().string(), JsonObject.class);
                    boolean ok = result != null && result.has("code")
                            && result.get("code").getAsInt() == 0;
                    if (ok) {
                        MAIN.post(() -> callback.onSuccess(true));
                    } else {
                        postFailure(callback, "服务器拒绝了该成绩");
                    }
                } catch (IOException | RuntimeException ex) {
                    postFailure(callback, "上传响应解析失败");
                }
            }
        });
    }

    private static <T> void postFailure(ResultCallback<T> callback, String message) {
        MAIN.post(() -> callback.onFailure(message));
    }

    private static GameDifficulty parseDifficulty(String raw, GameDifficulty fallback) {
        if (raw != null) {
            try {
                return GameDifficulty.valueOf(raw);
            } catch (IllegalArgumentException ignored) {
                // 使用请求难度作为兜底
            }
        }
        return fallback;
    }
}
