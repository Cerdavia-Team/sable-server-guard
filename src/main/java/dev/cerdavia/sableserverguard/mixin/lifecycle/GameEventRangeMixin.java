package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cerdavia.sableserverguard.SableServerGuard;
import dev.cerdavia.sableserverguard.lifecycle.EventScanGuard;
import net.minecraft.core.Holder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventDispatcher;
import net.minecraft.world.level.gameevent.GameEventListenerRegistry;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GameEventDispatcher.class, priority = 1100)
public abstract class GameEventRangeMixin {
    @Unique private long sableguard$rejected;

    // Run after Sable replaces the six section bounds. Cancelling this inner
    // post affects only this projection, not dispatch to the other sub-levels.
    @Inject(method = "post", at = @At(value = "NEW", target = "java/util/ArrayList"),
            order = 1100, cancellable = true, require = 1)
    private void sableguard$boundPost(Holder<GameEvent> event, Vec3 pos, GameEvent.Context context, CallbackInfo ci,
            @Local(ordinal = 1) int x0, @Local(ordinal = 2) int y0, @Local(ordinal = 3) int z0,
            @Local(ordinal = 4) int x1, @Local(ordinal = 5) int y1, @Local(ordinal = 6) int z1) {
        int radius = event.value().notificationRadius();
        if (EventScanGuard.valid(radius, x0, y0, z0, x1, y1, z1)) return;
        long count = ++sableguard$rejected;
        if ((count & (count - 1)) == 0) {
            SableServerGuard.LOGGER.warn("[EventScanGuard] rejected={} radius={} sections=({},{},{})..({},{},{})",
                    count, radius, x0, y0, z0, x1, y1, z1);
        }
        ci.cancel();
    }

    // The vanilla accessor creates a per-section registry even on a miss.
    // Only dispatch may skip absent tables. Registration still uses vanilla.
    @WrapOperation(method = "post", require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkAccess;getListenerRegistry(I)Lnet/minecraft/world/level/gameevent/GameEventListenerRegistry;"))
    private GameEventListenerRegistry sableguard$readOnly(ChunkAccess chunk, int section, Operation<GameEventListenerRegistry> original) {
        if (chunk.getClass() == LevelChunk.class) {
            var existing = ((ListenerSectionsAccess) chunk).sableguard$listenerSections().get(section);
            return existing != null ? existing : GameEventListenerRegistry.NOOP;
        }
        return original.call(chunk, section);
    }
}
