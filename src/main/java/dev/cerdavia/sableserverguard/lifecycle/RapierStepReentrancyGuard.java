package dev.cerdavia.sableserverguard.lifecycle;

import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import java.util.ArrayDeque;

/**
 * Tracks when the current thread is executing inside native {@code Rapier3D.step(long, double)}.
 *
 * <p>Native {@code sable_rapier} holds non-reentrant Rust locks on both the active physics scene
 * and the global voxel collider registry during {@code Rapier3D.step}. Collision callbacks invoked
 * via JNI from inside {@code step} (such as {@code FragileBlockCallback#onHit} calling
 * {@code Level#destroyBlock} or {@code ExplosiveBlockCallback#onHit} calling {@code Level#setBlock})
 * synchronously re-enter {@code RapierPhysicsPipeline#handleBlockChange} /
 * {@code RapierVoxelColliderBakery} -> {@code Rapier3D.newVoxelCollider} / {@code changeBlock},
 * causing an immediate single-thread self-deadlock until {@code ServerHangWatchdog} kills the JVM.
 *
 * <p>Any native mutating pipeline operation invoked while {@link #isInNativeStep()} is {@code true}
 * is queued in FIFO order and flushed immediately in {@link #exitNativeStepAndFlush()} once
 * {@code Rapier3D.step} returns and releases its native locks (within the same server tick, before
 * the next physics substep runs).
 */
public final class RapierStepReentrancyGuard {
    public static final int MAX_DEFERRED_OPS = 4_096;

    private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);

    private RapierStepReentrancyGuard() {
    }

    public static void enterNativeStep() {
        STATE.get().stepDepth++;
    }

    public static boolean isInNativeStep() {
        return STATE.get().stepDepth > 0;
    }

    public static int pendingCountForTests() {
        return STATE.get().deferredOps.size();
    }

    public static boolean defer(final Runnable operation) {
        final State state = STATE.get();
        if (state.stepDepth <= 0) {
            return false;
        }
        GuardDiagnostics.recordReentrantPhysicsOpDeferred();
        if (operation == null) {
            return true;
        }
        if (state.deferredOps.size() < MAX_DEFERRED_OPS) {
            state.deferredOps.addLast(operation);
        } else {
            GuardDiagnostics.warnLimited(
                    "rapier-reentrant-queue-cap",
                    "Dropped re-entrant Rapier physics operation during Rapier3D.step because deferred queue reached cap={}",
                    MAX_DEFERRED_OPS
            );
        }
        return true;
    }

    public static void exitNativeStepAndFlush() {
        final State state = STATE.get();
        if (state.stepDepth > 0) {
            state.stepDepth--;
        }
        if (state.stepDepth > 0 || state.flushing || state.deferredOps.isEmpty()) {
            return;
        }
        state.flushing = true;
        try {
            while (!state.deferredOps.isEmpty()) {
                final Runnable op = state.deferredOps.pollFirst();
                if (op == null) {
                    continue;
                }
                try {
                    op.run();
                } catch (final Throwable t) {
                    GuardDiagnostics.error(
                            "Deferred re-entrant Rapier physics operation failed after Rapier3D.step",
                            t
                    );
                }
            }
        } finally {
            state.flushing = false;
        }
    }

    public static void resetForTests() {
        final State state = STATE.get();
        state.stepDepth = 0;
        state.flushing = false;
        state.deferredOps.clear();
    }

    private static final class State {
        int stepDepth;
        boolean flushing;
        final ArrayDeque<Runnable> deferredOps = new ArrayDeque<>();
    }
}
