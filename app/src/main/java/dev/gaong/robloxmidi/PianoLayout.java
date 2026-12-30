package dev.gaong.robloxmidi;

import android.view.KeyEvent;

public final class PianoLayout {
    public static final int MIN_NOTE_61 = 36;
    public static final int MAX_NOTE_61 = 96;
    public static final int MIN_NOTE_88 = 21;
    public static final int MAX_NOTE_88 = 108;

    public static final String DEFAULT =
            "1!2@34$5%6^78*9(0qQwWeErtTyYuiIoOpPasSdDfgGhHjJklLzZxcCvVbBnm";

    private final String keys;

    public PianoLayout(String text) {
        if (text == null || text.length() != 61) {
            throw new IllegalArgumentException("São necessários exatamente 61 caracteres centrais (C2-C7)");
        }
        for (int i = 0; i < text.length(); i++) {
            if (keyCode(text.charAt(i)) == KeyEvent.KEYCODE_UNKNOWN) {
                throw new IllegalArgumentException("Tecla não suportada na posição " + i);
            }
        }
        this.keys = text;
    }

    public String getKeys() { return keys; }

    public Stroke forNote(int midi, boolean fold) {
        if (fold) {
            while (midi < MIN_NOTE_61) midi += 12;
            while (midi > MAX_NOTE_61) midi -= 12;
        }
        if (midi < MIN_NOTE_88 || midi > MAX_NOTE_88) return null;

        if (midi < MIN_NOTE_61) {
            int offset = midi - MIN_NOTE_88;
            char[] lowKeys = {'1','2','3','4','5','6','7','8','9','0','q','w','e','r','t'};
            return new Stroke(keyCode(lowKeys[offset]), false, true);
        }

        if (midi > MAX_NOTE_61) {
            int offset = midi - (MAX_NOTE_61 + 1);
            char[] highKeys = {'y','u','i','o','p','a','s','d','f','g','h','j'};
            return new Stroke(keyCode(highKeys[offset]), false, true);
        }

        char key = keys.charAt(midi - MIN_NOTE_61);
        return new Stroke(keyCode(key), isShift(key), false);
    }

    public static final class Stroke {
        public final int code;
        public final boolean shift;
        public final boolean ctrl;

        public Stroke(int code, boolean shift) {
            this(code, shift, false);
        }

        public Stroke(int code, boolean shift, boolean ctrl) {
            this.code = code;
            this.shift = shift;
            this.ctrl = ctrl;
        }
    }

    public static boolean isShift(char c) {
        return (c >= 'A' && c <= 'Z') || "!@#$%^&*()".indexOf(c) >= 0;
    }

    public static int keyCode(char ch) {
        char c = Character.toLowerCase(ch);
        if (c >= 'a' && c <= 'z') return KeyEvent.KEYCODE_A + c - 'a';
        if (c >= '0' && c <= '9') return KeyEvent.KEYCODE_0 + c - '0';
        int index = "!@#$%^&*()".indexOf(ch);
        if (index >= 0) return KeyEvent.KEYCODE_0 + ((index + 1) % 10);
        return KeyEvent.KEYCODE_UNKNOWN;
    }
}
