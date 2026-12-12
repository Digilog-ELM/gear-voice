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
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * 1920x720 (1280x480dp @ 240dpi) landscape automotive settings screen for GearVoice v0.4.0.
 *  - Automatic Korean / English UI matching AVN system language (persist.sys.language / Locale).
 *  - 8 selectable voice packs per gear (D/R/N/P), with dedicated Play button and Apply-to-All.
 *  - Selecting a gear card switches editing target WITHOUT auto-playing; Play or Pack button previews immediately.
 *  - App volume slider strictly attenuates (0..100%); never touches car system/navi/media volumes.
 *  - Creator signature: Digilog-ELM (top-right corner).
 */
public final class MainActivity extends Activity implements VoiceService.StateListener {
    private static final int BG = 0xFF0C121E;
    private static final int PANEL = 0xFF151E2E;
    private static final int CARD_INNER = 0xFF1B273B;
    private static final int CARD_SELECTED = 0xFF182A46;
    private static final int BORDER = 0xFF2B3B54;
    private static final int ACCENT = 0xFF38BDF8;
    private static final int ACCENT_FILL = 0xFF163A59;
    private static final int TEXT = 0xFFF1F5F9;
    private static final int MUTED = 0xFF94A3B8;
    private static final int GREEN = 0xFF22C55E;
    private static final int GREEN_FILL = 0xFF14532D;
    private static final int RED = 0xFFEF4444;
    private static final int RED_FILL = 0xFF5B1B1F;
    private static final int AMBER = 0xFFFBBF24;
    private static final int SIG_TEXT = 0xFF93C5FD;
    private static final int SIG_FILL = 0xFF142744;

    private static final char[] GEARS = {'d', 'r', 'n', 'p'};
    private static final String[] GEAR_CODES = {"D", "R", "N", "P"};
    private static final int[] GEAR_COLORS = {0xFF4ADE80, 0xFFF87171, 0xFFFDE047, 0xFF60A5FA};

    private VoicePrefs prefs;
    private VoiceService service;
    private boolean bound;
    private boolean ko;
    private int selectedGearIdx = 0; // default: D

    private Button btnMaster;
    private TextView tvGearBadgeLive;
    private TextView tvConnBadge;
    private TextView tvEditTitle;
    private TextView tvStatusLine;
    private TextView tvVolValue;
    private SeekBar seekVolume;

