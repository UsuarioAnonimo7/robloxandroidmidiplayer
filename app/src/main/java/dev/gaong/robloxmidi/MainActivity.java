package dev.gaong.robloxmidi;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int FILE_PICK = 11;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private PlayerController player;
    private InputBridge input;
    private SharedPreferences prefs;
    private TextView status, midiName, time, speedLabel, transposeLabel, errorLabel, mapLabel, localHidTest, diagnosticInfo;
    private Button playButton;
    private SeekBar speedSeek;
    private CheckBox octaveFold, sustain, quickMode;
    private LinearLayout libraryBox;
    private final Runnable ticker = new Runnable() { @Override public void run() { refresh(); ui.postDelayed(this, 400); } };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("piano", MODE_PRIVATE); player = PlayerController.get(this); input = InputBridge.get(this);
        if (prefs.getInt("keyboard_count", 1) != 4) input.setProfile(4, UhidProtocol.BUS_USB);
        try { player.setLayout(prefs.getString("layout", PianoLayout.DEFAULT)); } catch (Exception ignore) { player.setLayout(PianoLayout.DEFAULT); }
        player.setSpeed(prefs.getInt("speed", 100) / 100.0); player.setTranspose(prefs.getInt("transpose", 0));
        player.setFold(prefs.getBoolean("fold", false)); player.setSustain(prefs.getBoolean("pedal", true));
        player.setTapMode(prefs.getBoolean("tap_mode", false)); player.setTapDurationMs(prefs.getInt("tap_ms", 40));

        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(Color.rgb(15, 22, 36));
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(18), dp(24), dp(18), dp(28)); scroll.addView(root);
        TextView h = label("PIANO AUTOPLAYER MIDI", 24, Color.WHITE); h.setTypeface(null, 1); root.addView(h);
        root.addView(label("Roblox Piano • 88 Teclas Completas • Shizuku", 13, 0xFF94A5C3)); gap(root, 16);

        status = label("", 14, 0xFFB6DDFB); root.addView(status);
        button(root, "1 · Conectar Teclado Virtual (Shizuku)").setOnClickListener(v -> { input.requestOrConnect(); refresh(); });
        button(root, "↻ Reconectar Teclado Virtual").setOnClickListener(v -> { input.recoverKeyboard(); toast("Reconectando..."); });
        button(root, "Reiniciar Serviço Shizuku").setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Reiniciar Shizuku").setMessage("Usar apenas se travar.").setPositiveButton("Reiniciar", (d, w) -> input.forceFullReconnect()).setNegativeButton("Cancelar", null).show());
        button(root, "Configurações de Bateria").setOnClickListener(v -> { try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } });
        gap(root, 14);

        TextView lt = label("Biblioteca de Músicas Salvas", 18, Color.WHITE); lt.setTypeface(null, 1); root.addView(lt);
        button(root, "2 · + Salvar Músicas (.mid)").setOnClickListener(v -> pickMidi());
        libraryBox = new LinearLayout(this); libraryBox.setOrientation(LinearLayout.VERTICAL); root.addView(libraryBox); reloadLibrary(); gap(root, 12);

        midiName = label("Nenhuma música selecionada", 16, Color.WHITE); root.addView(midiName);
        time = label("0:00 / 0:00", 14, 0xFFABC4DE); root.addView(time);
        playButton = button(root, "▶ Tocar / Continuar"); playButton.setOnClickListener(v -> { player.togglePlay(); refresh(); });
        button(root, "3 · Abrir Janela Flutuante no Roblox").setOnClickListener(v -> startOverlay()); gap(root, 14);

        TextView st = label("Ajustes de Execução", 18, Color.WHITE); st.setTypeface(null, 1); root.addView(st);
        speedLabel = label("", 14, Color.WHITE); root.addView(speedLabel);
        speedSeek = new SeekBar(this); speedSeek.setMax(275); speedSeek.setProgress(prefs.getInt("speed", 100) - 25); root.addView(speedSeek);
        speedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int val, boolean u) { if (!u) return; int p = val + 25; player.setSpeed(p / 100.0); prefs.edit().putInt("speed", p).apply(); refresh(); }
            @Override public void onStartTrackingTouch(SeekBar s) { } @Override public void onStopTrackingTouch(SeekBar s) { }
        });

        LinearLayout tr = horizontal(); transposeLabel = label("", 15, Color.WHITE); transposeLabel.setGravity(Gravity.CENTER);
        Button m = makeBtn("−"), p = makeBtn("+"); tr.addView(m, new LinearLayout.LayoutParams(0, dp(48), 1)); tr.addView(transposeLabel, new LinearLayout.LayoutParams(0, dp(48), 2)); tr.addView(p, new LinearLayout.LayoutParams(0, dp(48), 1));
        root.addView(tr); m.setOnClickListener(v -> transpose(-1)); p.setOnClickListener(v -> transpose(1));

        octaveFold = new CheckBox(this); octaveFold.setText("Dobrar para 61 teclas (Desmarcado = 88 Teclas)"); octaveFold.setTextColor(Color.WHITE); octaveFold.setChecked(player.fold()); root.addView(octaveFold);
        octaveFold.setOnCheckedChangeListener((v, b) -> { player.setFold(b); prefs.edit().putBoolean("fold", b).apply(); });
        sustain = new CheckBox(this); sustain.setText("Usar Pedal de Sustain (Espaço)"); sustain.setTextColor(Color.WHITE); sustain.setChecked(player.sustain()); root.addView(sustain);
        sustain.setOnCheckedChangeListener((v, b) -> { player.setSustain(b); prefs.edit().putBoolean("pedal", b).apply(); });
        quickMode = new CheckBox(this); quickMode.setText("Toque Curto (Desmarcado = Modo Fiel)"); quickMode.setTextColor(Color.WHITE); quickMode.setChecked(player.tapMode()); root.addView(quickMode);
        quickMode.setOnCheckedChangeListener((v, b) -> { player.setTapMode(b); prefs.edit().putBoolean("tap_mode", b).apply(); });
        button(root, "Duração do Toque Curto (40ms)").setOnClickListener(v -> selectTapDuration()); gap(root, 12);

        TextView mp = label("Mapeamento de Teclas", 18, Color.WHITE); mp.setTypeface(null, 1); root.addView(mp);
        mapLabel = label("", 11, 0xFF94A5C3); root.addView(mapLabel);
        LinearLayout mr = horizontal(); Button ed = makeBtn("Editar"), rs = makeBtn("Restaurar");
        mr.addView(ed, new LinearLayout.LayoutParams(0, dp(48), 1)); mr.addView(rs, new LinearLayout.LayoutParams(0, dp(48), 1)); root.addView(mr);
        ed.setOnClickListener(v -> editLayout()); rs.setOnClickListener(v -> { player.setLayout(PianoLayout.DEFAULT); prefs.edit().putString("layout", PianoLayout.DEFAULT).apply(); refresh(); });

        button(root, "Perfil de Teclados (4 USB)").setOnClickListener(v -> selectKeyboardProfile());
        button(root, "Testar Tecla Dó Central (C4)").setOnClickListener(v -> { if (localHidTest != null) localHidTest.setText("Aguardando C4..."); ui.postDelayed(() -> input.testMiddleC(), 700); });
        localHidTest = label("Toque acima para testar", 12, 0xFFABCFEB); root.addView(localHidTest);
        diagnosticInfo = label("", 12, 0xFF9CB5D4); root.addView(diagnosticInfo);
        errorLabel = label("", 12, 0xFFFFC0B4); root.addView(errorLabel);
        setContentView(scroll); input.requestOrConnect();
    }
    private void transpose(int off) { int v = Math.max(-24, Math.min(24, player.transpose() + off)); player.setTranspose(v); prefs.edit().putInt("transpose", v).apply(); refresh(); }
    private void pickMidi() { Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType("*/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); i.addCategory(Intent.CATEGORY_OPENABLE); startActivityForResult(i, FILE_PICK); }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != FILE_PICK || res != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) { for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri()); }
        else if (data.getData() != null) uris.add(data.getData());
        new Thread(() -> {
            File dir = new File(getFilesDir(), "saved_midis"); if (!dir.exists()) dir.mkdirs();
            File last = null; int cnt = 0;
            for (Uri u : uris) {
                try {
                    String n = queryName(u); if (!n.toLowerCase(Locale.ROOT).endsWith(".mid") && !n.toLowerCase(Locale.ROOT).endsWith(".midi")) n += ".mid";
                    File d = new File(dir, n);
                    try (InputStream in = getContentResolver().openInputStream(u); FileOutputStream out = new FileOutputStream(d)) { if (in == null) continue; byte[] b = new byte[4096]; int r; while ((r = in.read(b)) > 0) out.write(b, 0, r); }
                    last = d; cnt++;
                } catch (Exception ignored) { }
            }
            final int fc = cnt; final File fl = last;
            runOnUiThread(() -> { reloadLibrary(); if (fl != null) loadSavedFile(fl); toast(fc + " salva(s)"); });
        }).start();
    }

    private String queryName(Uri u) { try (Cursor c = getContentResolver().query(u, null, null, null, null)) { if (c != null && c.moveToFirst()) { int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) return c.getString(i); } } catch (Exception ignored) { } String s = u.getLastPathSegment(); return s == null ? "musica.mid" : s.replaceAll("[^a-zA-Z0-9._ -]", "_"); }

    private void reloadLibrary() {
        libraryBox.removeAllViews(); File dir = new File(getFilesDir(), "saved_midis"); File[] files = dir.exists() ? dir.listFiles() : null;
        if (files == null || files.length == 0) { rootHint(libraryBox, "Nenhuma música salva ainda."); return; }
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            LinearLayout row = horizontal(); Button lb = makeBtn("🎵 " + f.getName()); lb.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); lb.setPadding(dp(12), 0, dp(12), 0); lb.setOnClickListener(v -> loadSavedFile(f));
            Button db = makeBtn("✕"); GradientDrawable bg = new GradientDrawable(); bg.setColor(0xFF7F1D1D); bg.setCornerRadius(dp(12)); db.setBackground(bg);
            db.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Excluir").setMessage("Remover '" + f.getName() + "'?").setPositiveButton("Excluir", (d, w) -> { f.delete(); reloadLibrary(); }).setNegativeButton("Cancelar", null).show());
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(44), 1f); l1.setMargins(dp(2), dp(3), dp(4), dp(3));
            LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(dp(44), dp(44)); l2.setMargins(0, dp(3), dp(2), dp(3));
            row.addView(lb, l1); row.addView(db, l2); libraryBox.addView(row);
        }
    }

    private void loadSavedFile(File f) { new Thread(() -> { try (InputStream s = new FileInputStream(f)) { MidiParser.Song song = MidiParser.parse(s); runOnUiThread(() -> { player.setSong(song, f.getName()); toast("Carregada: " + f.getName()); refresh(); }); } catch (Exception ex) { runOnUiThread(() -> toast("Erro: " + ex.getMessage())); } }).start(); }
    private void editLayout() { EditText ed = new EditText(this); ed.setText(prefs.getString("layout", PianoLayout.DEFAULT)); new AlertDialog.Builder(this).setTitle("61 Teclas Centrais").setView(ed).setPositiveButton("Salvar", (d, w) -> { String t = ed.getText().toString().replaceAll("\\s+", ""); try { player.setLayout(t); prefs.edit().putString("layout", t).apply(); refresh(); } catch (Exception ex) { toast("Erro: " + ex.getMessage()); } }).setNegativeButton("Cancelar", null).show(); }
    private void selectTapDuration() { int[] ms = {25, 40, 60, 90, 140}; String[] it = {"25ms", "40ms", "60ms", "90ms", "140ms"}; new AlertDialog.Builder(this).setTitle("Toque Curto").setItems(it, (d, w) -> { player.setTapDurationMs(ms[w]); prefs.edit().putInt("tap_ms", ms[w]).apply(); }).show(); }
    private void selectKeyboardProfile() { String[] m = {"4 Teclados USB", "1 Teclado USB", "4 Teclados VIRTUAL", "1 Teclado VIRTUAL"}; new AlertDialog.Builder(this).setTitle("Perfil").setItems(m, (d, w) -> input.setProfile((w % 2 == 0) ? 4 : 1, w < 2 ? UhidProtocol.BUS_USB : UhidProtocol.BUS_VIRTUAL)).show(); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) { if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() == KeyEvent.KEYCODE_T && e.getDevice() != null && e.getDevice().getName().startsWith(UhidKeyboard.NAME_PREFIX)) { if (localHidTest != null) localHidTest.setText("Sucesso! Tecla C4 recebida."); return true; } return super.dispatchKeyEvent(e); }
    private void startOverlay() { if (!Settings.canDrawOverlays(this)) { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); return; } if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 302); try { startForegroundService(new Intent(this, OverlayService.class)); toast("Janela flutuante aberta!"); } catch (Exception e) { toast("Erro: " + e.getMessage()); } }
    private void refresh() { if (status == null) return; status.setText("Status: " + input.status() + (input.isReady() ? " ✓" : "")); if (diagnosticInfo != null) diagnosticInfo.setText("Teclados: " + input.keyboardCount() + " • Ativos: " + input.registeredKeyboardCount()); midiName.setText(player.filename() + " (" + player.notes() + " notas)"); time.setText(PlayerController.pretty(player.positionUs()) + " / " + PlayerController.pretty(player.durationUs())); playButton.setText(player.isPlaying() ? "⏸ Pausar" : "▶ Tocar / Continuar"); speedLabel.setText(String.format(Locale.US, "Velocidade: %.2fx", player.speed())); transposeLabel.setText(String.format(Locale.US, "Tom: %+d", player.transpose())); mapLabel.setText(prefs.getString("layout", PianoLayout.DEFAULT)); errorLabel.setText(player.playbackSummary() + (player.error().isEmpty() ? "" : "\n" + player.error())); }

    @Override protected void onResume() { super.onResume(); ui.removeCallbacks(ticker); ui.post(ticker); }
    @Override protected void onPause() { ui.removeCallbacks(ticker); super.onPause(); }
    private int dp(int px) { return (int)(px * getResources().getDisplayMetrics().density + 0.5f); }
    private LinearLayout horizontal() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }
    private TextView label(String t, int sp, int c) { TextView v = new TextView(this); v.setText(t); v.setTextColor(c); v.setTextSize(sp); v.setPadding(0, dp(5), 0, dp(7)); return v; }
    private void rootHint(LinearLayout p, String t) { p.addView(label(t, 12, 0xFF94A5C3)); }
    private void gap(LinearLayout p, int h) { View v = new View(this); p.addView(v, new LinearLayout.LayoutParams(1, dp(h))); }
    private Button makeBtn(String t) { Button b = new Button(this); b.setAllCaps(false); b.setText(t); b.setTextSize(14); b.setTextColor(Color.WHITE); GradientDrawable s = new GradientDrawable(); s.setColor(0xFF304C74); s.setCornerRadius(dp(12)); b.setBackground(s); return b; }
    private Button button(LinearLayout p, String t) { Button b = makeBtn(t); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)); lp.setMargins(dp(2), dp(4), dp(2), dp(4)); b.setLayoutParams(lp); p.addView(b); return b; }
    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
}
