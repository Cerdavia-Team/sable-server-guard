package dev.cerdavia.sableserverguard.aviation;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Clamps a 3D ray segment [from, to] to stop strictly inside the last FULL-loaded chunk
 * along the ray on a ServerLevel, preventing Level#clip from triggering synchronous chunk loads.
 */
public final class ChunkRayClamper {
    private static final int MAX_DDA_STEPS = 4096;
    private static final double CORNER_EPS = 1e-6;

    private ChunkRayClamper() {}

    public static boolean isFinite(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    /**
     * Returns:
     * - {@code null} if either endpoint is non-finite or the starting chunk at {@code from} is not loaded.
     * - The exact {@code to} reference (zero allocation) if all chunks along the ray are loaded.
     * - A clamped {@code Vec3} strictly inside the last loaded chunk if an unloaded chunk is reached.
     */
    public static Vec3 clampEndToLoadedChunks(ServerLevel level, Vec3 from, Vec3 to) {
        if (!isFinite(from) || !isFinite(to)) {
            return null;
        }
        ServerChunkCache chunkSource = level.getChunkSource();
        int cx = Mth.floor(from.x) >> 4;
        int cz = Mth.floor(from.z) >> 4;
        if (chunkSource.getChunkNow(cx, cz) == null) {
            return null;
        }

        int endCx = Mth.floor(to.x) >> 4;
        int endCz = Mth.floor(to.z) >> 4;
        if (cx == endCx && cz == endCz) {
            return to;
        }

        double dx = to.x - from.x;
        double dz = to.z - from.z;

        int stepX = dx > 0.0 ? 1 : (dx < 0.0 ? -1 : 0);
        int stepZ = dz > 0.0 ? 1 : (dz < 0.0 ? -1 : 0);

        double tDeltaX = stepX != 0 ? Math.abs(16.0 / dx) : Double.POSITIVE_INFINITY;
        double tDeltaZ = stepZ != 0 ? Math.abs(16.0 / dz) : Double.POSITIVE_INFINITY;

        double nextBoundaryX = stepX > 0 ? ((cx + 1) << 4) : (cx << 4);
        double nextBoundaryZ = stepZ > 0 ? ((cz + 1) << 4) : (cz << 4);

        double tMaxX = stepX != 0 ? (nextBoundaryX - from.x) / dx : Double.POSITIVE_INFINITY;
        double tMaxZ = stepZ != 0 ? (nextBoundaryZ - from.z) / dz : Double.POSITIVE_INFINITY;
        if (tMaxX < 0.0) tMaxX = 0.0;
        if (tMaxZ < 0.0) tMaxZ = 0.0;

        long rawSteps = Math.abs((long) endCx - cx) + Math.abs((long) endCz - cz) + 4L;
        int maxSteps = (int) Math.min(MAX_DDA_STEPS, rawSteps);
        double lastEnter = 0.0;
        for (int step = 0; step < maxSteps && (cx != endCx || cz != endCz); step++) {
            double tEnter;
            if (Math.abs(tMaxX - tMaxZ) <= CORNER_EPS) {
                // Exact or near-corner crossing: check both orthogonal neighbors and diagonal
                // before advancing so 3D block DDA cannot slip across an unloaded corner chunk.
                tEnter = Math.min(tMaxX, tMaxZ);
                if (tEnter >= 1.0) {
                    break;
                }
                if ((stepX != 0 && chunkSource.getChunkNow(cx + stepX, cz) == null)
                    || (stepZ != 0 && chunkSource.getChunkNow(cx, cz + stepZ) == null)
                    || (stepX != 0 && stepZ != 0 && chunkSource.getChunkNow(cx + stepX, cz + stepZ) == null)) {
                    return safeLerpLoaded(chunkSource, from, to, tEnter);
                }
                tMaxX += tDeltaX;
                tMaxZ += tDeltaZ;
                cx += stepX;
                cz += stepZ;
                lastEnter = tEnter;
                continue;
            } else if (tMaxX < tMaxZ) {
                tEnter = tMaxX;
                tMaxX += tDeltaX;
                cx += stepX;
            } else {
                tEnter = tMaxZ;
                tMaxZ += tDeltaZ;
                cz += stepZ;
            }

            if (tEnter >= 1.0) {
                break;
            }
            lastEnter = tEnter;

            if (chunkSource.getChunkNow(cx, cz) == null) {
                return safeLerpLoaded(chunkSource, from, to, tEnter);
            }
        }

        // If step budget was exhausted before reaching end chunk, clamp cleanly at last verified t
        if (cx != endCx || cz != endCz) {
            return safeLerpLoaded(chunkSource, from, to, lastEnter);
        }

        // Final endpoint chunk check
        if (chunkSource.getChunkNow(endCx, endCz) == null) {
            return safeLerpLoaded(chunkSource, from, to, 1.0);
        }
        return to;
    }

    private static Vec3 safeLerpLoaded(ServerChunkCache chunkSource, Vec3 from, Vec3 to, double tEnter) {
        double[] epsilons = { 1e-4, 1e-3, 1e-2, 0.05 };
        for (double eps : epsilons) {
            double safeT = Math.max(0.0, Math.min(1.0, tEnter - eps));
            Vec3 candidate = from.lerp(to, safeT);
            int ccx = Mth.floor(candidate.x) >> 4;
            int ccz = Mth.floor(candidate.z) >> 4;
            if (chunkSource.getChunkNow(ccx, ccz) != null) {
                return candidate;
            }
        }
        return from;
    }
}
