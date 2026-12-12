package cz.maramat.undo;

import cz.maramat.model.Page;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class UndoManager50 {
    public static final int MAX_HISTORY = 50;

    /** Undo steps kept, as set in the settings. */
    private static int limit() {
        return cz.maramat.settings.AppSettings.get().getUndoLimit();
    }

    /** One page before and after an action. */
    public record PageChange(int pageIndex, Page before, Page after) {}

    /**
     * An undo step. Most actions change one page; project-wide actions such as a rename add more page
     * changes and project-level state, which {@code undoExtra} and {@code redoExtra} restore.
     */
    public record HistoryEntry(String actionName, int pageIndex, Page pageSnapshotBefore, Page pageSnapshotAfter,
                               List<PageChange> moreChanges, Runnable undoExtra, Runnable redoExtra) {
        public HistoryEntry(String actionName, int pageIndex, Page pageSnapshotBefore, Page pageSnapshotAfter) {
            this(actionName, pageIndex, pageSnapshotBefore, pageSnapshotAfter, List.of(), null, null);
        }

        private void apply(List<Page> pages, boolean undo) {
            put(pages, pageIndex, undo ? pageSnapshotBefore : pageSnapshotAfter);
            for (PageChange c : moreChanges) put(pages, c.pageIndex(), undo ? c.before() : c.after());
            Runnable extra = undo ? undoExtra : redoExtra;
            if (extra != null) extra.run();
        }

        private static void put(List<Page> pages, int idx, Page snapshot) {
            if (snapshot != null && idx >= 0 && idx < pages.size()) pages.set(idx, snapshot.copy());
        }
    }

    private final Deque<HistoryEntry> undoStack = new ArrayDeque<>();
    private final Deque<HistoryEntry> redoStack = new ArrayDeque<>();
    private final List<Runnable> changeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void recordPageAction(String actionName, int pageIndex, Page beforeState, Page afterState) {
        while (!undoStack.isEmpty() && undoStack.size() >= limit()) {
            undoStack.removeLast();
        }
        undoStack.addFirst(new HistoryEntry(actionName, pageIndex, beforeState.copy(), afterState.copy()));
        redoStack.clear();
        notifyListeners();
    }

    /**
     * Records an action that changed several pages and possibly project-level state as one undo step.
     * The extras run after the pages are restored; either may be null.
     */
    public void recordProjectAction(String actionName, List<PageChange> changes, Runnable undoExtra, Runnable redoExtra) {
        if (changes.isEmpty() && undoExtra == null) return;
        while (!undoStack.isEmpty() && undoStack.size() >= limit()) {
            undoStack.removeLast();
        }
        List<PageChange> copies = new ArrayList<>();
        for (PageChange c : changes) copies.add(new PageChange(c.pageIndex(), c.before().copy(), c.after().copy()));
        PageChange first = copies.isEmpty() ? null : copies.removeFirst();
        undoStack.addFirst(new HistoryEntry(actionName,
                first == null ? -1 : first.pageIndex(),
                first == null ? null : first.before(),
                first == null ? null : first.after(),
                List.copyOf(copies), undoExtra, redoExtra));
        redoStack.clear();
        notifyListeners();
    }

    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    public List<HistoryEntry> getUndoEntries() {
        return new ArrayList<>(undoStack);
    }

    public List<HistoryEntry> getRedoEntries() {
        return new ArrayList<>(redoStack);
    }

    /**
     * Undoes the top 'count' operations (1..count) and returns the last undone entry so the caller can restore it.
     */
    public HistoryEntry undoSteps(int count, List<Page> projectPages) {
        int steps = Math.min(count, undoStack.size());
        HistoryEntry last = null;
        for (int i = 0; i < steps; i++) {
            HistoryEntry entry = undoStack.removeFirst();
            entry.apply(projectPages, true);
            while (!redoStack.isEmpty() && redoStack.size() >= limit()) {
                redoStack.removeLast();
            }
            redoStack.addFirst(entry);
            last = entry;
        }
        notifyListeners();
        return last;
    }

    /**
     * Redoes the top 'count' operations (1..count) and returns the last redone entry.
     */
    public HistoryEntry redoSteps(int count, List<Page> projectPages) {
        int steps = Math.min(count, redoStack.size());
        HistoryEntry last = null;
        for (int i = 0; i < steps; i++) {
            HistoryEntry entry = redoStack.removeFirst();
            entry.apply(projectPages, false);
            while (!undoStack.isEmpty() && undoStack.size() >= limit()) {
                undoStack.removeLast();
            }
            undoStack.addFirst(entry);
            last = entry;
        }
        notifyListeners();
        return last;
    }

    public void clear() {
        undoStack.clear();
        redoStack.clear();
        notifyListeners();
    }

    public void addChangeListener(Runnable r) {
        if (r != null && !changeListeners.contains(r)) {
            changeListeners.add(r);
        }
    }

    public void removeChangeListener(Runnable r) {
        changeListeners.remove(r);
    }

    private void notifyListeners() {
        for (Runnable r : changeListeners) {
            r.run();
        }
    }
}
