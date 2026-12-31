package dev.cerdavia.sableserverguard.chunk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class SableNonLoadingScopeTest {
    @Test
    void nestedEnterAndExitAreBalancedAndNeverUnderflow() {
        assertFalse(SableNonLoadingScope.isActive());
        assertEquals(0, SableNonLoadingScope.depth());

        SableNonLoadingScope.exit();
        assertFalse(SableNonLoadingScope.isActive());
        assertEquals(0, SableNonLoadingScope.depth());

        SableNonLoadingScope.enter();
        assertTrue(SableNonLoadingScope.isActive());
        assertEquals(1, SableNonLoadingScope.depth());

        SableNonLoadingScope.enter();
        assertTrue(SableNonLoadingScope.isActive());
        assertEquals(2, SableNonLoadingScope.depth());

        SableNonLoadingScope.exit();
        assertTrue(SableNonLoadingScope.isActive());
        assertEquals(1, SableNonLoadingScope.depth());

        SableNonLoadingScope.exit();
        assertFalse(SableNonLoadingScope.isActive());
        assertEquals(0, SableNonLoadingScope.depth());
    }
}
