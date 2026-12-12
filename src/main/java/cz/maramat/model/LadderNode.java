package cz.maramat.model;

/**
 * One node of a ladder network: an element (contact, coil or box) or a group of parallel branches.
 * A network is a series list of nodes; a parallel group holds several series lists.
 */
public sealed interface LadderNode permits LadderElement, LadderParallel {

    String getId();

    LadderNode copy();

    void resetRuntimeState();

    boolean isEnergizedIn();

    boolean isEnergizedOut();
}
