package dev.cerdavia.sableserverguard.mixin.aviation;

import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import org.spongepowered.asm.mixin.Pseudo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Runs at priority 500 (strictly before Simulated's RotationPropagatorMixin at default priority 1000)
 * to prune unloaded neighbor BlockPos entries from RotationPropagator#getPotentialNeighbourLocations.
 *
 * Simulated's ExtraKinetics injection iterates the returned list and calls level.getBlockState(pos)
 * without checking isLoaded(pos), which forces synchronous chunk loads on chunk boundaries.
 * Create itself skips unloaded neighbors immediately afterward in findConnectedNeighbour.
 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.RotationPropagator", priority = 500, remap = false)
public abstract class CreateRotationPropagatorGuardMixin {
    @Inject(method = "getPotentialNeighbourLocations", at = @At("RETURN"), cancellable = true)
    private static void sableGuard$pruneUnloadedPotentialNeighbours(
        @org.spongepowered.asm.mixin.injection.Coerce net.minecraft.world.level.block.entity.BlockEntity be,
        CallbackInfoReturnable<List<BlockPos>> cir
    ) {
        if (be == null || !(be.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        List<BlockPos> locations = cir.getReturnValue();
        if (locations == null || locations.isEmpty()) {
            return;
        }

        ServerChunkCache chunkSource = serverLevel.getChunkSource();
        boolean anyUnloaded = false;
        for (int i = 0; i < locations.size(); i++) {
            BlockPos pos = locations.get(i);
            if (chunkSource.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                anyUnloaded = true;
                break;
            }
        }
        if (!anyUnloaded) {
            return;
        }

        try {
            Iterator<BlockPos> it = locations.iterator();
            while (it.hasNext()) {
                BlockPos pos = it.next();
                if (chunkSource.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                    it.remove();
                    AviationCounters.NEIGHBOURS_PRUNED.record();
                }
            }
        } catch (UnsupportedOperationException e) {
            List<BlockPos> filtered = new ArrayList<>(locations.size());
            for (int i = 0; i < locations.size(); i++) {
                BlockPos pos = locations.get(i);
                if (chunkSource.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) {
                    filtered.add(pos);
                } else {
                    AviationCounters.NEIGHBOURS_PRUNED.record();
                }
            }
            cir.setReturnValue(filtered);
        }
    }
}
