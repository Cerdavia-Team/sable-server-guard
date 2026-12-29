package dev.cerdavia.sableserverguard.lifecycle;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import net.minecraft.world.level.ChunkPos;

/**
 * Sable-bound helpers bridging {@link BoundsSyncGuard} with live {@link ServerSubLevel} instances.
 */
public final class SubLevelBoundsHelper {
    private SubLevelBoundsHelper() {
    }

    public static boolean isZeroBounds(final BoundingBox3dc bounds) {
        return bounds != null && BoundsSyncGuard.isZeroBounds(
                bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX(), bounds.maxY(), bounds.maxZ()
        );
    }

    public static boolean hasValidPlotBounds(final ServerSubLevel subLevel) {
        if (subLevel == null || subLevel.isRemoved()) {
            return false;
        }
        final ServerLevelPlot plot = subLevel.getPlot();
        if (plot == null) {
            return false;
        }
        final BoundingBox3ic localBounds = plot.getBoundingBox();
        if (localBounds == null || localBounds == BoundingBox3i.EMPTY) {
            return false;
        }
        return BoundsSyncGuard.isValidPlotBounds(
                localBounds.minX(), localBounds.minY(), localBounds.minZ(),
                localBounds.maxX(), localBounds.maxY(), localBounds.maxZ()
        );
    }

    /**
     * Recomputes {@code globalBounds} (and syncs {@code lastGlobalBounds}) from the plot's local
     * bounds and logical pose when the plot already contains blocks.
     *
     * @return {@code true} if the sub-level now has non-zero global bounds.
     */
    public static boolean syncBoundsIfValid(final ServerSubLevel subLevel) {
        if (!hasValidPlotBounds(subLevel)) {
            return false;
        }
        // Calling updateBoundingBox() twice guarantees lastGlobalBounds == globalBounds even on
        // Sable 2.0.3 compile targets while remaining identical to updateBoundingBox() + forceUpdateGlobalBounds().
        subLevel.updateBoundingBox();
        subLevel.updateBoundingBox();
        return !isZeroBounds(subLevel.boundingBox());
    }

    public static boolean boundsOverlapExpandedChunk(final BoundingBox3dc bounds, final ChunkPos chunkPos) {
        if (bounds == null || chunkPos == null) {
            return false;
        }
        return BoundsSyncGuard.boundsOverlapExpandedChunk(
                bounds.minX(), bounds.minZ(),
                bounds.maxX(), bounds.maxZ(),
                chunkPos.x, chunkPos.z
        );
    }
}