    private final LinearLayout[] gearCardViews = new LinearLayout[4];
    private final TextView[] gearPackLabels = new TextView[4];
    private final Button[] gearToggleBtns = new Button[4];
    private final Button[] packBtns = new Button[VoicePrefs.PACK_COUNT];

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
        ko = UiLang.isKorean();
        prefs = new VoicePrefs(this);
        startService(new Intent(this, VoiceService.class));
        setContentView(buildUi());
        refreshAllControls();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ko != UiLang.isKorean()) {
            recreate();
            return;
        }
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
        root.setPadding(dp(18), dp(12), dp(18), dp(12));

        root.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = dp(10);

        LinearLayout leftCol = buildGearColumn();
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 0.37f);
        leftLp.rightMargin = dp(12);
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
        bar.setPadding(dp(16), dp(8), dp(16), dp(8));
        bar.setBackground(roundRect(PANEL, BORDER, dp(12)));

        // Left: App Title + v0.4.0 + subtitle
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(UiLang.appTitle(ko));
        tvTitle.setTextColor(TEXT);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(tvTitle);

        TextView tvVer = new TextView(this);
        tvVer.setText("v0.4.0");
        tvVer.setTextColor(ACCENT);
        tvVer.setTextSize(11.5f);
        tvVer.setTypeface(Typeface.DEFAULT_BOLD);
        tvVer.setPadding(dp(7), dp(2), dp(7), dp(2));
        tvVer.setBackground(roundRect(ACCENT_FILL, ACCENT, dp(6)));
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        verLp.leftMargin = dp(8);
        titleRow.addView(tvVer, verLp);

        TextView tvSub = new TextView(this);
        tvSub.setText(UiLang.headerSub(ko));
        tvSub.setTextColor(MUTED);
        tvSub.setTextSize(11.5f);
        tvSub.setSingleLine(true);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);

        titleBox.addView(titleRow);
        titleBox.addView(tvSub);
        bar.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Live gear badge
        tvGearBadgeLive = new TextView(this);
        tvGearBadgeLive.setText(UiLang.gearLabelPrefix(ko) + " : -");
        tvGearBadgeLive.setTextColor(ACCENT);
        tvGearBadgeLive.setTextSize(14f);
        tvGearBadgeLive.setTypeface(Typeface.DEFAULT_BOLD);
        tvGearBadgeLive.setPadding(dp(12), dp(6), dp(12), dp(6));
        tvGearBadgeLive.setBackground(roundRect(CARD_INNER, BORDER, dp(8)));
        LinearLayout.LayoutParams gbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gbLp.rightMargin = dp(8);
        bar.addView(tvGearBadgeLive, gbLp);

        // Daemon status pill
        tvConnBadge = new TextView(this);
        tvConnBadge.setText(UiLang.connConnecting(ko));
        tvConnBadge.setTextColor(AMBER);
        tvConnBadge.setTextSize(12f);
        tvConnBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvConnBadge.setPadding(dp(10), dp(6), dp(10), dp(6));
        tvConnBadge.setBackground(roundRect(CARD_INNER, BORDER, dp(8)));
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.rightMargin = dp(10);
        bar.addView(tvConnBadge, cbLp);

        // Master ON/OFF
        btnMaster = makeButton("", 13);
        btnMaster.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setMasterEnabled(!prefs.isMasterEnabled());
                updateMasterButton();
            }
        });
        LinearLayout.LayoutParams masterLp = new LinearLayout.LayoutParams(dp(132), dp(40));
        masterLp.rightMargin = dp(8);
        bar.addView(btnMaster, masterLp);

        // Close button
        Button btnClose = makeButton(UiLang.close(ko), 13);
        btnClose.setBackground(roundRect(CARD_INNER, BORDER, dp(8)));
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(74), dp(40));
        closeLp.rightMargin = dp(10);
        bar.addView(btnClose, closeLp);

        // Creator signature (always top-right corner)
        TextView tvSig = new TextView(this);
        tvSig.setText("Digilog-ELM");
        tvSig.setTextColor(SIG_TEXT);
        tvSig.setTextSize(12f);
        tvSig.setTypeface(Typeface.DEFAULT_BOLD);
        tvSig.setPadding(dp(10), dp(6), dp(10), dp(6));
        tvSig.setBackground(roundRect(SIG_FILL, SIG_TEXT, dp(8)));
        bar.addView(tvSig, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return bar;
    }

    private LinearLayout buildGearColumn() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        for (int i = 0; i < GEARS.length; i++) {
            LinearLayout card = buildGearCard(i);
            gearCardViews[i] = card;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (i > 0) lp.topMargin = dp(8);
            col.addView(card, lp);
        }
        return col;
    }

    private LinearLayout buildGearCard(final int idx) {
        final char gear = GEARS[idx];
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        card.setClickable(true);
        // Selecting gear card ONLY switches edit target — does NOT auto-play audio
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectedGearIdx = idx;
                refreshGearSelectionAndPacks();
            }
        });

        // Gear badge (D/R/N/P)
        TextView badge = new TextView(this);
        badge.setText(GEAR_CODES[idx]);
        badge.setTextColor(GEAR_COLORS[idx]);
        badge.setTextSize(23f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(roundRect(BG, GEAR_COLORS[idx], dp(10)));
        card.addView(badge, new LinearLayout.LayoutParams(dp(48), dp(48)));

        // Gear name + current voice pack label
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);

        TextView tvName = new TextView(this);
        tvName.setText(UiLang.gearName(idx, ko) + " (" + GEAR_CODES[idx] + ")");
        tvName.setTextColor(TEXT);
        tvName.setTextSize(15f);
        tvName.setTypeface(Typeface.DEFAULT_BOLD);
        tvName.setSingleLine(true);
        info.addView(tvName);

        TextView tvPack = new TextView(this);
        tvPack.setTextColor(SIG_TEXT);
        tvPack.setTextSize(12.5f);
        tvPack.setSingleLine(true);
        tvPack.setEllipsize(TextUtils.TruncateAt.END);
        gearPackLabels[idx] = tvPack;
        info.addView(tvPack);

        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        infoLp.leftMargin = dp(10);
        infoLp.rightMargin = dp(8);
        card.addView(info, infoLp);

        // Dedicated Play preview button
        Button btnPlay = makeButton(UiLang.playBtn(ko), 12);
        btnPlay.setBackground(roundRect(CARD_INNER, BORDER, dp(8)));
        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectedGearIdx = idx;
                refreshGearSelectionAndPacks();
                int packNum = prefs.getGearPack(gear);
                if (service != null) {
                    service.preview(gear, packNum);
                }
                tvStatusLine.setText(UiLang.previewPlaying(
                        GEAR_CODES[idx],
                        UiLang.gearName(idx, ko),
                        UiLang.packLabelWithNum(packNum, ko),
                        ko));
            }
        });
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(72), dp(38));
        playLp.rightMargin = dp(6);
        card.addView(btnPlay, playLp);

        // Per-gear ON/OFF toggle
        Button btnToggle = makeButton("", 12);
        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setGearEnabled(gear, !prefs.isGearEnabled(gear));
                updateGearCard(idx);
            }
        });
        gearToggleBtns[idx] = btnToggle;
        card.addView(btnToggle, new LinearLayout.LayoutParams(dp(60), dp(38)));

        return card;
    }

    private LinearLayout buildRightColumn() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        // Top panel: 8 Voice Packs (4 cols x 2 rows)
        LinearLayout packPanel = new LinearLayout(this);
        packPanel.setOrientation(LinearLayout.VERTICAL);
        packPanel.setBackground(roundRect(PANEL, BORDER, dp(12)));
        packPanel.setPadding(dp(14), dp(12), dp(14), dp(12));

        LinearLayout packHeader = new LinearLayout(this);
        packHeader.setOrientation(LinearLayout.HORIZONTAL);
        packHeader.setGravity(Gravity.CENTER_VERTICAL);

        tvEditTitle = new TextView(this);
        tvEditTitle.setTextColor(TEXT);
        tvEditTitle.setTextSize(16f);
        tvEditTitle.setTypeface(Typeface.DEFAULT_BOLD);
        packHeader.addView(tvEditTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnApplyAll = makeButton(UiLang.applyAllBtn(ko), 12);
        btnApplyAll.setBackground(roundRect(ACCENT_FILL, ACCENT, dp(8)));
        btnApplyAll.setTextColor(TEXT);
        btnApplyAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                char gear = GEARS[selectedGearIdx];
                int packNum = prefs.getGearPack(gear);
                prefs.setAllGearPacks(packNum);
                refreshAllGearCards();
                tvStatusLine.setText(UiLang.appliedAllStatus(UiLang.packLabelWithNum(packNum, ko), ko));
            }
        });
        packHeader.addView(btnApplyAll, new LinearLayout.LayoutParams(dp(158), dp(34)));

        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        phLp.bottomMargin = dp(10);
        packPanel.addView(packHeader, phLp);

        // 2 rows x 4 columns
        for (int row = 0; row < 2; row++) {
            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 4; c++) {
                final int packNum = row * 4 + c + 1;
                Button btn = makeButton("", 13);
                btn.setGravity(Gravity.CENTER);
                btn.setSingleLine(false);
                btn.setMaxLines(2);
                btn.setPadding(dp(8), dp(6), dp(8), dp(6));
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        char gear = GEARS[selectedGearIdx];
                        prefs.setGearPack(gear, packNum);
                        refreshGearSelectionAndPacks();
                        if (service != null) {
                            service.preview(gear, packNum);
                        }
                        tvStatusLine.setText(UiLang.previewPlaying(
                                GEAR_CODES[selectedGearIdx],
                                UiLang.gearName(selectedGearIdx, ko),
                                UiLang.packLabelWithNum(packNum, ko),
                                ko));
                    }
                });
                packBtns[packNum - 1] = btn;
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) bLp.leftMargin = dp(8);
                rowLayout.addView(btn, bLp);
            }
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (row > 0) rLp.topMargin = dp(8);
            packPanel.addView(rowLayout, rLp);
        }

        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        ppLp.bottomMargin = dp(10);
        col.addView(packPanel, ppLp);

        // Bottom panel: App Volume (Attenuation Only) + Status
        LinearLayout volPanel = new LinearLayout(this);
        volPanel.setOrientation(LinearLayout.VERTICAL);
        volPanel.setBackground(roundRect(PANEL, BORDER, dp(12)));
        volPanel.setPadding(dp(14), dp(10), dp(14), dp(10));

        LinearLayout volTop = new LinearLayout(this);
        volTop.setOrientation(LinearLayout.HORIZONTAL);
        volTop.setGravity(Gravity.CENTER_VERTICAL);

        TextView lblVol = new TextView(this);
        lblVol.setText(UiLang.volumeTitle(ko));
        lblVol.setTextColor(TEXT);
        lblVol.setTextSize(13.5f);
        lblVol.setTypeface(Typeface.DEFAULT_BOLD);
        volTop.addView(lblVol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvVolValue = new TextView(this);
        tvVolValue.setTextColor(ACCENT);
        tvVolValue.setTextSize(14f);
        tvVolValue.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams vvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vvLp.rightMargin = dp(10);
        volTop.addView(tvVolValue, vvLp);

        int[] presets = {50, 75, 100};
        for (int i = 0; i < presets.length; i++) {
            final int pct = presets[i];
            Button b = makeButton(pct + "%", 11);
            b.setBackground(roundRect(CARD_INNER, BORDER, dp(6)));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.setVolumePercent(pct);
                    seekVolume.setProgress(pct);
                    updateVolumeLabel(pct);
                }
            });
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(54), dp(28));
            if (i > 0) pLp.leftMargin = dp(6);
            volTop.addView(b, pLp);
        }
        volPanel.addView(volTop);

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
        seekLp.topMargin = dp(4);
        volPanel.addView(seekVolume, seekLp);

        LinearLayout footerRow = new LinearLayout(this);
        footerRow.setOrientation(LinearLayout.HORIZONTAL);
        footerRow.setGravity(Gravity.CENTER_VERTICAL);

        tvStatusLine = new TextView(this);
        tvStatusLine.setText(UiLang.defaultStatus(ko));
        tvStatusLine.setTextColor(ACCENT);
        tvStatusLine.setTextSize(11.5f);
        tvStatusLine.setSingleLine(true);
        tvStatusLine.setEllipsize(TextUtils.TruncateAt.END);
        footerRow.addView(tvStatusLine, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvVolNote = new TextView(this);
        tvVolNote.setText(UiLang.volumeNote(ko));
        tvVolNote.setTextColor(MUTED);
        tvVolNote.setTextSize(11f);
        tvVolNote.setSingleLine(true);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.leftMargin = dp(10);
        footerRow.addView(tvVolNote, noteLp);

        LinearLayout.LayoutParams ftLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ftLp.topMargin = dp(4);
        volPanel.addView(footerRow, ftLp);

        col.addView(volPanel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return col;
    }

    // ---- State & Refresh ----

    private void refreshAllControls() {
        updateMasterButton();
        updateVolumeLabel(prefs.getVolumePercent());
        refreshAllGearCards();
        refreshGearSelectionAndPacks();
        refreshDaemonState();
    }

    private void updateMasterButton() {
        boolean on = prefs.isMasterEnabled();
        btnMaster.setText(on ? UiLang.masterOn(ko) : UiLang.masterOff(ko));
        btnMaster.setBackground(roundRect(on ? GREEN_FILL : RED_FILL, on ? GREEN : RED, dp(8)));
    }

    private void updateVolumeLabel(int pct) {
        tvVolValue.setText(UiLang.volumeLabel(pct, ko));
    }

    private void refreshAllGearCards() {
        for (int i = 0; i < GEARS.length; i++) {
            updateGearCard(i);
        }
    }

    private void updateGearCard(int idx) {
        char gear = GEARS[idx];
        boolean enabled = prefs.isGearEnabled(gear);
        boolean selected = (idx == selectedGearIdx);
        int selectedPack = prefs.getGearPack(gear);

        LinearLayout card = gearCardViews[idx];
        card.setBackground(roundRect(
                selected ? CARD_SELECTED : PANEL,
                selected ? ACCENT : BORDER,
                dp(12)));

        gearPackLabels[idx].setText(UiLang.packLabelWithNum(selectedPack, ko));
        gearPackLabels[idx].setAlpha(enabled ? 1.0f : 0.45f);

        Button toggle = gearToggleBtns[idx];
        toggle.setText(enabled ? UiLang.on(ko) : UiLang.off(ko));
        toggle.setTextColor(enabled ? TEXT : MUTED);
        toggle.setBackground(roundRect(enabled ? GREEN_FILL : BG, enabled ? GREEN : BORDER, dp(8)));
    }

    private void refreshGearSelectionAndPacks() {
        refreshAllGearCards();
        char gear = GEARS[selectedGearIdx];
        int currentPack = prefs.getGearPack(gear);

        tvEditTitle.setText(UiLang.editGearHeader(
                GEAR_CODES[selectedGearIdx],
                UiLang.gearName(selectedGearIdx, ko),
                ko));

        for (int p = 1; p <= VoicePrefs.PACK_COUNT; p++) {
            Button btn = packBtns[p - 1];
            boolean sel = (p == currentPack);
            String label = (sel ? "▶ " : "") + p + ".\n" + UiLang.packName(p, ko);
            btn.setText(label);
            btn.setTextColor(sel ? TEXT : MUTED);
            btn.setBackground(roundRect(sel ? ACCENT_FILL : CARD_INNER, sel ? ACCENT : BORDER, dp(10)));
        }
    }

    private void refreshDaemonState() {
        if (!bound || service == null) {
            tvConnBadge.setText(UiLang.connConnecting(ko));
            tvConnBadge.setTextColor(AMBER);
            tvGearBadgeLive.setText(UiLang.gearLabelPrefix(ko) + " : -");
            tvGearBadgeLive.setTextColor(MUTED);
            return;
        }
        boolean connected = service.isDaemonConnected();
        String src = service.getSignalSource();
        String connText = connected ? UiLang.connConnected(ko) : UiLang.connWaiting(ko);
        if (connected && src != null && src.length() > 0) {
            tvConnBadge.setText(connText + " · " + src);
        } else {
            tvConnBadge.setText(connText);
        }
        tvConnBadge.setTextColor(connected ? GREEN : AMBER);

        char g = service.getRawGear();
        int idx = gearIndex(g);
        if (idx >= 0) {
            tvGearBadgeLive.setText(UiLang.gearLabelPrefix(ko) + " : " + GEAR_CODES[idx]
                    + " (" + UiLang.gearName(idx, ko) + ")");
            tvGearBadgeLive.setTextColor(GEAR_COLORS[idx]);
        } else {
            tvGearBadgeLive.setText(UiLang.gearLabelPrefix(ko) + " : " + UiLang.waitingSignal(ko));
            tvGearBadgeLive.setTextColor(MUTED);
        }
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
        b.setPadding(dp(6), 0, dp(6), 0);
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
