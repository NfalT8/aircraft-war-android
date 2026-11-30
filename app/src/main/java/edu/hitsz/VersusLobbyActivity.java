package edu.hitsz;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.button.MaterialButton;

import java.util.List;

import edu.hitsz.application.GameDifficulty;
import edu.hitsz.net.LocalNetworkPermission;
import edu.hitsz.net.NetConfig;
import edu.hitsz.net.VersusClient;
import edu.hitsz.net.VersusMessage;

/**
 * 联机大厅：配置昵称与服务器地址，连接服务端并等待配对，
 * 配对成功后倒计时 3 秒进入对战。
 */
public class VersusLobbyActivity extends AppCompatActivity {

    private static final String PREFS_PLAYER = "aircraft_player_prefs";
    private static final String KEY_LAST_PLAYER_NAME = "last_player_name";
    private static final String DEFAULT_PLAYER_NAME = "匿名飞行员";

    private static final int TAB_INACTIVE_BG = 0x80152238;
    private static final int TAB_INACTIVE_TEXT = 0xFFAFC6E8;
    private static final long COUNTDOWN_STEP_MS = 700L;

    private EditText etName;
    private EditText etHost;
    private TextView tvStatus;
    private TextView tvCountdown;
    private TextView tvCountdownHint;
    private MaterialButton btnConnect;
    private MaterialButton tabEasy;
    private MaterialButton tabNormal;
    private MaterialButton tabHard;
    private View countdownOverlay;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final VersusClient versusClient = VersusClient.getInstance();

    private GameDifficulty selectedDifficulty = GameDifficulty.NORMAL;
    private boolean connecting;
    private boolean awaitingReturn;
    private boolean countdownRunning;
    private boolean pendingConnect;
    private boolean localNetworkDenied;

    private int pendingPlayerId;
    private String pendingOpponentName;
    private String pendingDifficulty;
    private String pendingPlayerName;
    private String joinedName = DEFAULT_PLAYER_NAME;

    private final VersusClient.Listener lobbyListener = new VersusClient.Listener() {
        @Override
        public void onConnected() {
            if (awaitingReturn) {
                return;
            }
            tvStatus.setText("已连接，等待对手匹配…");
        }

        @Override
        public void onWaiting() {
            if (awaitingReturn) {
                return;
            }
            tvStatus.setText("已进入匹配队列，等待对手…");
        }

        @Override
        public void onStart(int playerId, String opponentName, String difficulty) {
            if (awaitingReturn) {
                return;
            }
            startCountdown(playerId, opponentName, difficulty);
        }

        @Override
        public void onOpponentScore(int score) {
            // 对战中的消息由 GameActivity 处理
        }

        @Override
        public void onOpponentDead(int score) {
            // 对战中的消息由 GameActivity 处理
        }

        @Override
        public void onEnd(int winnerId, List<VersusMessage.PlayerScore> scores) {
            // 对战中的消息由 GameActivity 处理
        }

        @Override
        public void onOpponentLeft() {
            if (countdownRunning) {
                cancelCountdown("对手已离开，请重新匹配");
            }
        }

        @Override
        public void onRematchWaiting() {
            // 对战中的消息由 GameActivity 处理
        }

        @Override
        public void onRestart() {
            // 对战中的消息由 GameActivity 处理
        }

        @Override
        public void onError(String message) {
            if (awaitingReturn) {
                return;
            }
            connecting = false;
            countdownRunning = false;
            countdownOverlay.setVisibility(View.GONE);
            btnConnect.setEnabled(true);
            btnConnect.setText("连接并匹配");
            tvStatus.setText(message);
        }

        @Override
        public void onDisconnected() {
            if (awaitingReturn) {
                return;
            }
            connecting = false;
            countdownRunning = false;
            countdownOverlay.setVisibility(View.GONE);
            btnConnect.setEnabled(true);
            btnConnect.setText("连接并匹配");
            tvStatus.setText("与服务器的连接已断开");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);

        setContentView(R.layout.activity_versus_lobby);
        applySystemBarInsets();

        etName = findViewById(R.id.etVersusName);
        etHost = findViewById(R.id.etServerHost);
        tvStatus = findViewById(R.id.tvLobbyStatus);
        tvCountdown = findViewById(R.id.tvCountdown);
        tvCountdownHint = findViewById(R.id.tvCountdownHint);
        btnConnect = findViewById(R.id.btnConnect);
        countdownOverlay = findViewById(R.id.countdownOverlay);

        SharedPreferences prefs = getSharedPreferences(PREFS_PLAYER, MODE_PRIVATE);
        String savedName = prefs.getString(KEY_LAST_PLAYER_NAME, "");
        if (!TextUtils.isEmpty(savedName)) {
            etName.setText(savedName);
        }
        etHost.setText(NetConfig.getHost(this));

        setupDifficultyTabs();
        btnConnect.setOnClickListener(v -> connect());
        findViewById(R.id.btnLobbyBack).setOnClickListener(v -> finish());

        versusClient.setListener(lobbyListener);
    }

