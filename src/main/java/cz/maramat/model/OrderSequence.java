package cz.maramat.model;

import java.util.Comparator;

/** The order in which Renumber Order walks the selected blocks. */
public enum OrderSequence {
    TOP_TO_BOTTOM("Top to bottom"),
    BOTTOM_TO_TOP("Bottom to top"),
    LEFT_TO_RIGHT("Left to right"),
    RIGHT_TO_LEFT("Right to left"),
    CURRENT("Current order");

    private final String label;

    OrderSequence(String label) {
        this.label = label;
    }

    @Override
    public String toString() {
        return label;
    }

    /** Rows are read left to right and columns top to bottom, whichever way the sequence runs. */
    public Comparator<BlockInstance> comparator() {
        Comparator<BlockInstance> x = Comparator.comparingInt(BlockInstance::getGridX);
        Comparator<BlockInstance> y = Comparator.comparingInt(BlockInstance::getGridY);
        return switch (this) {
            case TOP_TO_BOTTOM -> y.thenComparing(x);
            case BOTTOM_TO_TOP -> y.reversed().thenComparing(x);
            case LEFT_TO_RIGHT -> x.thenComparing(y);
            case RIGHT_TO_LEFT -> x.reversed().thenComparing(y);
            case CURRENT -> Comparator.comparingInt(BlockInstance::getThreadId).thenComparingInt(BlockInstance::getOrder);
        };
    }
}
