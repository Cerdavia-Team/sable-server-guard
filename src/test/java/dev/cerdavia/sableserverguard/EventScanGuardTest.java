package dev.cerdavia.sableserverguard;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.cerdavia.sableserverguard.lifecycle.EventScanGuard.valid;

class EventScanGuardTest {
    @Test void rejectInvertedAndOversizedProjections() {
        assertFalse(valid(16, 1, 4, 1, 2, 3, 2));
        assertFalse(valid(16, 1, -134217728, 1, 2, 134217727, 2));
        assertFalse(valid(16, Integer.MIN_VALUE, 2, 1, Integer.MAX_VALUE, 2, 1));
        assertFalse(valid(16, 1, 2, 0, 1, 2, 16));
        assertFalse(valid(-1, 0, 0, 0, 0, 0, 0));
    }
    @Test void acceptNormalAndRemoteSectionCoordinates() {
        assertTrue(valid(16, -1, -4, 0, 1, -1, 3));
        assertTrue(valid(16, 1280192, -3, 1294399, 1280198, 3, 1294405));
        assertTrue(valid(0, 0, 0, 0, 0, 0, 0));
    }
}
