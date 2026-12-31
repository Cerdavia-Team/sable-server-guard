package dev.cerdavia.sableserverguard.access;

import net.minecraft.core.SectionPos;

/**
 * Duck interface on {@code PhysicsChunkTicketManager} providing O(1) tracked-section queries
 * so {@code SubLevelPhysicsSystem#handleBlockChange} can skip untracked world chunks without
 * running 7x {@code VoxelNeighborhoodState#getState} and 7x native {@code Rapier3D.changeBlock} calls.
 */
public interface PhysicsChunkTicketManagerAccess {
    boolean sableGuard$hasTrackedPhysicsChunks();

    boolean sableGuard$isSectionTracked(SectionPos sectionPos);

    boolean sableGuard$isSectionOrBoundaryNeighborTracked(SectionPos sectionPos, int localX, int localY, int localZ);
}
