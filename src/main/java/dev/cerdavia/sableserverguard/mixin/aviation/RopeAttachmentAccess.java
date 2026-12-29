package dev.cerdavia.sableserverguard.mixin.aviation;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.rope.strand.server.RopeAttachment", remap = false)
public interface RopeAttachmentAccess {
    @Accessor("subLevelID") UUID sableGuard$subLevelId();
    @Accessor("blockAttachment") BlockPos sableGuard$blockPos();
}
