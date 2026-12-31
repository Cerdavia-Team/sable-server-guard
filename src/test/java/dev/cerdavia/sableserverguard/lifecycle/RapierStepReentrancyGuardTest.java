package dev.cerdavia.sableserverguard.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class RapierStepReentrancyGuardTest {
    @BeforeEach
    void setUp() {
        GuardDiagnostics.reset();
        RapierStepReentrancyGuard.resetForTests();
    }

    @AfterEach
    void tearDown() {
        RapierStepReentrancyGuard.resetForTests();
    }

    @Test
    void doesNotDeferOutsideNativeStep() {
        assertFalse(RapierStepReentrancyGuard.isInNativeStep());
        assertFalse(RapierStepReentrancyGuard.defer(() -> {}));
        assertEquals(0L, GuardDiagnostics.snapshot().reentrantPhysicsOpsDeferred());
    }

    @Test
    void queuesFifoDuringNativeStepAndFlushesImmediatelyOnOuterExit() {
        final List<String> order = new ArrayList<>();

        RapierStepReentrancyGuard.enterNativeStep();
        assertTrue(RapierStepReentrancyGuard.isInNativeStep());

        // Nested step depth must NOT flush prematurely on inner exit.
        RapierStepReentrancyGuard.enterNativeStep();
        assertTrue(RapierStepReentrancyGuard.defer(() -> order.add("add-section")));
        assertTrue(RapierStepReentrancyGuard.defer(() -> order.add("block-change")));
        RapierStepReentrancyGuard.exitNativeStepAndFlush();
        assertTrue(RapierStepReentrancyGuard.isInNativeStep());
        assertTrue(order.isEmpty());

        assertTrue(RapierStepReentrancyGuard.defer(() -> order.add("stats-changed")));
        assertEquals(3, RapierStepReentrancyGuard.pendingCountForTests());

        RapierStepReentrancyGuard.exitNativeStepAndFlush();
        assertFalse(RapierStepReentrancyGuard.isInNativeStep());
        assertEquals(0, RapierStepReentrancyGuard.pendingCountForTests());
        assertEquals(List.of("add-section", "block-change", "stats-changed"), order);
        assertEquals(3L, GuardDiagnostics.snapshot().reentrantPhysicsOpsDeferred());
    }

    @Test
    void failingDeferredOpDoesNotAbortRemainingFlushQueue() {
        final List<String> ran = new ArrayList<>();

        RapierStepReentrancyGuard.enterNativeStep();
        RapierStepReentrancyGuard.defer(() -> ran.add("first"));
        RapierStepReentrancyGuard.defer(() -> {
            throw new IllegalStateException("simulated failure");
        });
        RapierStepReentrancyGuard.defer(() -> ran.add("third"));
        RapierStepReentrancyGuard.exitNativeStepAndFlush();

        assertFalse(RapierStepReentrancyGuard.isInNativeStep());
        assertEquals(List.of("first", "third"), ran);
        assertEquals(0, RapierStepReentrancyGuard.pendingCountForTests());
    }

    @Test
    void enforcesQueueCapWithoutThrowingOrDeadlocking() {
        RapierStepReentrancyGuard.enterNativeStep();
        for (int i = 0; i < RapierStepReentrancyGuard.MAX_DEFERRED_OPS + 25; i++) {
            assertTrue(RapierStepReentrancyGuard.defer(() -> {}));
        }
        assertEquals(RapierStepReentrancyGuard.MAX_DEFERRED_OPS, RapierStepReentrancyGuard.pendingCountForTests());
        RapierStepReentrancyGuard.exitNativeStepAndFlush();
        assertEquals(0, RapierStepReentrancyGuard.pendingCountForTests());
        assertEquals(
                RapierStepReentrancyGuard.MAX_DEFERRED_OPS + 25L,
                GuardDiagnostics.snapshot().reentrantPhysicsOpsDeferred()
        );
    }
}
