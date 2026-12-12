package cz.maramat.sim;

import cz.maramat.model.ScopeConfig;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Oscilloscope acquisition: a ring buffer with one shared timebase for all channels, plus the
 * trigger state machine. Samples are appended from the simulation thread and read on the EDT,
 * so every public method synchronizes on this instance.
 */
public final class ScopeCapture {

    public enum TriggerState { ROLL, ARMED, PENDING, TRIGGERED, AUTO_ROLL, DONE }

    private int capacity;
    private double[] times;
    private final List<double[]> values = new ArrayList<>();
    private final List<String> refs = new ArrayList<>();
    private int head;
    private int size;
    private long totalSamples;
    private double timeOffset;

    private ScopeConfig.TriggerMode mode = ScopeConfig.TriggerMode.OFF;
    private ScopeConfig.TriggerEdge edge = ScopeConfig.TriggerEdge.RISING;
    private double level = 0.5;
    private double position = 0.2;
    private double window = 10.0;
    private int triggerSlot = -1;

    private double pendingT = Double.NaN;
    private double frameT = Double.NaN;
    private double lastFrameAt = Double.NaN;
    private double armedAt = Double.NaN;
    private boolean singleDone;
    private long frameCount;

    public ScopeCapture(int capacity) {
        this.capacity = Math.max(16, capacity);
        this.times = new double[this.capacity];
    }

    // ---------------------------------------------------------------- channels

    public synchronized void setChannels(List<String> newRefs) {
        List<double[]> newValues = new ArrayList<>(newRefs.size());
        for (String r : newRefs) {
            int old = indexOfRef(r);
            if (old >= 0) {
                newValues.add(values.get(old));
            } else {
                double[] arr = new double[capacity];
                Arrays.fill(arr, Double.NaN);
                newValues.add(arr);
            }
        }
        refs.clear();
        refs.addAll(newRefs);
        values.clear();
        values.addAll(newValues);
    }

    private int indexOfRef(String r) {
        for (int i = 0; i < refs.size(); i++) {
            if (refs.get(i).equalsIgnoreCase(r)) return i;
        }
        return -1;
    }

    public synchronized void renameChannel(String oldRef, String newRef) {
        int i = indexOfRef(oldRef);
        if (i >= 0) refs.set(i, newRef);
    }

    public synchronized int slotOf(String ref) {
        return ref == null ? -1 : indexOfRef(ref);
    }

    public synchronized int channelCount() {
        return refs.size();
    }

    public synchronized void setCapacity(int newCapacity) {
        newCapacity = Math.max(16, newCapacity);
        if (newCapacity == capacity) return;
        int keep = Math.min(size, newCapacity);
        int skip = size - keep;
        double[] nt = new double[newCapacity];
        for (int i = 0; i < keep; i++) nt[i] = times[phys(skip + i)];
        for (int c = 0; c < values.size(); c++) {
            double[] old = values.get(c);
            double[] nv = new double[newCapacity];
            Arrays.fill(nv, Double.NaN);
            for (int i = 0; i < keep; i++) nv[i] = old[phys(skip + i)];
            values.set(c, nv);
        }
        times = nt;
        capacity = newCapacity;
        head = 0;
        size = keep;
    }

    public synchronized int getCapacity() {
        return capacity;
    }

    public synchronized void clear() {
        head = 0;
        size = 0;
        timeOffset = 0;
        for (double[] v : values) Arrays.fill(v, Double.NaN);
        rearm();
    }

    // ---------------------------------------------------------------- samples

    /**
     * Appends one sample row. {@code row} is aligned to the channel order given to
     * {@link #setChannels}. Returns true when a single-shot capture has just completed.
     */
    public synchronized boolean append(double rawTime, double[] row) {
        if (size > 0) {
            double last = times[phys(size - 1)];
            if (rawTime + timeOffset <= last) {
                // Timeline restarted (simulation stopped and started again): continue after a gap.
                timeOffset = last - rawTime + 1e-3;
                double[] gap = new double[refs.size()];
                Arrays.fill(gap, Double.NaN);
                store(last + 5e-4, gap);
            }
        }
        double t = rawTime + timeOffset;
        store(t, row);
        totalSamples++;
        return updateTrigger(t);
    }

    private void store(double t, double[] row) {
        int idx;
        if (size < capacity) {
            idx = phys(size);
            size++;
        } else {
            idx = head;
            head = (head + 1) % capacity;
        }
        times[idx] = t;
        for (int c = 0; c < values.size(); c++) {
            values.get(c)[idx] = (row != null && c < row.length) ? row[c] : Double.NaN;
        }
    }

