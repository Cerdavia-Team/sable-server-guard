package dev.cerdavia.sableserverguard.mixin.lifecycle;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.channels.FileChannel;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Strips hardcoded {@link StandardOpenOption#DSYNC} when Sable opens {@link SubLevelStorageFile}
 * channels so sub-level region saves use buffered OS page cache like vanilla {@code sync-chunk-writes=false},
 * eliminating 2-5 second main-thread storage stalls during periodic saves and sub-level unloads.
 */
@Mixin(value = SubLevelStorageFile.class, remap = false)
public abstract class SubLevelStorageFileNoDsyncMixin {
    @WrapOperation(
            method = "<init>(Ljava/nio/file/Path;Ljava/nio/file/Path;I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/nio/channels/FileChannel;open(Ljava/nio/file/Path;[Ljava/nio/file/OpenOption;)Ljava/nio/channels/FileChannel;"
            ),
            require = 1
    )
    private FileChannel sableGuard$stripHardcodedDsync(
            final Path path,
            final OpenOption[] options,
            final Operation<FileChannel> original
    ) {
        if (ConfigManager.get().isStripHardcodedDsyncActive() && options != null && options.length > 0) {
            int kept = 0;
            boolean hadDsync = false;
            for (final OpenOption opt : options) {
                if (opt == StandardOpenOption.DSYNC || opt == StandardOpenOption.SYNC) {
                    hadDsync = true;
                } else if (opt != null) {
                    kept++;
                }
            }
            if (hadDsync) {
                final OpenOption[] filtered = new OpenOption[kept];
                int idx = 0;
                for (final OpenOption opt : options) {
                    if (opt != null && opt != StandardOpenOption.DSYNC && opt != StandardOpenOption.SYNC) {
                        filtered[idx++] = opt;
                    }
                }
                GuardDiagnostics.recordDsyncStripped();
                return original.call(path, filtered);
            }
        }
        return original.call(path, options);
    }
}
