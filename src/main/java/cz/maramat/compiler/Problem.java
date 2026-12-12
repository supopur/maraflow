package cz.maramat.compiler;

import java.util.List;

/** One finding of {@link ProjectChecker}: what is wrong and where. */
public record Problem(Severity severity, String category, String message, List<Location> locations) {

    public enum Severity {
        ERROR("Error"), WARNING("Warning"), INFO("Info");

        private final String label;

        Severity(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * A place a problem points at: a block or ladder element by id, or a line of an ST page.
     * {@code line} is 0 when the location is not a line.
     */
    public record Location(String page, String itemId, String itemName, int line) {
        public static Location block(String page, cz.maramat.model.BlockInstance b) {
            return new Location(page, b.getId(), b.getName(), 0);
        }

        public String label() {
            if (line > 0) return page + ", line " + line;
            return itemName == null || itemName.isEmpty() ? page : page + " / " + itemName;
        }
    }

    public Location first() {
        return locations.isEmpty() ? null : locations.getFirst();
    }
}