    private int phys(int logical) {
        return (head + logical) % capacity;
    }

    public synchronized int size() {
        return size;
    }

    public synchronized long getTotalSamples() {
        return totalSamples;
    }

    public synchronized double time(int i) {
        return times[phys(i)];
    }

    public synchronized double value(int slot, int i) {
        if (slot < 0 || slot >= values.size()) return Double.NaN;
        return values.get(slot)[phys(i)];
    }

    public synchronized double firstTime() {
        return size == 0 ? Double.NaN : times[phys(0)];
    }

    public synchronized double lastTime() {
        return size == 0 ? Double.NaN : times[phys(size - 1)];
    }

    /** First logical index whose time is >= t (size when none). */
    public synchronized int lowerBound(double t) {
        int lo = 0;
        int hi = size;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (times[phys(mid)] < t) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** Sample-and-hold value at time t: the last sample taken at or before t. */
    public synchronized double valueAt(int slot, double t) {
        if (size == 0 || slot < 0 || slot >= values.size()) return Double.NaN;
        int i = lowerBound(t);
        if (i < size && times[phys(i)] == t) return values.get(slot)[phys(i)];
        if (i == 0) return Double.NaN;
        return values.get(slot)[phys(i - 1)];
    }

    /**
     * Copies the samples of one channel inside [t0, t1], plus one sample on either side, reduced to
     * at most about four points per column (first, min, max, last in time order). A NaN point marks a gap.
     * Returns the number of points written; {@code outT} and {@code outV} need {@code cols * 4 + 8} entries.
     */
    public synchronized int extract(int slot, double t0, double t1, int cols, double[] outT, double[] outV) {
        if (size == 0 || slot < 0 || slot >= values.size() || cols < 1 || !(t1 > t0)) return 0;
        double[] v = values.get(slot);
        int i0 = Math.max(0, lowerBound(t0) - 1);
        int i1 = Math.min(size - 1, lowerBound(t1));
        if (i1 < i0) return 0;
        int n = i1 - i0 + 1;
        int max = outT.length;
        int k = 0;
        if (n <= cols * 2) {
            for (int i = i0; i <= i1 && k < max; i++) {
                int p = phys(i);
                outT[k] = times[p];
                outV[k] = v[p];
                k++;
            }
            return k;
        }
        double colW = (t1 - t0) / cols;
        int i = i0;
        while (i <= i1 && k + 4 <= max) {
            double tt = times[phys(i)];
            int col = (int) Math.floor((tt - t0) / colW);
            int firstI = -1, lastI = -1, minI = -1, maxI = -1;
            boolean sawNaN = false;
            while (i <= i1) {
                int p = phys(i);
                int c = (int) Math.floor((times[p] - t0) / colW);
                if (c != col) break;
                double val = v[p];
                if (Double.isNaN(val)) {
                    sawNaN = true;
                } else {
                    if (firstI < 0) firstI = i;
                    lastI = i;
                    if (minI < 0 || val < v[phys(minI)]) minI = i;
                    if (maxI < 0 || val > v[phys(maxI)]) maxI = i;
                }
                i++;
            }
            if (firstI < 0) {
                if (sawNaN) {
                    outT[k] = tt;
                    outV[k] = Double.NaN;
                    k++;
                }
                continue;
            }
            int[] idx = {firstI, minI, maxI, lastI};
            Arrays.sort(idx);
            int prev = -1;
            for (int j : idx) {
                if (j == prev) continue;
                prev = j;
                int p = phys(j);
                outT[k] = times[p];
                outV[k] = v[p];
                k++;
            }
        }
        return k;
    }

    /** Min, max, mean and sample count of one channel inside [t0, t1]; NaN entries when empty. */
    public synchronized double[] stats(int slot, double t0, double t1) {
        double[] r = {Double.NaN, Double.NaN, Double.NaN, 0};
        if (size == 0 || slot < 0 || slot >= values.size()) return r;
        double[] v = values.get(slot);
        int i0 = lowerBound(t0);
        int i1 = lowerBound(t1);
        if (i1 < size && times[phys(i1)] == t1) i1++;
        double mn = Double.POSITIVE_INFINITY, mx = Double.NEGATIVE_INFINITY, sum = 0;
        int cnt = 0;
        for (int i = i0; i < i1; i++) {
            double val = v[phys(i)];
            if (Double.isNaN(val)) continue;
            mn = Math.min(mn, val);
            mx = Math.max(mx, val);
            sum += val;
            cnt++;
        }
        if (cnt > 0) {
            r[0] = mn;
            r[1] = mx;
            r[2] = sum / cnt;
            r[3] = cnt;
        }
        return r;
    }

    /** Writes the samples inside [t0, t1] as CSV rows: time, then one column per channel. */
    public synchronized void writeCsv(Appendable out, double t0, double t1, double timeZero, String sep) throws java.io.IOException {
        out.append("time_s");
        for (String r : refs) out.append(sep).append(r);
        out.append('\n');
        int i0 = lowerBound(t0);
        for (int i = i0; i < size; i++) {
            int p = phys(i);
            if (times[p] > t1) break;
            out.append(formatCsv(times[p] - timeZero));
            for (double[] v : values) {
                out.append(sep);
                if (!Double.isNaN(v[p])) out.append(formatCsv(v[p]));
            }
            out.append('\n');
        }
    }

    private static String formatCsv(double d) {
        if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
        return Double.toString(d);
    }

    /** Average sample interval over the most recent samples, in seconds. */
    public synchronized double recentSampleInterval() {
        if (size < 3) return Double.NaN;
        int n = Math.min(size - 1, 200);
        double span = times[phys(size - 1)] - times[phys(size - 1 - n)];
        return span / n;
    }

    // ---------------------------------------------------------------- trigger

    public synchronized void configureTrigger(ScopeConfig cfg) {
        boolean changed = mode != cfg.getTriggerMode()
                || edge != cfg.getTriggerEdge()
                || level != cfg.getTriggerLevel()
                || triggerSlot != indexOfRef(cfg.getTriggerRef());
        mode = cfg.getTriggerMode();
        edge = cfg.getTriggerEdge();
        level = cfg.getTriggerLevel();
        position = cfg.getTriggerPosition();
        window = cfg.getWindowSeconds();
        triggerSlot = indexOfRef(cfg.getTriggerRef());
        if (changed) rearm();
    }

    public synchronized void rearm() {
        pendingT = Double.NaN;
        singleDone = false;
        armedAt = size == 0 ? Double.NaN : times[phys(size - 1)];
        if (mode == ScopeConfig.TriggerMode.SINGLE) {
            frameT = Double.NaN;
        }
    }

    private boolean updateTrigger(double t) {
        if (Double.isNaN(armedAt)) armedAt = t;
        if (mode == ScopeConfig.TriggerMode.OFF || triggerSlot < 0 || singleDone) return false;
        if (Double.isNaN(pendingT) && size >= 2) {
            double[] v = values.get(triggerSlot);
            double prev = v[phys(size - 2)];
            double cur = v[phys(size - 1)];
            if (Double.isFinite(prev) && Double.isFinite(cur)) {
                boolean rising = prev < level && cur >= level;
                boolean falling = prev > level && cur <= level;
                boolean hit = switch (edge) {
                    case RISING -> rising;
                    case FALLING -> falling;
                    case EITHER -> rising || falling;
                };
                if (hit) {
                    double tPrev = times[phys(size - 2)];
                    double frac = (cur == prev) ? 1.0 : (level - prev) / (cur - prev);
                    pendingT = tPrev + Math.clamp(frac, 0.0, 1.0) * (t - tPrev);
                }
            }
        }
        if (!Double.isNaN(pendingT) && t >= pendingT + window * (1.0 - position)) {
            frameT = pendingT;
            pendingT = Double.NaN;
            lastFrameAt = t;
            frameCount++;
            if (mode == ScopeConfig.TriggerMode.SINGLE) {
                singleDone = true;
                return true;
            }
        }
        return false;
    }

    /** Trigger time of the last completed frame, NaN when there is none. */
    public synchronized double getFrameTriggerTime() {
        return frameT;
    }

    /** Trigger time that has fired and is still filling its post-trigger part. */
    public synchronized double getPendingTriggerTime() {
        return pendingT;
    }

    public synchronized long getFrameCount() {
        return frameCount;
    }

    public synchronized TriggerState getTriggerState() {
        if (mode == ScopeConfig.TriggerMode.OFF || triggerSlot < 0) return TriggerState.ROLL;
        if (singleDone) return TriggerState.DONE;
        if (!Double.isNaN(pendingT)) return TriggerState.PENDING;
        if (mode == ScopeConfig.TriggerMode.AUTO && isAutoRolling()) return TriggerState.AUTO_ROLL;
        return Double.isNaN(frameT) ? TriggerState.ARMED : TriggerState.TRIGGERED;
    }

    private boolean isAutoRolling() {
        if (size == 0) return true;
        double now = times[phys(size - 1)];
        double ref = Double.isNaN(lastFrameAt) ? armedAt : lastFrameAt;
        return Double.isNaN(ref) || now - ref > window;
    }
}
