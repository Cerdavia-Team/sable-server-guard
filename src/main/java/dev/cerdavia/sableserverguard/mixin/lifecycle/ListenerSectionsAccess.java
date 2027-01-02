package dev.cerdavia.sableserverguard.mixin.lifecycle;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.GameEventListenerRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelChunk.class)
public interface ListenerSectionsAccess {
    @Accessor("gameEventListenerRegistrySections")
    Int2ObjectMap<GameEventListenerRegistry> sableguard$listenerSections();
}
