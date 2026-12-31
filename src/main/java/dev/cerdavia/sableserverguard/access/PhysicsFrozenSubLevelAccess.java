package dev.cerdavia.sableserverguard.access;

/**
 * Implemented by {@code ServerSubLevelGuardMixin} to support non-destructive temporary or manual
 * soft-freezing of jammed / runaway physics sub-levels without calling {@code pipeline.remove}.
 */
public interface PhysicsFrozenSubLevelAccess {
    boolean sableGuard$isPhysicsFrozen(long gameTime);

    boolean sableGuard$isPhysicsFrozenNow();

    boolean sableGuard$isManuallyPhysicsFrozen();

    long sableGuard$getAutoPhysicsFrozenUntil();

    void sableGuard$setAutoPhysicsFrozenUntil(long untilTick);

    void sableGuard$setManualPhysicsFrozen(boolean frozen);

    boolean sableGuard$isUnmannedPoweredAutoFrozen();

    void sableGuard$setUnmannedPoweredAutoFrozen(boolean unmannedPoweredAutoFrozen);

    void sableGuard$clearPhysicsFreeze();
}
