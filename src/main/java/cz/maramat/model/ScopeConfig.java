package cz.maramat.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Oscilloscope setup stored with the project: channels, panes, time base and trigger.
 * Captured samples are not part of it.
 */
public class ScopeConfig {

    public static final int MAX_PANES = 4;
    public static final int DIGITAL_PANE = -1;
    public static final int MAX_CHANNELS = 32;

    public enum TriggerMode {
        OFF("Roll"), AUTO("Auto"), NORMAL("Normal"), SINGLE("Single");

        private final String label;

        TriggerMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum TriggerEdge {
        RISING("Rising"), FALLING("Falling"), EITHER("Either");

        private final String label;

        TriggerEdge(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static final class Channel {
        private String ref;
        private int rgb;
        private boolean visible = true;
        private int pane;

        public Channel(String ref, int rgb, int pane) {
            this.ref = ref;
            this.rgb = rgb;
            this.pane = pane;
        }

        public Channel copy() {
            Channel c = new Channel(ref, rgb, pane);
            c.visible = visible;
            return c;
        }

        public String getRef() {
            return ref;
        }

        public void setRef(String ref) {
            this.ref = ref;
        }

        public int getRgb() {
            return rgb;
        }

        public void setRgb(int rgb) {
            this.rgb = rgb & 0xFFFFFF;
        }

        public boolean isVisible() {
            return visible;
        }

        public void setVisible(boolean visible) {
            this.visible = visible;
        }

        public int getPane() {
            return pane;
        }

        public void setPane(int pane) {
            this.pane = (pane == DIGITAL_PANE) ? DIGITAL_PANE : Math.clamp(pane, 0, MAX_PANES - 1);
        }
    }

    public static final class PaneScale {
        private boolean auto = true;
        private double min = 0.0;
        private double max = 10.0;

        public boolean isAuto() {
            return auto;
        }

        public void setAuto(boolean auto) {
            this.auto = auto;
        }

        public double getMin() {
            return min;
        }

        public double getMax() {
            return max;
        }

        public void setRange(double min, double max) {
            if (!Double.isFinite(min) || !Double.isFinite(max)) return;
            if (max < min) {
                double t = min;
                min = max;
                max = t;
            }
            if (max - min < 1e-9) {
                max = min + 1e-9;
            }
            this.min = min;
            this.max = max;
        }
    }

    private final List<Channel> channels = new ArrayList<>();
    private final PaneScale[] paneScales = new PaneScale[MAX_PANES];
    private double windowSeconds = 10.0;
    private TriggerMode triggerMode = TriggerMode.OFF;
    private TriggerEdge triggerEdge = TriggerEdge.RISING;
    private String triggerRef = "";
    private double triggerLevel = 0.5;
    private double triggerPosition = 0.2;

    public ScopeConfig() {
        for (int i = 0; i < MAX_PANES; i++) {
            paneScales[i] = new PaneScale();
        }
    }

    public List<Channel> getChannels() {
        return channels;
    }

    public Channel findChannel(String ref) {
        if (ref == null) return null;
        for (Channel c : channels) {
            if (c.getRef().equalsIgnoreCase(ref)) return c;
        }
        return null;
    }

    public PaneScale getPaneScale(int pane) {
        return paneScales[Math.clamp(pane, 0, MAX_PANES - 1)];
    }

    public double getWindowSeconds() {
        return windowSeconds;
    }

    public void setWindowSeconds(double windowSeconds) {
        if (Double.isFinite(windowSeconds)) {
            this.windowSeconds = Math.clamp(windowSeconds, 0.001, 86_400.0);
        }
    }

    public TriggerMode getTriggerMode() {
        return triggerMode;
    }

    public void setTriggerMode(TriggerMode triggerMode) {
        this.triggerMode = triggerMode == null ? TriggerMode.OFF : triggerMode;
    }

    public TriggerEdge getTriggerEdge() {
        return triggerEdge;
    }

    public void setTriggerEdge(TriggerEdge triggerEdge) {
        this.triggerEdge = triggerEdge == null ? TriggerEdge.RISING : triggerEdge;
    }

    public String getTriggerRef() {
        return triggerRef;
    }

    public void setTriggerRef(String triggerRef) {
        this.triggerRef = triggerRef == null ? "" : triggerRef.trim();
    }

    public double getTriggerLevel() {
        return triggerLevel;
    }

    public void setTriggerLevel(double triggerLevel) {
        if (Double.isFinite(triggerLevel)) {
            this.triggerLevel = triggerLevel;
        }
    }

    /** Fraction of the window shown before the trigger point, 0..1. */
    public double getTriggerPosition() {
        return triggerPosition;
    }

    public void setTriggerPosition(double triggerPosition) {
        if (Double.isFinite(triggerPosition)) {
            this.triggerPosition = Math.clamp(triggerPosition, 0.0, 1.0);
        }
    }

    public void copyFrom(ScopeConfig o) {
        channels.clear();
        for (Channel c : o.channels) channels.add(c.copy());
        for (int i = 0; i < MAX_PANES; i++) {
            paneScales[i].setAuto(o.paneScales[i].isAuto());
            paneScales[i].setRange(o.paneScales[i].getMin(), o.paneScales[i].getMax());
        }
        windowSeconds = o.windowSeconds;
        triggerMode = o.triggerMode;
        triggerEdge = o.triggerEdge;
        triggerRef = o.triggerRef;
        triggerLevel = o.triggerLevel;
        triggerPosition = o.triggerPosition;
    }
}
