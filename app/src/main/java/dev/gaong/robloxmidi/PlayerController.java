package dev.gaong.robloxmidi;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PlayerController {
    public interface Listener {
        void onStateChanged(State state, String title);
        void onProgress(long positionMs, long durationMs);
        void onStopped(String reason);
    }

    public enum State { EMPTY, READY, PLAYING, PAUSED }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final InputBridge bridge;
    private final Listener listener;
    private final Object lock = new Object();

    private MidiParser.Song song;
    private PianoLayout layout = new PianoLayout(PianoLayout.DEFAULT);
    private boolean fold = false;
    private boolean sustain = true;
    private boolean tapMode = false;
    private int tapHoldMs = 35;
    private float speed = 1.0f;
    private State state = State.EMPTY;
    private long pausedAtMs;
    private long seekToMs = -1;
    private volatile int runId;

    private final Map<Integer, StrokeKey> held = new HashMap<>();

    private static final class StrokeKey {
        final int effectiveCode;
        final boolean shift;
        int refs = 1;
        StrokeKey(int effectiveCode, boolean shift) {
            this.effectiveCode = effectiveCode;
            this.shift = shift;
        }
    }

    public PlayerController(InputBridge bridge, Listener listener) {
        this.bridge = bridge;
        this.listener = listener;
    }

    public synchronized void load(MidiParser.Song newSong) {
        stopInternal("Carregando nova música", false);
        this.song = newSong;
        this.pausedAtMs = 0;
        this.seekToMs = -1;
        this.state = newSong == null ? State.EMPTY : State.READY;
        notifyState();
        notifyProgress(0);
    }

    public synchronized void setLayout(PianoLayout newLayout) {
        if (newLayout != null) this.layout = newLayout;
    }

    public synchronized void setFold(boolean fold) { this.fold = fold; }
    public synchronized boolean getFold() { return fold; }

    public synchronized void setSustain(boolean sustain) {
        this.sustain = sustain;
        if (!sustain) bridge.sendKey(KeyEvent.KEYCODE_SPACE, false, false);
    }
    public synchronized boolean getSustain() { return sustain; }

    public synchronized void setTapMode(boolean tapMode) { this.tapMode = tapMode; }
    public synchronized boolean getTapMode() { return tapMode; }

    public synchronized void setTapHoldMs(int ms) {
        this.tapHoldMs = Math.max(15, Math.min(200, ms));
    }
    public synchronized int getTapHoldMs() { return tapHoldMs; }

    public synchronized void setSpeed(float newSpeed) {
        newSpeed = Math.max(0.25f, Math.min(2.0f, newSpeed));
        if (state == State.PLAYING) seekToMs = currentPositionMs();
        this.speed = newSpeed;
    }
    public synchronized float getSpeed() { return speed; }

    public synchronized State getState() { return state; }
    public synchronized String getTitle() { return song == null ? "" : song.title; }
    public synchronized long getDurationMs() { return song == null ? 0 : song.durationMs; }

    public synchronized long currentPositionMs() {
        if (song == null) return 0;
        return Math.min(song.durationMs, Math.max(0, pausedAtMs));
    }

    public synchronized void play() {
        if (song == null) return;
        if (state == State.PLAYING) return;
        if (pausedAtMs >= song.durationMs) pausedAtMs = 0;
        state = State.PLAYING;
        int id = ++runId;
        notifyState();
        Thread t = new Thread(() -> runLoop(id, pausedAtMs), "MidiPlayback");
        t.start();
    }

    public synchronized void pause() {
        if (state != State.PLAYING) return;
        runId++;
        state = State.PAUSED;
        releaseAllHeld();
        notifyState();
    }

    public synchronized void stop() {
        stopInternal(null, true);
    }

    public synchronized void seek(long positionMs) {
        if (song == null) return;
        long clamped = Math.max(0, Math.min(song.durationMs, positionMs));
        pausedAtMs = clamped;
        if (state == State.PLAYING) {
            seekToMs = clamped;
        } else {
            notifyProgress(clamped);
        }
    }
    private synchronized void stopInternal(String reason, boolean notify) {
        runId++;
        releaseAllHeld();
        pausedAtMs = 0;
        seekToMs = -1;
        state = song == null ? State.EMPTY : State.READY;
        if (notify) {
            notifyState();
            notifyProgress(0);
            if (reason != null) main.post(() -> listener.onStopped(reason));
        }
    }

    private void runLoop(int id, long startMs) {
        MidiParser.Song s;
        synchronized (this) { s = this.song; }
        if (s == null) return;

        int index = lowerBound(s.events, startMs);
        long anchorSongMs = startMs;
        long anchorWallMs = SystemClock.elapsedRealtime();
        float anchorSpeed;
        synchronized (this) { anchorSpeed = this.speed; }
        long lastProgressWall = 0;

        while (id == runId) {
            long jump;
            float currentSpeed;
            synchronized (this) {
                jump = seekToMs;
                seekToMs = -1;
                currentSpeed = this.speed;
            }
            if (jump >= 0) {
                releaseAllHeld();
                anchorSongMs = jump;
                anchorWallMs = SystemClock.elapsedRealtime();
                anchorSpeed = currentSpeed;
                index = lowerBound(s.events, jump);
                notifyProgress(jump);
            } else if (currentSpeed != anchorSpeed) {
                long now = SystemClock.elapsedRealtime();
                anchorSongMs += (long)((now - anchorWallMs) * anchorSpeed);
                anchorWallMs = now;
                anchorSpeed = currentSpeed;
            }

            long now = SystemClock.elapsedRealtime();
            long songPos = anchorSongMs + (long)((now - anchorWallMs) * anchorSpeed);

            while (index < s.events.size() && s.events.get(index).timeMs <= songPos) {
                if (id != runId) return;
                MidiParser.Event ev = s.events.get(index++);
                if (!dispatch(ev)) {
                    stopInternal("Shizuku desconectado durante a execução", true);
                    return;
                }
            }

            synchronized (this) { pausedAtMs = Math.min(s.durationMs, songPos); }
            if (now - lastProgressWall >= 200) {
                lastProgressWall = now;
                notifyProgress(songPos);
            }

            if (index >= s.events.size() && songPos >= s.durationMs) {
                stopInternal(null, true);
                return;
            }

            long nextSongMs = index < s.events.size() ? s.events.get(index).timeMs : s.durationMs;
            long waitWall = (long)((nextSongMs - songPos) / anchorSpeed);
            if (waitWall > 20) waitWall = 20;
            if (waitWall > 1) SystemClock.sleep(waitWall);
        }
    }

    private boolean dispatch(MidiParser.Event ev) {
        if (ev.type == MidiParser.Event.Type.SUSTAIN) {
            boolean useSustain;
            synchronized (this) { useSustain = this.sustain; }
            if (!useSustain) return true;
            return bridge.sendKey(KeyEvent.KEYCODE_SPACE, ev.sustainDown, false);
        }

        PianoLayout l;
        boolean f;
        boolean tap;
        int holdMs;
        synchronized (this) {
            l = this.layout;
            f = this.fold;
            tap = this.tapMode;
            holdMs = this.tapHoldMs;
        }
        PianoLayout.Stroke stroke = l.forNote(ev.note, f);
        if (stroke == null) return true;

        int effectiveCode = stroke.ctrl ? (stroke.code + 1000) : stroke.code;

        if (tap) {
            if (ev.type != MidiParser.Event.Type.NOTE_ON) return true;
            if (!bridge.sendKey(effectiveCode, true, stroke.shift)) return false;
            SystemClock.sleep(holdMs);
            return bridge.sendKey(effectiveCode, false, stroke.shift);
        }

        boolean down = ev.type == MidiParser.Event.Type.NOTE_ON;
        synchronized (lock) {
            StrokeKey existing = held.get(ev.note);
            if (down) {
                if (existing != null) {
                    existing.refs++;
                    return true;
                }
                held.put(ev.note, new StrokeKey(effectiveCode, stroke.shift));
                return bridge.sendKey(effectiveCode, true, stroke.shift);
            } else {
                if (existing == null) return true;
                if (--existing.refs > 0) return true;
                held.remove(ev.note);
                return bridge.sendKey(existing.effectiveCode, false, existing.shift);
            }
        }
    }

    private void releaseAllHeld() {
        List<StrokeKey> toRelease;
        synchronized (lock) {
            toRelease = new ArrayList<>(held.values());
            held.clear();
        }
        for (StrokeKey k : toRelease) bridge.sendKey(k.effectiveCode, false, k.shift);
        bridge.sendKey(KeyEvent.KEYCODE_SPACE, false, false);
    }

    private static int lowerBound(List<MidiParser.Event> events, long targetMs) {
        int lo = 0, hi = events.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (events.get(mid).timeMs < targetMs) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private void notifyState() {
        State s; String t;
        synchronized (this) { s = state; t = getTitle(); }
        main.post(() -> listener.onStateChanged(s, t));
    }

    private void notifyProgress(long pos) {
        long dur = getDurationMs();
        main.post(() -> listener.onProgress(Math.min(dur, Math.max(0, pos)), dur));
    }
}
