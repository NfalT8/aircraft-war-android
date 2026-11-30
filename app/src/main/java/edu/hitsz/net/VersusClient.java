package edu.hitsz.net;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.Gson;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 联机对战客户端：后台线程建立 Socket 并持续按行接收 JSON，
 * 所有回调通过主线程 Handler 派发，界面层直接更新 UI 即可。
 */
public final class VersusClient {

    public interface Listener {
        void onConnected();

        void onWaiting();

        void onStart(int playerId, String opponentName, String difficulty);

        void onOpponentScore(int score);

        void onOpponentDead(int score);

        void onEnd(int winnerId, List<VersusMessage.PlayerScore> scores);

        void onOpponentLeft();

        void onRematchWaiting();

        void onRestart();

        void onError(String message);

        void onDisconnected();
    }

    private static final String TAG = "VersusClient";
    private static final VersusClient INSTANCE = new VersusClient();

    public static VersusClient getInstance() {
        return INSTANCE;
    }

    private final Gson gson = new Gson();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object writeLock = new Object();
    private final AtomicInteger generation = new AtomicInteger();
    /**
     * 所有 Socket 写操作都放到这个后台线程，避免主线程触发
     * NetworkOnMainThreadException。
     */
    private final ExecutorService sendExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "versus-send");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Listener listener;
    private volatile Socket socket;
    private volatile PrintWriter writer;
    private volatile boolean connected;
    private volatile boolean intentionalClose;
    private volatile int opponentScore;
    private volatile boolean opponentDead;

    private VersusClient() {
    }

    public void connect(String host, String name, String difficulty, Listener newListener) {
        disconnect();
        listener = newListener;
        intentionalClose = false;
        opponentScore = 0;
        opponentDead = false;
        final int currentGeneration = generation.incrementAndGet();
        new Thread(() -> runConnection(currentGeneration, host, name, difficulty),
                "versus-connect").start();
    }

    private void runConnection(int currentGeneration, String host, String name, String difficulty) {
        Socket newSocket = new Socket();
        try {
            newSocket.connect(new InetSocketAddress(host, NetConfig.TCP_PORT), 5000);
            Log.i(TAG, "已连接对战服务器 " + host + ":" + NetConfig.TCP_PORT);
            newSocket.setTcpNoDelay(true);
            newSocket.setKeepAlive(true);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(newSocket.getInputStream(), StandardCharsets.UTF_8));
            PrintWriter out = new PrintWriter(new BufferedWriter(
                    new OutputStreamWriter(newSocket.getOutputStream(), StandardCharsets.UTF_8)),
                    true);
            synchronized (writeLock) {
                if (generation.get() != currentGeneration) {
                    newSocket.close();
                    return;
                }
                socket = newSocket;
                writer = out;
            }
            connected = true;
            post(() -> {
                Listener current = listener;
                if (current != null) {
                    current.onConnected();
                }
            });

            VersusMessage join = VersusMessage.of(VersusMessage.JOIN);
            join.name = name;
            join.difficulty = difficulty;
            sendMessage(join);

            String line;
            while ((line = in.readLine()) != null) {
                if (generation.get() != currentGeneration) {
                    break;
                }
                dispatch(line);
            }
            if (generation.get() == currentGeneration && !intentionalClose) {
                Log.w(TAG, "与对战服务器的连接已断开");
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onDisconnected();
                    }
                });
            }
        } catch (IOException ex) {
            if (generation.get() == currentGeneration && !intentionalClose) {
                String reason = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                Log.w(TAG, "连接对战服务器失败：" + reason);
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onError("连接服务器失败：" + reason);
                    }
                });
            }
        } finally {
            if (generation.get() == currentGeneration) {
                connected = false;
                synchronized (writeLock) {
                    socket = null;
                    writer = null;
                }
                try {
                    newSocket.close();
                } catch (IOException ignored) {
                    // 关闭失败无需处理
                }
            }
        }
    }

    private void dispatch(String line) {
        VersusMessage message;
        try {
            message = gson.fromJson(line, VersusMessage.class);
        } catch (RuntimeException ex) {
            return;
        }
        if (message == null || message.type == null) {
            return;
        }
        if (!VersusMessage.SCORE.equals(message.type)) {
            Log.d(TAG, "<- " + message.type);
        }
        switch (message.type) {
            case VersusMessage.WAITING:
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onWaiting();
                    }
                });
                break;
            case VersusMessage.START:
                opponentScore = 0;
                opponentDead = false;
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onStart(message.playerId, message.opponentName, message.difficulty);
                    }
                });
                break;
            case VersusMessage.OPPONENT_SCORE:
                opponentScore = message.score;
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onOpponentScore(message.score);
                    }
                });
                break;
            case VersusMessage.OPPONENT_DEAD:
                opponentScore = message.score;
                opponentDead = true;
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onOpponentDead(message.score);
                    }
                });
                break;
            case VersusMessage.END:
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onEnd(message.winnerId, message.scores);
                    }
                });
                break;
            case VersusMessage.OPPONENT_LEFT:
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onOpponentLeft();
                    }
                });
                break;
            case VersusMessage.REMATCH_WAIT:
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onRematchWaiting();
                    }
                });
                break;
            case VersusMessage.RESTART:
                opponentScore = 0;
                opponentDead = false;
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onRestart();
                    }
                });
                break;
            case VersusMessage.ERROR:
                post(() -> {
                    Listener current = listener;
                    if (current != null) {
                        current.onError(message.message == null ? "服务器返回错误" : message.message);
                    }
                });
                break;
            default:
                break;
        }
    }

    public void sendScore(int score) {
        VersusMessage message = VersusMessage.of(VersusMessage.SCORE);
        message.score = score;
        sendMessage(message);
    }

    public void sendDead(int score) {
        VersusMessage message = VersusMessage.of(VersusMessage.DEAD);
        message.score = score;
        sendMessage(message);
    }

    public void requestRematch() {
        sendMessage(VersusMessage.of(VersusMessage.REMATCH));
    }

    public void quit() {
        disconnect();
    }

    public void disconnect() {
        intentionalClose = true;
        generation.incrementAndGet();
        PrintWriter oldWriter;
        Socket oldSocket;
        synchronized (writeLock) {
            oldWriter = writer;
            oldSocket = socket;
            writer = null;
            socket = null;
        }
        connected = false;
        if (oldWriter == null && oldSocket == null) {
            return;
        }
        final PrintWriter quitWriter = oldWriter;
        final Socket closeSocket = oldSocket;
        final String quitJson = gson.toJson(VersusMessage.of(VersusMessage.QUIT));
        sendExecutor.execute(() -> {
            if (quitWriter != null) {
                try {
                    synchronized (quitWriter) {
                        quitWriter.println(quitJson);
                        quitWriter.flush();
                    }
                } catch (RuntimeException ignored) {
                    // 连接已断开
                }
            }
            if (closeSocket != null) {
                try {
                    closeSocket.close();
                } catch (IOException ignored) {
                    // 关闭失败无需处理
                }
            }
        });
    }

    private void sendMessage(VersusMessage message) {
        if (!connected) {
            return;
        }
        final int currentGeneration = generation.get();
        final String json = gson.toJson(message);
        sendExecutor.execute(() -> {
            PrintWriter out;
            synchronized (writeLock) {
                if (!connected || generation.get() != currentGeneration) {
                    return;
                }
                out = writer;
            }
            if (out == null) {
                return;
            }
            try {
                synchronized (out) {
                    out.println(json);
                    out.flush();
                }
            } catch (RuntimeException ex) {
                Log.w(TAG, "发送报文失败：" + ex.getMessage());
            }
        });
    }

    private void post(Runnable runnable) {
        mainHandler.post(runnable);
    }

    public void setListener(Listener newListener) {
        listener = newListener;
    }

    public void clearListener(Listener oldListener) {
        if (listener == oldListener) {
            listener = null;
        }
    }

    public boolean isConnected() {
        return connected;
    }

    public int getOpponentScore() {
        return opponentScore;
    }

    public boolean isOpponentDead() {
        return opponentDead;
    }
}
