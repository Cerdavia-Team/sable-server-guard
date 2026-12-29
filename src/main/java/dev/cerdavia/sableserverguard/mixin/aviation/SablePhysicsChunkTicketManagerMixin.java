package dev.cerdavia.sableserverguard.mixin.aviation;

import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicket;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Prevents Sable airships / sublevels from stalling the server main thread for 4-8 seconds when
 * entering ungenerated/unloaded chunks:
 * 1. Replaces blocking ServerLevel#getChunk(cx, cz, FULL, true) inside inhabitChunk with
 *    non-blocking getChunkNow(), letting the already-registered DistanceManager ticket generate
 *    the chunk asynchronously on worker threads.
 * 2. Skips blocking Level#getChunk(cx, cz) in addTicket when the chunk is not yet FULL.
 * 3. Applies a gentle "air-cushion" soft-brake to any inhabited/force-loaded sublevel whose
 *    footprint or 1-tick trajectory touches an unready chunk, keeping its async tickets alive
 *    until background chunk loading completes (~0.3-1.0s) without unloading or clipping terrain.
 */
@Mixin(value = PhysicsChunkTicketManager.class, remap = false)
public abstract class SablePhysicsChunkTicketManagerMixin {
    @Shadow
    @Final
    private Map<SectionPos, PhysicsChunkTicket> physicsChunks;

    @Shadow
    private void inhabitChunk(
        ServerLevel level,
        DistanceManager distanceManager,
        UUID subLevelId,
        long gameTime,
        long chunkPosLong,
        int cx,
        int cz
    ) {
        throw new AssertionError();
    }

    @Unique
    private final BoundingBox3d sableGuard$boxA = new BoundingBox3d();

    @Unique
    private final BoundingBox3d sableGuard$boxB = new BoundingBox3d();

    @Unique
    private final Vector3d sableGuard$linVel = new Vector3d();

    @Unique
    private final Vector3d sableGuard$angVel = new Vector3d();

    @Unique
    private final Vector3d sableGuard$deltaLin = new Vector3d();

    @Unique
    private final Vector3d sableGuard$deltaAng = new Vector3d();

