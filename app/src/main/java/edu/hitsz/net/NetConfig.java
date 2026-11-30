package edu.hitsz.net;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 服务器地址配置：模拟器默认 10.0.2.2，真机联调时在联机大厅里改成电脑局域网 IP。
 */
public final class NetConfig {

    public static final int TCP_PORT = 8888;
    public static final int HTTP_PORT = 8080;
    public static final String DEFAULT_HOST = "10.0.2.2";

    private static final String PREFS = "aircraft_net_prefs";
    private static final String KEY_HOST = "server_host";

    private NetConfig() {
    }

    public static String getHost(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getString(KEY_HOST, DEFAULT_HOST);
    }

    public static void setHost(Context context, String host) {
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_HOST, host)
                .apply();
    }
}
