package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.util.*;
import org.junit.Test;

/** Several boxes of one kind: separate dials, numbering, storage, and the upgrade from one box per kind. */
public class DevicesTest {
    /** In-memory SharedPreferences: just enough for load / save. */
    static final class Prefs implements SharedPreferences, SharedPreferences.Editor {
        final Map<String, Object> m = new HashMap<>();
        @SuppressWarnings("unchecked") private <T> T get(String k, T d) { return m.containsKey(k) ? (T) m.get(k) : d; }
        private Editor put(String k, Object v) { m.put(k, v); return this; }
        @Override public Map<String, ?> getAll() { return m; }
        @Override public String getString(String k, String d) { return get(k, d); }
        @Override public Set<String> getStringSet(String k, Set<String> d) { return get(k, d); }
        @Override public int getInt(String k, int d) { return get(k, d); }
        @Override public long getLong(String k, long d) { return get(k, d); }
        @Override public float getFloat(String k, float d) { return get(k, d); }
        @Override public boolean getBoolean(String k, boolean d) { return get(k, d); }
        @Override public boolean contains(String k) { return m.containsKey(k); }
        @Override public Editor edit() { return this; }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public Editor putString(String k, String v) { return put(k, v); }
        @Override public Editor putStringSet(String k, Set<String> v) { return put(k, v); }
        @Override public Editor putInt(String k, int v) { return put(k, v); }
        @Override public Editor putLong(String k, long v) { return put(k, v); }
        @Override public Editor putFloat(String k, float v) { return put(k, v); }
        @Override public Editor putBoolean(String k, boolean v) { return put(k, v); }
        @Override public Editor remove(String k) { m.remove(k); return this; }
        @Override public Editor clear() { m.clear(); return this; }
        @Override public boolean commit() { return true; }
        @Override public void apply() {}
    }

    private static final String A = "47:AA:00:00:4F:A2", B = "47:AA:00:00:91:0C";

    private static DeviceCfg known(Settings s, String kind, String addr) {
        DeviceCfg d = s.device(kind, addr, "47L121000");
        d.known = true;
        return d;
    }

    @Test public void twoBoxesOfOneKindKeepTheirOwnDials() {
        Settings s = new Settings();
        DeviceCfg l = known(s, "coyote", A), r = known(s, "coyote", B);
        l.nick = "Left"; l.a.max = 40; l.a.min = 18; l.follow = false; l.cageLevel = 25;
        r.a.max = 12; r.setLinked(false); r.b.max = 7; r.enabled = false;
        Prefs p = new Prefs();
        s.save(p);
        Settings t = Settings.load(p);
        assertEquals(2, t.known().size());
        DeviceCfg l2 = t.find(A), r2 = t.find(B);
        assertEquals("C1", l2.tag()); assertEquals("C2", r2.tag());
        assertEquals("Coyote 1 · Left", l2.title());
        assertEquals(40, l2.a.max); assertEquals(18, l2.a.min); assertFalse(l2.follow); assertEquals(25, l2.cageLevel);
        assertEquals(12, r2.a.max); assertEquals(7, r2.chan(1).max); assertFalse(r2.enabled); assertTrue(l2.enabled);
    }

    @Test public void aNewEstimBoxStartsAtTheBottomWhateverTheOthersAreSetTo() {
        Settings s = new Settings();
        known(s, "coyote", A).a.max = 150;
        known(s, "yokonex", "Y").a.max = 200;
        for (String kind : new String[]{"coyote", "yokonex"}) {
            DeviceCfg n = s.device(kind, "new-" + kind, "");
            assertEquals(2, n.a.max); assertEquals(1, n.a.min); assertEquals(2, n.chan(1).max);
        }
    }

    @Test public void simulatedBoxesAreNeverSavedAndTakeNoNumber() {
        Settings s = new Settings();
        DeviceCfg sim = known(s, "coyote", DeviceCfg.simAddr("coyote")), real = known(s, "coyote", A);
        assertEquals("Coyote SIM", sim.title()); assertEquals("C-SIM", sim.tag()); assertEquals("C1", real.tag());
        assertEquals(Arrays.asList(real, sim), s.known());
        assertTrue(s.fresh().find(sim.addr).sim());
        Prefs p = new Prefs();
        s.save(p);
        assertNull(Settings.load(p).find(sim.addr));
        assertTrue(p.m.keySet().stream().noneMatch(k -> k.contains("sim-")));
    }

