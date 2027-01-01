package dev.cerdavia.sableserverguard.mixin.lifecycle;

import dev.cerdavia.sableserverguard.lifecycle.SlotOwners;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Slots belong to an open file, not a chunk. Drop the cache with that file. */
@Mixin(value = SubLevelStorageFile.class, remap = false)
public abstract class SlotOwnersMixin implements SlotOwners {
    @Shadow public abstract CompoundTag read(int index) throws IOException;
    @Shadow @org.spongepowered.asm.mixin.Final protected java.util.BitSet usedIndices;

    @Override public int sableGuard$nextUsed(int start) { return usedIndices.nextSetBit(start); }
    @Override public int sableGuard$nextFree(int start) { return usedIndices.nextClearBit(start); }
    @Unique private final Map<Integer, UUID> sableGuard$owners = new HashMap<>();

    @Override
    public UUID sableGuard$owner(int index) throws IOException {
        UUID owner = sableGuard$owners.get(index);
        if (owner != null) return owner;
        CompoundTag tag = read(index);
        return tag != null && tag.hasUUID("uuid") ? tag.getUUID("uuid") : null;
    }

    @Inject(method = "read(I)Lnet/minecraft/nbt/CompoundTag;", at = @At("RETURN"), require = 1)
    private void sableGuard$rememberRead(int index, CallbackInfoReturnable<CompoundTag> result) {
        sableGuard$remember(index, result.getReturnValue());
    }

    // Invalidate before I/O, including clears and exceptions. Never cache an attempted write.
    @Inject(method = "write(ILnet/minecraft/nbt/CompoundTag;)V", at = @At("HEAD"), require = 1)
    private void sableGuard$invalidate(int index, CompoundTag tag, CallbackInfo ci) {
        sableGuard$owners.remove(index);
    }

    @Inject(method = "write(ILnet/minecraft/nbt/CompoundTag;)V", at = @At("RETURN"), require = 1)
    private void sableGuard$rememberWrite(int index, CompoundTag tag, CallbackInfo ci) {
        sableGuard$remember(index, tag);
    }

    @Unique
    private void sableGuard$remember(int index, CompoundTag tag) {
        if (tag != null && tag.hasUUID("uuid")) sableGuard$owners.put(index, tag.getUUID("uuid"));
        else sableGuard$owners.remove(index);
    }
}
