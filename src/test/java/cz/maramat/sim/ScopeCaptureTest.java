package cz.maramat.sim;

import cz.maramat.model.ScopeConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScopeCaptureTest {

    private static ScopeCapture withChannels(int cap, String... refs) {
        ScopeCapture c = new ScopeCapture(cap);
        c.setChannels(List.of(refs));
        return c;
    }

    @Test
    void ringBufferKeepsNewestSamples() {
        ScopeCapture c = withChannels(16, "A");
        for (int i = 0; i < 40; i++) c.append(i * 0.01, new double[]{i});
        assertEquals(16, c.size());
        assertEquals(24.0, c.value(0, 0));
        assertEquals(39.0, c.value(0, 15));
        assertEquals(0.24, c.firstTime(), 1e-12);
    }

    @Test
    void valueAtIsSampleAndHold() {
        ScopeCapture c = withChannels(64, "A");
        c.append(0.0, new double[]{1});
        c.append(1.0, new double[]{2});
        c.append(2.0, new double[]{3});
        assertEquals(1.0, c.valueAt(0, 0.5));
        assertEquals(2.0, c.valueAt(0, 1.0));
        assertEquals(3.0, c.valueAt(0, 5.0));
        assertTrue(Double.isNaN(c.valueAt(0, -1.0)));
    }

    @Test
    void addingChannelKeepsExistingDataAndPadsNewWithNaN() {
        ScopeCapture c = withChannels(64, "A");
        c.append(0.0, new double[]{7});
        c.setChannels(List.of("B", "A"));
        c.append(1.0, new double[]{1, 8});
        assertEquals(7.0, c.value(1, 0));
        assertTrue(Double.isNaN(c.value(0, 0)));
        assertEquals(1.0, c.value(0, 1));
    }

    @Test
    void restartedTimelineContinuesAfterGap() {
        ScopeCapture c = withChannels(64, "A");
        c.append(5.0, new double[]{1});
        c.append(0.0, new double[]{2});
        assertTrue(c.lastTime() > 5.0);
        assertEquals(3, c.size());
        assertTrue(Double.isNaN(c.value(0, 1)));
    }

    @Test
    void extractDecimatesButKeepsExtremes() {
        ScopeCapture c = withChannels(20_000, "A");
        for (int i = 0; i < 10_000; i++) c.append(i * 0.001, new double[]{i == 5000 ? 100 : 0});
        double[] t = new double[10 * 4 + 8];
        double[] v = new double[t.length];
        int n = c.extract(0, 0, 10, 10, t, v);
        assertTrue(n <= t.length);
        double max = 0;
        for (int i = 0; i < n; i++) max = Math.max(max, v[i]);
        assertEquals(100.0, max);
    }

    @Test
    void statsOverRange() {
        ScopeCapture c = withChannels(64, "A");
        for (int i = 0; i <= 10; i++) c.append(i, new double[]{i});
        double[] s = c.stats(0, 2, 4);
        assertEquals(2.0, s[0]);
        assertEquals(4.0, s[1]);
        assertEquals(3.0, s[2]);
        assertEquals(3.0, s[3]);
    }

    private static ScopeConfig trig(ScopeConfig.TriggerMode mode, ScopeConfig.TriggerEdge edge, double level) {
        ScopeConfig cfg = new ScopeConfig();
        cfg.setTriggerMode(mode);
        cfg.setTriggerEdge(edge);
        cfg.setTriggerRef("A");
        cfg.setTriggerLevel(level);
        cfg.setWindowSeconds(1.0);
        cfg.setTriggerPosition(0.5);
        return cfg;
    }

    @Test
    void risingEdgeTriggerInterpolatesTimeAndCompletesFrame() {
        ScopeCapture c = withChannels(1000, "A");
        c.configureTrigger(trig(ScopeConfig.TriggerMode.NORMAL, ScopeConfig.TriggerEdge.RISING, 5));
        c.append(0.0, new double[]{0});
        c.append(0.1, new double[]{10});
        assertEquals(ScopeCapture.TriggerState.PENDING, c.getTriggerState());
        assertEquals(0.05, c.getPendingTriggerTime(), 1e-9);
        for (int i = 2; i <= 6; i++) c.append(i * 0.1, new double[]{10});
        assertEquals(ScopeCapture.TriggerState.TRIGGERED, c.getTriggerState());
        assertEquals(0.05, c.getFrameTriggerTime(), 1e-9);
    }

    @Test
    void fallingEdgeIgnoresRising() {
        ScopeCapture c = withChannels(1000, "A");
        c.configureTrigger(trig(ScopeConfig.TriggerMode.NORMAL, ScopeConfig.TriggerEdge.FALLING, 0.5));
        c.append(0.0, new double[]{0});
        c.append(0.1, new double[]{1});
        assertEquals(ScopeCapture.TriggerState.ARMED, c.getTriggerState());
        c.append(0.2, new double[]{0});
        assertEquals(ScopeCapture.TriggerState.PENDING, c.getTriggerState());
    }

    @Test
    void singleShotStopsAfterFirstFrame() {
        ScopeCapture c = withChannels(1000, "A");
        c.configureTrigger(trig(ScopeConfig.TriggerMode.SINGLE, ScopeConfig.TriggerEdge.RISING, 0.5));
        boolean done = false;
        double t = 0;
        for (int i = 0; i < 100 && !done; i++) {
            t = i * 0.05;
            done = c.append(t, new double[]{(i / 4) % 2});
        }
        assertTrue(done);
        assertEquals(ScopeCapture.TriggerState.DONE, c.getTriggerState());
        assertFalse(c.append(t + 0.05, new double[]{1}));
        assertEquals(1, c.getFrameCount());
    }

    @Test
    void autoModeRollsWithoutTrigger() {
        ScopeCapture c = withChannels(1000, "A");
        c.configureTrigger(trig(ScopeConfig.TriggerMode.AUTO, ScopeConfig.TriggerEdge.RISING, 0.5));
        for (int i = 0; i < 40; i++) c.append(i * 0.05, new double[]{0});
        assertEquals(ScopeCapture.TriggerState.AUTO_ROLL, c.getTriggerState());
    }

    @Test
    void capacityChangeKeepsNewest() {
        ScopeCapture c = withChannels(100, "A");
        for (int i = 0; i < 100; i++) c.append(i, new double[]{i});
        c.setCapacity(30);
        assertEquals(30, c.size());
        assertEquals(70.0, c.value(0, 0));
        c.append(100, new double[]{100});
        assertEquals(100.0, c.value(0, 29));
    }
}
