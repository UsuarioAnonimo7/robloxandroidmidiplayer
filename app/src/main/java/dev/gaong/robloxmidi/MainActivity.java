package dev.gaong.robloxmidi;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity implements
        PlayerController.Listener,
        Shizuku.OnBinderReceivedListener,
        Shizuku.OnBinderDeadListener,
        Shizuku.OnRequestPermissionResultListener {

    private static final int REQ_MIDI = 1001;
    private static final int REQ_SHIZUKU = 1002;
    private static final int REQ_NOTIFY = 1003;

    private final Handler main = new Handler(Looper.getMainLooper());
    private InputBridge bridge;
    private PlayerController controller;
    private OverlayService overlayService;
    private boolean overlayBound;

    private TextView statusBadge;
    private TextView connectBtn;
    private TextView songTitle;
    private TextView timeText;
    private SeekBar seekBar;
    private TextView playBtn;
    private TextView speedText;
    private TextView sustainBtn;
    private TextView foldBtn;
    private TextView tapModeBtn;
    private TextView overlayBtn;
    private LinearLayout libraryContainer;
    private boolean userSeeking;

    private final ServiceConnection overlayConn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            overlayService = ((OverlayService.LocalBinder) service).service();
            overlayBound = true;
            overlayService.refreshFromController();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            overlayBound = false;
            overlayService = null;
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        bridge = new InputBridge(this);
        bridge.setDeviceCount(4);
        controller = new PlayerController(bridge, this);
        OverlayService.setControllerProvider(new OverlayService.ControllerProvider() {
            @Override public PlayerController getController() { return controller; }
        });

        setContentView(buildContentView());

        Shizuku.addBinderReceivedListenerSticky(this);
        Shizuku.addBinderDeadListener(this);
        Shizuku.addRequestPermissionResultListener(this);

        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        }

        refreshLibraryList();
        refreshUi();
    }

    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(this);
        Shizuku.removeBinderDeadListener(this);
        Shizuku.removeRequestPermissionResultListener(this);
        if (overlayBound) {
            unbindService(overlayConn);
            overlayBound = false;
        }
        if (controller != null) controller.stop();
        if (bridge != null) bridge.shutdown();
        super.onDestroy();
    }
    private View buildContentView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0B0E17"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(28));

        TextView header = new TextView(this);
        header.setText("🎹 Piano Autoplayer MIDI");
        header.setTextColor(Color.WHITE);
        header.setTextSize(22);
        header.setTypeface(null, Typeface.BOLD);
        root.addView(header);

        TextView sub = new TextView(this);
        sub.setText("88 Teclas • Execução Fiel ao MIDI • Shizuku UHID");
        sub.setTextColor(Color.parseColor("#7AA2F7"));
        sub.setTextSize(12);
        sub.setPadding(0, dp(2), 0, dp(14));
        root.addView(sub);

        LinearLayout shizukuCard = cardBox();
        statusBadge = new TextView(this);
        statusBadge.setText("Status: Verificando Shizuku...");
        statusBadge.setTextColor(Color.parseColor("#E0AF68"));
        statusBadge.setTextSize(13);
        statusBadge.setTypeface(null, Typeface.BOLD);
        shizukuCard.addView(statusBadge);

        connectBtn = primaryButton("🔌 Conectar Teclado Virtual (Shizuku)", "#2563EB");
        connectBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { handleConnectClick(); }
        });
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(10);
        shizukuCard.addView(connectBtn, cbLp);
        root.addView(shizukuCard);

        LinearLayout playerCard = cardBox();
        songTitle = new TextView(this);
        songTitle.setText("Nenhuma música selecionada");
        songTitle.setTextColor(Color.WHITE);
        songTitle.setTextSize(15);
        songTitle.setTypeface(null, Typeface.BOLD);
        playerCard.addView(songTitle);

        timeText = new TextView(this);
        timeText.setText("00:00 / 00:00");
        timeText.setTextColor(Color.parseColor("#9AA5CE"));
        timeText.setTextSize(12);
        timeText.setPadding(0, dp(4), 0, dp(4));
        playerCard.addView(timeText);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                if (controller.getDurationMs() > 0) {
                    long pos = (controller.getDurationMs() * p) / 1000L;
                    timeText.setText(formatMs(pos) + " / " + formatMs(controller.getDurationMs()));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { userSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                if (controller.getDurationMs() > 0) {
                    controller.seek((controller.getDurationMs() * sb.getProgress()) / 1000L);
                }
            }
        });
        playerCard.addView(seekBar);

        LinearLayout playRow = new LinearLayout(this);
        playRow.setOrientation(LinearLayout.HORIZONTAL);
        playRow.setPadding(0, dp(10), 0, dp(10));

        playBtn = primaryButton("▶ Tocar", "#16A34A");
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (controller.getState() == PlayerController.State.PLAYING) controller.pause();
                else controller.play();
                refreshUi();
            }
        });

        TextView stopBtn = primaryButton("⏹ Parar", "#374151");
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                controller.stop();
                refreshUi();
            }
        });

        playRow.addView(playBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        playRow.addView(spacer(10));
        playRow.addView(stopBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        playerCard.addView(playRow);
        LinearLayout speedRow = new LinearLayout(this);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        speedRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView slower = chipButton("- Velocidade", "#1E293B");
        slower.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                controller.setSpeed(controller.getSpeed() - 0.05f);
                refreshUi();
            }
        });

        speedText = new TextView(this);
        speedText.setText("1.00x");
        speedText.setTextColor(Color.WHITE);
        speedText.setTextSize(14);
        speedText.setTypeface(null, Typeface.BOLD);
        speedText.setGravity(Gravity.CENTER);

        TextView faster = chipButton("+ Velocidade", "#1E293B");
        faster.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                controller.setSpeed(controller.getSpeed() + 0.05f);
                refreshUi();
            }
        });

        speedRow.addView(slower);
        speedRow.addView(speedText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        speedRow.addView(faster);
        playerCard.addView(speedRow);

        LinearLayout optsRow = new LinearLayout(this);
        optsRow.setOrientation(LinearLayout.HORIZONTAL);
        optsRow.setPadding(0, dp(10), 0, 0);

        sustainBtn = chipButton("Pedal: ON", "#166534");
        sustainBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                controller.setSustain(!controller.getSustain());
                refreshUi();
            }
        });

        foldBtn = chipButton("88 Teclas", "#1D4ED8");
        foldBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                controller.setFold(!controller.getFold());
                refreshUi();
            }
        });

        tapModeBtn = chipButton("Modo Fiel", "#1D4ED8");
        tapModeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                controller.setTapMode(!controller.getTapMode());
                refreshUi();
            }
        });

        optsRow.addView(sustainBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        optsRow.addView(spacer(6));
        optsRow.addView(foldBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        optsRow.addView(spacer(6));
        optsRow.addView(tapModeBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        playerCard.addView(optsRow);

        overlayBtn = primaryButton("🪟 Abrir Janela Flutuante", "#7C3AED");
        overlayBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openOverlayWindow(); }
        });
        LinearLayout.LayoutParams ovLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ovLp.topMargin = dp(12);
        playerCard.addView(overlayBtn, ovLp);
        root.addView(playerCard);

        LinearLayout libCard = cardBox();
        LinearLayout libHeader = new LinearLayout(this);
        libHeader.setOrientation(LinearLayout.HORIZONTAL);
        libHeader.setGravity(Gravity.CENTER_VERTICAL);

        TextView libTitle = new TextView(this);
        libTitle.setText("📂 Músicas Salvas");
        libTitle.setTextColor(Color.WHITE);
        libTitle.setTextSize(16);
        libTitle.setTypeface(null, Typeface.BOLD);
        libHeader.addView(libTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView importBtn = chipButton("+ Salvar Músicas (.mid)", "#2563EB");
        importBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openMidiPicker(); }
        });
        libHeader.addView(importBtn);
        libCard.addView(libHeader);

        libraryContainer = new LinearLayout(this);
        libraryContainer.setOrientation(LinearLayout.VERTICAL);
        libraryContainer.setPadding(0, dp(8), 0, 0);
        libCard.addView(libraryContainer);
        root.addView(libCard);

        scroll.addView(root);
        return scroll;
    }

    private void handleConnectClick() {
        if (!Shizuku.pingBinder()) {
            toast("Abra o aplicativo Shizuku e inicie o serviço primeiro.");
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(REQ_SHIZUKU);
            return;
        }
        statusBadge.setText("Conectando 4 teclados virtuais...");
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = bridge.connect(false);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (ok) toast("Teclado virtual de 88 teclas conectado!");
                        else toast("Falha ao conectar: " + bridge.getStatus());
                        refreshUi();
                    }
                });
            }
        }).start();
    }

    private void openOverlayWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            toast("Ative 'Sobrepor a outros apps' para este aplicativo.");
            return;
        }
        Intent svc = new Intent(this, OverlayService.class);
        svc.setAction(OverlayService.ACTION_SHOW);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc);
        else startService(svc);
        bindService(svc, overlayConn, Context.BIND_AUTO_CREATE);
        toast("Janela flutuante ativada!");
    }

    private void openMidiPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, REQ_MIDI);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_MIDI || resultCode != RESULT_OK || data == null) return;

        int imported = 0;
        File lastSaved = null;
        if (data.getClipData() != null) {
            int count = data.getClipData().getItemCount();
            for (int i = 0; i < count; i++) {
                Uri uri = data.getClipData().getItemAt(i).getUri();
                File f = copyUriToLibrary(uri);
                if (f != null) { imported++; lastSaved = f; }
            }
        } else if (data.getData() != null) {
            File f = copyUriToLibrary(data.getData());
            if (f != null) { imported++; lastSaved = f; }
        }

        if (imported > 0) {
            toast(imported + " música(s) salva(s) na biblioteca!");
            refreshLibraryList();
            if (lastSaved != null) loadSavedSong(lastSaved);
        } else {
            toast("Não foi possível importar o arquivo selecionado.");
        }
    }

    private File copyUriToLibrary(Uri uri) {
        try {
            String name = queryDisplayName(uri);
            if (name == null || name.trim().isEmpty()) name = "musica_" + System.currentTimeMillis() + ".mid";
            File dir = new File(getFilesDir(), "saved_midis");
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, name);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(dest)) {
                if (in == null) return null;
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
            }
            return dest;
        } catch (Exception e) {
            return null;
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) { }
        return uri.getLastPathSegment();
    }    private void refreshLibraryList() {
        libraryContainer.removeAllViews();
        File dir = new File(getFilesDir(), "saved_midis");
        File[] files = dir.exists() ? dir.listFiles() : null;
        if (files == null || files.length == 0) {
            TextView empty = new TextView(this);
            empty.setText("Nenhuma música salva ainda. Toque em '+ Salvar Músicas (.mid)' para importar suas partituras.");
            empty.setTextColor(Color.parseColor("#9AA5CE"));
            empty.setTextSize(12);
            empty.setPadding(0, dp(6), 0, dp(6));
            libraryContainer.addView(empty);
            return;
        }

        List<File> list = new ArrayList<>(Arrays.asList(files));
        Collections.sort(list, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });

        for (final File f : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.setBackground(rounded(Color.parseColor("#161B2E"), dp(10), Color.parseColor("#2A3454")));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.topMargin = dp(6);
            row.setLayoutParams(rLp);

            TextView nameView = new TextView(this);
            nameView.setText("🎵 " + f.getName());
            nameView.setTextColor(Color.WHITE);
            nameView.setTextSize(13);
            nameView.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { loadSavedSong(f); }
            });
            row.addView(nameView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView delBtn = chipButton("✕", "#7F1D1D");
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmDelete(f); }
            });
            row.addView(delBtn);

            libraryContainer.addView(row);
        }
    }

    private void confirmDelete(final File f) {
        new AlertDialog.Builder(this)
                .setTitle("Remover música")
                .setMessage("Deseja excluir '" + f.getName() + "' da biblioteca?")
                .setPositiveButton("Excluir", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        f.delete();
                        refreshLibraryList();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void loadSavedSong(File f) {
        try {
            MidiParser.Song song = MidiParser.parse(this, Uri.fromFile(f));
            controller.load(song);
            toast("Carregada: " + song.title);
            refreshUi();
        } catch (Exception e) {
            toast("Erro ao ler arquivo MIDI: " + e.getMessage());
        }
    }

    private void refreshUi() {
        boolean ready = bridge != null && bridge.isReady();
        if (ready) {
            statusBadge.setText("Status: Conectado e Pronto (88 Teclas)");
            statusBadge.setTextColor(Color.parseColor("#4ADE80"));
            connectBtn.setText("✓ Teclado Virtual Ativo");
        } else {
            statusBadge.setText("Status: Desconectado (" + (bridge == null ? "" : bridge.getStatus()) + ")");
            statusBadge.setTextColor(Color.parseColor("#FBBF24"));
            connectBtn.setText("🔌 Conectar Teclado Virtual (Shizuku)");
        }

        String title = controller.getTitle();
        songTitle.setText(title.isEmpty() ? "Nenhuma música selecionada" : title);
        boolean playing = controller.getState() == PlayerController.State.PLAYING;
        playBtn.setText(playing ? "⏸ Pausar" : "▶ Tocar");
        speedText.setText(String.format(Locale.US, "%.2fx", controller.getSpeed()));

        boolean sus = controller.getSustain();
        sustainBtn.setText(sus ? "Pedal: ON" : "Pedal: OFF");
        sustainBtn.setBackground(rounded(Color.parseColor(sus ? "#166534" : "#374151"), dp(8), 0));

        boolean fold = controller.getFold();
        foldBtn.setText(fold ? "Dobrar 61" : "88 Teclas");
        foldBtn.setBackground(rounded(Color.parseColor(fold ? "#374151" : "#1D4ED8"), dp(8), 0));

        boolean tap = controller.getTapMode();
        tapModeBtn.setText(tap ? "Toque Curto" : "Modo Fiel");
        tapModeBtn.setBackground(rounded(Color.parseColor(tap ? "#374151" : "#1D4ED8"), dp(8), 0));

        if (overlayBound && overlayService != null) overlayService.refreshFromController();
    }

    @Override public void onStateChanged(PlayerController.State state, String title) { refreshUi(); }

    @Override public void onProgress(long positionMs, long durationMs) {
        if (!userSeeking) {
            timeText.setText(formatMs(positionMs) + " / " + formatMs(durationMs));
            seekBar.setProgress(durationMs > 0 ? (int)((positionMs * 1000L) / durationMs) : 0);
        }
        if (overlayBound && overlayService != null) overlayService.updateProgress(positionMs, durationMs);
    }

    @Override public void onStopped(String reason) {
        if (reason != null && !reason.isEmpty()) toast(reason);
        refreshUi();
    }

    @Override public void onBinderReceived() { refreshUi(); }
    @Override public void onBinderDead() { refreshUi(); }
    @Override public void onRequestPermissionResult(int requestCode, int grantResult) {
        if (requestCode == REQ_SHIZUKU && grantResult == PackageManager.PERMISSION_GRANTED) {
            handleConnectClick();
        }
    }

    private LinearLayout cardBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackground(rounded(Color.parseColor("#121726"), dp(14), Color.parseColor("#252E4A")));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        box.setLayoutParams(lp);
        return box;
    }

    private TextView primaryButton(String text, String colorHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(14);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(14), dp(12), dp(14), dp(12));
        tv.setBackground(rounded(Color.parseColor(colorHex), dp(10), 0));
        return tv;
    }

    private TextView chipButton(String text, String colorHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(8), dp(10), dp(8));
        tv.setBackground(rounded(Color.parseColor(colorHex), dp(8), 0));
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

    private static String formatMs(long ms) {
        long sec = Math.max(0, ms) / 1000L;
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}

