package edu.hitsz.net;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/**
 * Android 16（API 36）起新增本地网络访问权限：
 * 访问同网段设备（包括模拟器的 10.0.2.2）需要 ACCESS_LOCAL_NETWORK，
 * 否则连接会被系统直接丢弃，表现为 Socket 超时。
 */
public final class LocalNetworkPermission {

    public static final int REQUEST_CODE = 1001;

    private LocalNetworkPermission() {
    }

    public static boolean isRequired() {
        return Build.VERSION.SDK_INT >= 36;
    }

    public static boolean isGranted(Activity activity) {
        if (!isRequired()) {
            return true;
        }
        return ContextCompat.checkSelfPermission(activity,
                Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED;
    }

    public static void request(Activity activity) {
        if (isRequired()) {
            ActivityCompat.requestPermissions(activity,
                    new String[]{Manifest.permission.ACCESS_LOCAL_NETWORK}, REQUEST_CODE);
        }
    }
}
