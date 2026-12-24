package com.sneakersdance.dgtempo;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Test;

/**
 * Chalk Cage outside the cage, locked down (docs fix-plans/3-chalk-cage-outside). These settings and defaults have
 * regressed several times: if one of these fails, the behaviour the owner asked for changed.
 *
 * Defaults: when outside, after a 3 s warning (0-10 s), Coyote / YokoNex shock continuously at the channel's in-app
 * MAX until the player is back inside, then stop at once (within the ~1 s vote). The Opossum vibrates inside, not outside.
 */
public class CageTest {
    private static final double DT = 0.1;                 // BeatService ticks the rules at 10 Hz
    private static final double IN = 0.0, OUT = 0.9;      // share of the body outside the box

    private Settings s;
    private DeviceCfg coy, yk, opo;
    private CageLogic logic;
    private double t;
    private CageLogic.Out o;

    @Before public void setUp() {
        s = new Settings();
        s.cageLocked = true;
        coy = known("coyote", "C0:00:00:00:00:01");
        yk = known("yokonex", "Y0:00:00:00:00:02");
        opo = known("opossum", "O0:00:00:00:00:03");
        coy.a.max = 37;                                   // in-app MAX dial, not the box's physical 200
        yk.a.max = 150;
        logic = new CageLogic();
        t = 0;
    }

    private DeviceCfg known(String kind, String addr) { DeviceCfg d = s.device(kind, addr, ""); d.known = true; return d; }

    private CageLogic.Out step(boolean armed, double outside) {
        o = logic.step(t, CageOutputs.config(s, false), armed, 0.2, outside);
        t += DT;
        return o;
    }
    private CageLogic.Out step(double outside) { return step(true, outside); }
    private void steps(int n, double outside) { for (int i = 0; i < n; i++) step(outside); }

    private static boolean on(DeviceCfg d, CageLogic.Out o) { return CageOutputs.box(d, o).on; }

    // 1 -------------------------------------------------------------------------------------------------
    @Test public void defaults() {
        Settings f = new Settings();
        assertEquals(CageLogic.SHOCK_WHILE_OUTSIDE, f.cageShockMode);
        assertEquals(3, f.cageWarnS);
        CageLogic.Config c = new CageLogic.Config();
        assertEquals(CageLogic.SHOCK_WHILE_OUTSIDE, c.shockMode);
        assertEquals(3.0, c.warnS, 0);
        CageLogic.Config m = CageOutputs.config(f, false);
        assertEquals(CageLogic.SHOCK_WHILE_OUTSIDE, m.shockMode);
        assertEquals(3.0, m.warnS, 0);
        for (String kind : Settings.KINDS) {
            DeviceCfg d = new DeviceCfg(kind, "x");
            assertTrue(kind, d.cageShockOut);
            assertEquals(kind + ": shock level defaults to MAX", -1, d.cageLevel);
            assertTrue(kind, d.cageVibIn);
            assertFalse(kind, d.cageVibOut);
        }
        // a first start (nothing stored) gives the same
        Settings l = Settings.load(new DevicesTest.Prefs());
        assertEquals(CageLogic.SHOCK_WHILE_OUTSIDE, l.cageShockMode);
        assertEquals(3, l.cageWarnS);
        // and the per-box switches are stored per box
        coy.cageShockOut = false; coy.cageLevel = 20; opo.cageVibIn = false; opo.cageVibOut = true;
        DevicesTest.Prefs p = new DevicesTest.Prefs();
        s.save(p);
        Settings r = Settings.load(p);
        assertFalse(r.find(coy.addr).cageShockOut); assertEquals(20, r.find(coy.addr).cageLevel);
        assertTrue(r.find(yk.addr).cageShockOut);
        assertFalse(r.find(opo.addr).cageVibIn); assertTrue(r.find(opo.addr).cageVibOut);
    }

