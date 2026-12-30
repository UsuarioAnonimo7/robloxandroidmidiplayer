package dev.gaong.robloxmidi;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class OverlayService extends Service {
    public static final String ACTION_SHOW = "dev.gaong.robloxmidi.SHOW_OVERLAY";
    public static final String ACTION_HIDE = "dev.gaong.robloxmidi.HIDE_OVERLAY";
    private static final String CHANNEL_ID = "roblox_midi_overlay";
    private static final int NOTIFICATION_ID = 41;

    public final class LocalBinder extends Binder {
        OverlayService service() { return OverlayService.this; }
    }

    public interface ControllerProvider {
        PlayerController getController();
    }

    private static ControllerProvider provider;
    public static void setControllerProvider(ControllerProvider p) { provider = p; }

    private final IBinder binder = new LocalBinder();
    private WindowManager windowManager;
    private WindowManager.LayoutParams params;
    private View rootView;
    private LinearLayout cardBody;
    private LinearLayout libraryPanel;
    private LinearLayout libraryListContainer;
    private TextView handleTitle;
    private TextView songLabel;
    private TextView timeLabel;
    private TextView playBtn;
    private TextView speedLabel;
    private TextView sustainBtn;
    private TextView foldBtn;
    private SeekBar seekBar;
    private boolean expanded = true;
    private boolean libraryOpen = false;
    private boolean userSeeking;
    private float uiScale = 1.0f;

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        if (ACTION_HIDE.equals(action)) {
            removeOverlay();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Ative a permissão 'Sobrepor a outros apps'", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        showOverlay();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        removeOverlay();
        super.onDestroy();
    }

    private void showOverlay() {
        if (rootView != null) {
            refreshFromController();
            return;
        }
        rootView = buildView();
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        params = new WindowManager.LayoutParams(
                dp(270),
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = dp(16);
        params.y = dp(90);
        windowManager.addView(rootView, params);
        refreshFromController();
    }

    private void removeOverlay() {
        if (rootView != null && windowManager != null) {
            try { windowManager.removeView(rootView); } catch (Exception ignored) { }
            rootView = null;
        }
    }
    private View buildView() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(8), dp(10), dp(10));
        card.setBackground(rounded(Color.parseColor("#EC121622"), dp(16), Color.parseColor("#557AA2F7")));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(4), dp(2), dp(4), dp(6));

        handleTitle = new TextView(this);
        handleTitle.setText("⠿ PIANO MIDI");
        handleTitle.setTextColor(Color.parseColor("#7AA2F7"));
        handleTitle.setTextSize(12);
        handleTitle.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(handleTitle, titleLp);

        TextView scaleDownBtn = miniChip("−", "#242B3D");
        scaleDownBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeScale(-0.12f); }
        });
        topBar.addView(scaleDownBtn);
        topBar.addView(spacer(4));

        TextView scaleUpBtn = miniChip("+", "#242B3D");
        scaleUpBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeScale(+0.12f); }
        });
        topBar.addView(scaleUpBtn);
        topBar.addView(spacer(6));

        TextView minBtn = miniChip("—", "#2A324B");
        minBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleExpanded(); }
        });
        topBar.addView(minBtn);
        topBar.addView(spacer(6));

        TextView closeBtn = miniChip("✕", "#7F1D1D");
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PlayerController c = controller();
                if (c != null) c.stop();
                removeOverlay();
                stopSelf();
            }
        });
        topBar.addView(closeBtn);

        attachDragListener(topBar);
        attachDragListener(handleTitle);
        card.addView(topBar);

        cardBody = new LinearLayout(this);
        cardBody.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        songLabel = new TextView(this);
        songLabel.setText("Nenhuma música carregada");
        songLabel.setTextColor(Color.WHITE);
        songLabel.setTextSize(13);
        songLabel.setTypeface(null, Typeface.BOLD);
        songLabel.setSingleLine(true);
        songLabel.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        songLabel.setSelected(true);
        titleRow.addView(songLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView libBtn = actionBtn("📂 Lista", "#1E293B");
        libBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleLibrary(); }
        });
        titleRow.addView(libBtn);
        cardBody.addView(titleRow);

        libraryPanel = new LinearLayout(this);
        libraryPanel.setOrientation(LinearLayout.VERTICAL);
        libraryPanel.setVisibility(View.GONE);
        libraryPanel.setPadding(dp(6), dp(6), dp(6), dp(6));
        libraryPanel.setBackground(rounded(Color.parseColor("#1A2033"), dp(10), Color.parseColor("#3B486B")));
        LinearLayout.LayoutParams libLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(130));
        libLp.topMargin = dp(6);
        libraryPanel.setLayoutParams(libLp);

        ScrollView scroll = new ScrollView(this);
        libraryListContainer = new LinearLayout(this);
        libraryListContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(libraryListContainer);
        libraryPanel.addView(scroll);
        cardBody.addView(libraryPanel);

        timeLabel = new TextView(this);
        timeLabel.setText("00:00 / 00:00");
        timeLabel.setTextColor(Color.parseColor("#9AA5CE"));
        timeLabel.setTextSize(11);
        timeLabel.setPadding(0, dp(4), 0, dp(2));
        cardBody.addView(timeLabel);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                PlayerController c = controller();
                if (c != null && c.getDurationMs() > 0) {
                    long pos = (c.getDurationMs() * p) / 1000L;
                    timeLabel.setText(formatMs(pos) + " / " + formatMs(c.getDurationMs()));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                PlayerController c = controller();
                if (c != null && c.getDurationMs() > 0) {
                    c.seek((c.getDurationMs() * sb.getProgress()) / 1000L);
                }
            }
        });
        cardBody.addView(seekBar);
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(0, dp(4), 0, dp(6));

        TextView prevBtn = actionBtn("⏮", "#242B3D");
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { playAdjacent(-1); }
        });

        playBtn = actionBtn("▶ Tocar", "#2563EB");
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PlayerController c = controller();
                if (c == null) return;
                if (c.getState() == PlayerController.State.PLAYING) c.pause();
                else c.play();
                refreshFromController();
            }
        });

        TextView stopBtn = actionBtn("⏹", "#374151");
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PlayerController c = controller();
                if (c != null) c.stop();
                refreshFromController();
            }
        });

        TextView nextBtn = actionBtn("⏭", "#242B3D");
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { playAdjacent(+1); }
        });

        controls.addView(prevBtn);
        controls.addView(spacer(5));
        controls.addView(playBtn);
        controls.addView(spacer(5));
        controls.addView(stopBtn);
        controls.addView(spacer(5));
        controls.addView(nextBtn);
        cardBody.addView(controls);

        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView slower = miniChip("-Vel", "#242B3D");
        slower.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { adjustSpeed(-0.05f); }
        });

        speedLabel = new TextView(this);
        speedLabel.setText("1.00x");
        speedLabel.setTextColor(Color.WHITE);
        speedLabel.setTextSize(11);
        speedLabel.setPadding(dp(4), 0, dp(4), 0);

        TextView faster = miniChip("+Vel", "#242B3D");
        faster.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { adjustSpeed(+0.05f); }
        });

        sustainBtn = miniChip("Pedal: ON", "#166534");
        sustainBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PlayerController c = controller();
                if (c == null) return;
                c.setSustain(!c.getSustain());
                refreshFromController();
            }
        });

        foldBtn = miniChip("88 Teclas", "#1D4ED8");
        foldBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PlayerController c = controller();
                if (c == null) return;
                c.setFold(!c.getFold());
                refreshFromController();
            }
        });

        bottomRow.addView(slower);
        bottomRow.addView(speedLabel);
        bottomRow.addView(faster);
        bottomRow.addView(spacer(6));
        bottomRow.addView(sustainBtn);
        bottomRow.addView(spacer(4));
        bottomRow.addView(foldBtn);
        cardBody.addView(bottomRow);

        card.addView(cardBody);
        return card;
    }

    private void changeScale(float delta) {
        uiScale = Math.max(0.75f, Math.min(1.45f, uiScale + delta));
        if (params != null && rootView != null && windowManager != null) {
            params.width = expanded ? dp((int)(270 * uiScale)) : WindowManager.LayoutParams.WRAP_CONTENT;
            windowManager.updateViewLayout(rootView, params);
            Toast.makeText(this, "Tamanho: " + Math.round(uiScale * 100) + "%", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleExpanded() {
        expanded = !expanded;
        cardBody.setVisibility(expanded ? View.VISIBLE : View.GONE);
        handleTitle.setText(expanded ? "⠿ PIANO MIDI" : "🎹");
        if (params != null && rootView != null && windowManager != null) {
            params.width = expanded ? dp((int)(270 * uiScale)) : WindowManager.LayoutParams.WRAP_CONTENT;
            windowManager.updateViewLayout(rootView, params);
        }
    }

    private void toggleLibrary() {
        libraryOpen = !libraryOpen;
        if (libraryOpen) {
            reloadLibraryItems();
            libraryPanel.setVisibility(View.VISIBLE);
        } else {
            libraryPanel.setVisibility(View.GONE);
        }
    }
    private List<File> getSavedMidis() {
        File dir = new File(getFilesDir(), "saved_midis");
        if (!dir.exists()) return Collections.emptyList();
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return Collections.emptyList();
        List<File> list = new ArrayList<>(Arrays.asList(files));
        Collections.sort(list, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return list;
    }

    private void reloadLibraryItems() {
        libraryListContainer.removeAllViews();
        List<File> list = getSavedMidis();
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Nenhuma música salva. Importe no app principal.");
            empty.setTextColor(Color.parseColor("#9AA5CE"));
            empty.setTextSize(11);
            empty.setPadding(dp(4), dp(8), dp(4), dp(8));
            libraryListContainer.addView(empty);
            return;
        }
        for (final File f : list) {
            TextView item = new TextView(this);
            item.setText("🎵 " + f.getName());
            item.setTextColor(Color.WHITE);
            item.setTextSize(12);
            item.setSingleLine(true);
            item.setEllipsize(TextUtils.TruncateAt.END);
            item.setPadding(dp(6), dp(7), dp(6), dp(7));
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    loadSavedFile(f);
                    libraryOpen = false;
                    libraryPanel.setVisibility(View.GONE);
                }
            });
            libraryListContainer.addView(item);
        }
    }

    private void playAdjacent(int direction) {
        List<File> list = getSavedMidis();
        if (list.isEmpty()) {
            Toast.makeText(this, "Salve músicas no app principal primeiro", Toast.LENGTH_SHORT).show();
            return;
        }
        PlayerController c = controller();
        String current = c == null ? "" : c.getTitle();
        int idx = 0;
        for (int i = 0; i < list.size(); i++) {
            String nameNoExt = list.get(i).getName().replaceFirst("\\.[^.]+$", "");
            if (list.get(i).getName().equals(current) || nameNoExt.equals(current)) {
                idx = i;
                break;
            }
        }
        int nextIdx = (idx + direction + list.size()) % list.size();
        loadSavedFile(list.get(nextIdx));
    }

    private void loadSavedFile(File file) {
        try {
            MidiParser.Song song = MidiParser.parse(this, android.net.Uri.fromFile(file));
            PlayerController c = controller();
            if (c != null) {
                c.load(song);
                c.play();
                refreshFromController();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Erro ao abrir MIDI: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void adjustSpeed(float delta) {
        PlayerController c = controller();
        if (c == null) return;
        c.setSpeed(c.getSpeed() + delta);
        refreshFromController();
    }

    public void refreshFromController() {
        PlayerController c = controller();
        if (rootView == null || c == null) return;
        String title = c.getTitle();
        songLabel.setText(title.isEmpty() ? "Nenhuma música carregada" : title);
        boolean playing = c.getState() == PlayerController.State.PLAYING;
        playBtn.setText(playing ? "⏸ Pausar" : "▶ Tocar");
        speedLabel.setText(String.format(Locale.US, "%.2fx", c.getSpeed()));

        boolean sus = c.getSustain();
        sustainBtn.setText(sus ? "Pedal: ON" : "Pedal: OFF");
        sustainBtn.setBackground(rounded(Color.parseColor(sus ? "#166534" : "#374151"), dp(7), 0));

        boolean fold = c.getFold();
        foldBtn.setText(fold ? "Dobrar 61" : "88 Teclas");
        foldBtn.setBackground(rounded(Color.parseColor(fold ? "#374151" : "#1D4ED8"), dp(7), 0));

        updateProgress(c.currentPositionMs(), c.getDurationMs());
    }

    public void updateProgress(long posMs, long durMs) {
        if (rootView == null || userSeeking) return;
        timeLabel.setText(formatMs(posMs) + " / " + formatMs(durMs));
        seekBar.setProgress(durMs > 0 ? (int)((posMs * 1000L) / durMs) : 0);
    }

    private void attachDragListener(View target) {
        target.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float touchX, touchY;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x; startY = params.y;
                        touchX = e.getRawX(); touchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = startX + (int)(e.getRawX() - touchX);
                        params.y = startY + (int)(e.getRawY() - touchY);
                        windowManager.updateViewLayout(rootView, params);
                        return true;
                }
                return false;
            }
        });
    }

    private TextView actionBtn(String text, String colorHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        tv.setBackground(rounded(Color.parseColor(colorHex), dp(8), 0));
        return tv;
    }

    private TextView miniChip(String text, String colorHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(11);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(7), dp(4), dp(7), dp(4));
        tv.setBackground(rounded(Color.parseColor(colorHex), dp(7), 0));
        return tv;
    }

    private View spacer(int widthDp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(widthDp), 1));
        return v;
    }

    private GradientDrawable rounded(int fill, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static PlayerController controller() {
        return provider == null ? null : provider.getController();
    }

    private static String formatMs(long ms) {
        long sec = Math.max(0, ms) / 1000L;
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Janela Flutuante Piano MIDI", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Piano Autoplayer MIDI")
                .setContentText("Controle flutuante ativo")
                .setContentIntent(pi)
                .build();
    }
}
