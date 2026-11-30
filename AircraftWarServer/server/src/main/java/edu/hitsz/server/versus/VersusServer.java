package edu.hitsz.server.versus;

import com.google.gson.Gson;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

import edu.hitsz.server.protocol.Message;

/**
 * 联机对战服务：监听 TCP 端口，维护等待队列，凑齐两人后配对开局并转发消息。
 */
public final class VersusServer {

    private final int port;
    private final Gson gson = new Gson();
    private final Object lock = new Object();
    private final Deque<ClientSession> waiting = new ArrayDeque<>();

    private volatile boolean running;
    private ServerSocket serverSocket;

    public VersusServer(int port) {
        this.port = port;
    }

    public void start() throws IOException {
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress("0.0.0.0", port));
        serverSocket = socket;
        running = true;
        Thread acceptThread = new Thread(this::acceptLoop, "versus-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        log("服务已启动，监听 0.0.0.0:" + port);
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                socket.setTcpNoDelay(true);
                socket.setKeepAlive(true);
                ClientSession session = new ClientSession(socket, this, gson);
                log("客户端已连接：" + socket.getRemoteSocketAddress());
                Thread thread = new Thread(session, "versus-client");
                thread.setDaemon(true);
                thread.start();
            } catch (IOException ex) {
                if (running) {
                    log("接受连接失败：" + ex.getMessage());
                }
            }
        }
    }

    void handle(ClientSession session, Message message) {
        switch (message.type) {
            case Message.JOIN:
                onJoin(session, message);
                break;
            case Message.SCORE:
                withRoom(session, room -> room.onScore(session, message.score));
                break;
            case Message.DEAD:
                withRoom(session, room -> room.onDead(session, message.score));
                break;
            case Message.REMATCH:
                withRoom(session, room -> room.onRematch(session));
                break;
            case Message.QUIT:
                session.close();
                break;
            default:
                session.sendError("未知报文类型：" + message.type);
                break;
        }
    }

    private void withRoom(ClientSession session, RoomAction action) {
        MatchRoom room = session.getRoom();
        if (room == null) {
            session.sendError("尚未进入对战房间");
            return;
        }
        action.run(room);
    }

    private void onJoin(ClientSession session, Message message) {
        if (session.getRoom() != null) {
            session.sendError("已经在房间中");
            return;
        }
        String name = sanitizeName(message.name);
        String difficulty = sanitizeDifficulty(message.difficulty);
        session.setName(name);
        session.setDifficulty(difficulty);
        synchronized (lock) {
            if (session.isClosed()) {
                return;
            }
            if (!waiting.contains(session)) {
                waiting.add(session);
            }
            session.send(Message.of(Message.WAITING));
            pairWaitingLocked();
        }
    }

    private void pairWaitingLocked() {
        while (waiting.size() >= 2) {
            ClientSession first = waiting.poll();
            if (first == null || first.isClosed()) {
                continue;
            }
            ClientSession second = waiting.poll();
            if (second == null) {
                waiting.addFirst(first);
                return;
            }
            if (second.isClosed()) {
                waiting.addFirst(first);
                continue;
            }
            String difficulty = sanitizeDifficulty(first.getDifficulty());
            MatchRoom room = new MatchRoom(first, second, difficulty);
            room.start();
            log("配对成功：" + first.getName() + " vs " + second.getName()
                    + "，难度 " + difficulty);
        }
    }

    void onDisconnected(ClientSession session) {
        synchronized (lock) {
            waiting.remove(session);
        }
        MatchRoom room = session.getRoom();
        if (room != null) {
            room.onLeave(session);
        }
        log("客户端断开：" + session.getName());
    }

    public void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
                // 关闭失败无需处理
            }
        }
    }

    static String sanitizeName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) {
            return "玩家";
        }
        return name.length() > 16 ? name.substring(0, 16) : name;
    }

    static String sanitizeDifficulty(String raw) {
        String value = raw == null ? "NORMAL" : raw.trim().toUpperCase(Locale.ROOT);
        if ("EASY".equals(value) || "HARD".equals(value) || "NORMAL".equals(value)) {
            return value;
        }
        return "NORMAL";
    }

    private static void log(String text) {
        System.out.println("[对战] " + text);
    }

    private interface RoomAction {
        void run(MatchRoom room);
    }
}