    // 1b ------------------------------------------------------------------------------------------------
    @Test public void warningZeroShocksOnTheFirstOutsideStep() {
        s.cageWarnS = 0;
        steps(20, IN);
        boolean seenOutside = false;
        for (int i = 0; i < 30; i++) {
            step(OUT);
            if (!o.inside) {
                if (!seenOutside) { assertTrue("0 s warning: shock as soon as outside is decided", o.shock); seenOutside = true; }
                assertTrue(on(coy, o));
            } else assertFalse(on(coy, o));
        }
        assertTrue(seenOutside);
    }

    @Test public void warningTenSecondsShocksAfterTenAndNotBefore() {
        s.cageWarnS = 10;
        steps(20, IN);
        double outAt = -1;
        for (int i = 0; i < 200; i++) {
            double now = t;
            step(OUT);
            if (!o.inside && outAt < 0) outAt = now;
            if (outAt >= 0 && now - outAt < 10 - 1e-6) assertFalse("still warning at " + (now - outAt), on(coy, o));
            if (outAt >= 0 && now - outAt >= 10 + 1e-6) assertTrue("shocking at " + (now - outAt), on(coy, o));
        }
    }

    @Test public void warningIsClamped() {
        DevicesTest.Prefs p = new DevicesTest.Prefs();
        p.putInt("cageWarnS", 25);
        assertEquals(10, Settings.load(p).cageWarnS);
        p.putInt("cageWarnS", -4);
        assertEquals(0, Settings.load(p).cageWarnS);
        p.putInt("cageWarnS", 7);
        assertEquals(7, Settings.load(p).cageWarnS);
        s.cageWarnS = 99;
        assertEquals(10.0, CageOutputs.config(s, false).warnS, 0);
        assertEquals(0, CageLogic.clampWarn(-1)); assertEquals(10, CageLogic.clampWarn(30)); assertEquals(3, CageLogic.clampWarn(3));
    }

    @Test public void backDuringTheWarningMeansNoShock() {
        steps(20, IN);
        for (int i = 0; i < 25; i++) { step(OUT); assertFalse(on(coy, o)); assertFalse(on(yk, o)); }   // 2.5 s out, 3 s warning
        assertEquals(CageLogic.WARNING, o.state);
        for (int i = 0; i < 100; i++) { step(IN); assertFalse(o.shock); assertFalse(on(coy, o)); assertFalse(on(yk, o)); }
    }

    // 2 -------------------------------------------------------------------------------------------------
    @Test public void shocksContinuouslyAtTheInAppMaxWhileOutside() {
        steps(20, IN);
        for (int i = 0; i < 20; i++) { assertFalse(on(coy, step(IN))); assertFalse(on(yk, o)); }
        double outAt = -1; int shocking = 0;
        boolean started = false;
        for (int i = 0; i < 1200; i++) {                                       // 120 s outside at 10 Hz
            double now = t;
            step(OUT);
            if (!o.inside && outAt < 0) outAt = now;
            CageOutputs.Box c = CageOutputs.box(coy, o), y = CageOutputs.box(yk, o);
            if (outAt >= 0 && now - outAt >= 3 + 1e-6) {
                started = true;
                assertTrue("gap at " + now, c.on); assertTrue("gap at " + now, y.on);
                assertEquals("Coyote at its MAX dial", 37, c.level(0));
                assertEquals("linked B follows A", 37, c.level(1));
                assertEquals("YokoNex at its MAX dial", 150, y.level(0));
                shocking++;
            } else if (started) fail("stopped while outside at " + now);
        }
        assertTrue(shocking > 1100);                                           // no time cap
        // MAX is whatever the Control page says now, never the physical max
        coy.a.max = 80;
        assertEquals(80, CageOutputs.box(coy, step(OUT)).level(0));
        coy.setLinked(false); coy.b.max = 12;
        assertEquals(12, CageOutputs.box(coy, step(OUT)).level(1));
        assertEquals(80, CageOutputs.maxLevel(coy.a));
        assertEquals(80, CageOutputs.shockLevel(coy, coy.a));
    }

