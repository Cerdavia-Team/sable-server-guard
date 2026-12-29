package dev.cerdavia.sableserverguard.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class BoundsSyncGuardTest {
    @Test
    void detectsZeroAndNonZeroBounds() {
        assertTrue(BoundsSyncGuard.isZeroBounds(0.0, 0.0, 0.0, 0.0, 0.0, 0.0));
        assertFalse(BoundsSyncGuard.isZeroBounds(-1.0, 0.0, 0.0, 1.0, 1.0, 1.0));
        assertFalse(BoundsSyncGuard.isZeroBounds(-3180.1, 147.5, 3213.0, -3143.3, 169.7, 3258.4));
    }

    @Test
    void validatesPlotBounds() {
        assertTrue(BoundsSyncGuard.isValidPlotBounds(0, 64, 0, 0, 64, 0));
        assertTrue(BoundsSyncGuard.isValidPlotBounds(-10, 120, -20, 15, 140, 25));
        assertFalse(BoundsSyncGuard.isValidPlotBounds(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE,
                Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE));
        assertFalse(BoundsSyncGuard.isValidPlotBounds(5, 0, 0, 4, 10, 10));
    }

    @Test
    void expandedChunkOverlapRejectsOriginGraveyardForDistantShip() {
        // Real ship bounds from incident 2 ("海帕瓦格斯-自定3.2")
        final double minX = -3180.1;
        final double minZ = 3213.0;
        final double maxX = -3143.3;
        final double maxZ = 3258.4;

        // World origin chunk [-1, -1] and [0, 0] must NOT overlap distant ship
        assertFalse(BoundsSyncGuard.boundsOverlapExpandedChunk(minX, minZ, maxX, maxZ, -1, -1));
        assertFalse(BoundsSyncGuard.boundsOverlapExpandedChunk(minX, minZ, maxX, maxZ, 0, 0));

        // Actual ship chunks (-3181 >> 4 = -199 .. -3143 >> 4 = -197, 3212 >> 4 = 200 .. 3259 >> 4 = 203)
        assertTrue(BoundsSyncGuard.boundsOverlapExpandedChunk(minX, minZ, maxX, maxZ, -198, 202));
        assertTrue(BoundsSyncGuard.boundsOverlapExpandedChunk(minX, minZ, maxX, maxZ, -199, 200));
        assertTrue(BoundsSyncGuard.boundsOverlapExpandedChunk(minX, minZ, maxX, maxZ, -197, 203));
        assertFalse(BoundsSyncGuard.boundsOverlapExpandedChunk(minX, minZ, maxX, maxZ, -200, 202));
    }

    @Test
    void softAltitudeCeilingAllowsFlightBelowAndSmoothlyArrestsHighSpeedClimb() {
        // Below or at ceiling: no force
        assertEquals(0.0, BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(590.0, 768.0, 170.0), 1e-9);
        assertEquals(0.0, BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(768.0, 768.0, 50.0), 1e-9);

        // High-speed 170 m/s climb breaching Y=768 by 5 blocks: immediately cancels upward vy + gentle downward nudge
        final double deltaHighSpeed = BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(773.0, 768.0, 170.0);
        assertTrue(deltaHighSpeed < -170.0, "Should completely arrest 170 m/s climb, got " + deltaHighSpeed);
        assertEquals(-2.25, 170.0 + deltaHighSpeed, 1e-6);

        // Gentle hover 0.5 blocks above ceiling while stationary: no jitter
        assertEquals(0.0, BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(768.5, 768.0, 0.0), 1e-9);

        // Hovering 5 blocks above ceiling while stationary: gentle downward nudge
        final double deltaHover = BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(773.0, 768.0, 0.0);
        assertTrue(deltaHover < -1.0 && deltaHover >= -4.0, "Expected gentle downward nudge, got " + deltaHover);

        // Already descending faster than target restore speed: no extra push
        assertEquals(0.0, BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(773.0, 768.0, -5.0), 1e-9);

        // Non-finite inputs: safe no-op
        assertEquals(0.0, BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(Double.NaN, 768.0, 10.0), 1e-9);
        assertEquals(0.0, BoundsSyncGuard.computeSoftAltitudeCeilingDeltaVy(800.0, 768.0, Double.POSITIVE_INFINITY), 1e-9);
    }
}
