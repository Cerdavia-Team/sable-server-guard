package dev.cerdavia.sableserverguard.mixin.aviation;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Simulated 1.3.0 compares false to the current heat flag on every tick.
 * Feed the existing branch a transition flag, retaining its own rotation update. */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.portable_engine.PortableEngineBlockEntity", remap = false)
public abstract class SimulatedPortableEngineMixin {
    @Shadow private boolean superHeated;
    @Shadow private int burnTime;
    @Unique private boolean sableGuard$wasHot;

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void sableGuard$captureHeat(CallbackInfo ci) {
        sableGuard$wasHot = superHeated;
    }

    @ModifyExpressionValue(method = "tick()V", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD,
            target = "Ldev/simulated_team/simulated/content/blocks/portable_engine/PortableEngineBlockEntity;superHeated:Z"),
            require = 1, allow = 1)
    private boolean sableGuard$heatChanged(boolean hot) {
        if (hot && sableGuard$wasHot) AviationCounters.ENGINE_SKIPS.record();
        return hot != sableGuard$wasHot && (hot || burnTime > 0);
    }
}
