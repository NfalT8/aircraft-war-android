package edu.hitsz;

import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.application.GameDifficulty;
import edu.hitsz.dao.RankDao;
import edu.hitsz.dao.RankDaoFactory;
import edu.hitsz.dao.RankRecord;
import edu.hitsz.net.CloudRankApi;
import edu.hitsz.net.LocalNetworkPermission;
import edu.hitsz.net.NetConfig;
import edu.hitsz.ui.RankAdapter;

/**
 * 排行榜页面：支持本地 SQLite 榜单与云端榜单切换。
 * 本地榜单可删除记录；云端榜单由服务端按分数降序返回，只读展示。
 */
public class RankActivity extends AppCompatActivity {

    public static final String EXTRA_DIFFICULTY = "extra_difficulty";

    private static final int TAB_INACTIVE_BG = 0x80152238;
    private static final int TAB_INACTIVE_TEXT = 0xFFAFC6E8;

    private RankDao rankDao;
    private RankAdapter rankAdapter;
    private CloudRankApi cloudRankApi;
    private GameDifficulty currentDifficulty = GameDifficulty.NORMAL;

    private MaterialButton tabEasy;
    private MaterialButton tabNormal;
    private MaterialButton tabHard;
    private MaterialButton tabLocal;
    private MaterialButton tabCloud;
    private View emptyView;
    private TextView tvEmptyTitle;
    private TextView tvEmptyHint;
    private ProgressBar rankLoading;

