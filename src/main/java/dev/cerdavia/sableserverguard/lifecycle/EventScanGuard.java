package dev.cerdavia.sableserverguard.lifecycle;

/** Limits a single projected notification, never a chunk load or listener registration. */
public final class EventScanGuard {
    private EventScanGuard() {}

    public static boolean valid(int radius, int x0, int y0, int z0, int x1, int y1, int z1) {
        long x = (long) x1 - x0 + 1;
        long y = (long) y1 - y0 + 1;
        long z = (long) z1 - z0 + 1;
        // A rotated cube spans at most sqrt(3) times its side. Allow rounding
        // and generous slack for nonstandard events, but never unbounded work.
        long limit = Math.min(64L, Math.max(16L, 4L + ((long) radius * 4 + 15) / 16));
        return radius >= 0 && x > 0 && y > 0 && z > 0 && x <= limit && y <= limit && z <= limit;
    }
}
