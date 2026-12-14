package edu.hitsz;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.button.MaterialButton;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import edu.hitsz.application.BaseGame;
import edu.hitsz.application.EasyGame;
import edu.hitsz.application.GameDifficulty;
import edu.hitsz.application.HardGame;
import edu.hitsz.application.ImageManager;
import edu.hitsz.application.NormalGame;
import edu.hitsz.dao.RankDao;
import edu.hitsz.dao.RankDaoFactory;
import edu.hitsz.dao.RankRecord;
import edu.hitsz.net.CloudRankApi;
import edu.hitsz.net.NetConfig;
import edu.hitsz.net.VersusClient;
import edu.hitsz.net.VersusMessage;
import edu.hitsz.ui.BossHealthBarView;
import edu.hitsz.ui.BuffCountdownView;

/**
 * 游戏主界面：根据 Intent 中携带的难度创建对应的游戏场景。
 * 支持单机与联机对战两种模式：联机时实时上报分数并展示对手分数。
 */
public class GameActivity extends AppCompatActivity {

    public static final String EXTRA_DIFFICULTY = "extra_difficulty";
    public static final String EXTRA_VERSUS = "extra_versus";
    public static final String EXTRA_PLAYER_ID = "extra_player_id";
    public static final String EXTRA_PLAYER_NAME = "extra_player_name";
    public static final String EXTRA_OPPONENT_NAME = "extra_opponent_name";

    private static final String PREFS_PLAYER = "aircraft_player_prefs";
    private static final String KEY_LAST_PLAYER_NAME = "last_player_name";
    private static final String DEFAULT_PLAYER_NAME = "匿名飞行员";
    private static final long SCORE_SEND_INTERVAL_MS = 100L;

    private BaseGame game;
    private GameDifficulty currentDifficulty;
    private RankDao rankDao;
    private ImageButton btnBomb;
    private ImageButton btnHeal;
    private ImageButton btnRing;
    private View skillContainer;
    private View gameOverOverlay;
    private EditText etPlayerName;
    private MaterialButton btnSaveAndRank;
    private BuffCountdownView buffCountdownView;
    private BossHealthBarView bossHealthBar;

    private boolean musicEnabled = true;
    private int lastFinalScore = 0;
    private boolean scoreSavedForRound = false;

    // ---- 联机对战状态 ----
    private final Handler handler = new Handler(Looper.getMainLooper());
    private VersusClient versusClient;
    private CloudRankApi cloudRankApi;
    private boolean versusMode;
    private int versusPlayerId;
    private String versusPlayerName = DEFAULT_PLAYER_NAME;
    private String opponentName = "对手";
    private int opponentScore;
    private boolean opponentDead;
    private boolean selfDead;
    private boolean versusEnded;
    private boolean versusSaved;
    private boolean versusLeft;
    private int latestScore;
    private int lastScoreSent = -1;
    private long lastScoreSentAt;
    private boolean scoreFlushScheduled;
    private TextView tvOpponentName;
    private TextView tvOpponentScore;
    private View versusHud;
    private View versusOverlay;
    private TextView tvVersusTitle;
    private TextView tvVersusSubtitle;
    private TextView tvVersusScores;
    private MaterialButton btnVersusRematch;
    private MaterialButton btnVersusLeave;

    private final Runnable scoreFlushTask = this::sendScoreNow;

