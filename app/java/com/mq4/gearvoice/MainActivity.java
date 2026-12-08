package com.mq4.gearvoice;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.IBinder;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * 1920x720 landscape automotive settings screen for GearVoice v0.2.0.
 *  - Shows live gear state and daemon signal source (read strictly off-UI in root daemon).
 *  - Per-gear (D/R/N/P) ON/OFF toggle and independent voice pack selection (음성 1 / 2 / 3).
 *  - Selecting any voice pack immediately saves AND plays a preview clip.
 *  - App volume slider strictly attenuates (0..100%); never touches system/navi/media volumes.
 */
public final class MainActivity extends Activity implements VoiceService.StateListener {
    private static final int BG = 0xFF0C121E;
    private static final int PANEL = 0xFF151E2E;
    private static final int CARD_INNER = 0xFF1B273B;
    private static final int BORDER = 0xFF2B3B54;
    private static final int ACCENT = 0xFF2FD3C4;
    private static final int ACCENT_FILL = 0xFF144246;
    private static final int TEXT = 0xFFF1F5F9;
    private static final int MUTED = 0xFF94A3B8;
    private static final int GREEN = 0xFF22C55E;
    private static final int GREEN_FILL = 0xFF14532D;
    private static final int RED = 0xFFEF4444;
    private static final int RED_FILL = 0xFF5B1B1F;
    private static final int AMBER = 0xFFFBBF24;

    private static final char[] GEARS = {'d', 'r', 'n', 'p'};
    private static final String[] GEAR_CODES = {"D", "R", "N", "P"};
    private static final String[] GEAR_NAMES = {"드라이브", "후진", "중립", "파킹"};
    private static final int[] GEAR_COLORS = {0xFF38BDF8, 0xFFF87171, 0xFFFBBF24, 0xFF34D399};

    private VoicePrefs prefs;
    private VoiceService service;
    private boolean bound;

    private Button btnMaster;
    private TextView tvConnBadge;
    private TextView tvGearBig;
    private TextView tvGearName;
    private TextView tvSource;
    private TextView tvPreviewStatus;
    private TextView tvVolValue;
    private SeekBar seekVolume;

