package dev.cerdavia.sableserverguard.lifecycle;

/**
 * Pure, Minecraft-free geometry and soft altitude ceiling helpers for Sable sub-level guards.
 */
public final class BoundsSyncGuard {
    private static final double HOVER_NUDGE_EXCESS_THRESHOLD = 1.5D;
    private static final double RESTORE_GAIN = 0.45D;
    private static final double MAX_RESTORE_DOWN_SPEED = 10.0D;
    private static final double MAX_HOVER_NUDGE_DELTA = 4.0D;
    private static final double MIN_BRAKE_CAP = 32.0D;

    private BoundsSyncGuard() {
    }

    public static boolean isZeroBounds(
            final double minX,
            final double minY,
            final double minZ,
            final double maxX,
            final double maxY,
            final double maxZ
    ) {
        return minX == 0.0D && minY == 0.0D && minZ == 0.0D
                && maxX == 0.0D && maxY == 0.0D && maxZ == 0.0D;
    }

    public static boolean isValidPlotBounds(
            final int minX,
            final int minY,
            final int minZ,
            final int maxX,
            final int maxY,
            final int maxZ
    ) {
        if (maxX < minX || maxY < minY || maxZ < minZ) {
            return false;
        }
        final long dx = (long) maxX - (long) minX + 1L;
        final long dy = (long) maxY - (long) minY + 1L;
        final long dz = (long) maxZ - (long) minZ + 1L;
        return dx > 0L && dy > 0L && dz > 0L;
    }

    /**
     * Checks whether a world bounding box (expanded by 1 block, matching Sable's
     * PhysicsChunkTicketManager and SubLevelHoldingChunk.canLoadSubLevel) touches {@code (chunkX, chunkZ)}.
     */
    public static boolean boundsOverlapExpandedChunk(
            final double minX,
            final double minZ,
            final double maxX,
            final double maxZ,
            final int chunkX,
            final int chunkZ
    ) {
        if (!Double.isFinite(minX) || !Double.isFinite(minZ)
                || !Double.isFinite(maxX) || !Double.isFinite(maxZ)) {
            return false;
        }
        final int minCx = floorToInt(minX - 1.0D) >> 4;
        final int maxCx = floorToInt(maxX + 1.0D) >> 4;
        final int minCz = floorToInt(minZ - 1.0D) >> 4;
        final int maxCz = floorToInt(maxZ + 1.0D) >> 4;
        return chunkX >= minCx && chunkX <= maxCx && chunkZ >= minCz && chunkZ <= maxCz;
    }

    /**
     * Computes a non-positive vertical velocity delta (blocks/s) to smoothly arrest upward flight
     * above {@code ceilingY} and gently guide the sub-level back below the soft ceiling.
     *
     * @return {@code <= 0.0}; {@code 0.0} when no adjustment is needed.
     */
    public static double computeSoftAltitudeCeilingDeltaVy(
            final double maxY,
            final double ceilingY,
            final double currentVy
    ) {
        if (!Double.isFinite(maxY) || !Double.isFinite(ceilingY) || !Double.isFinite(currentVy)) {
            return 0.0D;
        }
        final double excess = maxY - ceilingY;
        if (excess <= 0.0D) {
            return 0.0D;
        }
        final double targetVy = -Math.min(excess * RESTORE_GAIN, MAX_RESTORE_DOWN_SPEED);
        if (currentVy <= targetVy) {
            return 0.0D;
        }
        final double rawDelta;
        if (currentVy > 0.0D) {
            rawDelta = targetVy - currentVy;
        } else if (excess > HOVER_NUDGE_EXCESS_THRESHOLD) {
            rawDelta = Math.max(targetVy - currentVy, -MAX_HOVER_NUDGE_DELTA);
        } else {
            return 0.0D;
        }
        final double maxBrake = Math.max(Math.abs(currentVy) + 16.0D, MIN_BRAKE_CAP);
        return Math.max(rawDelta, -maxBrake);
    }

    private static int floorToInt(final double value) {
        final int i = (int) value;
        return value < (double) i ? i - 1 : i;
    }
}
