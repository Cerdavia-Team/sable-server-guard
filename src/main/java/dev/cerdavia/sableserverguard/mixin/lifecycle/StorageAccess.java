package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.io.IOException;

@Mixin(value = SubLevelStorage.class, remap = false)
public interface StorageAccess {
    @Invoker("getRegionStorageFile")
    SubLevelStorageFile sableGuard$file(ChunkPos chunk, int storageIndex) throws IOException;
}