    // 3 -------------------------------------------------------------------------------------------------
    @Test public void stopsWithinTheVoteWindowOnReturn() {
        steps(20, IN);
        steps(600, OUT);                                                       // 60 s outside
        assertTrue(on(coy, o)); assertTrue(on(yk, o));
        double backAt = t; double offAt = -1;
        for (int i = 0; i < 300; i++) {
            double now = t;
            step(IN);
            boolean any = on(coy, o) || on(yk, o);
            if (!any && offAt < 0) offAt = now;
            if (offAt >= 0) assertFalse("came back on at " + now, any);
        }
        assertTrue("never stopped", offAt >= 0);
        assertTrue("stopped " + (offAt - backAt) + " s after return", offAt - backAt <= 1.1);
    }

    // 4 -------------------------------------------------------------------------------------------------
    @Test public void opossumVibratesInsideAndNotOutside() {
        steps(20, IN);
        assertTrue(on(opo, o));
        assertTrue(CageOutputs.box(opo, o).level(0) > 0);
        double outAt = t; boolean wentOut = false;
        for (int i = 0; i < 600; i++) {
            double now = t;
            step(OUT);
            if (!o.inside) { wentOut = true; assertFalse("Opossum on outside at " + now, on(opo, o)); }
            if (now - outAt > 1.1) assertFalse(on(opo, o));
        }
        assertTrue(wentOut);
        steps(15, IN);
        assertTrue("vibrates again after return", on(opo, o));
        // with "Vibrate outside" on it vibrates outside too; with "Vibrate inside" off not inside
        opo.cageVibOut = true; opo.cageVibIn = false;
        steps(30, OUT);
        assertTrue(on(opo, o));
        steps(30, IN);
        assertFalse(on(opo, o));
    }

    // 5 -------------------------------------------------------------------------------------------------
    @Test public void switchesAreRespected() {
        coy.cageShockOut = false;
        steps(20, IN);
        for (int i = 0; i < 300; i++) { step(OUT); assertFalse("shock outside is off", on(coy, o)); }
        assertTrue("the other box still shocks", on(yk, o));
        coy.cageShockOut = true; coy.cageLevel = 20;
        assertEquals(20, CageOutputs.box(coy, step(OUT)).level(0));
        coy.cageLevel = 99;                                                    // above MAX 37
        assertEquals(37, CageOutputs.box(coy, step(OUT)).level(0));
        yk.cageLevel = 400;
        assertEquals(150, CageOutputs.box(yk, step(OUT)).level(0));
    }

    @Test public void danceRuleStillShocksInsideWithShockOutsideOff() {
        s.cageDance = true; coy.cageShockOut = false; coy.danceLevel = 9;
        for (int i = 0; i < 60; i++) o = logic.step(t += DT, CageOutputs.config(s, false), true, 0.2, IN, 0.0);   // frozen inside
        assertTrue(o.danceShock);
        CageOutputs.Box b = CageOutputs.box(coy, o);
        assertTrue(b.on); assertEquals(9, b.level(0));
    }

    // 6 -------------------------------------------------------------------------------------------------
    @Test public void otherModesUnchanged() {
        // FULL: fixed 30 s, coming back does not end it
        s.cageShockMode = CageLogic.SHOCK_FULL; s.cageShockS = 30;
        steps(20, IN); steps(50, OUT);
        assertTrue(on(coy, o));
        steps(50, IN);
        assertTrue("full punishment keeps shocking after return", on(coy, o)); assertTrue(o.returnedDuringShock);
        assertTrue("Opossum vibrates once back inside", on(opo, o));
        steps(260, IN);
        assertFalse(on(coy, o)); assertEquals(CageLogic.INSIDE, o.state);
        // FULL while staying out: 30 s shock, then another (unshocked) warning
        logic.reset(); t = 0;
        steps(20, IN); steps(45, OUT);
        assertTrue(o.shock);
        steps(300, OUT);
        assertEquals(CageLogic.WARNING, o.state); assertFalse(on(coy, o));
        // STOP_EARLY: ends on return
        logic.reset(); t = 0; s.cageShockMode = CageLogic.SHOCK_STOP_EARLY;
        steps(20, IN); steps(50, OUT);
        assertTrue(on(coy, o));
        steps(15, IN);
        assertFalse(on(coy, o));
        // UNTIL_RETURN: outlives the length while outside, ends on return
        logic.reset(); t = 0; s.cageShockMode = CageLogic.SHOCK_UNTIL_RETURN; s.cageShockS = 1;
        steps(20, IN); steps(120, OUT);
        assertTrue(on(coy, o));
        steps(15, IN);
        assertFalse(on(coy, o));
        // only the fixed-length modes show / count down a length
        assertTrue(CageLogic.fixedLength(CageLogic.SHOCK_FULL));
        assertFalse(CageLogic.fixedLength(CageLogic.SHOCK_WHILE_OUTSIDE));
    }

