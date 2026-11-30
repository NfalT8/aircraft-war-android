package edu.hitsz.server.mock;

import com.google.gson.Gson;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import edu.hitsz.server.protocol.Message;

/**
 * 命令行模拟两个玩家，用来在没有两台设备时验证服务端协议：
 * 配对 -> 双向分数同步 -> 先后阵亡 -> 双方收到 END。
 *
 * 用法：gradlew :server:mock --args="127.0.0.1 8888"
 */
public final class MockClient {

    private MockClient() {
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 8888;

        Player playerA = new Player("MockA", host, port);
        Player playerB = new Player("MockB", host, port);
        playerA.start();
        playerB.start();

        playerA.join("NORMAL");
        playerB.join("NORMAL");

        if (!playerA.awaitStart(5) || !playerB.awaitStart(5)) {
            fail("配对超时");
        }
        System.out.println("---- 配对成功，开始模拟对战 ----");

        sleep(300);
        playerA.sendScore(100);
        sleep(300);
        playerB.sendScore(120);
        sleep(500);
        playerA.sendDead(300);
        sleep(700);
        playerB.sendScore(333);
        sleep(300);
        playerB.sendDead(333);

        if (!playerA.awaitEnd(5) || !playerB.awaitEnd(5)) {
            fail("对战结束超时");
        }
        System.out.println("---- 双方均已收到 END，模拟完成 ----");
        sleep(200);
        playerA.close();
        playerB.close();
    }

    private static void fail(String message) {
        System.err.println("模拟失败：" + message);
        System.exit(1);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class Player {

        private final String name;
        private final String host;
        private final int port;
        private final Gson gson = new Gson();
        private final CountDownLatch startLatch = new CountDownLatch(1);
        private final CountDownLatch endLatch = new CountDownLatch(1);

        private Socket socket;
        private PrintWriter out;

        Player(String name, String host, int port) {
            this.name = name;
            this.host = host;
            this.port = port;
        }

        void start() throws Exception {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), 3000);
            out = new PrintWriter(new BufferedWriter(
                    new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)), true);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            Thread reader = new Thread(() -> {
                try {
                    String line;
                    while ((line = in.readLine()) != null) {
                        System.out.println("[" + name + "] <- " + line);
                        Message message = gson.fromJson(line, Message.class);
                        if (message == null || message.type == null) {
                            continue;
                        }
                        if (Message.START.equals(message.type)) {
                            startLatch.countDown();
                        }
                        if (Message.END.equals(message.type)) {
                            endLatch.countDown();
                        }
                    }
                } catch (Exception ignored) {
                    // 连接关闭
                }
            }, "mock-" + name);
            reader.setDaemon(true);
            reader.start();
        }

        void join(String difficulty) {
            Message message = Message.of(Message.JOIN);
            message.name = name;
            message.difficulty = difficulty;
            send(message);
        }

        void sendScore(int score) {
            Message message = Message.of(Message.SCORE);
            message.score = score;
            send(message);
        }

        void sendDead(int score) {
            Message message = Message.of(Message.DEAD);
            message.score = score;
            send(message);
        }

        private synchronized void send(Message message) {
            if (out == null) {
                return;
            }
            out.println(gson.toJson(message));
            out.flush();
        }

        boolean awaitStart(int seconds) throws InterruptedException {
            return startLatch.await(seconds, TimeUnit.SECONDS);
        }

        boolean awaitEnd(int seconds) throws InterruptedException {
            return endLatch.await(seconds, TimeUnit.SECONDS);
        }

        void close() {
            try {
                socket.close();
            } catch (Exception ignored) {
                // 关闭失败无需处理
            }
        }
    }
}