    @Test public void aSimulatedBoxConnectsTakesFramesAndLeaves() {
        List<String> seen = new ArrayList<>();
        BleDevice.Listener l = new BleDevice.Listener() {
            @Override public void onLog(String m) {}
            @Override public void onConnected(BleDevice d) { seen.add("up " + d.kind); }
            @Override public void onDisconnected(BleDevice d) { seen.add("down " + d.kind); }
        };
        Settings s = new Settings();
        for (String kind : Settings.KINDS) {
            DeviceCfg c = s.device(kind, DeviceCfg.simAddr(kind), "");
            BleDevice d = "coyote".equals(kind) ? new CoyoteDevice(c, null, l) : "yokonex".equals(kind) ? new YokonexDevice(c, null, l, "") : new OpossumDevice(c, null, l);
            d.connect(null, s);
            assertTrue(d.connected && d.sim() && !d.bonded());
            int[] on = {100, 100, 100, 100}, f = {10, 10, 10, 10};
            d.sendFrame(2, 1, true, f, on, f, on);
            assertEquals(2, d.strength);
            assertTrue("answered at once, like a real box", d.strengthChangeAllowed());
            if (!"yokonex".equals(kind)) { assertEquals(2, d.actualA); assertEquals(1, d.actualB); }
            d.disconnect();
            assertFalse(d.connected);
            assertEquals(Arrays.asList("up " + kind, "down " + kind), seen);
            seen.clear();
        }
    }

    @Test public void copyFeelNeverCopiesStrength() {
        DeviceCfg a = new DeviceCfg("coyote", A), b = new DeviceCfg("coyote", B);
        a.a.max = 180; a.a.min = 90; a.a.manual = 99; a.a.randomLevel = false; a.a.wave = "BREATHING"; a.a.burstMs = 700; a.cageLevel = 120;
        b.copyFeel(a);
        assertEquals("BREATHING", b.a.wave); assertEquals(700, b.a.burstMs); assertEquals("BREATHING", b.b.wave);
        assertEquals(2, b.a.max); assertEquals(1, b.a.min); assertEquals(0, b.a.manual); assertTrue(b.a.randomLevel); assertEquals(-1, b.cageLevel);
    }

    @Test public void cageLevelNeverPassesTheBoxMax() {
        DeviceCfg d = new DeviceCfg("coyote", A);
        d.a.max = 30;
        assertEquals(30, d.cageStrength(d.a, false));        // -1 = MAX
        d.cageLevel = 120;
        assertEquals(30, d.cageStrength(d.a, false));
        d.cageLevel = 20;
        assertEquals(20, d.cageStrength(d.a, true));         // dance level unset: same as the cage level
        d.danceLevel = 5;
        assertEquals(5, d.cageStrength(d.a, true)); assertEquals(20, d.cageStrength(d.a, false));
    }

    @Test public void numbersAreReusedAndFailedConnectsAreNotKept() {
        Settings s = new Settings();
        known(s, "coyote", A); known(s, "coyote", B); known(s, "opossum", "O");
        assertEquals(1, s.find("O").num);
        s.drop(A);
        assertEquals(1, s.device("coyote", "C", "").num);
        assertEquals(2, s.known().size());                   // "C" has not connected yet
        Prefs p = new Prefs();
        s.save(p);
        assertNull(Settings.load(p).find("C"));
    }

    @Test public void resetKeepsTheBoxesButNotTheirDials() {
        Settings s = new Settings();
        DeviceCfg d = known(s, "coyote", B);
        d.nick = "Right"; d.num = 2; d.a.max = 99; s.latencyMs = 300;
        Settings f = s.fresh();
        assertEquals("Coyote 2 · Right", f.find(B).title());
        assertEquals(2, f.find(B).a.max);
        assertEquals(100, f.latencyMs);
    }

    @Test public void upgradeHandsTheOldDialsToTheRememberedBox() {
        Prefs p = new Prefs();
        p.putString("coyoteAddr", A).putString("coyoteName", "47L121000").putInt("coyoteMax_cA", 60).putInt("coyoteMin_cA", 20).putString("wave_cA", "TIDE")
                .putInt("coyoteMax_cB", 35).putBoolean("coyoteLink", false).putBoolean("autoStrength", false).putInt("cageShockLevel", 44).putInt("cageDanceLevel", 11)
                .putString("ykAddr", "Y").putInt("coyoteMax_yA", 15).putInt("ykCageLevel", 9).putBoolean("ykEnabled", false)
                .putInt("coyoteMax_oA", 70).putInt("latencyMs", 140);
        Settings s = Settings.load(p);
        DeviceCfg c = s.find(A), y = s.find("Y");
        assertEquals(60, c.a.max); assertEquals(20, c.a.min); assertEquals("TIDE", c.a.wave); assertEquals(35, c.chan(1).max);
        assertFalse(c.follow); assertEquals(44, c.cageLevel); assertEquals(11, c.danceLevel); assertTrue(c.known);
        assertEquals(15, y.a.max); assertEquals(9, y.cageLevel); assertFalse(y.enabled);
        assertEquals(2, s.known().size());                   // no Opossum was ever connected
        assertEquals(140, s.latencyMs);
        // and it survives the new format, which then wins over the old keys
        c.a.max = 25;
        s.save(p);
        assertEquals(25, Settings.load(p).find(A).a.max);
    }
}