    private final Button[] gearToggleBtns = new Button[4];
    private final Button[][] packBtns = new Button[4][VoicePrefs.PACK_COUNT];

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = ((VoiceService.LocalBinder) binder).getService();
            bound = true;
            service.setStateListener(MainActivity.this);
            refreshDaemonState();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            if (service != null) service.setStateListener(null);
            service = null;
            bound = false;
            refreshDaemonState();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new VoicePrefs(this);
        startService(new Intent(this, VoiceService.class));
        setContentView(buildUi());
        refreshAllControls();
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, VoiceService.class), conn, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        if (bound) {
            if (service != null) service.setStateListener(null);
            unbindService(conn);
            bound = false;
        }
        super.onStop();
    }

    @Override
    public void onDaemonStateChanged() {
        refreshDaemonState();
    }

    // ---- UI Construction ----

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(24), dp(18), dp(24), dp(18));

        root.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = dp(14);

        LinearLayout leftCol = buildLeftColumn();
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.37f);
        leftLp.rightMargin = dp(14);
        body.addView(leftCol, leftLp);

        LinearLayout rightCol = buildRightColumn();
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.63f);
        body.addView(rightCol, rightLp);

        root.addView(body, bodyLp);
        return root;
    }

    private View buildHeader() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(12), dp(20), dp(12));
        bar.setBackground(roundRect(PANEL, BORDER, dp(12)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("기어 음성 안내");
        tvTitle.setTextColor(TEXT);
        tvTitle.setTextSize(22f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(tvTitle);

        TextView tvVer = new TextView(this);
        tvVer.setText("v0.2.0");
        tvVer.setTextColor(ACCENT);
        tvVer.setTextSize(12f);
        tvVer.setTypeface(Typeface.DEFAULT_BOLD);
        tvVer.setPadding(dp(8), dp(2), dp(8), dp(2));
        tvVer.setBackground(roundRect(ACCENT_FILL, ACCENT, dp(6)));
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        verLp.leftMargin = dp(10);
        titleRow.addView(tvVer, verLp);

        TextView tvSub = new TextView(this);
        tvSub.setText("기어별 음성 1·2·3 개별 선택 · 누르면 바로 미리듣기 · 차량 볼륨 미변경");
        tvSub.setTextColor(MUTED);
        tvSub.setTextSize(13f);

        titleBox.addView(titleRow);
        titleBox.addView(tvSub);
        bar.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnMaster = makeButton("", 15);
        btnMaster.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setMasterEnabled(!prefs.isMasterEnabled());
                updateMasterButton();
            }
        });
        LinearLayout.LayoutParams masterLp = new LinearLayout.LayoutParams(dp(168), dp(48));
        masterLp.rightMargin = dp(10);
        bar.addView(btnMaster, masterLp);

        Button btnClose = makeButton("닫기", 15);
        btnClose.setBackground(roundRect(CARD_INNER, BORDER, dp(10)));
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(btnClose, new LinearLayout.LayoutParams(dp(92), dp(48)));
        return bar;
    }

    private LinearLayout buildLeftColumn() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        // Card 1: Current Gear Live Status
        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setBackground(roundRect(PANEL, BORDER, dp(14)));
        statusCard.setPadding(dp(20), dp(16), dp(20), dp(16));

        LinearLayout statusTop = new LinearLayout(this);
        statusTop.setOrientation(LinearLayout.HORIZONTAL);
        statusTop.setGravity(Gravity.CENTER_VERTICAL);

        TextView lblNow = new TextView(this);
        lblNow.setText("현재 감지된 기어");
        lblNow.setTextColor(MUTED);
        lblNow.setTextSize(14f);
        lblNow.setTypeface(Typeface.DEFAULT_BOLD);
        statusTop.addView(lblNow, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvConnBadge = new TextView(this);
        tvConnBadge.setText("연결 대기 중");
        tvConnBadge.setTextColor(AMBER);
        tvConnBadge.setTextSize(12f);
        tvConnBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvConnBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
        tvConnBadge.setBackground(roundRect(CARD_INNER, BORDER, dp(8)));
        statusTop.addView(tvConnBadge);

        statusCard.addView(statusTop);

        LinearLayout gearCenter = new LinearLayout(this);
        gearCenter.setOrientation(LinearLayout.VERTICAL);
        gearCenter.setGravity(Gravity.CENTER);

        tvGearBig = new TextView(this);
        tvGearBig.setText("-");
        tvGearBig.setTextColor(ACCENT);
        tvGearBig.setTextSize(82f);
        tvGearBig.setTypeface(Typeface.DEFAULT_BOLD);
        tvGearBig.setGravity(Gravity.CENTER);
        gearCenter.addView(tvGearBig);

        tvGearName = new TextView(this);
        tvGearName.setText("신호 대기 중");
        tvGearName.setTextColor(TEXT);
        tvGearName.setTextSize(20f);
        tvGearName.setTypeface(Typeface.DEFAULT_BOLD);
        tvGearName.setGravity(Gravity.CENTER);
        gearCenter.addView(tvGearName);

        tvSource = new TextView(this);
        tvSource.setText("신호: 데몬 연결 대기 중");
        tvSource.setTextColor(MUTED);
        tvSource.setTextSize(12f);
        tvSource.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams srcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srcLp.topMargin = dp(6);
        gearCenter.addView(tvSource, srcLp);

        statusCard.addView(gearCenter, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        tvPreviewStatus = new TextView(this);
        tvPreviewStatus.setText("최종 기어 0.6초 유지 시 1회 안내");
        tvPreviewStatus.setTextColor(ACCENT);
        tvPreviewStatus.setTextSize(13f);
        tvPreviewStatus.setGravity(Gravity.CENTER);
        tvPreviewStatus.setPadding(dp(10), dp(7), dp(10), dp(7));
        tvPreviewStatus.setBackground(roundRect(CARD_INNER, BORDER, dp(8)));
        statusCard.addView(tvPreviewStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        statusLp.bottomMargin = dp(12);
        col.addView(statusCard, statusLp);

        // Card 2: App-only Attenuation Volume
        LinearLayout volCard = new LinearLayout(this);
        volCard.setOrientation(LinearLayout.VERTICAL);
        volCard.setBackground(roundRect(PANEL, BORDER, dp(14)));
        volCard.setPadding(dp(20), dp(14), dp(20), dp(14));

        LinearLayout volHeader = new LinearLayout(this);
        volHeader.setOrientation(LinearLayout.HORIZONTAL);
        volHeader.setGravity(Gravity.CENTER_VERTICAL);

        TextView lblVol = new TextView(this);
        lblVol.setText("앱 음성 크기 (줄이기 전용)");
        lblVol.setTextColor(MUTED);
        lblVol.setTextSize(14f);
        lblVol.setTypeface(Typeface.DEFAULT_BOLD);
        volHeader.addView(lblVol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvVolValue = new TextView(this);
        tvVolValue.setTextColor(ACCENT);
        tvVolValue.setTextSize(15f);
        tvVolValue.setTypeface(Typeface.DEFAULT_BOLD);
        volHeader.addView(tvVolValue);
        volCard.addView(volHeader);

        seekVolume = new SeekBar(this);
        seekVolume.setMax(100);
        seekVolume.setProgress(prefs.getVolumePercent());
        seekVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                prefs.setVolumePercent(progress);
                updateVolumeLabel(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        seekLp.topMargin = dp(8);
        volCard.addView(seekVolume, seekLp);

        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        int[] presets = {50, 75, 100};
        for (int i = 0; i < presets.length; i++) {
            final int pct = presets[i];
            Button b = makeButton(pct == 100 ? "100% (원본)" : pct + "%", 13);
            b.setBackground(roundRect(CARD_INNER, BORDER, dp(8)));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setVolumePercent(pct);
                    seekVolume.setProgress(pct);
                    updateVolumeLabel(pct);
                }
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            if (i > 0) pLp.leftMargin = dp(8);
            presetRow.addView(b, pLp);
        }
        LinearLayout.LayoutParams presetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        presetLp.topMargin = dp(8);
        volCard.addView(presetRow, presetLp);

        TextView tvVolNote = new TextView(this);
        tvVolNote.setText("※ 차량 시스템·내비·알림 볼륨은 절대 변경하지 않습니다.");
        tvVolNote.setTextColor(MUTED);
        tvVolNote.setTextSize(11.5f);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(8);
        volCard.addView(tvVolNote, noteLp);

        col.addView(volCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    private LinearLayout buildRightColumn() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(PANEL, BORDER, dp(14)));
        card.setPadding(dp(20), dp(16), dp(20), dp(16));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(this);
        lbl.setText("기어별 음성팩 설정");
        lbl.setTextColor(TEXT);
        lbl.setTextSize(17f);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView hint = new TextView(this);
        hint.setText("음성 버튼을 누르면 저장 + 즉시 미리듣기");
        hint.setTextColor(ACCENT);
        hint.setTextSize(13f);
        top.addView(hint);

        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(12);
        card.addView(top, topLp);

        for (int i = 0; i < GEARS.length; i++) {
            LinearLayout row = buildGearRow(i);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (i > 0) rowLp.topMargin = dp(10);
            card.addView(row, rowLp);
        }
        return card;
    }

    private LinearLayout buildGearRow(final int idx) {
        final char gear = GEARS[idx];
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundRect(CARD_INNER, BORDER, dp(12)));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));

        // Gear badge
        TextView badge = new TextView(this);
        badge.setText(GEAR_CODES[idx]);
        badge.setTextColor(GEAR_COLORS[idx]);
        badge.setTextSize(26f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(roundRect(BG, GEAR_COLORS[idx], dp(10)));
        row.addView(badge, new LinearLayout.LayoutParams(dp(56), dp(56)));

        // Gear label
        TextView name = new TextView(this);
        name.setText(GEAR_NAMES[idx]);
        name.setTextColor(TEXT);
        name.setTextSize(17f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.leftMargin = dp(12);
        row.addView(name, nameLp);

        // Per-gear ON/OFF toggle
        Button toggle = makeButton("", 14);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setGearEnabled(gear, !prefs.isGearEnabled(gear));
                updateGearRow(idx);
            }
        });
        gearToggleBtns[idx] = toggle;
        LinearLayout.LayoutParams togLp = new LinearLayout.LayoutParams(dp(86), dp(48));
        togLp.rightMargin = dp(12);
        row.addView(toggle, togLp);

        // 3 voice pack selector buttons (음성 1 / 음성 2 / 음성 3)
        for (int p = 1; p <= VoicePrefs.PACK_COUNT; p++) {
            final int packNum = p;
            Button btn = makeButton("음성 " + packNum, 15);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setGearPack(gear, packNum);
                    updateGearRow(idx);
                    if (service != null) {
                        service.preview(gear, packNum);
                    }
                    tvPreviewStatus.setText(GEAR_CODES[idx] + " (" + GEAR_NAMES[idx] + ") · 음성 " + packNum + " 미리듣기 재생");
                }
            });
            packBtns[idx][p - 1] = btn;
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            if (p > 1) bLp.leftMargin = dp(8);
            row.addView(btn, bLp);
        }

        return row;
    }

    // ---- State & Refresh ----

    private void refreshAllControls() {
        updateMasterButton();
        updateVolumeLabel(prefs.getVolumePercent());
        for (int i = 0; i < GEARS.length; i++) {
            updateGearRow(i);
        }
        refreshDaemonState();
    }

    private void updateMasterButton() {
        boolean on = prefs.isMasterEnabled();
        btnMaster.setText(on ? "전체 안내 ON" : "전체 안내 OFF");
        btnMaster.setBackground(roundRect(on ? GREEN_FILL : RED_FILL, on ? GREEN : RED, dp(10)));
    }

    private void updateVolumeLabel(int pct) {
        tvVolValue.setText(pct == 100 ? "100% (원본)" : pct + "%");
    }

    private void updateGearRow(int idx) {
        char gear = GEARS[idx];
        boolean enabled = prefs.isGearEnabled(gear);
        int selectedPack = prefs.getGearPack(gear);

        Button toggle = gearToggleBtns[idx];
        toggle.setText(enabled ? "켜짐" : "꺼짐");
        toggle.setTextColor(enabled ? TEXT : MUTED);
        toggle.setBackground(roundRect(enabled ? GREEN_FILL : BG, enabled ? GREEN : BORDER, dp(10)));

        for (int p = 1; p <= VoicePrefs.PACK_COUNT; p++) {
            Button btn = packBtns[idx][p - 1];
            boolean sel = (p == selectedPack);
            btn.setText(sel ? "▶ 음성 " + p : "음성 " + p);
            btn.setTextColor(sel ? TEXT : MUTED);
            btn.setBackground(roundRect(sel ? ACCENT_FILL : BG, sel ? ACCENT : BORDER, dp(10)));
            btn.setAlpha(enabled ? 1.0f : 0.45f);
        }
    }

    private void refreshDaemonState() {
        if (!bound || service == null) {
            tvConnBadge.setText("서비스 연결 중");
            tvConnBadge.setTextColor(AMBER);
            tvGearBig.setText("-");
            tvGearBig.setTextColor(MUTED);
            tvGearName.setText("신호 대기 중");
            tvSource.setText("신호: 연결 대기 중");
            return;
        }
        boolean connected = service.isDaemonConnected();
        tvConnBadge.setText(connected ? "데몬 연결됨" : "데몬 대기 중");
        tvConnBadge.setTextColor(connected ? GREEN : AMBER);

        char g = service.getRawGear();
        int idx = gearIndex(g);
        if (idx >= 0) {
            tvGearBig.setText(GEAR_CODES[idx]);
            tvGearBig.setTextColor(GEAR_COLORS[idx]);
            tvGearName.setText(GEAR_NAMES[idx] + " (" + GEAR_CODES[idx] + ")");
        } else {
            tvGearBig.setText("-");
            tvGearBig.setTextColor(MUTED);
            tvGearName.setText("신호 대기 중");
        }
        String src = service.getSignalSource();
        tvSource.setText("신호: " + (src == null || src.length() == 0 ? "-" : src));
    }

    private static int gearIndex(char g) {
        char lc = Character.toLowerCase(g);
        for (int i = 0; i < GEARS.length; i++) {
            if (GEARS[i] == lc) return i;
        }
        return -1;
    }

    // ---- View Helpers ----

    private Button makeButton(String text, int sp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(TEXT);
        b.setTextSize(sp);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setPadding(dp(8), 0, dp(8), 0);
        return b;
    }

    private GradientDrawable roundRect(int fill, int stroke, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        d.setStroke(dp(1), stroke);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
