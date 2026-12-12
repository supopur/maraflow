package cz.maramat.model.params;

import java.util.Arrays;
import java.util.List;

/**
 * Describes one block parameter: how it is labelled, what it may hold and when it applies.
 *
 * @param key          property key in {@code BlockInstance.getCustomProperties()}
 * @param label        label shown next to the editor and in table headers
 * @param kind         what the value is
 * @param options      fixed options for list kinds; pin kinds compute theirs in {@link BlockParams#options}
 * @param min          lower bound for INT and FLOAT, NaN for none
 * @param max          upper bound for INT and FLOAT, NaN for none
 * @param unit         unit shown after the editor, empty for none
 * @param enabledByKey sibling parameter that switches this one on, null when always on
 * @param enabledBy    values of the sibling that switch it on, matched by prefix
 * @param structural   changing it rebuilds the block's pins
 */
public record ParamSpec(String key, String label, ParamKind kind, List<ParamOption> options,
                        double min, double max, String unit,
                        String enabledByKey, List<String> enabledBy, boolean structural) {

    public static ParamSpec of(String key, String label, ParamKind kind) {
        return new ParamSpec(key, label, kind, List.of(), Double.NaN, Double.NaN, "", null, List.of(), false);
    }

    public static ParamSpec integer(String key, String label, int min, int max, String unit) {
        return new ParamSpec(key, label, ParamKind.INT, List.of(), min, max, unit, null, List.of(), false);
    }

    public static ParamSpec decimal(String key, String label, String unit) {
        return new ParamSpec(key, label, ParamKind.FLOAT, List.of(), Double.NaN, Double.NaN, unit, null, List.of(), false);
    }

    public static ParamSpec decimal(String key, String label, double min, double max, String unit) {
        return new ParamSpec(key, label, ParamKind.FLOAT, List.of(), min, max, unit, null, List.of(), false);
    }

    /** Options given as alternating value, label pairs. */
    public static ParamSpec choice(String key, String label, String... valueLabelPairs) {
        return new ParamSpec(key, label, ParamKind.ENUM, pairs(valueLabelPairs), Double.NaN, Double.NaN, "", null, List.of(), false);
    }

    /** Options whose stored value is also the label. */
    public static ParamSpec plainChoice(String key, String label, String... values) {
        return new ParamSpec(key, label, ParamKind.ENUM, Arrays.stream(values).map(ParamOption::of).toList(),
                Double.NaN, Double.NaN, "", null, List.of(), false);
    }

    public ParamSpec editable() {
        ParamKind k = kind == ParamKind.ENUM ? ParamKind.ENUM_EDITABLE : kind;
        return new ParamSpec(key, label, k, options, min, max, unit, enabledByKey, enabledBy, structural);
    }

    public ParamSpec withUnit(String u) {
        return new ParamSpec(key, label, kind, options, min, max, u, enabledByKey, enabledBy, structural);
    }

    public ParamSpec withOptions(List<ParamOption> opts) {
        return new ParamSpec(key, label, kind, opts, min, max, unit, enabledByKey, enabledBy, structural);
    }

    public ParamSpec enabledWhen(String siblingKey, String... siblingValuePrefixes) {
        return new ParamSpec(key, label, kind, options, min, max, unit, siblingKey, List.of(siblingValuePrefixes), structural);
    }

    public ParamSpec rebuildsPins() {
        return new ParamSpec(key, label, kind, options, min, max, unit, enabledByKey, enabledBy, true);
    }

    public ParamSpec withKey(String k) {
        return new ParamSpec(k, label, kind, options, min, max, unit, enabledByKey, enabledBy, structural);
    }

    public boolean hasRange() {
        return !Double.isNaN(min) || !Double.isNaN(max);
    }

    /** Whether this parameter applies, given the current value of its controlling sibling. */
    public boolean isEnabledBy(String siblingValue) {
        if (enabledByKey == null) return true;
        String v = siblingValue == null ? "" : siblingValue.trim();
        for (String p : enabledBy) {
            if (v.regionMatches(true, 0, p, 0, p.length())) return true;
        }
        return false;
    }

    private static List<ParamOption> pairs(String... valueLabelPairs) {
        if (valueLabelPairs.length % 2 != 0) throw new IllegalArgumentException("value, label pairs expected");
        ParamOption[] out = new ParamOption[valueLabelPairs.length / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = new ParamOption(valueLabelPairs[2 * i], valueLabelPairs[2 * i + 1]);
        }
        return List.of(out);
    }
}
