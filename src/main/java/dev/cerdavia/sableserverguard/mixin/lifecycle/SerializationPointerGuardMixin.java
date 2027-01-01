package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.lifecycle.SlotOwners;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mixin(value = SubLevelHoldingChunkMap.class, remap = false)
public abstract class SerializationPointerGuardMixin {
    @Shadow @Final private SubLevelStorage storage;
    @Unique private final Map<GlobalSavedSubLevelPointer, UUID> sableGuard$deletes = new HashMap<>();

    @Unique
    private boolean sableGuard$owns(GlobalSavedSubLevelPointer pointer, UUID expected) {
        if (expected == null || pointer == null) return false;
        try {
            var file = ((StorageAccess) storage).sableGuard$file(pointer.chunkPos(), pointer.storageIndex());
            UUID owner = ((SlotOwners) file).sableGuard$owner(pointer.subLevelIndex());
            if (expected.equals(owner)) return true;
            GuardDiagnostics.warnLimited("slot-owner:" + expected,
                    "Rejected stale Sable pointer {} for {}, stored UUID {}", pointer, expected, owner);
        } catch (IOException | RuntimeException ex) {
            GuardDiagnostics.warnLimited("slot-read:" + expected,
                    "Unable to verify Sable pointer {} for {}, refusing mutation: {}", pointer, expected, ex.toString());
        }
        return false;
    }

    // Null delegates both allocation and index insertion to Sable. Never unlink the foreign record.
    @WrapOperation(method = "moveAndSaveSubLevel(Ldev/ryanhcode/sable/sublevel/ServerSubLevel;Lnet/minecraft/world/level/ChunkPos;Ljava/util/List;)V",
            at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/ServerSubLevel;getLastSerializationPointer()Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;", ordinal = 0), require = 1)
    private GlobalSavedSubLevelPointer sableGuard$active(ServerSubLevel body, Operation<GlobalSavedSubLevelPointer> original) {
        var pointer = original.call(body);
        return sableGuard$owns(pointer, body.getUniqueId()) ? pointer : null;
    }

    @WrapOperation(method = "saveAll", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/sublevel/storage/HoldingSubLevel;pointer()Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;"), require = 1)
    private GlobalSavedSubLevelPointer sableGuard$held(HoldingSubLevel held, Operation<GlobalSavedSubLevelPointer> original) {
        var pointer = original.call(held);
        return sableGuard$owns(pointer, held.data().uuid()) ? pointer : null;
    }

    @WrapOperation(method = "queueDeletion", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/sublevel/ServerSubLevel;getLastSerializationPointer()Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;"), require = 1)
    private GlobalSavedSubLevelPointer sableGuard$queue(ServerSubLevel body, Operation<GlobalSavedSubLevelPointer> original) {
        var pointer = original.call(body);
        if (!sableGuard$owns(pointer, body.getUniqueId())) return null;
        sableGuard$deletes.put(pointer, body.getUniqueId());
        return pointer;
    }

    @WrapOperation(method = "saveAll", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/sublevel/storage/serialization/SubLevelStorage;attemptSaveSubLevel(Ldev/ryanhcode/sable/sublevel/storage/holding/GlobalSavedSubLevelPointer;Ldev/ryanhcode/sable/sublevel/storage/serialization/SubLevelData;)V",
            ordinal = 0), require = 1)
    private void sableGuard$commitDeletion(SubLevelStorage target, GlobalSavedSubLevelPointer pointer,
                                           SubLevelData data, Operation<Void> original) {
        if (data != null || sableGuard$owns(pointer, sableGuard$deletes.remove(pointer))) {
            original.call(target, pointer, data);
        }
    }
}