    private void applySystemBarInsets() {
        View container = findViewById(R.id.lobbyContentContainer);
        final int baseLeft = container.getPaddingLeft();
        final int baseTop = container.getPaddingTop();
        final int baseRight = container.getPaddingRight();
        final int baseBottom = container.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(container, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(
                    baseLeft + bars.left,
                    baseTop + bars.top,
                    baseRight + bars.right,
                    baseBottom + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(container);
    }

    private void setupDifficultyTabs() {
        tabEasy = findViewById(R.id.tabVersusEasy);
        tabNormal = findViewById(R.id.tabVersusNormal);
        tabHard = findViewById(R.id.tabVersusHard);

        tabEasy.setOnClickListener(v -> selectDifficulty(GameDifficulty.EASY));
        tabNormal.setOnClickListener(v -> selectDifficulty(GameDifficulty.NORMAL));
        tabHard.setOnClickListener(v -> selectDifficulty(GameDifficulty.HARD));

        selectDifficulty(GameDifficulty.NORMAL);
    }

    private void selectDifficulty(GameDifficulty difficulty) {
        selectedDifficulty = difficulty;
        updateTabStyle(tabEasy, difficulty == GameDifficulty.EASY, 0xFF4CD964, 0xFF06280F);
        updateTabStyle(tabNormal, difficulty == GameDifficulty.NORMAL, 0xFF3D9BF5, 0xFFFFFFFF);
        updateTabStyle(tabHard, difficulty == GameDifficulty.HARD, 0xFFF05252, 0xFFFFFFFF);
    }

    private void updateTabStyle(MaterialButton tab, boolean selected, int activeBg, int activeText) {
        tab.setBackgroundTintList(ColorStateList.valueOf(selected ? activeBg : TAB_INACTIVE_BG));
        tab.setTextColor(selected ? activeText : TAB_INACTIVE_TEXT);
    }

    private void connect() {
        if (connecting) {
            return;
        }
        if (!localNetworkDenied && !LocalNetworkPermission.isGranted(this)) {
            pendingConnect = true;
            tvStatus.setText("需要允许「本地网络访问」才能连接 10.0.2.2");
            LocalNetworkPermission.request(this);
            return;
        }
        doConnect();
    }

    private void doConnect() {
        String host = etHost.getText().toString().trim();
        if (TextUtils.isEmpty(host)) {
            host = NetConfig.DEFAULT_HOST;
        }
        etHost.setText(host);
        NetConfig.setHost(this, host);

        String name = etName.getText().toString().trim();
        if (TextUtils.isEmpty(name)) {
            name = DEFAULT_PLAYER_NAME;
        }
        etName.setText(name);
        joinedName = name;
        getSharedPreferences(PREFS_PLAYER, MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_PLAYER_NAME, name)
                .apply();

        connecting = true;
        btnConnect.setEnabled(false);
        btnConnect.setText("匹配中…");
        tvStatus.setText("正在连接 " + host + ":" + NetConfig.TCP_PORT + " …");
        versusClient.connect(host, name, selectedDifficulty.name(), lobbyListener);
    }

    private void startCountdown(int playerId, String opponentName, String difficulty) {
        if (countdownRunning) {
            return;
        }
        countdownRunning = true;
        awaitingReturn = false;
        pendingPlayerId = playerId;
        pendingOpponentName = opponentName;
        pendingDifficulty = difficulty;
        pendingPlayerName = joinedName;

        tvStatus.setText("匹配成功：对手 " + opponentName);
        countdownOverlay.setVisibility(View.VISIBLE);
        tvCountdownHint.setText("对手：" + opponentName + "，准备开始");
        runCountdownStep(3);
    }

    private void runCountdownStep(int value) {
        tvCountdown.setText(String.valueOf(value));
        handler.postDelayed(() -> {
            if (!countdownRunning) {
                return;
            }
            if (value > 1) {
                runCountdownStep(value - 1);
            } else {
                tvCountdown.setText("GO!");
                handler.postDelayed(this::launchGame, 400L);
            }
        }, COUNTDOWN_STEP_MS);
    }

    private void launchGame() {
        if (!countdownRunning) {
            return;
        }
        countdownRunning = false;
        awaitingReturn = true;
        connecting = false;
        countdownOverlay.setVisibility(View.GONE);

        Intent intent = new Intent(this, GameActivity.class);
        intent.putExtra(GameActivity.EXTRA_DIFFICULTY, pendingDifficulty);
        intent.putExtra(GameActivity.EXTRA_VERSUS, true);
        intent.putExtra(GameActivity.EXTRA_PLAYER_ID, pendingPlayerId);
        intent.putExtra(GameActivity.EXTRA_OPPONENT_NAME, pendingOpponentName);
        intent.putExtra(GameActivity.EXTRA_PLAYER_NAME, pendingPlayerName);
        startActivity(intent);
    }

    private void cancelCountdown(String message) {
        handler.removeCallbacksAndMessages(null);
        countdownRunning = false;
        connecting = false;
        countdownOverlay.setVisibility(View.GONE);
        btnConnect.setEnabled(true);
        btnConnect.setText("连接并匹配");
        tvStatus.setText(message);
        versusClient.quit();
    }

    private void resetAfterGame() {
        connecting = false;
        btnConnect.setEnabled(true);
        btnConnect.setText("连接并匹配");
        if (versusClient.isConnected()) {
            tvStatus.setText("已连接，等待对手匹配…");
        } else {
            tvStatus.setText("本局已结束，点击连接重新匹配");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != LocalNetworkPermission.REQUEST_CODE) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            localNetworkDenied = false;
            if (pendingConnect) {
                pendingConnect = false;
                doConnect();
            }
        } else {
            localNetworkDenied = true;
            pendingConnect = false;
            tvStatus.setText("未授权本地网络访问：10.0.2.2 可能连不上，可改填电脑局域网 IP 后重试");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        versusClient.setListener(lobbyListener);
        if (awaitingReturn) {
            awaitingReturn = false;
            handler.removeCallbacksAndMessages(null);
            countdownRunning = false;
            countdownOverlay.setVisibility(View.GONE);
            resetAfterGame();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!awaitingReturn && connecting) {
            handler.removeCallbacksAndMessages(null);
            countdownRunning = false;
            countdownOverlay.setVisibility(View.GONE);
            connecting = false;
            versusClient.quit();
            btnConnect.setEnabled(true);
            btnConnect.setText("连接并匹配");
            tvStatus.setText("已取消匹配");
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        versusClient.clearListener(lobbyListener);
        if (!awaitingReturn) {
            versusClient.quit();
        }
        super.onDestroy();
    }
}
