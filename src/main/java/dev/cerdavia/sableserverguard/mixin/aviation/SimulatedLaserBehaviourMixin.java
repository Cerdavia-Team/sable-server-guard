package dev.cerdavia.sableserverguard.mixin.aviation;

import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import org.spongepowered.asm.mixin.Pseudo;
import dev.cerdavia.sableserverguard.aviation.ChunkRayClamper;
import dev.cerdavia.sableserverguard.aviation.SableLaserRayHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

/**
 * Clamps Simulated LaserBehaviour#castRay() raycasts to stop strictly inside FULL-loaded chunks
 * on ServerLevel so long-range lasers never trigger synchronous chunk generation/loading.
 *
 * <p>v1.3.8: Projects Sable SubLevel plot coordinates into main-world coordinates BEFORE clamping
 * so airship-mounted LaserPointers / OpticalSensors (including vertical lasers on pitched ships
 * and rays extending past plot boundaries) cannot bypass ChunkRayClamper via Sable's
 * BlockGetterMixin#clip projection into unloaded Overworld chunks.
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.lasers.LaserBehaviour", remap = false)
public abstract class SimulatedLaserBehaviourMixin {
    @Shadow
    private ClipContext getClipContext(Vec3 from, Vec3 to) {
        throw new AssertionError();
    }

    @WrapOperation(
        method = "castRay",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"
        )
    )
    private BlockHitResult sableGuard$clampLaserClipToLoadedChunks(Level level, ClipContext ctx, Operation<BlockHitResult> original) {
        if (level instanceof ServerLevel serverLevel) {
            Vec3 from = ctx.getFrom();
            Vec3 to = ctx.getTo();
            Vec3 worldFrom = from;
            Vec3 worldTo = to;
            boolean projectedFromSubLevel = false;

            SableLaserRayHelper.WorldRay projected =
                SableLaserRayHelper.resolveToWorldSpace(serverLevel, from, to);
            if (projected != null) {
                worldFrom = projected.from();
                worldTo = projected.to();
                projectedFromSubLevel = true;
            }

            if (!ChunkRayClamper.isFinite(worldFrom) || !ChunkRayClamper.isFinite(worldTo)) {
                AviationCounters.LASER_CLAMPS.record();
                BlockPos safePos = ChunkRayClamper.isFinite(from) ? BlockPos.containing(from) : BlockPos.ZERO;
                return BlockHitResult.miss(ChunkRayClamper.isFinite(from) ? from : Vec3.ZERO, Direction.UP, safePos);
            }

            Vec3 clamped = ChunkRayClamper.clampEndToLoadedChunks(serverLevel, worldFrom, worldTo);
            if (clamped == null) {
                AviationCounters.LASER_CLAMPS.record();
                Vec3 dir = worldTo.subtract(worldFrom);
                Direction face = Direction.getNearest(dir.x, dir.y, dir.z);
                // Use BlockPos.containing(from) (the laser's own loaded chunk/plot) so
                // OpticalSensorBlockEntity#checkFilter's unconditional getBlockState(hit.getBlockPos())
                // never triggers a synchronous chunk load when worldFrom is in an unloaded Overworld chunk.
                BlockPos safeMissPos = ChunkRayClamper.isFinite(from) ? BlockPos.containing(from) : BlockPos.ZERO;
                return BlockHitResult.miss(worldFrom, face, safeMissPos);
            }
            if (clamped != worldTo) {
                AviationCounters.LASER_CLAMPS.record();
                return original.call(level, this.getClipContext(worldFrom, clamped));
            }
            if (projectedFromSubLevel) {
                // Pass pre-projected world coordinates so Sable's BlockGetterMixin skips re-projection
                // (never leaving an out-of-plot endpoint unprojected at 20M+ coords) while still
                // inverse-transforming [worldFrom, worldTo] into every intersecting SubLevel.
                return original.call(level, this.getClipContext(worldFrom, worldTo));
            }
        }
        return original.call(level, ctx);
    }
}
