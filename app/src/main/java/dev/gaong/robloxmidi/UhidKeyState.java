package dev.gaong.robloxmidi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class UhidKeyState {
    private static final class Hold {
        final int token;
        final int usage;
        final int modifier;
        final int device;
        int references = 1;

        Hold(int token, int usage, int modifier, int device) {
            this.token = token;
            this.usage = usage;
            this.modifier = modifier;
            this.device = device;
        }
    }

    public static final class Change {
        public final int device;
        public final byte[] report;
        public final boolean releasePrevious;
        public final int reclaimedKeys;

        private Change(int device, byte[] report, boolean releasePrevious, int reclaimedKeys) {
            this.device = device;
            this.report = report;
            this.releasePrevious = releasePrevious;
            this.reclaimedKeys = reclaimedKeys;
        }

        public boolean shouldWrite() { return device >= 0; }
        static Change none() { return new Change(-1, null, false, 0); }
    }

    private final List<LinkedHashMap<Integer, Hold>> devices = new ArrayList<>();
    private final Map<Integer, Hold> held = new HashMap<>();
    private long recoveries;
    private long reclaimedKeys;
    private long keyDowns;
    private long ignoredReleases;

    public UhidKeyState(int deviceCount) {
        if (deviceCount < 1 || deviceCount > 8)
            throw new IllegalArgumentException("Invalid virtual keyboard count: " + deviceCount);
        for (int i = 0; i < deviceCount; i++) devices.add(new LinkedHashMap<>());
    }

    public synchronized int activeCount() { return held.size(); }
    public synchronized int deviceCount() { return devices.size(); }
    public synchronized long recoveries() { return recoveries; }
    public synchronized long reclaimedKeys() { return reclaimedKeys; }
    public synchronized long keyDowns() { return keyDowns; }
    public synchronized long ignoredReleases() { return ignoredReleases; }

    private static int token(int usage, int modifier) {
        return (usage << 4) | (modifier & 0x0F);
    }

    private static byte[] report(LinkedHashMap<Integer, Hold> keys) {
        ArrayList<Integer> usages = new ArrayList<>(keys.size());
        int mod = UhidProtocol.MOD_NONE;
        for (Hold h : keys.values()) {
            mod = h.modifier;
            usages.add(h.usage);
        }
        return UhidProtocol.keyboardReport(mod, usages);
    }

    public synchronized Change change(int usage, boolean down, int modifier) {
        if (usage <= 0 || usage > 0x65)
            throw new IllegalArgumentException("Unsupported HID usage: " + usage);

        int key = token(usage, modifier);
        Hold active = held.get(key);

        if (!down) {
            if (active == null) {
                ignoredReleases++;
                return Change.none();
            }
            if (--active.references > 0) return Change.none();
            held.remove(key);
            LinkedHashMap<Integer, Hold> keyboard = devices.get(active.device);
            keyboard.remove(key);
            return new Change(active.device, report(keyboard), false, 0);
        }

        keyDowns++;
        if (active != null) {
            active.references++;
            return Change.none();
        }

        int chosen = -1;
        int bestFill = -1;
        for (int i = 0; i < devices.size(); i++) {
            LinkedHashMap<Integer, Hold> keyboard = devices.get(i);
            if (keyboard.size() >= UhidProtocol.BOOT_KEY_SLOTS) continue;
            if (!keyboard.isEmpty() &&
                    keyboard.values().iterator().next().modifier != modifier) continue;

            boolean sameUsage = false;
            for (Hold candidate : keyboard.values()) {
                if (candidate.usage == usage) {
                    sameUsage = true;
                    break;
                }
            }
            if (sameUsage) continue;
            if (keyboard.size() > bestFill) {
                chosen = i;
                bestFill = keyboard.size();
            }
        }

        boolean release = false;
        int reclaimed = 0;
        if (chosen < 0) {
            chosen = 0;
            for (int i = 1; i < devices.size(); i++) {
                if (devices.get(i).size() < devices.get(chosen).size()) chosen = i;
            }
            LinkedHashMap<Integer, Hold> victim = devices.get(chosen);
            reclaimed = victim.size();
            for (Hold lost : victim.values()) held.remove(lost.token);
            victim.clear();
            recoveries++;
            reclaimedKeys += reclaimed;
            release = true;
        }

        LinkedHashMap<Integer, Hold> target = devices.get(chosen);
        Hold fresh = new Hold(key, usage, modifier, chosen);
        target.put(key, fresh);
        held.put(key, fresh);
        return new Change(chosen, report(target), release, reclaimed);
    }

    public synchronized void reset() {
        held.clear();
        for (LinkedHashMap<Integer, Hold> keyboard : devices) keyboard.clear();
    }
}