    private boolean cloudMode;
    private int cloudRequestSeq;
    private boolean pendingCloudReload;
    private boolean localNetworkDenied;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);

        setContentView(R.layout.activity_rank);
        applySystemBarInsets();

        rankDao = RankDaoFactory.create(this);
        cloudRankApi = new CloudRankApi(NetConfig.getHost(this));
        currentDifficulty = readInitialDifficulty();

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        emptyView = findViewById(R.id.emptyView);
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle);
        tvEmptyHint = findViewById(R.id.tvEmptyHint);
        rankLoading = findViewById(R.id.rankLoading);

        setupDifficultyTabs();
        setupSourceTabs();
        setupRankList();

        selectDifficulty(currentDifficulty);
    }

    private GameDifficulty readInitialDifficulty() {
        String name = getIntent().getStringExtra(EXTRA_DIFFICULTY);
        if (name != null) {
            try {
                return GameDifficulty.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                // 使用默认难度
            }
        }
        return GameDifficulty.NORMAL;
    }

    private void applySystemBarInsets() {
        View container = findViewById(R.id.rankContentContainer);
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
        tabEasy = findViewById(R.id.tabEasy);
        tabNormal = findViewById(R.id.tabNormal);
        tabHard = findViewById(R.id.tabHard);

        tabEasy.setOnClickListener(v -> selectDifficulty(GameDifficulty.EASY));
        tabNormal.setOnClickListener(v -> selectDifficulty(GameDifficulty.NORMAL));
        tabHard.setOnClickListener(v -> selectDifficulty(GameDifficulty.HARD));
    }

    private void setupSourceTabs() {
        tabLocal = findViewById(R.id.tabLocal);
        tabCloud = findViewById(R.id.tabCloud);

        tabLocal.setOnClickListener(v -> selectCloudMode(false));
        tabCloud.setOnClickListener(v -> selectCloudMode(true));

        updateSourceTabStyle(tabLocal, true, 0xFF4DD0E1, 0xFF00363A);
        updateSourceTabStyle(tabCloud, false, 0xFF3D9BF5, 0xFFFFFFFF);
    }

    private void setupRankList() {
        ListView lvRank = findViewById(R.id.lv_rank);
        rankAdapter = new RankAdapter(this, new ArrayList<>(), this::confirmDeleteRecord);
        lvRank.setAdapter(rankAdapter);
    }

    private void selectDifficulty(GameDifficulty difficulty) {
        currentDifficulty = difficulty;
        updateTabStyle(tabEasy, difficulty == GameDifficulty.EASY, 0xFF4CD964, 0xFF06280F);
        updateTabStyle(tabNormal, difficulty == GameDifficulty.NORMAL, 0xFF3D9BF5, 0xFFFFFFFF);
        updateTabStyle(tabHard, difficulty == GameDifficulty.HARD, 0xFFF05252, 0xFFFFFFFF);
        reloadRecords();
    }

    private void selectCloudMode(boolean cloud) {
        if (cloudMode == cloud) {
            return;
        }
        cloudMode = cloud;
        cloudRequestSeq++;
        rankLoading.setVisibility(View.GONE);
        updateSourceTabStyle(tabLocal, !cloud, 0xFF4DD0E1, 0xFF00363A);
        updateSourceTabStyle(tabCloud, cloud, 0xFF3D9BF5, 0xFFFFFFFF);
        rankAdapter.setDeleteEnabled(!cloud);
        reloadRecords();
    }

    private void updateTabStyle(MaterialButton tab, boolean selected, int activeBg, int activeText) {
        tab.setBackgroundTintList(ColorStateList.valueOf(selected ? activeBg : TAB_INACTIVE_BG));
        tab.setTextColor(selected ? activeText : TAB_INACTIVE_TEXT);
    }

    private void updateSourceTabStyle(MaterialButton tab, boolean selected,
                                      int activeBg, int activeText) {
        updateTabStyle(tab, selected, activeBg, activeText);
    }

    private void reloadRecords() {
        if (cloudMode) {
            loadCloudRecords();
            return;
        }
        cloudRequestSeq++;
        rankLoading.setVisibility(View.GONE);
        List<RankRecord> records = rankDao.findByDifficulty(currentDifficulty);
        rankAdapter.setRecords(records);
        updateEmptyState();
    }

    private void loadCloudRecords() {
        if (!localNetworkDenied && !LocalNetworkPermission.isGranted(this)) {
            pendingCloudReload = true;
            rankLoading.setVisibility(View.GONE);
            setEmptyText("需要本地网络权限", "允许后才能访问 10.0.2.2 上的云端排行榜");
            emptyView.setVisibility(View.VISIBLE);
            LocalNetworkPermission.request(this);
            return;
        }
        fetchCloudRecords();
    }

    private void fetchCloudRecords() {
        final int requestSeq = ++cloudRequestSeq;
        final GameDifficulty difficulty = currentDifficulty;
        rankLoading.setVisibility(View.VISIBLE);
        emptyView.setVisibility(View.GONE);
        rankAdapter.setRecords(new ArrayList<>());

        cloudRankApi.fetch(difficulty, new CloudRankApi.ResultCallback<List<RankRecord>>() {
            @Override
            public void onSuccess(List<RankRecord> data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!cloudMode || requestSeq != cloudRequestSeq
                        || difficulty != currentDifficulty) {
                    return;
                }
                rankLoading.setVisibility(View.GONE);
                rankAdapter.setRecords(data);
                updateEmptyState();
            }

            @Override
            public void onFailure(String message) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!cloudMode || requestSeq != cloudRequestSeq
                        || difficulty != currentDifficulty) {
                    return;
                }
                rankLoading.setVisibility(View.GONE);
                rankAdapter.setRecords(new ArrayList<>());
                setEmptyText("云端加载失败", message);
                emptyView.setVisibility(View.VISIBLE);
                Toast.makeText(RankActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void updateEmptyState() {
        boolean empty = rankAdapter.getCount() == 0;
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (!empty) {
            return;
        }
        if (cloudMode) {
            setEmptyText("云端暂无记录", "服务器 "
                    + NetConfig.getHost(this) + ":" + NetConfig.HTTP_PORT);
        } else {
            setEmptyText("暂无排行记录", "完成一局游戏后即可上榜");
        }
    }

    private void setEmptyText(String title, String hint) {
        tvEmptyTitle.setText(title);
        tvEmptyHint.setText(hint);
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
            if (pendingCloudReload && cloudMode) {
                pendingCloudReload = false;
                reloadRecords();
            }
        } else {
            localNetworkDenied = true;
            pendingCloudReload = false;
            Toast.makeText(this, "未授权本地网络访问，正在尝试局域网 IP",
                    Toast.LENGTH_SHORT).show();
            if (cloudMode) {
                fetchCloudRecords();
            }
        }
    }

    private void confirmDeleteRecord(RankRecord record, int position) {
        if (cloudMode) {
            return;
        }
        new MaterialAlertDialogBuilder(this, R.style.ThemeOverlay_AircraftWar_DarkDialog)
                .setTitle("删除记录")
                .setMessage("确定要删除「" + record.getName() + "」（" + record.getScore() + " 分）的排行记录吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    int deleted = rankDao.deleteById(record.getId());
                    if (deleted > 0) {
                        rankAdapter.removeAt(position);
                        updateEmptyState();
                        Toast.makeText(this, "已删除该记录", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }
}