    // 7 -------------------------------------------------------------------------------------------------
    @Test public void notArmedPausedOrUnlockedIsAllOff() {
        List<DeviceCfg> all = Arrays.asList(coy, yk, opo);
        steps(20, IN);
        for (int i = 0; i < 300; i++) { step(false, i < 150 ? IN : OUT); for (DeviceCfg d : all) assertFalse("not armed: " + d.kind, on(d, o)); }
        logic.reset(); s.cagePaused = true;
        for (int i = 0; i < 300; i++) { step(i < 150 ? IN : OUT); for (DeviceCfg d : all) assertFalse("paused: " + d.kind, on(d, o)); }
        logic.reset(); s.cagePaused = false; s.cageLocked = false;
        for (int i = 0; i < 300; i++) { step(i < 150 ? IN : OUT); for (DeviceCfg d : all) assertFalse("unlocked: " + d.kind, on(d, o)); }
        // pausing mid-shock stops at once
        s.cageLocked = true; logic.reset();
        steps(20, IN); steps(60, OUT);
        assertTrue(on(coy, o));
        s.cagePaused = true; step(OUT);
        for (DeviceCfg d : all) assertFalse(on(d, o));
        assertFalse(CageOutputs.box(coy, null).on);
    }

    // 8 -------------------------------------------------------------------------------------------------
    private DevicesTest.Prefs oldPrefs(Integer shockMode, Integer vib) {
        DevicesTest.Prefs p = new DevicesTest.Prefs();
        s.save(p);
        p.m.remove("cageVer");
        p.m.remove(DeviceCfg.key(opo.addr, DeviceCfg.K_VIB_IN)); p.m.remove(DeviceCfg.key(opo.addr, DeviceCfg.K_VIB_OUT));
        p.m.remove("cageShockMode");
        if (shockMode != null) p.putInt("cageShockMode", shockMode);
        if (vib != null) p.putInt("cageVib", vib);
        return p;
    }

    @Test public void migration() {
        // the old default "full punishment" becomes "shock while outside", once
        assertEquals(CageLogic.SHOCK_WHILE_OUTSIDE, Settings.load(oldPrefs(CageLogic.SHOCK_FULL, null)).cageShockMode);
        assertEquals(CageLogic.SHOCK_WHILE_OUTSIDE, Settings.load(oldPrefs(null, null)).cageShockMode);
        // other choices are kept
        assertEquals(CageLogic.SHOCK_STOP_EARLY, Settings.load(oldPrefs(CageLogic.SHOCK_STOP_EARLY, null)).cageShockMode);
        assertEquals(CageLogic.SHOCK_UNTIL_RETURN, Settings.load(oldPrefs(CageLogic.SHOCK_UNTIL_RETURN, null)).cageShockMode);
        // once: after the upgrade, a chosen FULL stays FULL
        DevicesTest.Prefs p = oldPrefs(CageLogic.SHOCK_FULL, null);
        Settings up = Settings.load(p);
        up.cageShockMode = CageLogic.SHOCK_FULL;
        up.save(p);
        assertEquals(Settings.CAGE_VER, p.getInt("cageVer", 0));
        assertEquals(CageLogic.SHOCK_FULL, Settings.load(p).cageShockMode);
        // the shared Opossum choice becomes each Opossum's two switches
        int[][] map = {
                {CageLogic.VIB_INSIDE, 1, 0}, {CageLogic.VIB_OUTSIDE, 0, 1}, {CageLogic.VIB_ALWAYS, 1, 1}, {CageLogic.VIB_OFF, 0, 0}};
        for (int[] m : map) {
            DeviceCfg d = Settings.load(oldPrefs(null, m[0])).find(opo.addr);
            assertEquals("cageVib " + m[0] + " inside", m[1] == 1, d.cageVibIn);
            assertEquals("cageVib " + m[0] + " outside", m[2] == 1, d.cageVibOut);
        }
        DeviceCfg d = Settings.load(oldPrefs(null, null)).find(opo.addr);      // never changed: the old default (inside only)
        assertTrue(d.cageVibIn); assertFalse(d.cageVibOut);
        // e-stim boxes from before get "shock when outside" on at MAX
        DeviceCfg c = Settings.load(oldPrefs(null, null)).find(coy.addr);
        assertTrue(c.cageShockOut); assertEquals(-1, c.cageLevel);
    }

