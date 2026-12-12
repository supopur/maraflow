package cz.maramat.ui.dialogs;

import cz.maramat.compiler.Problem;
import cz.maramat.model.Project;
import cz.maramat.model.xref.CrossReference;
import cz.maramat.model.xref.ProjectText;

import java.util.Set;
import java.util.function.Supplier;

/** What the project-wide tools (find and replace, cross-reference, tags) need from the main window. */
public interface ProjectHost {

    Project project();

    int activePageIndex();

    void navigate(Problem.Location location);

    /**
     * Runs a change that may touch any page and the project-level state, records it as one undo
     * step and refreshes the editors. The change returns the page indexes it touched, -1 for
     * project-level state.
     */
    Set<Integer> edit(String actionName, Supplier<Set<Integer>> change);

    void showUsages(CrossReference.Symbol symbol);

    static Problem.Location locationOf(ProjectText.Field f, int line) {
        return new Problem.Location(f.page(), f.itemId(), f.itemName(), line);
    }
}
