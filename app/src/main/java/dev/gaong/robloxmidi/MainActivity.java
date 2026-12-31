package dev.gaong.robloxmidi;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class OverlayService extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private WindowManager.LayoutParams params;
    private View overlay;
    private PlayerController player;
    private InputBridge bridge;
    private TextView label;
    private Button play;
    private LinearLayout bodyBox, libraryDrawer;
    private boolean minimized = false, drawerOpen = false;
    private int widthDp = 310;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (overlay != null) {
                label.setText(player.filename() + "\n" + PlayerController.pretty(player.positionUs()) + " / " + PlayerController.pretty(player.durationUs()) + " • " + String.format(Locale.US, "%.2fx", player.speed()) + "\n" + bridge.status() + (player.error().isEmpty() ? "" : "\n⚠ " + player.error()));
                play.setText(player.isPlaying() ? "⏸" : "▶");
                handler.postDelayed(this, 300);
            }
        }
    };

    @Override public void onCreate() { super.onCreate(); player = PlayerController.get(this); bridge = InputBridge.get(this); windows = (WindowManager)getSystemService(WINDOW_SERVICE); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String ch = "roblox_midi_playback";
        NotificationManager nm = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel(ch, "Piano MIDI", NotificationManager.IMPORTANCE_LOW));
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch) : new Notification.Builder(this);
        startForeground(103, nb.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Piano Autoplayer MIDI").setContentText("Ativo").setOngoing(true).build());
        if (overlay == null) createOverlay();
        return START_STICKY;
    }

    private GradientDrawable rounded(int c, int s) { GradientDrawable bg = new GradientDrawable(); bg.setColor(c); bg.setCornerRadius(dp(14)); if (s != 0) bg.setStroke(dp(1), s); return bg; }
    private int dp(int px) { return (int)(px * getResources().getDisplayMetrics().density + 0.5f); }
    private TextView text(String s, int sp) { TextView v = new TextView(this); v.setText(s); v.setTextSize(sp); v.setTextColor(Color.WHITE); v.setGravity(Gravity.CENTER); return v; }

    private Button chip(String t, int c, LinearLayout row, float w, Runnable cb) {
        Button b = new Button(this); b.setAllCaps(false); b.setText(t); b.setTextSize(13); b.setTextColor(Color.WHITE); b.setPadding(dp(4), 0, dp(4), 0); b.setBackground(rounded(c, 0));
        LinearLayout.LayoutParams lp = w > 0 ? new LinearLayout.LayoutParams(0, dp(38), w) : new LinearLayout.LayoutParams(dp(36), dp(36));
        lp.setMargins(dp(2), dp(2), dp(2), dp(2)); row.addView(b, lp); b.setOnClickListener(v -> cb.run()); return b;
    }
    private void createOverlay() {
        if (Build.VERSION.SDK_INT < 26) return;
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(10), dp(8), dp(10), dp(10)); root.setBackground(rounded(0xF0121829, 0xFF3B4D7A));
        LinearLayout top = new LinearLayout(this);
        TextView grab = text("⠿ Mover Janela", 12); grab.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); grab.setPadding(dp(6), dp(6), dp(6), dp(6)); grab.setBackground(rounded(0xFF1F2A44, 0));
        top.addView(grab, new LinearLayout.LayoutParams(0, dp(36), 1f));
        chip("−", 0xFF283554, top, 0, () -> resizeWindow(-30));
        chip("+", 0xFF283554, top, 0, () -> resizeWindow(30));
        chip("_", 0xFF283554, top, 0, () -> { minimized = !minimized; bodyBox.setVisibility(minimized ? View.GONE : View.VISIBLE); });
        chip("✕", 0xFF7F1D1D, top, 0, this::stopSelf);
        root.addView(top);

        bodyBox = new LinearLayout(this); bodyBox.setOrientation(LinearLayout.VERTICAL);
        label = text("", 12); label.setMaxLines(5); label.setPadding(0, dp(4), 0, dp(4)); bodyBox.addView(label);

        LinearLayout r1 = new LinearLayout(this);
        chip("⏮", 0xFF283554, r1, 1f, () -> switchSong(-1));
        play = chip("▶", 0xFF15803D, r1, 1.4f, () -> { player.togglePlay(); if (!player.error().isEmpty()) Toast.makeText(this, player.error(), Toast.LENGTH_SHORT).show(); });
        chip("⏹", 0xFF991B1B, r1, 1f, player::stop);
        chip("⏭", 0xFF283554, r1, 1f, () -> switchSong(1));
        bodyBox.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        chip("−5s", 0xFF1E293B, r2, 1f, () -> player.seek(player.positionUs() - 5_000_000L));
        chip("+5s", 0xFF1E293B, r2, 1f, () -> player.seek(player.positionUs() + 5_000_000L));
        chip("−Vel", 0xFF1E293B, r2, 1f, () -> player.setSpeed(player.speed() - 0.10));
        chip("+Vel", 0xFF1E293B, r2, 1f, () -> player.setSpeed(player.speed() + 0.10));
        bodyBox.addView(r2);

        LinearLayout r3 = new LinearLayout(this);
        chip("🎵 Músicas", 0xFF1D4ED8, r3, 1.3f, this::toggleLibraryDrawer);
        chip("↻ Reconectar", 0xFF0F766E, r3, 1.3f, () -> { bridge.recoverKeyboard(); Toast.makeText(this, "Reconectando...", Toast.LENGTH_SHORT).show(); });
        bodyBox.addView(r3);

        ScrollView scroll = new ScrollView(this); libraryDrawer = new LinearLayout(this); libraryDrawer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(libraryDrawer); scroll.setVisibility(View.GONE);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(130)); sLp.topMargin = dp(6);
        bodyBox.addView(scroll, sLp); root.addView(bodyBox);

        params = new WindowManager.LayoutParams(dp(widthDp), WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START; params.x = dp(16); params.y = dp(80);
        grab.setOnTouchListener(new View.OnTouchListener() {
            private int ox, oy; private float tx, ty;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { ox = params.x; oy = params.y; tx = e.getRawX(); ty = e.getRawY(); }
                else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) { params.x = ox + (int)(e.getRawX() - tx); params.y = oy + (int)(e.getRawY() - ty); if (overlay != null) windows.updateViewLayout(overlay, params); }
                return true;
            }
        });
        overlay = root;
        try { windows.addView(overlay, params); handler.post(tick); } catch (RuntimeException ex) { overlay = null; stopSelf(); }
    }

    private void resizeWindow(int delta) { widthDp = Math.max(230, Math.min(440, widthDp + delta)); if (overlay != null && params != null) { params.width = dp(widthDp); windows.updateViewLayout(overlay, params); } }
    private void toggleLibraryDrawer() { drawerOpen = !drawerOpen; ((View) libraryDrawer.getParent()).setVisibility(drawerOpen ? View.VISIBLE : View.GONE); if (drawerOpen) reloadLibraryDrawer(); }

    private File[] getSavedMidis() {
        File dir = new File(getFilesDir(), "saved_midis");
        File[] files = dir.exists() ? dir.listFiles() : null;
        if (files != null && files.length > 1) Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return files;
    }

    private void reloadLibraryDrawer() {
        libraryDrawer.removeAllViews(); File[] list = getSavedMidis();
        if (list == null || list.length == 0) { TextView e = text("Nenhuma música salva ainda", 11); e.setPadding(0, dp(8), 0, dp(8)); libraryDrawer.addView(e); return; }
        for (File f : list) {
            Button item = new Button(this); item.setAllCaps(false); item.setText("🎵 " + f.getName()); item.setTextSize(12); item.setTextColor(Color.WHITE);
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); item.setPadding(dp(8), dp(4), dp(8), dp(4)); item.setBackground(rounded(0xFF1E293B, 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34)); lp.topMargin = dp(3); libraryDrawer.addView(item, lp);
            item.setOnClickListener(v -> loadFile(f));
        }
    }

    private void switchSong(int dir) {
        File[] list = getSavedMidis();
        if (list == null || list.length == 0) { Toast.makeText(this, "Salve músicas no app primeiro", Toast.LENGTH_SHORT).show(); return; }
        int cur = -1; for (int i = 0; i < list.length; i++) if (list[i].getName().equals(player.filename())) { cur = i; break; }
        loadFile(list[(cur + dir + list.length) % list.length]);
    }

    private void loadFile(File f) {
        try (InputStream s = new FileInputStream(f)) { player.setSong(MidiParser.parse(s), f.getName()); Toast.makeText(this, "Carregada: " + f.getName(), Toast.LENGTH_SHORT).show(); }
        catch (Exception ex) { Toast.makeText(this, "Erro: " + ex.getMessage(), Toast.LENGTH_SHORT).show(); }
    }

    @Override public void onDestroy() { handler.removeCallbacks(tick); player.stop(); if (overlay != null) { windows.removeView(overlay); overlay = null; } super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}