    // 9 -------------------------------------------------------------------------------------------------
    @Test public void recordingLimitIsThirtyMinutes() {
        assertEquals(30 * 60 * 1000L, ChalkRecorder.MAX_MS);
        assertTrue("not above the server's LIMITS.maxDurationSec (1800)", ChalkRecorder.MAX_MS <= 1800 * 1000L);
        assertTrue(ChalkRecorder.MAX_MS <= TempoCategory.MAX_DURATION_MS);
        assertEquals(1024L * 1024 * 1024, ChalkRecorder.MAX_BYTES);
    }

    // 10 ------------------------------------------------------------------------------------------------
    @Test public void outsideControlsAreInTheCageTab() {
        List<CageSection.Item> items = CageSection.outside(s, s.known());
        List<String> keys = CageSection.keys(items);
        for (String k : new String[]{"cageShockMode", "cageWarnS",
                coy.key(DeviceCfg.K_SHOCK_OUT), coy.key(DeviceCfg.K_CAGE_LEVEL),
                yk.key(DeviceCfg.K_SHOCK_OUT), yk.key(DeviceCfg.K_CAGE_LEVEL),
                opo.key(DeviceCfg.K_VIB_IN), opo.key(DeviceCfg.K_VIB_OUT)})
            assertTrue("Chalk Cage tab lost " + k, keys.contains(k));
        assertFalse("no length in the default mode", keys.contains("cageShockS"));
        s.cageShockMode = CageLogic.SHOCK_FULL;
        assertTrue(CageSection.keys(CageSection.outside(s, s.known())).contains("cageShockS"));
        // the default mode is listed first; every mode can be picked
        assertEquals(CageLogic.SHOCK_WHILE_OUTSIDE, CageSection.MODES[0]);
        for (int m = 0; m <= 3; m++) assertEquals(m, CageSection.MODES[CageSection.modeIndex(m)]);
        // every key is a real stored pref (one source of truth with the device page)
        DevicesTest.Prefs p = new DevicesTest.Prefs();
        s.save(p);
        for (String k : keys) assertTrue(k + " is not stored", p.contains(k));
        // the device Control page shows the same per-box keys
        for (DeviceCfg d : s.known())
            for (String k : CageSection.keys(CageSection.forDevice(d))) assertTrue(k, keys.contains(k));
        // low MAX hint for e-stim at the new-box default of 2
        DeviceCfg fresh = known("coyote", "C0:00:00:00:00:09");
        assertTrue(CageSection.maxLow(fresh)); assertFalse(CageSection.maxLow(coy)); assertFalse(CageSection.maxLow(opo));
        boolean hint = false;
        for (CageSection.Item it : CageSection.forDevice(fresh)) hint |= it.type == CageSection.MAX_HINT;
        assertTrue(hint);
        // no boxes: say so instead of showing nothing
        boolean none = false;
        for (CageSection.Item it : CageSection.outside(new Settings(), java.util.Collections.emptyList())) none |= it.type == CageSection.NO_DEVICE;
        assertTrue(none);
    }
}
