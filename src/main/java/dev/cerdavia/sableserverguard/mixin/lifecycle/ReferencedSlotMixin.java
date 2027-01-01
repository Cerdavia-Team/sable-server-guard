package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cerdavia.sableserverguard.lifecycle.SlotOwners;
import dev.ryanhcode.sable.sublevel.storage.holding.SavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelRegionFile;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/** A vacant body slot may still be addressed by another holding chunk.
 * Reserve all persisted references until their index has actually been rewritten.
 */
@Mixin(value = SubLevelStorage.class, remap = false)
public abstract class ReferencedSlotMixin {
    @Shadow private SubLevelRegionFile getRegionFile(ChunkPos pos) throws IOException {
        throw new AssertionError();
    }

    @Unique private final Map<Long, BitSet> sableGuard$references = new HashMap<>();

    @Inject(method = {"attemptSaveHoldingChunk", "attemptRemoveHoldingChunk", "flush"}, at = @At("HEAD"), require = 2)
    private void sableGuard$indexChanged(CallbackInfo ci) {
        sableGuard$references.clear();
    }

    @WrapOperation(method = "attemptSaveSubLevel(Lnet/minecraft/world/level/ChunkPos;Ldev/ryanhcode/sable/sublevel/storage/serialization/SubLevelData;)Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;",
            at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/storage/region/SubLevelStorageFile;findFreeIndex()I"), require = 1)
    private int sableGuard$skipReferenced(SubLevelStorageFile file, Operation<Integer> original,
                                          ChunkPos chunk, SubLevelData data,
                                          @Local(ordinal = 0) int storageIndex) throws IOException {
        int candidate = original.call(file);
        if (candidate < 0 || candidate >= file.getTotalIndexCapacity()) return candidate;
        long key = SectionPos.asLong(chunk.getRegionX(), storageIndex, chunk.getRegionZ());
        BitSet reserved = sableGuard$references.get(key);
        if (reserved == null) {
            reserved = new BitSet();
            SubLevelRegionFile region = getRegionFile(chunk);
            SlotOwners index = (SlotOwners) region;
            for (int i = index.sableGuard$nextUsed(0); i >= 0; i = index.sableGuard$nextUsed(i + 1)) {
                var tag = region.read(i);
                if (tag == null || !tag.contains("pointers", 11)) {
                    throw new IOException("Unreadable Sable holding index at " + chunk + " entry " + i);
                }
                for (int raw : tag.getIntArray("pointers")) {
                    var pointer = SavedSubLevelPointer.unpack(raw);
                    if (pointer.storageIndex() == storageIndex && pointer.subLevelIndex() >= 0) {
                        reserved.set(pointer.subLevelIndex());
                    }
                }
            }
            sableGuard$references.put(key, reserved);
        }
        while (reserved.get(candidate)) candidate = ((SlotOwners) file).sableGuard$nextFree(candidate + 1);
        return candidate;
    }
}
