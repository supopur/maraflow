package cz.maramat.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Parallel branches inside a ladder network. Every branch is a series list of nodes that starts
 * from the same power point; the outputs of all branches are OR-ed. An empty branch is a plain wire.
 */
public final class LadderParallel implements LadderNode {

    private String id;
    private final List<List<LadderNode>> branches = new ArrayList<>();

    private transient boolean energizedIn;
    private transient boolean energizedOut;

    public LadderParallel() {
        this.id = UUID.randomUUID().toString();
    }

    @Override
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    /** Builds a group from branch lists, for code that constructs networks. */
    @SafeVarargs
    public static LadderParallel of(List<LadderNode>... branches) {
        LadderParallel p = new LadderParallel();
        for (List<LadderNode> b : branches) p.addBranch().addAll(b);
        return p;
    }

    public List<List<LadderNode>> getBranches() {
        return branches;
    }

    public List<LadderNode> addBranch() {
        List<LadderNode> b = new ArrayList<>();
        branches.add(b);
        return b;
    }

    @Override
    public LadderParallel copy() {
        LadderParallel p = new LadderParallel();
        p.id = id;
        for (List<LadderNode> b : branches) {
            List<LadderNode> nb = p.addBranch();
            for (LadderNode n : b) nb.add(n.copy());
        }
        return p;
    }

    @Override
    public void resetRuntimeState() {
        energizedIn = false;
        energizedOut = false;
        for (List<LadderNode> b : branches) {
            for (LadderNode n : b) n.resetRuntimeState();
        }
    }

    @Override
    public boolean isEnergizedIn() {
        return energizedIn;
    }

    public void setEnergizedIn(boolean energizedIn) {
        this.energizedIn = energizedIn;
    }

    @Override
    public boolean isEnergizedOut() {
        return energizedOut;
    }

    public void setEnergizedOut(boolean energizedOut) {
        this.energizedOut = energizedOut;
    }

    /** Power leaving the end of one branch: its last node's output, or the group input when it is empty. */
    public boolean isBranchEnergizedOut(int branchIndex) {
        List<LadderNode> b = branches.get(branchIndex);
        return b.isEmpty() ? energizedIn : b.getLast().isEnergizedOut();
    }
}