    private final VersusClient.Listener versusListener = new VersusClient.Listener() {
        @Override
        public void onConnected() {
            // 大厅阶段已处理
        }

        @Override
        public void onWaiting() {
            // 大厅阶段已处理
        }

        @Override
        public void onStart(int playerId, String newOpponentName, String difficulty) {
            // 开局消息由大厅消费
        }

        @Override
        public void onOpponentScore(int score) {
            opponentScore = score;
            updateOpponentHud();
            refreshWaitingScores();
        }

        @Override
        public void onOpponentDead(int score) {
            opponentScore = score;
            opponentDead = true;
            updateOpponentHud();
            refreshWaitingScores();
            if (selfDead && !versusEnded) {
                tvVersusSubtitle.setText("对手已阵亡，正在结算…");
            }
        }

        @Override
        public void onEnd(int winnerId, List<VersusMessage.PlayerScore> scores) {
            handleVersusEnd(winnerId, scores);
        }

        @Override
        public void onOpponentLeft() {
            handleOpponentLeft();
        }

        @Override
        public void onRematchWaiting() {
            // 按钮已显示等待状态，无需额外处理
        }

        @Override
        public void onRestart() {
            handleVersusRestart();
        }

        @Override
        public void onError(String message) {
            if (!isFinishing() && !isDestroyed()) {
                Toast.makeText(GameActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        }

        @Override
        public void onDisconnected() {
            handleVersusDisconnected();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ImageManager.init(this);
        enterImmersiveMode();

        versusMode = getIntent().getBooleanExtra(EXTRA_VERSUS, false);
        versusPlayerId = getIntent().getIntExtra(EXTRA_PLAYER_ID, 1);
        String playerName = getIntent().getStringExtra(EXTRA_PLAYER_NAME);
        if (!TextUtils.isEmpty(playerName)) {
            versusPlayerName = playerName;
        }
        String opponent = getIntent().getStringExtra(EXTRA_OPPONENT_NAME);
        if (!TextUtils.isEmpty(opponent)) {
            opponentName = opponent;
        }

        setContentView(R.layout.activity_game);
        rankDao = RankDaoFactory.create(this);
        cloudRankApi = new CloudRankApi(NetConfig.getHost(this));
        currentDifficulty = readDifficulty();
        FrameLayout gameContainer = findViewById(R.id.gameContainer);
        game = createGame(currentDifficulty);
        gameContainer.addView(game, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        buffCountdownView = findViewById(R.id.buffCountdownView);
        bossHealthBar = findViewById(R.id.bossHealthBar);

        setupMusicButton();
        setupSkillButtons();
        setupGameOverOverlay();
        if (versusMode) {
            setupVersusUi();
        }
        applyCutoutInsets();

        game.setUiListener(new BaseGame.UiListener() {
            @Override
            public void onEnergyFullChanged(boolean full) {
                setSkillButtonsEnabled(full);
            }

            @Override
            public void onBuffStarted(BaseGame.BuffType type, long durationMs) {
                buffCountdownView.startBuff(type, durationMs);
            }

            @Override
            public void onBuffsCleared() {
                buffCountdownView.clearBuffs();
            }

            @Override
            public void onBossHpChanged(int hp, int maxHp) {
                bossHealthBar.updateBossHp(hp, maxHp);
            }

            @Override
            public void onScoreChanged(int score) {
                handleScoreChanged(score);
            }

            @Override
            public void onGameOver(int score) {
                if (versusMode) {
                    handleVersusGameOver(score);
                } else {
                    handleSoloGameOver(score);
                }
            }
        });
    }

    private BaseGame createGame(GameDifficulty difficulty) {
        switch (difficulty) {
            case EASY:
                return new EasyGame(this);
            case HARD:
                return new HardGame(this);
            case NORMAL:
            default:
                return new NormalGame(this);
        }
    }

    private GameDifficulty readDifficulty() {
        String name = getIntent().getStringExtra(EXTRA_DIFFICULTY);
        if (name != null) {
            try {
                return GameDifficulty.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                // 参数异常时使用默认难度
            }
        }
        return GameDifficulty.NORMAL;
    }

    private void setupMusicButton() {
        ImageButton btnMusic = findViewById(R.id.btnMusic);
        updateMusicIcon(btnMusic);
        btnMusic.setOnClickListener(v -> {
            musicEnabled = !musicEnabled;
            game.setMusicEnabled(musicEnabled);
            updateMusicIcon(btnMusic);
        });
    }

    private void updateMusicIcon(ImageButton button) {
        button.setImageResource(musicEnabled
                ? R.drawable.ic_volume_on
                : R.drawable.ic_volume_off);
    }

    private void setupSkillButtons() {
        btnBomb = findViewById(R.id.btnBomb);
        btnHeal = findViewById(R.id.btnHeal);
        btnRing = findViewById(R.id.btnRing);

        btnBomb.setOnClickListener(v -> game.requestBombUltimate());
        btnHeal.setOnClickListener(v -> game.requestHealUltimate());
        btnRing.setOnClickListener(v -> game.requestRingUltimate());
    }

    private void setupGameOverOverlay() {
        skillContainer = findViewById(R.id.skillContainer);
        gameOverOverlay = findViewById(R.id.gameOverOverlay);
        etPlayerName = findViewById(R.id.etPlayerName);
        btnSaveAndRank = findViewById(R.id.btnSaveAndRank);

        SharedPreferences prefs = getSharedPreferences(PREFS_PLAYER, MODE_PRIVATE);
        String savedName = prefs.getString(KEY_LAST_PLAYER_NAME, "");
        if (!TextUtils.isEmpty(savedName)) {
            etPlayerName.setText(savedName);
        }

        MaterialButton btnRestart = findViewById(R.id.btnRestart);
        MaterialButton btnBackToMenu = findViewById(R.id.btnBackToMenu);

        btnSaveAndRank.setOnClickListener(v -> {
            hideKeyboard();
            if (!scoreSavedForRound) {
                String inputName = etPlayerName.getText().toString().trim();
                String finalName = TextUtils.isEmpty(inputName) ? DEFAULT_PLAYER_NAME : inputName;
                if (!TextUtils.isEmpty(inputName)) {
                    prefs.edit().putString(KEY_LAST_PLAYER_NAME, inputName).apply();
                }
                String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                        .format(new Date());
                rankDao.insert(new RankRecord(finalName, lastFinalScore, now, currentDifficulty));
                uploadToCloud(finalName, lastFinalScore, now, false);
                scoreSavedForRound = true;
                btnSaveAndRank.setText("已保存 · 查看排行榜");
                Toast.makeText(this, "成绩已保存到排行榜", Toast.LENGTH_SHORT).show();
            }
            Intent intent = new Intent(this, RankActivity.class);
            intent.putExtra(RankActivity.EXTRA_DIFFICULTY, currentDifficulty.name());
            startActivity(intent);
        });

        btnRestart.setOnClickListener(v -> {
            hideKeyboard();
            scoreSavedForRound = false;
            gameOverOverlay.setVisibility(View.GONE);
            skillContainer.setVisibility(View.VISIBLE);
            setSkillButtonsEnabled(false);
            game.restartGame();
        });
        btnBackToMenu.setOnClickListener(v -> {
            hideKeyboard();
            finish();
        });
    }

    private void setupVersusUi() {
        versusClient = VersusClient.getInstance();
        versusHud = findViewById(R.id.versusHud);
        tvOpponentName = findViewById(R.id.tvOpponentName);
        tvOpponentScore = findViewById(R.id.tvOpponentScore);
        versusOverlay = findViewById(R.id.versusOverlay);
        tvVersusTitle = findViewById(R.id.tvVersusTitle);
        tvVersusSubtitle = findViewById(R.id.tvVersusSubtitle);
        tvVersusScores = findViewById(R.id.tvVersusScores);
        btnVersusRematch = findViewById(R.id.btnVersusRematch);
        btnVersusLeave = findViewById(R.id.btnVersusLeave);

        opponentScore = versusClient.getOpponentScore();
        opponentDead = versusClient.isOpponentDead();

        versusHud.setVisibility(View.VISIBLE);
        updateOpponentHud();

        btnVersusRematch.setOnClickListener(v -> {
            btnVersusRematch.setEnabled(false);
            btnVersusRematch.setText("等待对手确认…");
            versusClient.requestRematch();
        });
        btnVersusLeave.setOnClickListener(v -> {
            versusEnded = true;
            versusClient.quit();
            finish();
        });

        versusClient.setListener(versusListener);
    }

    private void handleScoreChanged(int score) {
        if (!versusMode) {
            return;
        }
        latestScore = score;
        long now = SystemClock.uptimeMillis();
        long elapsed = now - lastScoreSentAt;
        if (elapsed >= SCORE_SEND_INTERVAL_MS) {
            sendScoreNow();
        } else if (!scoreFlushScheduled) {
            scoreFlushScheduled = true;
            handler.postDelayed(scoreFlushTask, SCORE_SEND_INTERVAL_MS - elapsed);
        }
    }

    private void sendScoreNow() {
        scoreFlushScheduled = false;
        if (!versusMode || latestScore == lastScoreSent) {
            return;
        }
        lastScoreSent = latestScore;
        lastScoreSentAt = SystemClock.uptimeMillis();
        versusClient.sendScore(latestScore);
    }

    private void handleSoloGameOver(int score) {
        lastFinalScore = score;
        scoreSavedForRound = false;
        TextView finalScore = findViewById(R.id.tvFinalScore);
        finalScore.setText(currentDifficulty.getDisplayName() + " · 得分 " + score);
        btnSaveAndRank.setText("保存并查看排行榜");
        buffCountdownView.clearBuffs();
        bossHealthBar.hideImmediately();
        skillContainer.setVisibility(View.GONE);
        gameOverOverlay.setVisibility(View.VISIBLE);
    }

    private void handleVersusGameOver(int score) {
        lastFinalScore = score;
        selfDead = true;
        versusClient.sendDead(score);
        gameOverOverlay.setVisibility(View.GONE);
        showVersusOverlay("你已阵亡", "等待对手结束…",
                "你 " + score + "  ·  对手 " + opponentScore + "（进行中）", false);
        tvVersusTitle.setTextColor(0xFFFF6B6B);
    }

    private void handleVersusEnd(int winnerId, List<VersusMessage.PlayerScore> scores) {
        if (versusEnded) {
            return;
        }
        versusEnded = true;

        int myScore = lastFinalScore;
        int finalOpponentScore = opponentScore;
        if (scores != null) {
            for (VersusMessage.PlayerScore playerScore : scores) {
                if (playerScore == null) {
                    continue;
                }
                if (playerScore.playerId == versusPlayerId) {
                    myScore = playerScore.score;
                } else {
                    finalOpponentScore = playerScore.score;
                }
            }
        }
        lastFinalScore = myScore;
        opponentScore = finalOpponentScore;
        opponentDead = true;
        updateOpponentHud();

        String title;
        int color;
        if (winnerId < 0) {
            title = "平 局";
            color = 0xFFFFD54F;
        } else if (winnerId == versusPlayerId) {
            title = "胜 利";
            color = 0xFF4CD964;
        } else {
            title = "失 败";
            color = 0xFFFF6B6B;
        }
        showVersusOverlay(title, "对战结束",
                "你 " + myScore + "  ·  对手 " + finalOpponentScore, true);
        tvVersusTitle.setTextColor(color);
        saveVersusScore(myScore);
    }

    private void handleOpponentLeft() {
        if (versusLeft || isFinishing() || isDestroyed()) {
            return;
        }
        versusLeft = true;
        if (versusEnded) {
            btnVersusRematch.setVisibility(View.GONE);
            tvVersusSubtitle.setText("对手已离开，无法再来一局");
            return;
        }
        versusEnded = true;
        game.onPause();
        showVersusOverlay("对手已离开", "本局对战结束",
                "你 " + lastFinalScore + "  ·  对手 " + opponentScore, false);
        tvVersusTitle.setTextColor(0xFFFF6B6B);
    }

    private void handleVersusDisconnected() {
        if (versusLeft || isFinishing() || isDestroyed()) {
            return;
        }
        if (versusEnded) {
            btnVersusRematch.setVisibility(View.GONE);
            tvVersusSubtitle.setText("与服务器的连接已断开");
            return;
        }
        versusLeft = true;
        versusEnded = true;
        game.onPause();
        showVersusOverlay("连接已断开", "与服务端的连接已断开",
                "你 " + lastFinalScore + "  ·  对手 " + opponentScore, false);
        tvVersusTitle.setTextColor(0xFFFF6B6B);
    }

    private void handleVersusRestart() {
        versusEnded = false;
        versusSaved = false;
        versusLeft = false;
        selfDead = false;
        opponentScore = 0;
        opponentDead = false;
        latestScore = 0;
        lastScoreSent = -1;
        lastScoreSentAt = 0L;
        scoreFlushScheduled = false;
        handler.removeCallbacks(scoreFlushTask);

        updateOpponentHud();
        versusOverlay.setVisibility(View.GONE);
        gameOverOverlay.setVisibility(View.GONE);
        skillContainer.setVisibility(View.VISIBLE);
        setSkillButtonsEnabled(false);
        tvVersusTitle.setTextColor(0xFFFF6B6B);
        game.restartGame();
        Toast.makeText(this, "对战重新开始", Toast.LENGTH_SHORT).show();
    }

    private void showVersusOverlay(String title, String subtitle, String scores, boolean canRematch) {
        buffCountdownView.clearBuffs();
        bossHealthBar.hideImmediately();
        skillContainer.setVisibility(View.GONE);
        gameOverOverlay.setVisibility(View.GONE);
        versusOverlay.setVisibility(View.VISIBLE);
        tvVersusTitle.setText(title);
        tvVersusSubtitle.setText(subtitle);
        tvVersusScores.setText(scores);
        btnVersusRematch.setVisibility(canRematch ? View.VISIBLE : View.GONE);
        btnVersusRematch.setEnabled(true);
        btnVersusRematch.setText("再来一局（双方确认）");
        btnVersusLeave.setVisibility(View.VISIBLE);
    }

    private void updateOpponentHud() {
        if (tvOpponentName == null || tvOpponentScore == null) {
            return;
        }
        tvOpponentName.setText(opponentDead
                ? "对手 · " + opponentName + "（已阵亡）"
                : "对手 · " + opponentName);
        tvOpponentScore.setText(String.valueOf(opponentScore));
    }

    private void refreshWaitingScores() {
        if (selfDead && !versusEnded && versusOverlay != null
                && versusOverlay.getVisibility() == View.VISIBLE) {
            tvVersusScores.setText("你 " + lastFinalScore + "  ·  对手 " + opponentScore + "（进行中）");
        }
    }

    private void saveVersusScore(int score) {
        if (versusSaved) {
            return;
        }
        versusSaved = true;
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(new Date());
        rankDao.insert(new RankRecord(versusPlayerName, score, now, currentDifficulty));
        uploadToCloud(versusPlayerName, score, now, true);
    }

    private void uploadToCloud(String name, int score, String time, boolean versusResult) {
        cloudRankApi.upload(name, score, time, currentDifficulty,
                new CloudRankApi.ResultCallback<Boolean>() {
                    @Override
                    public void onSuccess(Boolean data) {
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(GameActivity.this,
                                    "成绩已同步到云端排行榜", Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override
                    public void onFailure(String message) {
                        if (!isFinishing() && !isDestroyed()) {
                            String prefix = versusResult
                                    ? "成绩已保存到本地，云端上传失败："
                                    : "本地已保存，云端上传失败：";
                            Toast.makeText(GameActivity.this, prefix + message,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && etPlayerName != null) {
            imm.hideSoftInputFromWindow(etPlayerName.getWindowToken(), 0);
        }
    }

    private void setSkillButtonsEnabled(boolean enabled) {
        float alpha = enabled ? 1.0f : 0.4f;
        ImageButton[] buttons = {btnBomb, btnHeal, btnRing};
        for (ImageButton button : buttons) {
            button.setEnabled(enabled);
            button.setAlpha(alpha);
        }
    }

    private void applyCutoutInsets() {
        View topRightContainer = findViewById(R.id.topRightContainer);
        FrameLayout.LayoutParams rightParams =
                (FrameLayout.LayoutParams) topRightContainer.getLayoutParams();
        final int baseRightTopMargin = rightParams.topMargin;

        FrameLayout.LayoutParams bossParams =
                (FrameLayout.LayoutParams) bossHealthBar.getLayoutParams();
        final int baseBossTopMargin = bossParams.topMargin;

        final View versusHudView = versusHud != null ? versusHud : findViewById(R.id.versusHud);
        final FrameLayout.LayoutParams versusParams = versusHudView != null
                ? (FrameLayout.LayoutParams) versusHudView.getLayoutParams()
                : null;
        final int baseVersusTopMargin = versusParams != null ? versusParams.topMargin : 0;

        View contentView = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(contentView, (v, insets) -> {
            int cutoutTop = insets.getInsets(WindowInsetsCompat.Type.displayCutout()).top;
            rightParams.topMargin = baseRightTopMargin + cutoutTop;
            topRightContainer.setLayoutParams(rightParams);
            bossParams.topMargin = baseBossTopMargin + cutoutTop;
            bossHealthBar.setLayoutParams(bossParams);
            if (versusHudView != null && versusParams != null) {
                versusParams.topMargin = baseVersusTopMargin + cutoutTop;
                versusHudView.setLayoutParams(versusParams);
            }
            game.setTopSafeInsetPx(cutoutTop);
            return insets;
        });
        ViewCompat.requestApplyInsets(contentView);
    }

    private void enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setAttributes(lp);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersiveMode();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (game != null) {
            game.onResume();
            if (versusMode && versusOverlay != null
                    && versusOverlay.getVisibility() == View.VISIBLE) {
                game.onPause();
            }
        }
    }

    @Override
    protected void onPause() {
        if (game != null) {
            game.onPause();
        }
        super.onPause();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (versusMode && versusClient != null) {
            versusEnded = true;
            versusClient.quit();
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (versusMode && versusClient != null) {
            versusClient.clearListener(versusListener);
            versusClient.quit();
        }
        if (game != null) {
            game.onPause();
            game.releaseAudio();
        }
        super.onDestroy();
    }
}
