package cz.maramat.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One network of a Ladder Diagram page. The network is a series list of nodes from the left power
 * rail: contacts, coils and boxes in series, and parallel groups whose branches can nest. A coil
 * passes the power on, so coils may sit in the middle of a network or on parallel output branches.
 */
public class LadderRung {
    private String id;
    private String comment;
    private int threadId;
    private int order;
    private final List<LadderNode> network = new ArrayList<>();
    private transient boolean rungOutputEnergized = false;

    public LadderRung(int threadId, int order, String comment) {
        this.id = UUID.randomUUID().toString();
        this.threadId = Math.clamp(threadId, 1, 5);
        this.order = order;
        this.comment = comment == null ? "" : comment;
    }

    public LadderRung copy() {
        LadderRung r = new LadderRung(threadId, order, comment);
        r.id = this.id;
        for (LadderNode n : network) {
            r.network.add(n.copy());
        }
        return r;
    }

    public void resetRuntimeState() {
        rungOutputEnergized = false;
        for (LadderNode n : network) {
            n.resetRuntimeState();
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment == null ? "" : comment;
    }

    public int getThreadId() {
        return threadId;
    }

    public void setThreadId(int threadId) {
        this.threadId = Math.clamp(threadId, 1, 5);
    }

    public int getOrder() {
        return order;
    }

    public void setOrder(int order) {
        this.order = order;
    }

    /** The series list of the network, left to right. */
    public List<LadderNode> getNetwork() {
        return network;
    }

    /** Every element of the network in drawing order: series left to right, branches top to bottom. */
    public List<LadderElement> allElements() {
        List<LadderElement> out = new ArrayList<>();
        collect(network, out);
        return out;
    }

    public List<LadderElement> coils() {
        List<LadderElement> out = new ArrayList<>();
        for (LadderElement e : allElements()) if (e.getKind().isCoil()) out.add(e);
        return out;
    }

    private static void collect(List<LadderNode> series, List<LadderElement> out) {
        for (LadderNode n : series) {
            if (n instanceof LadderElement e) {
                out.add(e);
            } else if (n instanceof LadderParallel p) {
                for (List<LadderNode> b : p.getBranches()) collect(b, out);
            }
        }
    }

    /** Convenience for building networks in code: appends nodes in series. */
    public LadderRung add(LadderNode... nodes) {
        network.addAll(List.of(nodes));
        return this;
    }

    public boolean isRungOutputEnergized() {
        return rungOutputEnergized;
    }

    public void setRungOutputEnergized(boolean rungOutputEnergized) {
        this.rungOutputEnergized = rungOutputEnergized;
    }
}
