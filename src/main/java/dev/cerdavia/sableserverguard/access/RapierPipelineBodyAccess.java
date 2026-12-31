package dev.cerdavia.sableserverguard.access;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;

public interface RapierPipelineBodyAccess {
    boolean sableGuard$isBodyActive(ServerSubLevel subLevel);

    /**
     * Zeroes linear and angular velocity in Rapier with {@code wakeUp = false} so a soft-frozen
     * rigid body can settle into native Rapier sleep instead of being woken every tick.
     */
    void sableGuard$zeroVelocityWithoutWakeUp(ServerSubLevel subLevel);
}
