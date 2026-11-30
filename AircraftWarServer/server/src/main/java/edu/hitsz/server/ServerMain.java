package edu.hitsz.server;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

import edu.hitsz.server.rank.RankHttpServer;
import edu.hitsz.server.rank.RankStore;
import edu.hitsz.server.versus.VersusServer;

/**
 * 服务端入口：同时启动 TCP 对战服务与 HTTP 云端排行榜服务。
 * 用法：java -jar server.jar [tcpPort] [httpPort] [dbPath]
 */
public final class ServerMain {

    private ServerMain() {
    }

    public static void main(String[] args) {
        int tcpPort = parseInt(args, 0, 8888);
        int httpPort = parseInt(args, 1, 8080);
        String dbPath = args.length > 2 ? args[2] : "ranks.db";

        try {
            RankStore store = new RankStore(dbPath);
            VersusServer versusServer = new VersusServer(tcpPort);
            RankHttpServer httpServer = new RankHttpServer(httpPort, store);

            versusServer.start();
            httpServer.start();
            printAccessInfo(tcpPort, httpPort, dbPath);

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                versusServer.stop();
                httpServer.stop();
                store.close();
                System.out.println("[服务] 已停止");
            }));
        } catch (Exception ex) {
            System.err.println("[服务] 启动失败：" + ex.getMessage());
            ex.printStackTrace();
            System.exit(1);
        }
    }

    private static int parseInt(String[] args, int index, int defaultValue) {
        if (args == null || index >= args.length) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(args[index]);
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    private static void printAccessInfo(int tcpPort, int httpPort, String dbPath) {
        System.out.println("========================================");
        System.out.println(" 飞机大战联机服务端已启动");
        System.out.println(" TCP 对战端口 : " + tcpPort);
        System.out.println(" HTTP 排行端口: " + httpPort);
        System.out.println(" 数据库文件   : " + dbPath);
        System.out.println(" 模拟器访问   : 10.0.2.2");
        System.out.println(" 提示         : Android 16+ 首次连接请允许「本地网络访问」");
        try {
            for (NetworkInterface networkInterface
                    : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                for (InetAddress address
                        : Collections.list(networkInterface.getInetAddresses())) {
                    if (address instanceof Inet4Address) {
                        System.out.println(" 局域网 IP    : " + address.getHostAddress()
                                + "  (" + networkInterface.getDisplayName() + ")");
                    }
                }
            }
        } catch (Exception ignored) {
            // 获取网卡失败不影响服务
        }
        System.out.println("========================================");
    }
}
