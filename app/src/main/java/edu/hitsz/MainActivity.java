package edu.hitsz;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import edu.hitsz.application.GameDifficulty;
import edu.hitsz.net.NetConfig;

/**
 * 难度选择页：根据用户选择跳转到对应难度的游戏场景。
 * 同时提供联机/云端榜共用的服务器地址设置。
 */
public class MainActivity extends AppCompatActivity {

    private MaterialButton btnServerSettings;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);

        setContentView(R.layout.activity_main);

        findViewById(R.id.btnEasy).setOnClickListener(v -> openGame(GameDifficulty.EASY));
        findViewById(R.id.btnNormal).setOnClickListener(v -> openGame(GameDifficulty.NORMAL));
        findViewById(R.id.btnHard).setOnClickListener(v -> openGame(GameDifficulty.HARD));
        findViewById(R.id.btnVersus).setOnClickListener(v ->
                startActivity(new Intent(this, VersusLobbyActivity.class)));
        findViewById(R.id.btnRank).setOnClickListener(v -> openRank());

        btnServerSettings = findViewById(R.id.btnServerSettings);
        updateServerSettingsText();
        btnServerSettings.setOnClickListener(v -> showServerSettingsDialog());

        View menuCard = findViewById(R.id.menuCard);
        menuCard.setAlpha(0f);
        menuCard.setTranslationY(36f);
        menuCard.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(360)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateServerSettingsText();
    }

    private void openGame(GameDifficulty difficulty) {
        Intent intent = new Intent(this, GameActivity.class);
        intent.putExtra(GameActivity.EXTRA_DIFFICULTY, difficulty.name());
        startActivity(intent);
    }

    private void openRank() {
        Intent intent = new Intent(this, RankActivity.class);
        startActivity(intent);
    }

    private void updateServerSettingsText() {
        if (btnServerSettings != null) {
            btnServerSettings.setText("服务器设置 · " + NetConfig.getHost(this));
        }
    }

    private void showServerSettingsDialog() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_server_host, null);
        EditText etHost = content.findViewById(R.id.etDialogHost);
        etHost.setText(NetConfig.getHost(this));
        etHost.setSelection(etHost.getText().length());

        AlertDialog dialog = new MaterialAlertDialogBuilder(this,
                R.style.ThemeOverlay_AircraftWar_DarkDialog)
                .setTitle("服务器设置")
                .setView(content)
                .setNegativeButton("取消", null)
                .setNeutralButton("恢复默认", null)
                .setPositiveButton("保存", null)
                .create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                etHost.setText(NetConfig.DEFAULT_HOST);
                etHost.setSelection(etHost.getText().length());
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String host = normalizeHost(etHost.getText().toString());
                if (host == null) {
                    etHost.setError("只填 IP 或域名，不要带 http://、端口或路径");
                    return;
                }
                NetConfig.setHost(this, host);
                updateServerSettingsText();
                Toast.makeText(this, "服务器地址已保存：" + host, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
        });

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
    }

    /**
     * 允许用户直接粘贴 http://ip:port/path 形式，保存前统一成纯主机名。
     */
    private static String normalizeHost(String raw) {
        String host = raw == null ? "" : raw.trim();
        if (host.isEmpty()) {
            return NetConfig.DEFAULT_HOST;
        }
        if (host.startsWith("http://")) {
            host = host.substring("http://".length());
        } else if (host.startsWith("https://")) {
            host = host.substring("https://".length());
        }
        int slash = host.indexOf('/');
        if (slash >= 0) {
            host = host.substring(0, slash);
        }
        host = host.trim();
        if (host.isEmpty() || host.contains(" ")) {
            return null;
        }
        // 误填端口时自动去掉，例如 192.168.1.5:8080
        if (host.matches("^[^:]+:\\d+$")) {
            host = host.substring(0, host.lastIndexOf(':'));
        }
        return host.isEmpty() ? null : host;
    }
}
