package cz.maramat.model.params;

/**
 * One choice of a list parameter. {@code value} is what the block stores and the compiler reads,
 * {@code label} is what the user sees.
 */
public record ParamOption(String value, String label) {
    public static ParamOption of(String valueAndLabel) {
        return new ParamOption(valueAndLabel, valueAndLabel);
    }

    @Override
    public String toString() {
        return label;
    }
}
