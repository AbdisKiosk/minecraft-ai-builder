package me.abdiskiosk.minecraftaibuilder.plugin;

/**
 * Says when the console's WorldEdit undo history may go. WorldEdit keeps the last 15 edits of a session in the heap
 * (about 60 MB per million blocks) and frees them some time after a player leaves, but the console never leaves, and
 * Claude's edits are the console's whenever nobody is online.
 *
 * <p>Only edits the {@link History} holds a diff of are given up, since the panel can still revert those. One edit
 * without a diff (larger than history.max-volume, or with the history off) keeps the whole undo history.
 */
final class IdleUndo {

    private final long idleMs;
    private long last;
    private boolean held;
    private boolean irreplaceable;

    IdleUndo(long idleMs) {
        this.idleMs = idleMs;
    }

    /** An edit finished. @param recorded the history has its diff */
    synchronized void edited(boolean recorded, long now) {
        held = true;
        irreplaceable |= !recorded;
        last = now;
    }

    /** Someone is undoing: the rest stays a while longer. */
    synchronized void used(long now) {
        last = now;
    }

    /** True once per idle spell: the caller then drops the undo history. */
    synchronized boolean due(long now) {
        if (!held || irreplaceable || now - last < idleMs) return false;
        held = false;
        return true;
    }
}
