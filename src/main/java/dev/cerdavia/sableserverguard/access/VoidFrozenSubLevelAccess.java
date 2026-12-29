package dev.cerdavia.sableserverguard.access;

/**
 * Tracks whether a {@code ServerSubLevel} has been detached from the active physics pipeline
 * after falling deep into the void below {@code minBuildHeight - voidFreezeDepthBelowMinY}.
 */
public interface VoidFrozenSubLevelAccess {
    boolean sableGuard$isVoidFrozen();

    void sableGuard$setVoidFrozen(boolean frozen);
}
