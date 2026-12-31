package dev.cerdavia.sableserverguard.chunk;

/**
 * Lightweight re-entrant thread-local guard signaling that Sable's {@code LevelAccelerator}
 * must NOT synchronously load or generate missing neighbor chunks (returning {@code null} instead
 * so callers safely fall back to air/empty fluid).
 */
public final class SableNonLoadingScope {
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private SableNonLoadingScope() {
    }

    public static void enter() {
        DEPTH.get()[0]++;
    }

    public static void exit() {
        final int[] box = DEPTH.get();
        if (box[0] > 0) {
            box[0]--;
        }
    }

    public static boolean isActive() {
        return DEPTH.get()[0] > 0;
    }

    public static int depth() {
        return DEPTH.get()[0];
    }
}
