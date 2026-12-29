package dev.cerdavia.sableserverguard.mixin.aviation;

import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Pseudo;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;

/**
 * Guards Simulated 1.3.0 {@code RedstoneMagnetBlockEntity.spawnParticles()} on dedicated servers:
 * upstream runs O(nearby_magnets) RK4 magnetic-field matrix integration on the server thread
 * unconditionally to spawn purely cosmetic particles with no player distance check and no emitter cap.
 *
 * <p>Skips spawning new emitters when:
 * <ul>
 *   <li>At least 2 emitters are already active on this magnet, OR</li>
 *   <li>For main-world magnets ({@code latestSubLevel == null}), no alive player is within 32 blocks
 *       (vanilla particle packet visibility range), cached for 20–27 ticks.</li>
 * </ul>
 * Magnetic physics / force pairs are completely untouched.</p>
 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.redstone_magnet.RedstoneMagnetBlockEntity", remap = false)
public abstract class SimulatedRedstoneMagnetParticleGuardMixin extends BlockEntity {
    @Unique
    private static final int MAX_ACTIVE_EMITTERS = 2;

    @Unique
    private static final double PARTICLE_VISIBILITY_RANGE = 32.0;

    @Shadow
    @Final
    private HashSet<?> particleEmitters;

    @Shadow
    public SubLevel latestSubLevel;

    @Shadow
    protected int signalStrength;

    @Unique
    private boolean sableGuard$cachedPlayerNearby;

    @Unique
    private long sableGuard$nextPlayerCheckGameTime = Long.MIN_VALUE;

    protected SimulatedRedstoneMagnetParticleGuardMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "spawnParticles()V", at = @At("HEAD"), cancellable = true)
    private void sableGuard$guardServerMagnetParticles(CallbackInfo ci) {
        if (!(this.level instanceof ServerLevel sl) || this.signalStrength <= 0) {
            return;
        }
        if (this.particleEmitters != null && this.particleEmitters.size() >= MAX_ACTIVE_EMITTERS) {
            AviationCounters.MAGNET_SKIPS.record();
            ci.cancel();
            return;
        }
        // Only apply main-world coordinate distance culling when not inside a Sable SubLevel plot.
        if (this.latestSubLevel == null) {
            long gt = sl.getGameTime();
            if (gt >= this.sableGuard$nextPlayerCheckGameTime) {
                this.sableGuard$nextPlayerCheckGameTime = gt + 20L + (this.worldPosition.hashCode() & 7);
                this.sableGuard$cachedPlayerNearby = sl.hasNearbyAlivePlayer(
                    this.worldPosition.getX() + 0.5,
                    this.worldPosition.getY() + 0.5,
                    this.worldPosition.getZ() + 0.5,
                    PARTICLE_VISIBILITY_RANGE
                );
            }
            if (!this.sableGuard$cachedPlayerNearby) {
                AviationCounters.MAGNET_SKIPS.record();
                ci.cancel();
            }
        }
    }
}
