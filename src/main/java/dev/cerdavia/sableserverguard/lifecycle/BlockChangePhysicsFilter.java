package dev.cerdavia.sableserverguard.lifecycle;

import dev.ryanhcode.sable.api.block.BlockWithSubLevelCollisionCallback;
import dev.ryanhcode.sable.api.physics.collider.SableCollisionContext;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Determines whether a same-block state transition (e.g., furnace {@code LIT}, leaf {@code DISTANCE},
 * redstone lamp, conveyor/belt visual state) has identical Sable voxel physics semantics and can
 * safely bypass 7x {@code VoxelNeighborhoodState} + 7x {@code Rapier3D.changeBlock} JNI updates.
 */
public final class BlockChangePhysicsFilter {
    private static final ThreadLocal<SingleStateGetter> ISOLATED_GETTER =
            ThreadLocal.withInitial(SingleStateGetter::new);

    private BlockChangePhysicsFilter() {
    }

    public static boolean isSameBlockPhysicallyEquivalent(
            final Level level,
            final BlockPos pos,
            final BlockState oldState,
            final BlockState newState
    ) {
        if (oldState == newState) {
            return true;
        }
        if (oldState == null || newState == null || oldState.getBlock() != newState.getBlock()) {
            return false;
        }
        if (VoxelNeighborhoodState.isLiquid(oldState) != VoxelNeighborhoodState.isLiquid(newState)) {
            return false;
        }
        if (BlockWithSubLevelCollisionCallback.hasCallback(oldState)
                != BlockWithSubLevelCollisionCallback.hasCallback(newState)) {
            return false;
        }
        if (VoxelNeighborhoodState.isSolid(level, pos, oldState)
                != VoxelNeighborhoodState.isSolid(level, pos, newState)) {
            return false;
        }
        if (VoxelNeighborhoodState.isFullBlock(level, pos, oldState)
                != VoxelNeighborhoodState.isFullBlock(level, pos, newState)) {
            return false;
        }
        if (Double.compare(
                PhysicsBlockPropertyHelper.getFriction(oldState),
                PhysicsBlockPropertyHelper.getFriction(newState)) != 0
                || Double.compare(
                PhysicsBlockPropertyHelper.getRestitution(oldState),
                PhysicsBlockPropertyHelper.getRestitution(newState)) != 0
                || Double.compare(
                PhysicsBlockPropertyHelper.getVolume(oldState),
                PhysicsBlockPropertyHelper.getVolume(newState)) != 0) {
            return false;
        }
        final SingleStateGetter getter = ISOLATED_GETTER.get();
        final VoxelShape oldShape;
        final VoxelShape newShape;
        try {
            getter.state = oldState;
            oldShape = oldState.getCollisionShape(getter, BlockPos.ZERO, SableCollisionContext.get());
            getter.state = newState;
            newShape = newState.getCollisionShape(getter, BlockPos.ZERO, SableCollisionContext.get());
        } finally {
            getter.state = Blocks.AIR.defaultBlockState();
        }
        return oldShape == newShape;
    }

    private static final class SingleStateGetter implements BlockGetter {
        BlockState state = Blocks.AIR.defaultBlockState();

        @Override
        @Nullable
        public BlockEntity getBlockEntity(final BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(final BlockPos pos) {
            return BlockPos.ZERO.equals(pos) ? this.state : Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(final BlockPos pos) {
            return BlockPos.ZERO.equals(pos) ? this.state.getFluidState() : Fluids.EMPTY.defaultFluidState();
        }

        @Override
        public int getHeight() {
            return 256;
        }

        @Override
        public int getMinBuildHeight() {
            return 0;
        }
    }
}