    @WrapOperation(
        method = "inhabitChunk",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;"
        )
    )
    private ChunkAccess sableGuard$nonBlockingInhabitGetChunk(
        ServerLevel level,
        int cx,
        int cz,
        ChunkStatus status,
        boolean load,
        Operation<ChunkAccess> original
    ) {
        // Only replace the synchronous FULL request; preserve any other operation in patched variants.
        if (!load || status != ChunkStatus.FULL) return original.call(level, cx, cz, status, load);
        LevelChunk ready = level.getChunkSource().getChunkNow(cx, cz);
        if (ready == null) {
            AviationCounters.TICKET_WAITS.record();
        }
        return ready;
    }

    @Inject(method = "addTicket", at = @At("HEAD"), cancellable = true)
    private void sableGuard$skipUnreadyPhysicsSectionTicket(
        Level level,
        PhysicsPipeline pipeline,
        SectionPos sectionPos,
        int cx,
        int sy,
        int cz,
        int sectionIdx,
        long gameTime,
        CallbackInfoReturnable<PhysicsChunkTicket> cir
    ) {
        if (this.physicsChunks.containsKey(sectionPos)) {
            return;
        }
        if (level instanceof ServerLevel serverLevel
            && serverLevel.getChunkSource().getChunkNow(cx, cz) == null) {
            AviationCounters.BLOCKED_TICKETS.record();
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void sableGuard$softBrakeAtUnloadedChunkEdge(
        ServerLevel level,
        ServerSubLevelContainer container,
        SubLevelPhysicsSystem physicsSystem,
        PhysicsPipeline pipeline,
        double dt,
        CallbackInfo ci
    ) {
        List<ServerSubLevel> subLevels = container.getAllSubLevels();
        if (subLevels.isEmpty()) {
            return;
        }

        ServerChunkCache chunkSource = level.getChunkSource();
        DistanceManager distanceManager = chunkSource.chunkMap.getDistanceManager();
        long gameTime = level.getGameTime();
        Collection<ServerSubLevel> forceLoaded = null;
        boolean playersPreventUnload = SableConfig.SUB_LEVELS_WITH_PLAYERS_CANNOT_UNLOAD.getAsBoolean();

        for (int i = 0; i < subLevels.size(); i++) {
            ServerSubLevel sl = subLevels.get(i);
            if (sl == null || sl.isRemoved()) {
                continue;
            }

            this.sableGuard$boxA.set(sl.boundingBox());
            this.sableGuard$boxB.set(this.sableGuard$boxA);

            boolean hasPhysicsVel = false;
            try {
                pipeline.getLinearVelocity(sl, this.sableGuard$linVel.zero());
                hasPhysicsVel = true;
            } catch (RuntimeException ignored) {
                this.sableGuard$linVel.zero();
            }

            if (hasPhysicsVel && this.sableGuard$linVel.lengthSquared() > 0.04) {
                double lookAheadScale = Math.max(dt, 0.15); // 3 ticks look-ahead catches fast airships before crossing
                double dx = Mth.clamp(this.sableGuard$linVel.x * lookAheadScale, -16.0, 16.0);
                double dy = Mth.clamp(this.sableGuard$linVel.y * dt, -20.0, 20.0);
                double dz = Mth.clamp(this.sableGuard$linVel.z * lookAheadScale, -16.0, 16.0);
                this.sableGuard$boxB.move(dx, dy, dz);
                this.sableGuard$boxA.expandTo(this.sableGuard$boxB);
            }
            this.sableGuard$boxA.expand(1.0, this.sableGuard$boxA);

            BoundingBox3i chunkBounds = this.sableGuard$boxA.chunkBoundsFrom();
            boolean waitingOnChunk = false;
            boolean checkedOwnership = false;
            boolean keepTicketAlive = false;

            for (int cx = chunkBounds.minX(); cx <= chunkBounds.maxX(); cx++) {
                for (int cz = chunkBounds.minZ(); cz <= chunkBounds.maxZ(); cz++) {
                    if (container.inBounds(cx, cz)) {
                        continue;
                    }
                    if (chunkSource.getChunkNow(cx, cz) == null) {
                        waitingOnChunk = true;
                        if (!checkedOwnership) {
                            checkedOwnership = true;
                            if (forceLoaded == null) {
                                forceLoaded = container.collectForceLoadedSubLevels();
                            }
                            if (forceLoaded.contains(sl)) {
                                keepTicketAlive = true;
                            } else if (playersPreventUnload) {
                                BoundingBox3d checkBox = this.sableGuard$boxA;
                                keepTicketAlive = !level.getPlayers(player -> {
                                    Vec3 center = player.getBoundingBox().getCenter();
                                    return checkBox.contains(center.x, center.y, center.z);
                                }).isEmpty();
                            }
                        }
                        if (keepTicketAlive) {
                            this.inhabitChunk(
                                level,
                                distanceManager,
                                sl.getUniqueId(),
                                gameTime,
                                ChunkPos.asLong(cx, cz),
                                cx,
                                cz
                            );
                        }
                    }
                }
            }

            if (waitingOnChunk && hasPhysicsVel) {
                try {
                    pipeline.getAngularVelocity(sl, this.sableGuard$angVel.zero());
                    double linSq = this.sableGuard$linVel.lengthSquared();
                    double angSq = this.sableGuard$angVel.lengthSquared();
                    if (linSq > 1e-4 || angSq > 1e-4) {
                        this.sableGuard$deltaLin.set(
                            -this.sableGuard$linVel.x * 0.92,
                            -this.sableGuard$linVel.y * 0.92,
                            -this.sableGuard$linVel.z * 0.92
                        );
                        this.sableGuard$deltaAng.set(
                            -this.sableGuard$angVel.x * 0.75,
                            -this.sableGuard$angVel.y * 0.75,
                            -this.sableGuard$angVel.z * 0.75
                        );
                        pipeline.addLinearAndAngularVelocity(sl, this.sableGuard$deltaLin, this.sableGuard$deltaAng);
                        AviationCounters.SOFT_BRAKES.record();
                    }
                } catch (RuntimeException ignored) {
                    // Body may have been removed or not yet committed to Rapier scene
                }
            }
        }
    }
}
