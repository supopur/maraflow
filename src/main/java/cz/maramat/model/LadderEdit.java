package cz.maramat.model;

import java.util.ArrayList;
import java.util.List;

/** Structural edits of a ladder network tree, shared by the editor and its tests. */
public final class LadderEdit {

    /** Where a node sits: its series list, its index there, and the parallel group owning that list. */
    public record Where(List<LadderNode> series, int index, LadderParallel parent, int branchIndex) {}

    private LadderEdit() {}

    public static Where locate(List<LadderNode> root, LadderNode node) {
        return locate(root, node, null, -1);
    }

    private static Where locate(List<LadderNode> series, LadderNode node, LadderParallel parent, int branchIndex) {
        for (int i = 0; i < series.size(); i++) {
            LadderNode n = series.get(i);
            if (n == node) return new Where(series, i, parent, branchIndex);
            if (n instanceof LadderParallel p) {
                for (int b = 0; b < p.getBranches().size(); b++) {
                    Where w = locate(p.getBranches().get(b), node, p, b);
                    if (w != null) return w;
                }
            }
        }
        return null;
    }

    /** Finds the parallel group owning a series list, or null for the root list or an unknown list. */
    public static Where locateSeries(List<LadderNode> root, List<LadderNode> series) {
        return locateSeries(root, series, null, -1);
    }

    private static Where locateSeries(List<LadderNode> s, List<LadderNode> target, LadderParallel parent, int bi) {
        if (s == target) return new Where(s, -1, parent, bi);
        for (LadderNode n : s) {
            if (n instanceof LadderParallel p) {
                for (int b = 0; b < p.getBranches().size(); b++) {
                    Where w = locateSeries(p.getBranches().get(b), target, p, b);
                    if (w != null) return w;
                }
            }
        }
        return null;
    }

    public static void insert(List<LadderNode> series, int index, LadderNode node) {
        series.add(Math.clamp(index, 0, series.size()), node);
    }

    /** Removes a node. A branch it leaves empty is removed, and a group left with one branch is dissolved. */
    public static boolean remove(List<LadderNode> root, LadderNode node) {
        Where w = locate(root, node);
        if (w == null) return false;
        w.series().remove(w.index());
        if (w.parent() != null && w.series().isEmpty()) {
            removeBranch(root, w.parent(), w.series());
        }
        return true;
    }

    /** Removes one branch of a group; a group left with a single branch is replaced by that branch's nodes. */
    public static void removeBranch(List<LadderNode> root, LadderParallel group, List<LadderNode> branch) {
        group.getBranches().removeIf(b -> b == branch);
        dissolveIfSingle(root, group);
    }

    private static void dissolveIfSingle(List<LadderNode> root, LadderParallel group) {
        if (group.getBranches().size() > 1) return;
        Where gw = locate(root, group);
        if (gw == null) return;
        gw.series().remove(gw.index());
        if (group.getBranches().size() == 1) {
            gw.series().addAll(gw.index(), group.getBranches().getFirst());
        } else if (gw.parent() != null && gw.series().isEmpty()) {
            removeBranch(root, gw.parent(), gw.series());
        }
    }

    /**
     * Opens a branch around nodes {@code from..to} of a series: they become the first branch of a new
     * group and an empty second branch is added below. When the range is one existing group, that group
     * gets the new branch instead. Returns the new empty branch.
     */
    public static List<LadderNode> openBranch(List<LadderNode> series, int from, int to) {
        if (from == to && from < series.size() && series.get(from) instanceof LadderParallel p) {
            return p.addBranch();
        }
        LadderParallel group = new LadderParallel();
        List<LadderNode> first = group.addBranch();
        if (series.isEmpty()) {
            series.add(group);
            return group.addBranch();
        }
        int a = Math.clamp(Math.min(from, to), 0, series.size() - 1);
        int b = Math.clamp(Math.max(from, to), 0, series.size() - 1);
        List<LadderNode> moved = new ArrayList<>(series.subList(a, b + 1));
        series.subList(a, b + 1).clear();
        first.addAll(moved);
        series.add(a, group);
        return group.addBranch();
    }

    /** Moves a node to another place. Moving a group into one of its own branches is refused. */
    public static boolean move(List<LadderNode> root, LadderNode node, List<LadderNode> target, int index) {
        Where from = locate(root, node);
        if (from == null || contains(node, target)) return false;
        if (from.series() == target && (index == from.index() || index == from.index() + 1)) return false;
        from.series().remove(from.index());
        int at = (from.series() == target && from.index() < index) ? index - 1 : index;
        insert(target, at, node);
        if (from.parent() != null && from.series().isEmpty()) {
            removeBranch(root, from.parent(), from.series());
        }
        return true;
    }

    /** True when {@code series} is one of the branch lists inside {@code node}, at any depth. */
    public static boolean contains(LadderNode node, List<LadderNode> series) {
        if (!(node instanceof LadderParallel p)) return false;
        for (List<LadderNode> b : p.getBranches()) {
            if (b == series) return true;
            for (LadderNode n : b) if (contains(n, series)) return true;
        }
        return false;
    }
}
