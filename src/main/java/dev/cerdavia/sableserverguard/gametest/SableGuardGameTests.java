package dev.cerdavia.sableserverguard.gametest;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import dev.ryanhcode.sable.api.physics.force.ForceTotal;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.cerdavia.sableserverguard.SableGuardMixinPlugin;
import dev.cerdavia.sableserverguard.access.VoidFrozenSubLevelAccess;
import dev.cerdavia.sableserverguard.SableServerGuard;
import dev.cerdavia.sableserverguard.config.ConfigManager;
import dev.cerdavia.sableserverguard.config.SableGuardConfig;
import dev.cerdavia.sableserverguard.diagnostics.GuardDiagnostics;
import dev.cerdavia.sableserverguard.entity.AreaEffectCloudGuard;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * Isolated NeoForge GameTests (excluded from production release JAR in build.gradle).
 */
@GameTestHolder(SableServerGuard.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SableGuardGameTests {

    @GameTest(template = "empty", batch = "event_dispatch", timeoutTicks = 140)
    public static void noEmptyRegistriesAndLiveFlapListener(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 3, 2));
        var chunk = level.getChunkAt(pos);
        var tables = ((dev.cerdavia.sableserverguard.mixin.lifecycle.ListenerSectionsAccess) chunk)
                .sableguard$listenerSections();
        var before = new java.util.HashSet<>(tables.keySet());
        var event = net.minecraft.world.level.gameevent.GameEvent.FLAP;
        var ctx = net.minecraft.world.level.gameevent.GameEvent.Context.of((net.minecraft.world.entity.Entity)null);
        for (int i = 0; i < 512; i++) {
            level.gameEvent(event, pos.above((i % 32) * 16), ctx);
        }
        if (!before.equals(tables.keySet())) { helper.fail("Probe allocated empty tables"); return; }
        int[] heard = {0};
        var listener = new net.minecraft.world.level.gameevent.GameEventListener() {
            public net.minecraft.world.level.gameevent.PositionSource getListenerSource() {
                return new net.minecraft.world.level.gameevent.BlockPositionSource(pos);
            }
            public int getListenerRadius() { return 16; }
            public boolean handleGameEvent(ServerLevel world,
                    net.minecraft.core.Holder<net.minecraft.world.level.gameevent.GameEvent> type,
                    net.minecraft.world.level.gameevent.GameEvent.Context source, net.minecraft.world.phys.Vec3 point) {
                if (type == event) heard[0]++;
                return true;
            }
        };
        var table = chunk.getListenerRegistry(net.minecraft.core.SectionPos.blockToSectionCoord(pos.getY()));
        table.register(listener);
        try {
            level.gameEvent(event, pos, ctx);
        } finally {
            table.unregister(listener);
        }
        level.gameEvent(event, pos, ctx);
        if (heard[0] != 1) { helper.fail("Listener must receive exactly one event"); return; }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "projected_flap", timeoutTicks = 140)
    public static void boundedShipFlapDispatch(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var container = SubLevelContainer.getContainer(level);
        BlockPos origin = helper.absolutePos(new BlockPos(1, 2, 1));
        for (int i = 0; i < 4; i++) {
            level.setBlockAndUpdate(origin, Blocks.STONE.defaultBlockState());
            var body = assemble(level, origin, List.of(origin));
            try {
                var ctx = net.minecraft.world.level.gameevent.GameEvent.Context.of((net.minecraft.world.entity.Entity)null);
                for (int j = 0; j < 64; j++)
                    level.gameEvent(net.minecraft.world.level.gameevent.GameEvent.FLAP, origin, ctx);
            } finally {
                container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
            }
        }
        helper.succeed();
    }
    private SableGuardGameTests() {
    }

    @GameTest(template = "empty", batch = "slot_reservation", timeoutTicks = 120)
    public static void danglingIndexNeverClaimsFreshShip(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        final ServerSubLevel body = assemble(level, source, List.of(source));
        var data = dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer.toData(body, List.of());
        var origin = new net.minecraft.world.level.ChunkPos(-1, -1);
        var target = new net.minecraft.world.level.ChunkPos(-29, -2);
        var holder = new dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk(origin);
        var stale = new dev.ryanhcode.sable.sublevel.storage.holding.SavedSubLevelPointer((short) 0, (short) 0);
        holder.getSubLevelPointers().add(stale);
        try (var storage = new dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage(
                java.nio.file.Files.createTempDirectory("sable-slot-check"))) {
            storage.attemptSaveHoldingChunk(origin, holder);
            var pointer = storage.attemptSaveSubLevel(target, data);
            if (pointer == null || pointer.subLevelIndex() != 1) {
                helper.fail("Allocator gave a new body to a stale holding chunk");
                return;
            }
            var otherRegion = storage.attemptSaveSubLevel(new net.minecraft.world.level.ChunkPos(0, 0), data);
            if (otherRegion == null || otherRegion.subLevelIndex() != 0) {
                helper.fail("Reservation crossed region boundaries");
                return;
            }
            holder.getSubLevelPointers().clear();
            storage.attemptSaveHoldingChunk(origin, holder);
            var reused = storage.attemptSaveSubLevel(target, data);
            if (reused == null || reused.subLevelIndex() != 0) {
                helper.fail("Cleared reference remained reserved");
                return;
            }
        } catch (java.io.IOException error) {
            helper.fail(error.toString());
            return;
        }
        container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "slot_pending", timeoutTicks = 120)
    public static void queuedClearChecksSlotAgain(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final var map = container.getHoldingChunkMap();
        final BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        final ServerSubLevel body = assemble(level, source, List.of(source));
        map.saveAll();
        final var slot = body.getLastSerializationPointer();
        final var replacement = map.getStorage().attemptLoadSubLevel(slot.chunkPos(), slot.local());
        container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        container.processSubLevelRemovals();
        UUID other = UUID.randomUUID();
        replacement.fullTag().putUUID("uuid", other);
        map.getStorage().attemptSaveSubLevel(slot, replacement);
        map.saveAll();
        final var stored = map.getStorage().attemptLoadSubLevel(slot.chunkPos(), slot.local());
        if (stored == null || !other.equals(stored.uuid())) {
            helper.fail("Queued clear removed a reused slot");
            return;
        }
        map.getStorage().attemptSaveSubLevel(slot, null);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "slot_held", timeoutTicks = 120)
    public static void heldMovePreservesForeignSlot(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final var map = container.getHoldingChunkMap();
        final BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        final ServerSubLevel body = assemble(level, source, List.of(source));
        map.saveAll();
        final var slot = body.getLastSerializationPointer();
        final var data = map.getStorage().attemptLoadSubLevel(slot.chunkPos(), slot.local());
        final UUID other = UUID.randomUUID();
        data.fullTag().putUUID("uuid", other);
        map.getStorage().attemptSaveSubLevel(slot, data);
        final var destination = new net.minecraft.world.level.ChunkPos(slot.chunkPos().x + 45, slot.chunkPos().z);
        map.moveToUnloaded(body, destination);
        container.processSubLevelRemovals();
        final var held = map.getHoldingSubLevel(body.getUniqueId());
        if (held == null) {
            helper.fail("Test body was not held");
            return;
        }
        // collectReadySubLevels uses world bounds, not the holder key. Keep this fixture unloaded.
        int x = destination.getMinBlockX(), z = destination.getMinBlockZ();
        held.data().bounds().set(x, 60, z, x + 1, 61, z + 1);
        map.saveAll();
        final var original = map.getStorage().attemptLoadSubLevel(slot.chunkPos(), slot.local());
        final var moved = held.pointer();
        if (original == null || !other.equals(original.uuid()) || moved == null || !destination.equals(moved.chunkPos())
                || !body.getUniqueId().equals(map.getStorage().attemptLoadSubLevel(destination, moved.local()).uuid())) {
            helper.fail("Held transfer corrupted another slot or lost the moved body");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "slot_guard", timeoutTicks = 120)
    public static void staleSlotDoesNotOverwriteAnotherShip(final GameTestHelper helper) {
        verifySlotOwnership(helper, false);
    }

    @GameTest(template = "empty", batch = "slot_deletion", timeoutTicks = 120)
    public static void staleSlotDoesNotDeleteAnotherShip(final GameTestHelper helper) {
        verifySlotOwnership(helper, true);
    }

    private static void verifySlotOwnership(final GameTestHelper helper, final boolean delete) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final var map = container.getHoldingChunkMap();
        final BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        final ServerSubLevel first = assemble(level, source, List.of(source));
        map.saveAll();
        final var slot = first.getLastSerializationPointer();
        if (slot == null) {
            helper.fail("Missing initial serialization pointer");
            return;
        }
        final BlockPos next = source.offset((source.getX() & 15) > 7 ? -3 : 3, 0, 0);
        level.setBlockAndUpdate(next, Blocks.GOLD_BLOCK.defaultBlockState());
        final ServerSubLevel second = assemble(level, next, List.of(next));
        second.setLastSerializationPointer(slot);
        if (delete) {
            container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
        }
        map.saveAll();
        final var firstRecord = map.getStorage().attemptLoadSubLevel(slot.chunkPos(), slot.local());
        final var holder = map.getStorage().attemptLoadHoldingChunk(slot.chunkPos());
        if (firstRecord == null || !firstRecord.uuid().equals(first.getUniqueId())
                || holder == null || !holder.getSubLevelPointers().contains(slot.local())) {
            helper.fail("Stale pointer overwrote or unlinked the first ship");
            return;
        }
        if (!delete) {
            final var saved = second.getLastSerializationPointer();
            if (saved == null || saved.equals(slot)
                    || !map.getStorage().attemptLoadSubLevel(saved.chunkPos(), saved.local()).uuid().equals(second.getUniqueId())) {
                helper.fail("Stale pointer did not receive a separate slot");
                return;
            }
            container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
        }
        container.removeSubLevel(first, SubLevelRemovalReason.REMOVED);
        map.saveAll();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 160)
    public static void normalTickSaveAndIdempotentRemoval(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());

        final ServerSubLevel subLevel = assemble(level, source, List.of(source));
        final UUID uuid = subLevel.getUniqueId();
        final int localX = subLevel.getPlot().plotPos.x - container.getOrigin().x;
        final int localZ = subLevel.getPlot().plotPos.z - container.getOrigin().y;

        helper.runAfterDelay(20, () -> {
            if (subLevel.isRemoved() || container.getSubLevel(uuid) != subLevel) {
                helper.fail("Live SubLevel disappeared during normal ticks");
                return;
            }

            container.getHoldingChunkMap().saveAll();
            container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            container.removeSubLevel(localX, localZ, SubLevelRemovalReason.REMOVED);

            helper.runAfterDelay(20, () -> {
                container.getHoldingChunkMap().saveAll();
                if (container.getSubLevel(uuid) != null || container.getAllSubLevels().contains(subLevel)) {
                    helper.fail("Removed SubLevel remained registered");
                    return;
                }
                helper.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    public static void staleReferenceCannotRemoveReusedPlot(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos firstSource = helper.absolutePos(new BlockPos(1, 2, 1));
        final BlockPos secondSource = helper.absolutePos(new BlockPos(3, 2, 1));
        level.setBlockAndUpdate(firstSource, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(secondSource, Blocks.DEEPSLATE.defaultBlockState());

        final ServerSubLevel first = assemble(level, firstSource, List.of(firstSource));
        final int firstPlotX = first.getPlot().plotPos.x;
        final int firstPlotZ = first.getPlot().plotPos.z;
        container.removeSubLevel(first, SubLevelRemovalReason.REMOVED);

        final ServerSubLevel second = assemble(level, secondSource, List.of(secondSource));
        if (second.getPlot().plotPos.x != firstPlotX || second.getPlot().plotPos.z != firstPlotZ) {
            container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
            helper.fail("Second SubLevel did not reuse freed plot slot");
            return;
        }

        container.removeSubLevel(first, SubLevelRemovalReason.REMOVED);
        if (second.isRemoved() || container.getSubLevel(second.getUniqueId()) != second) {
            helper.fail("Stale SubLevel reference removed the newer occupant of the reused plot");
            return;
        }

        container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    public static void adjacentMarkedRemovalsAreNeverSkipped(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos p1 = helper.absolutePos(new BlockPos(1, 2, 1));
        final BlockPos p2 = helper.absolutePos(new BlockPos(3, 2, 1));
        level.setBlockAndUpdate(p1, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(p2, Blocks.STONE.defaultBlockState());

        final ServerSubLevel first = assemble(level, p1, List.of(p1));
        final ServerSubLevel second = assemble(level, p2, List.of(p2));
        first.markRemoved();
        second.markRemoved();
        container.processSubLevelRemovals();

        if (container.getSubLevel(first.getUniqueId()) != null || container.getSubLevel(second.getUniqueId()) != null) {
            helper.fail("Adjacent marked SubLevel was skipped during processSubLevelRemovals");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    public static void saveDrainsMarkedRemovalBeforeSerialization(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());

        final ServerSubLevel sub = assemble(level, source, List.of(source));
        final UUID uuid = sub.getUniqueId();
        sub.markRemoved();
        container.getHoldingChunkMap().saveAll();

        if (container.getSubLevel(uuid) != null || container.getAllSubLevels().contains(sub)) {
            helper.fail("saveAll retained a marked-removed SubLevel");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "item_isolation", timeoutTicks = 160)
    public static void itemEntityBypassesSableAndRetainsVanillaBehavior(final GameTestHelper helper) {
        ConfigManager.overrideForTests(withBypassCounters(true, false));
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final BlockPos hopperPos = helper.absolutePos(new BlockPos(2, 1, 2));
        level.setBlockAndUpdate(hopperPos, Blocks.HOPPER.defaultBlockState());

        final Vec3 spawnPos = Vec3.atCenterOf(hopperPos.above());
        final ItemEntity item = new ItemEntity(
                level,
                spawnPos.x,
                spawnPos.y,
                spawnPos.z,
                new ItemStack(Items.DIAMOND)
        );
        item.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(item);

        helper.runAfterDelay(50, () -> {
            final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();
            if (snap.entityCollisionBypasses() == 0 || snap.subLevelBlockCollisionBypasses() == 0) {
                helper.fail("Expected ItemEntity bypasses to trigger, got " + snap);
                return;
            }
            if (Sable.HELPER.getTrackingSubLevel(item) != null) {
                helper.fail("ItemEntity established Sable tracking");
                return;
            }
            if (!(level.getBlockEntity(hopperPos) instanceof final HopperBlockEntity hopper)) {
                helper.fail("Hopper block entity missing at " + hopperPos);
                return;
            }
            boolean collected = false;
            for (int i = 0; i < hopper.getContainerSize(); i++) {
                if (hopper.getItem(i).is(Items.DIAMOND)) {
                    collected = true;
                    break;
                }
            }
            if (!collected) {
                helper.fail("Hopper failed to collect falling ItemEntity: itemRemoved=" + item.isRemoved()
                        + ", itemPos=" + item.position()
                        + ", hopperPos=" + hopperPos
                        + ", bypasses=" + snap);
                return;
            }
            helper.succeed();
        });
    }

    @GameTest(template = "empty", batch = "item_merge", timeoutTicks = 200)
    public static void itemEntitiesStillMergeNormally(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final BlockPos floor = helper.absolutePos(new BlockPos(2, 1, 2));
        level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        final Vec3 pos = Vec3.atCenterOf(floor.above());

        final ItemEntity first = new ItemEntity(level, pos.x, pos.y, pos.z, new ItemStack(Items.IRON_INGOT));
        final ItemEntity second = new ItemEntity(level, pos.x + 0.1, pos.y, pos.z + 0.1, new ItemStack(Items.IRON_INGOT));
        first.setDeltaMovement(Vec3.ZERO);
        second.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(first);
        level.addFreshEntity(second);

        helper.runAfterDelay(120, () -> {
            final int live = (first.isRemoved() ? 0 : 1) + (second.isRemoved() ? 0 : 1);
            final int count = (first.isRemoved() ? 0 : first.getItem().getCount())
                    + (second.isRemoved() ? 0 : second.getItem().getCount());
            if (live != 1 || count != 2) {
                helper.fail("Items did not merge cleanly: live=" + live + ", count=" + count);
                return;
            }
            if (!first.isRemoved()) first.discard();
            if (!second.isRemoved()) second.discard();
            helper.succeed();
        });
    }

    @GameTest(template = "empty", batch = "collision_guard", timeoutTicks = 120)
    public static void highSpeedPrimedTntSweepIsPrunedAndFast(final GameTestHelper helper) {
        ConfigManager.overrideForTests(withBypassCounters(true, false));
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos shipPos = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(shipPos, Blocks.STONE.defaultBlockState());

        final ServerSubLevel tinySubLevel = assemble(level, shipPos, List.of(shipPos));
        tinySubLevel.updateBoundingBox();
        tinySubLevel.forceUpdateGlobalBounds();
        final int chunksBefore = tinySubLevel.getPlot().getLoadedChunks().size();
        final var shipBounds = tinySubLevel.boundingBox();
        final double centerX = (shipBounds.minX() + shipBounds.maxX()) * 0.5D;
        final double centerY = (shipBounds.minY() + shipBounds.maxY()) * 0.5D;
        final double centerZ = (shipBounds.minZ() + shipBounds.maxZ()) * 0.5D;

        // Spawn a PrimedTnt 40 blocks away with a 90-block/tick sweep (< 128 speed cap) so it enters
        // SubLevelEntityCollision's full 10-substep x 4-iter loop across empty space around the 1x1x1 plot.
        final PrimedTnt tnt = new PrimedTnt(level, centerX - 40.0, centerY + 3.0, centerZ, null);
        tnt.setFuse(200);
        final long startNanos = System.nanoTime();
        final SubLevelEntityCollision.CollisionInfo info = SubLevelEntityCollision.collide(
                tnt,
                new Vec3(90.0, -6.0, 20.0),
                Vec3.ZERO,
                new LevelReusedVectors()
        );
        final long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
        final int chunksAfter = tinySubLevel.getPlot().getLoadedChunks().size();
        final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();

        container.removeSubLevel(tinySubLevel, SubLevelRemovalReason.REMOVED);
        ConfigManager.overrideForTests(SableGuardConfig.defaults());

        if (info == null || info.motion == null) {
            helper.fail("Expected non-null CollisionInfo from pruned sweep");
            return;
        }
        if (elapsedMs > 500L) {
            helper.fail("High-speed TNT sweep took too long (" + elapsedMs + "ms); pruning did not stop empty scan");
            return;
        }
        if (chunksAfter != chunksBefore) {
            helper.fail("Pruned sweep loaded extra plot chunks: before=" + chunksBefore + ", after=" + chunksAfter);
            return;
        }
        if (snap.collisionPlotPrunes() == 0L) {
            helper.fail("Expected collisionPlotPrunes > 0 for huge swept AABB near 1x1x1 SubLevel, got " + snap);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "collision_guard", timeoutTicks = 120)
    public static void nonFiniteExtremeSpeedAndTntToggleAreGuarded(final GameTestHelper helper) {
        ConfigManager.overrideForTests(withBypassCounters(true, false));
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        final PrimedTnt tnt = new PrimedTnt(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, null);
        tnt.setFuse(200);
        final LevelReusedVectors sink = new LevelReusedVectors();

        final SubLevelEntityCollision.CollisionInfo nanInfo = SubLevelEntityCollision.collide(
                tnt,
                new Vec3(Double.NaN, 0.0, 0.0),
                Vec3.ZERO,
                sink
        );
        if (nanInfo == null || nanInfo.motion == null
                || !Double.isFinite(nanInfo.motion.x)
                || !Double.isFinite(nanInfo.motion.y)
                || !Double.isFinite(nanInfo.motion.z)) {
            ConfigManager.overrideForTests(SableGuardConfig.defaults());
            helper.fail("NaN motion was not sanitized at collide HEAD: " + (nanInfo == null ? "null" : nanInfo.motion));
            return;
        }

        final SubLevelEntityCollision.CollisionInfo speedInfo = SubLevelEntityCollision.collide(
                tnt,
                new Vec3(250.0, 0.0, 0.0),
                Vec3.ZERO,
                sink
        );
        if (speedInfo == null || speedInfo.motion == null || speedInfo.motion.x != 250.0) {
            ConfigManager.overrideForTests(SableGuardConfig.defaults());
            helper.fail("Speed-capped motion did not return clean bypass info");
            return;
        }

        // Verify hot-reloadable emergency PrimedTnt toggle
        ConfigManager.overrideForTests(withBypassCounters(true, true));
        SubLevelEntityCollision.collide(tnt, new Vec3(0.0, -0.2, 0.0), Vec3.ZERO, sink);

        final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();
        ConfigManager.overrideForTests(SableGuardConfig.defaults());

        if (snap.collisionNonFiniteTrips() != 1L
                || snap.collisionSpeedLimitTrips() != 1L
                || snap.collisionTntBypasses() != 1L) {
            helper.fail("Unexpected collision guard counters: " + snap);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "collision_guard", timeoutTicks = 120)
    public static void normalPrimedTntStillCollidesWithSubLevelDeck(final GameTestHelper helper) {
        ConfigManager.overrideForTests(withBypassCounters(true, false));
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos center = helper.absolutePos(new BlockPos(2, 2, 2));
        final List<BlockPos> deck = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                final BlockPos p = center.offset(dx, 0, dz);
                level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
                deck.add(p);
            }
        }

        final ServerSubLevel deckSubLevel = assemble(level, center, deck);
        deckSubLevel.updateBoundingBox();
        deckSubLevel.forceUpdateGlobalBounds();
        final var deckBounds = deckSubLevel.boundingBox();
        final double cx = (deckBounds.minX() + deckBounds.maxX()) * 0.5D;
        final double cz = (deckBounds.minZ() + deckBounds.maxZ()) * 0.5D;
        final PrimedTnt tnt = new PrimedTnt(level, cx, deckBounds.maxY() + 0.35D, cz, null);
        tnt.setFuse(200);

        final SubLevelEntityCollision.CollisionInfo info = SubLevelEntityCollision.collide(
                tnt,
                new Vec3(0.0, -1.5, 0.0),
                Vec3.ZERO,
                new LevelReusedVectors()
        );

        container.removeSubLevel(deckSubLevel, SubLevelRemovalReason.REMOVED);
        ConfigManager.overrideForTests(SableGuardConfig.defaults());

        if (info == null || info.motion == null || info.motion.y <= -1.49) {
            helper.fail("PrimedTnt phased through SubLevel deck instead of colliding! motion="
                    + (info == null ? "null" : info.motion));
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    public static void removedSubLevelRigidBodyHandleAndGetVelocityDoNotCrash(final GameTestHelper helper) {
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos source = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());

        final ServerSubLevel subLevel = assemble(level, source, List.of(source));
        final RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        if (handle == null || !handle.isValid()) {
            container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            helper.fail("Expected valid RigidBodyHandle for freshly assembled SubLevel");
            return;
        }

        // Reproduce the exact mid-tick state before processSubLevelRemovals() runs:
        // subLevel is still registered in SubLevelContainer, but isRemoved() is already true.
        subLevel.markRemoved();

        final Vector3d velOut = new Vector3d(9.0, 9.0, 9.0);
        final Vector3d returnedVel = Sable.HELPER.getVelocity(level, subLevel, new Vector3d(), velOut);
        if (returnedVel.lengthSquared() != 0.0D) {
            container.processSubLevelRemovals();
            helper.fail("Expected zero velocity for removed SubLevel, got " + returnedVel);
            return;
        }

        final Vector3d linDest = new Vector3d(4.0, 5.0, 6.0);
        final Vector3d angDest = new Vector3d(4.0, 5.0, 6.0);
        if (handle.getLinearVelocity().lengthSquared() != 0.0D
                || handle.getLinearVelocity(linDest).lengthSquared() != 0.0D
                || handle.getAngularVelocity().lengthSquared() != 0.0D
                || handle.getAngularVelocity(angDest).lengthSquared() != 0.0D) {
            container.processSubLevelRemovals();
            helper.fail("RigidBodyHandle returned non-zero velocity on removed body");
            return;
        }

        handle.applyImpulseAtPoint(new Vector3d(1.0, 0.0, 0.0), new Vector3d(0.0, 1.0, 0.0));
        handle.applyImpulseAtPoint(new Vec3(1.0, 0.0, 0.0), new Vec3(0.0, 1.0, 0.0));
        handle.applyLinearAndAngularImpulse(new Vector3d(1.0, 0.0, 0.0), new Vector3d(0.0, 1.0, 0.0), true);
        handle.addLinearAndAngularVelocity(new Vector3d(1.0, 0.0, 0.0), new Vector3d(0.0, 1.0, 0.0));
        handle.teleport(new Vector3d(0.0, 10.0, 0.0), new Quaterniond());

        final ForceTotal forceTotal = new ForceTotal();
        forceTotal.applyLinearImpulse(new Vector3d(5.0, 0.0, 0.0));
        handle.applyForcesAndReset(forceTotal);
        if (forceTotal.getLocalForce().lengthSquared() != 0.0D) {
            container.processSubLevelRemovals();
            helper.fail("ForceTotal was not reset after applyForcesAndReset on removed body");
            return;
        }

        final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();
        container.processSubLevelRemovals();
        if (snap.removedBodyGuardTrips() < 10L) {
            helper.fail("Expected removedBodyGuardTrips >= 10, got " + snap);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    @SuppressWarnings("unchecked")
    public static void launchedPlungerPhysicsTickSkipsRemovedSubLevelWithoutCrash(final GameTestHelper helper) {
        if (!SableGuardMixinPlugin.isSimulatedDetected()) {
            helper.succeed();
            return;
        }
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos p1 = helper.absolutePos(new BlockPos(1, 2, 1));
        final BlockPos p2 = helper.absolutePos(new BlockPos(4, 2, 1));
        level.setBlockAndUpdate(p1, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(p2, Blocks.STONE.defaultBlockState());

        final ServerSubLevel first = assemble(level, p1, List.of(p1));
        final ServerSubLevel second = assemble(level, p2, List.of(p2));

        try {
            EntityType<?> plungerType = null;
            for (final ResourceLocation id : BuiltInRegistries.ENTITY_TYPE.keySet()) {
                if ("simulated".equals(id.getNamespace()) && id.getPath().contains("plunger")) {
                    plungerType = BuiltInRegistries.ENTITY_TYPE.get(id);
                    break;
                }
            }
            if (plungerType == null) {
                container.removeSubLevel(first, SubLevelRemovalReason.REMOVED);
                container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
                helper.fail("Could not find simulated plunger EntityType in BuiltInRegistries");
                return;
            }

            final Entity plungerA = plungerType.create(level);
            final Entity plungerB = plungerType.create(level);
            if (plungerA == null || plungerB == null) {
                container.removeSubLevel(first, SubLevelRemovalReason.REMOVED);
                container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
                helper.fail("Failed to create LaunchedPlungerEntity instances");
                return;
            }

            final Class<?> plungerClass = plungerA.getClass();
            final Field isPlungedField = plungerClass.getField("IS_PLUNGED");
            final EntityDataAccessor<Boolean> isPlungedKey = (EntityDataAccessor<Boolean>) isPlungedField.get(null);
            final Field plungedPosField = plungerClass.getField("PLUNGED_BLOCK_POS");
            final EntityDataAccessor<BlockPos> plungedPosKey = (EntityDataAccessor<BlockPos>) plungedPosField.get(null);
            final Method setData = plungerClass.getMethod("setData", EntityDataAccessor.class, Object.class);
            final Method setOther = plungerClass.getMethod("setOther", plungerClass);
            final Method physicsTick = plungerClass.getMethod(
                    "physicsTick", ServerSubLevel.class, RigidBodyHandle.class, double.class);
            final Field constraintField = plungerClass.getDeclaredField("constraint");
            constraintField.setAccessible(true);

            final BlockPos plotOriginA = first.getPlot().getLoadedChunks().iterator().next().getChunk().getPos().getWorldPosition().atY(64);
            final BlockPos plotOriginB = second.getPlot().getLoadedChunks().iterator().next().getChunk().getPos().getWorldPosition().atY(64);
            plungerA.setPos(plotOriginA.getX() + 0.5, plotOriginA.getY() + 0.5, plotOriginA.getZ() + 0.5);
            plungerB.setPos(plotOriginB.getX() + 0.5, plotOriginB.getY() + 0.5, plotOriginB.getZ() + 0.5);
            if (Sable.HELPER.getContaining(plungerA) != first || Sable.HELPER.getContaining(plungerB) != second) {
                helper.fail("Test plungers were not placed inside their target SubLevel plots");
                return;
            }
            setData.invoke(plungerA, isPlungedKey, Boolean.TRUE);
            setData.invoke(plungerB, isPlungedKey, Boolean.TRUE);
            setData.invoke(plungerA, plungedPosKey, plotOriginA);
            setData.invoke(plungerB, plungedPosKey, plotOriginB);
            setOther.invoke(plungerA, plungerB);
            setOther.invoke(plungerB, plungerA);

            // Case 1: Peer SubLevel is marked removed while primary is live (reproduces peer-body crash & constraint bug)
            second.markRemoved();
            physicsTick.invoke(plungerA, first, RigidBodyHandle.of(first), 0.025D);
            if (constraintField.get(plungerA) != null) {
                helper.fail("Plunger created a constraint against an already-removed peer SubLevel");
                return;
            }

            // Case 2: Primary SubLevel is marked removed (exact 2026-12-04 18:46:02 stacktrace)
            physicsTick.invoke(plungerB, second, RigidBodyHandle.of(second), 0.025D);

            final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();
            if (snap.removedBodyGuardTrips() < 2L) {
                helper.fail("Expected LaunchedPlungerEntityGuardMixin to intercept both primary and peer removed bodies, got " + snap);
                return;
            }
            helper.succeed();
        } catch (final Throwable ex) {
            helper.fail("LaunchedPlungerEntity.physicsTick threw on removed SubLevel: " + ex);
        } finally {
            container.removeSubLevel(first, SubLevelRemovalReason.REMOVED);
            container.removeSubLevel(second, SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
        }
    }

    @GameTest(template = "empty", batch = "chunk_read_guard", timeoutTicks = 120)
    public static void chunkReadGuardsPreventUnknownTicketPerpetualLoading(final GameTestHelper helper) {
        if (!SableGuardMixinPlugin.isSimulatedDetected()
                || !SableGuardMixinPlugin.isCreateDetected()
                || !SableGuardMixinPlugin.isAeronauticsDetected()) {
            helper.succeed();
            return;
        }
        ConfigManager.overrideForTests(withBypassCounters(true, false));
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        final BlockPos nearLodestonePos = origin.offset(1, 0, 1);
        final BlockPos farLodestonePos = origin.offset(1600, 0, 1600);
        final BlockPos farPropellerPos = origin.offset(1600, 0, 1920);

        try {
            // 1. Verify Simulated LodestoneTrackingMap works normally on loaded chunks
            //    and does NOT trap a departing level-33 chunk in a perpetual Ticket[unknown 33] loop.
            final Class<?> lodestoneMapClass = Class.forName(
                    "dev.simulated_team.simulated.content.navigation_targets.lodestone_compass_compatability.LodestoneTrackingMap");
            final Method getOrLoad = lodestoneMapClass.getMethod("getOrLoad", net.minecraft.world.level.Level.class);
            final Method addOrGet = lodestoneMapClass.getMethod("addOrGetLodestoneTrackingPoint", BlockPos.class);
            final Method getInfo = lodestoneMapClass.getMethod("getInformation", UUID.class);
            final Method tickMap = lodestoneMapClass.getMethod("tick");

            final Object lodestoneMap = getOrLoad.invoke(null, level);
            if (lodestoneMap == null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("LodestoneTrackingMap.getOrLoad returned null on ServerLevel");
                return;
            }

            level.setBlockAndUpdate(nearLodestonePos, Blocks.LODESTONE.defaultBlockState());
            final UUID nearId = (UUID) addOrGet.invoke(lodestoneMap, nearLodestonePos);
            tickMap.invoke(lodestoneMap);
            if (getInfo.invoke(lodestoneMap, nearId) == null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Loaded lodestone was erroneously removed from LodestoneTrackingMap");
                return;
            }
            level.setBlockAndUpdate(nearLodestonePos, Blocks.AIR.defaultBlockState());
            tickMap.invoke(lodestoneMap);
            if (getInfo.invoke(lodestoneMap, nearId) != null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Broken loaded lodestone was not cleaned up from LodestoneTrackingMap");
                return;
            }

            // Seed farLodestonePos with a single transient FULL load (creates 1-tick Ticket[unknown 33]).
            final var farLodeChunk = level.getChunkSource().getChunk(
                    farLodestonePos.getX() >> 4, farLodestonePos.getZ() >> 4, ChunkStatus.FULL, true);
            if (farLodeChunk == null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Failed to seed far lodestone test chunk");
                return;
            }
            farLodeChunk.setBlockState(farLodestonePos, Blocks.LODESTONE.defaultBlockState(), false);
            final UUID farId = (UUID) addOrGet.invoke(lodestoneMap, farLodestonePos);

            // 2. Verify Create ControlledContraptionEntity.getController() and
            //    Aeronautics PropellerBearingContraptionEntity.getBearingEntity() do NOT
            //    refresh Ticket[unknown 33] even when polled every tick.
            final EntityType<?> propellerType = BuiltInRegistries.ENTITY_TYPE.get(
                    ResourceLocation.parse("aeronautics:propeller_bearing_contraption"));
            final Entity propeller = propellerType.create(level);
            if (propeller == null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Failed to create aeronautics:propeller_bearing_contraption entity");
                return;
            }

            Field controllerPosField = null;
            for (Class<?> c = propeller.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    controllerPosField = c.getDeclaredField("controllerPos");
                    break;
                } catch (final NoSuchFieldException ignored) {
                }
            }
            if (controllerPosField == null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Could not find controllerPos field on PropellerBearingContraptionEntity hierarchy");
                return;
            }
            controllerPosField.setAccessible(true);
            controllerPosField.set(propeller, farPropellerPos);

            Method getControllerMethod = null;
            for (Class<?> c = propeller.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    getControllerMethod = c.getDeclaredMethod("getController");
                    break;
                } catch (final NoSuchMethodException ignored) {
                }
            }
            if (getControllerMethod == null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Could not find getController() on PropellerBearingContraptionEntity hierarchy");
                return;
            }
            getControllerMethod.setAccessible(true);
            final Method getController = getControllerMethod;
            final Method getBearingEntity = propeller.getClass().getMethod("getBearingEntity");

            // Seed farPropellerPos with a single transient FULL load (creates 1-tick Ticket[unknown 33]).
            if (level.getChunkSource().getChunk(
                    farPropellerPos.getX() >> 4, farPropellerPos.getZ() >> 4, ChunkStatus.FULL, true) == null) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Failed to seed far propeller test chunk");
                return;
            }

            // Prove each individual Mixin intercepts while the chunk is still loaded (ticket lvl=33).
            final long hitsBeforeLode = GuardDiagnostics.snapshot().chunkReadGuardHits();
            tickMap.invoke(lodestoneMap);
            final long hitsAfterLode = GuardDiagnostics.snapshot().chunkReadGuardHits();
            getController.invoke(propeller);
            final long hitsAfterController = GuardDiagnostics.snapshot().chunkReadGuardHits();
            getBearingEntity.invoke(propeller);
            final long hitsAfterBearing = GuardDiagnostics.snapshot().chunkReadGuardHits();
            if (hitsAfterLode <= hitsBeforeLode
                    || hitsAfterController <= hitsAfterLode
                    || hitsAfterBearing <= hitsAfterController) {
                ConfigManager.overrideForTests(SableGuardConfig.defaults());
                helper.fail("Not all 3 chunk-read-guard mixins fired: before=" + hitsBeforeLode
                        + ", afterLode=" + hitsAfterLode
                        + ", afterController=" + hitsAfterController
                        + ", afterBearing=" + hitsAfterBearing);
                return;
            }

            // Poll all three guarded paths every tick for 15 ticks.
            // Without our Mixins, Ticket[unknown 33] would refresh every tick and keep both chunks loaded forever.
            for (int delay = 1; delay <= 15; delay++) {
                helper.runAfterDelay(delay, () -> {
                    try {
                        tickMap.invoke(lodestoneMap);
                        getController.invoke(propeller);
                        getBearingEntity.invoke(propeller);
                    } catch (final Throwable ex) {
                        ConfigManager.overrideForTests(SableGuardConfig.defaults());
                        helper.fail("Guarded chunk read threw during periodic poll: " + ex);
                    }
                });
            }

            helper.runAfterDelay(25, () -> {
                try {
                    final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();
                    final boolean farLodeStillLoaded = level.isLoaded(farLodestonePos)
                            || level.getChunkSource().getChunkNow(
                                    farLodestonePos.getX() >> 4, farLodestonePos.getZ() >> 4) != null;
                    final boolean farPropStillLoaded = level.isLoaded(farPropellerPos)
                            || level.getChunkSource().getChunkNow(
                                    farPropellerPos.getX() >> 4, farPropellerPos.getZ() >> 4) != null;
                    final Object farInfo = getInfo.invoke(lodestoneMap, farId);
                    ConfigManager.overrideForTests(SableGuardConfig.defaults());

                    if (snap.chunkReadGuardHits() < 3L) {
                        helper.fail("Expected chunkReadGuardHits >= 3 from all 3 mixins, got " + snap);
                        return;
                    }
                    if (farLodeStillLoaded) {
                        helper.fail("Far lodestone chunk remained trapped loaded after 25 ticks (Ticket[unknown 33] leak!)");
                        return;
                    }
                    if (farPropStillLoaded) {
                        helper.fail("Far propeller chunk remained trapped loaded after 25 ticks (Ticket[unknown 33] leak!)");
                        return;
                    }
                    if (farInfo == null) {
                        helper.fail("Unloaded far lodestone was falsely purged from LodestoneTrackingMap");
                        return;
                    }
                    helper.succeed();
                } catch (final Throwable ex) {
                    ConfigManager.overrideForTests(SableGuardConfig.defaults());
                    helper.fail("Verification phase threw: " + ex);
                }
            });
        } catch (final Throwable ex) {
            ConfigManager.overrideForTests(SableGuardConfig.defaults());
            helper.fail("chunkReadGuardsPreventUnknownTicketPerpetualLoading failed: " + ex);
        }
    }

    @GameTest(template = "empty", batch = "area_effect_cloud_guard", timeoutTicks = 120)
    public static void areaEffectCloudCapIsInactiveByDefault(final GameTestHelper helper) {
        GuardDiagnostics.reset();
        AreaEffectCloudGuard.clearAll();
        final SableGuardConfig previous = ConfigManager.get();
        ConfigManager.overrideForTests(SableGuardConfig.defaults());

        final ServerLevel level = helper.getLevel();
        final BlockPos center = helper.absolutePos(new BlockPos(2, 2, 2));
        final double x = center.getX() + 0.5;
        final double y = center.getY() + 0.5;
        final double z = center.getZ() + 0.5;

        int accepted = 0;
        final List<AreaEffectCloud> spawned = new ArrayList<>();
        try {
            for (int i = 0; i < 40; i++) {
                final AreaEffectCloud cloud = new AreaEffectCloud(level, x, y, z);
                cloud.setDuration(4);
                cloud.setWaitTime(0);
                if (level.addFreshEntity(cloud)) {
                    accepted++;
                    spawned.add(cloud);
                }
            }
            if (accepted != 40 || GuardDiagnostics.snapshot().areaEffectCloudCapDrops() != 0L) {
                helper.fail("AreaEffectCloud cap should be inactive by default, accepted=" + accepted
                        + ", snap=" + GuardDiagnostics.snapshot());
                return;
            }
            helper.succeed();
        } finally {
            for (final AreaEffectCloud cloud : spawned) {
                if (!cloud.isRemoved()) {
                    cloud.discard();
                }
            }
            ConfigManager.overrideForTests(previous);
        }
    }

    @GameTest(template = "empty", batch = "area_effect_cloud_guard", timeoutTicks = 120)
    public static void areaEffectCloudCapDisarmsExcessCloudsAndCleansUpOnExpiry(final GameTestHelper helper) {
        GuardDiagnostics.reset();
        AreaEffectCloudGuard.clearAll();
        final SableGuardConfig previous = ConfigManager.get();
        ConfigManager.overrideForTests(withOptionalGuards(true, true, 32));

        final ServerLevel level = helper.getLevel();
        final BlockPos center = helper.absolutePos(new BlockPos(2, 2, 2));
        final int cx = center.getX() >> 4;
        final int cz = center.getZ() >> 4;
        final double x = center.getX() + 0.5;
        final double y = center.getY() + 0.5;
        final double z = center.getZ() + 0.5;

        int accepted = 0;
        int rejected = 0;
        final long startNanos = System.nanoTime();
        for (int i = 0; i < 200; i++) {
            final AreaEffectCloud cloud = new AreaEffectCloud(level, x, y, z);
            cloud.setDuration(4);
            cloud.setWaitTime(0);
            if (level.addFreshEntity(cloud)) {
                accepted++;
            } else {
                rejected++;
            }
        }
        final long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

        // Also simulate a disk-loaded excess cloud arriving from a corrupted .mca chunk
        final AreaEffectCloud diskCloud = new AreaEffectCloud(level, x, y, z);
        final EntityJoinLevelEvent diskEvent = new EntityJoinLevelEvent(diskCloud, level, true);
        NeoForge.EVENT_BUS.post(diskEvent);

        final GuardDiagnostics.Snapshot snapAfterBurst = GuardDiagnostics.snapshot();
        final int trackedNow = AreaEffectCloudGuard.trackedCount(level, cx, cz);

        if (accepted != AreaEffectCloudGuard.DEFAULT_MAX_CLOUDS_PER_CHUNK
                || rejected != 200 - AreaEffectCloudGuard.DEFAULT_MAX_CLOUDS_PER_CHUNK) {
            ConfigManager.overrideForTests(previous);
            helper.fail("Expected exactly " + AreaEffectCloudGuard.DEFAULT_MAX_CLOUDS_PER_CHUNK
                    + " accepted clouds, got accepted=" + accepted + ", rejected=" + rejected);
            return;
        }
        if (!diskEvent.isCanceled()) {
            ConfigManager.overrideForTests(previous);
            helper.fail("Excess loadedFromDisk AreaEffectCloud was not canceled at EntityJoinLevelEvent");
            return;
        }
        if (trackedNow != AreaEffectCloudGuard.DEFAULT_MAX_CLOUDS_PER_CHUNK) {
            ConfigManager.overrideForTests(previous);
            helper.fail("Expected trackedCount=" + AreaEffectCloudGuard.DEFAULT_MAX_CLOUDS_PER_CHUNK + ", got " + trackedNow);
            return;
        }
        if (snapAfterBurst.areaEffectCloudCapDrops() < 169L) {
            ConfigManager.overrideForTests(previous);
            helper.fail("Expected areaEffectCloudCapDrops >= 169, got " + snapAfterBurst);
            return;
        }
        if (elapsedMs > 500L) {
            ConfigManager.overrideForTests(previous);
            helper.fail("Burst rejection took too long (" + elapsedMs + "ms)");
            return;
        }

        // Wait for the 32 short-lived clouds (duration=4) to expire and verify the bucket drains cleanly.
        helper.runAfterDelay(12, () -> {
            try {
                final int afterExpiry = AreaEffectCloudGuard.trackedCount(level, cx, cz);
                if (afterExpiry != 0) {
                    helper.fail("Expected trackedCount=0 after cloud expiry, got " + afterExpiry);
                    return;
                }
                final AreaEffectCloud fresh = new AreaEffectCloud(level, x, y, z);
                fresh.setDuration(2);
                if (!level.addFreshEntity(fresh)) {
                    helper.fail("Fresh AreaEffectCloud could not spawn after prior clouds expired");
                    return;
                }
                fresh.discard();
                helper.succeed();
            } finally {
                ConfigManager.overrideForTests(previous);
            }
        });
    }

    @GameTest(template = "empty", batch = "area_effect_cloud_guard", timeoutTicks = 120)
    public static void dragonMistGuardBlocksIndirectMagicRecursion(final GameTestHelper helper) {
        if (!SableGuardMixinPlugin.isArtOfForgingDetected()
                || !SableGuardMixinPlugin.appliedMixins().contains("optional.DragonMistEffectGuardMixin")) {
            helper.succeed();
            return;
        }
        final SableGuardConfig previous = ConfigManager.get();
        ConfigManager.overrideForTests(withOptionalGuards(true, true, 32));
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        final Zombie target = new Zombie(EntityType.ZOMBIE, level);
        target.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        final Zombie owner = new Zombie(EntityType.ZOMBIE, level);
        owner.setPos(pos.getX() + 1.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        final AreaEffectCloud cloud = new AreaEffectCloud(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        cloud.setOwner(owner);

        try {
            final Class<?> effectClass = Class.forName("net.acetheeldritchking.art_of_forging.effects.DragonMistEffect");
            final Object instance = effectClass.getDeclaredConstructor().newInstance();
            final Method handler = effectClass.getMethod("onLivingIncomingDamageEvent", LivingIncomingDamageEvent.class);

            final LivingIncomingDamageEvent cloudDamage = new LivingIncomingDamageEvent(
                    target,
                    new net.neoforged.neoforge.common.damagesource.DamageContainer(
                            level.damageSources().indirectMagic(cloud, owner),
                            6.0f
                    )
            );
            handler.invoke(instance, cloudDamage);

            final GuardDiagnostics.Snapshot snapAfterCloud = GuardDiagnostics.snapshot();
            if (snapAfterCloud.dragonMistRecursionBlocks() != 1L) {
                helper.fail("Expected DragonMistEffectGuardMixin to intercept indirectMagic cloud damage once, got " + snapAfterCloud);
                return;
            }

            // Verify normal direct melee attack is NOT blocked by the recursion guard.
            final LivingIncomingDamageEvent meleeDamage = new LivingIncomingDamageEvent(
                    target,
                    new net.neoforged.neoforge.common.damagesource.DamageContainer(
                            level.damageSources().mobAttack(owner),
                            6.0f
                    )
            );
            handler.invoke(instance, meleeDamage);
            final GuardDiagnostics.Snapshot snapAfterMelee = GuardDiagnostics.snapshot();
            if (snapAfterMelee.dragonMistRecursionBlocks() != 1L) {
                helper.fail("DragonMistEffectGuardMixin erroneously blocked a direct melee attack: " + snapAfterMelee);
                return;
            }
            helper.succeed();
        } catch (final Throwable ex) {
            helper.fail("dragonMistGuardBlocksIndirectMagicRecursion threw: " + ex);
        } finally {
            ConfigManager.overrideForTests(previous);
        }
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    public static void voidFallenSubLevelFreezesPhysicsAndStopsVelocity(final GameTestHelper helper) {
        GuardDiagnostics.reset();
        final SableGuardConfig previous = ConfigManager.get();
        final SableGuardConfig enabledVoidFreeze = new SableGuardConfig(
                true, true, true, SableGuardConfig.DEFAULT_VOID_FREEZE_DEPTH, true,
                true, SableGuardConfig.DEFAULT_SOFT_ALTITUDE_CEILING_Y, true,
                true, true, true, true,
                true, true, SableGuardConfig.DEFAULT_MAX_MOTION_SPEED, true, SableGuardConfig.DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME, false,
                false, false, SableGuardConfig.DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK,
                512, 100, false
        );
        ConfigManager.overrideForTests(enabledVoidFreeze);

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos source = helper.absolutePos(new BlockPos(2, 2, 2));
        final BlockPos anchor = helper.absolutePos(new BlockPos(5, 2, 2));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(anchor, Blocks.STONE.defaultBlockState());

        final ServerSubLevel subLevel = assemble(level, source, List.of(source));
        final ServerSubLevel partner = assemble(level, anchor, List.of(anchor));
        try {
            final RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
            if (handle == null || !handle.isValid()) {
                helper.fail("Expected valid RigidBodyHandle for void-freeze test sub-level");
                return;
            }
            final var physicsSystem = container.physicsSystem();
            final var pipeline = physicsSystem.getPipeline();

            // Attach a fixed constraint between subLevel and partner (reproduces 2026-12-17 18:09 crash condition)
            final var subBb = subLevel.getPlot().getBoundingBox();
            final var partnerBb = partner.getPlot().getBoundingBox();
            final Vector3d subPlotCenter = new Vector3d(subBb.minX() + 0.5D, subBb.minY() + 0.5D, subBb.minZ() + 0.5D);
            final Vector3d partnerPlotCenter = new Vector3d(partnerBb.minX() + 0.5D, partnerBb.minY() + 0.5D, partnerBb.minZ() + 0.5D);
            if (pipeline != null) {
                pipeline.addConstraint(
                        subLevel,
                        partner,
                        new dev.ryanhcode.sable.api.physics.constraint.FixedConstraintConfiguration(
                                subPlotCenter, partnerPlotCenter, new Quaterniond()
                        )
                );
            }

            // Teleport sub-level deep into the void (below Overworld minY - 32 => -96, e.g. y = -120)
            // with downward velocity. Soft freeze must zero velocity and pause actors WITHOUT
            // calling pipeline.remove(self), keeping Rapier joints/octrees 100% consistent.
            final double deepVoidY = level.getMinBuildHeight() - 56.0D;
            handle.teleport(new Vector3d(source.getX() + 0.5D, deepVoidY, source.getZ() + 0.5D), new Quaterniond());
            handle.addLinearAndAngularVelocity(new Vector3d(0.0D, -25.0D, 0.0D), new Vector3d(1.0D, 0.0D, 0.0D));
            subLevel.updateBoundingBox();
            subLevel.forceUpdateGlobalBounds();

            subLevel.prePhysicsTick(physicsSystem, handle, 0.05D);

            final GuardDiagnostics.Snapshot snap = GuardDiagnostics.snapshot();
            if (snap.voidSubLevelFreezes() != 1L) {
                helper.fail("Expected exactly 1 voidSubLevelFreezes below y="
                        + (level.getMinBuildHeight() - enabledVoidFreeze.voidFreezeDepthBelowMinY())
                        + " (bbox=" + subLevel.boundingBox() + "), got " + snap);
                return;
            }
            if (!(subLevel instanceof VoidFrozenSubLevelAccess vf) || !vf.sableGuard$isVoidFrozen()) {
                helper.fail("Expected void-fallen sub-level to be marked soft void-frozen");
                return;
            }
            // Full physics ticks with active constraint + plot block change must NOT panic native sable_rapier!
            for (int tickIdx = 0; tickIdx < 3; tickIdx++) {
                physicsSystem.tick(container);
            }
            final var velAfterFreeze = handle.getLinearVelocity();
            if (velAfterFreeze.lengthSquared() > 2.0D) {
                helper.fail("Expected low/reset velocity for soft void-frozen sub-level, got " + velAfterFreeze);
                return;
            }
            if (GuardDiagnostics.snapshot().voidSubLevelFreezes() != 1L) {
                helper.fail("Expected zero duplicate void-freeze warnings once soft-frozen, got "
                        + GuardDiagnostics.snapshot().voidSubLevelFreezes());
                return;
            }

            // Upward rescue teleport must clear void-frozen flag seamlessly
            handle.teleport(new Vector3d(source.getX() + 0.5D, source.getY() + 20.0D, source.getZ() + 0.5D), new Quaterniond());
            if (vf.sableGuard$isVoidFrozen()) {
                helper.fail("Expected upward rescue teleport to clear void-frozen flag");
                return;
            }
            physicsSystem.tick(container);

            // Now genuinely remove subLevel from container & pipeline, and verify ALL guarded
            // Rapier JNI entry points (including addConstraint, handleChunkSectionAddition,
            // handleBlockChange, readPose, getLinearVelocity, remove) safely no-op without Rust panic!
            container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            container.processSubLevelRemovals();
            if (pipeline != null) {
                final var directLin = pipeline.getLinearVelocity(subLevel, new Vector3d(9.0D, 9.0D, 9.0D));
                final var directAng = pipeline.getAngularVelocity(subLevel, new Vector3d(9.0D, 9.0D, 9.0D));
                pipeline.onStatsChanged(subLevel);
                pipeline.wakeUp(subLevel);
                pipeline.teleport(subLevel, new Vector3d(0.0D, deepVoidY, 0.0D), new Quaterniond());
                pipeline.applyImpulse(subLevel, new Vector3d(), new Vector3d(1.0D, 0.0D, 0.0D));
                pipeline.readPose(subLevel, new dev.ryanhcode.sable.companion.math.Pose3d());
                final var blockedConstraint = pipeline.addConstraint(
                        subLevel,
                        partner,
                        new dev.ryanhcode.sable.api.physics.constraint.FixedConstraintConfiguration(
                                subPlotCenter, partnerPlotCenter, new Quaterniond()
                        )
                );
                if (blockedConstraint != null) {
                    helper.fail("Expected addConstraint on removed sub-level to return null");
                    return;
                }
                pipeline.remove(subLevel); // Idempotent double-remove check
                if (directLin.lengthSquared() > 1e-6D || directAng.lengthSquared() > 1e-6D) {
                    helper.fail("Expected zero direct pipeline velocity for removed sub-level, got lin="
                            + directLin + ", ang=" + directAng);
                    return;
                }
            }
            if (!SableGuardMixinPlugin.appliedMixins().contains("lifecycle.SubLevelHoldingChunkGuardMixin")
                    || !SableGuardMixinPlugin.appliedMixins().contains("lifecycle.SubLevelPhysicsSystemGuardMixin")
                    || !SableGuardMixinPlugin.appliedMixins().contains("lifecycle.RapierPhysicsPipelineGuardMixin")
                    || !SableGuardMixinPlugin.appliedMixins().contains("lifecycle.RapierRopeHandleGuardMixin")) {
                helper.fail("Expected all lifecycle Rapier guard mixins to be applied; got "
                        + SableGuardMixinPlugin.appliedMixins());
                return;
            }
            helper.succeed();
        } finally {
            if (!subLevel.isRemoved()) {
                container.removeSubLevel(subLevel, SubLevelRemovalReason.REMOVED);
            }
            if (!partner.isRemoved()) {
                container.removeSubLevel(partner, SubLevelRemovalReason.REMOVED);
            }
            container.processSubLevelRemovals();
            ConfigManager.overrideForTests(previous);
        }
    }

    private static SableGuardConfig withBypassCounters(final boolean trackCounters, final boolean skipTnt) {
        return new SableGuardConfig(
                true, true, true,
                true, true, true,
                true, true, SableGuardConfig.DEFAULT_MAX_MOTION_SPEED, true, SableGuardConfig.DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME, skipTnt,
                false, false, SableGuardConfig.DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK,
                512, 100, trackCounters
        );
    }

    private static SableGuardConfig withOptionalGuards(
            final boolean dragonMistGuard,
            final boolean aecCapEnabled,
            final int aecCap
    ) {
        return new SableGuardConfig(
                true, true, true,
                true, true, true,
                true, true, SableGuardConfig.DEFAULT_MAX_MOTION_SPEED, true, SableGuardConfig.DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME, false,
                dragonMistGuard, aecCapEnabled, aecCap,
                512, 100, false
        );
    }

    private static ServerSubLevel assemble(final ServerLevel level, final BlockPos anchor, final List<BlockPos> blocks) {
        return SubLevelAssemblyHelper.assembleBlocks(level, anchor, blocks, BoundingBox3i.from(blocks));
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 60)
    public static void subLevelStorageFileStripsDsyncAndPrunesZombiePlungers(final GameTestHelper helper) {
        GuardDiagnostics.reset();
        final SableGuardConfig previous = ConfigManager.get();
        ConfigManager.overrideForTests(SableGuardConfig.defaults());
        java.nio.file.Path tempDir = null;
        try {
            // 1. Verify SubLevelStorageFileNoDsyncMixin strips StandardOpenOption.DSYNC cleanly.
            tempDir = java.nio.file.Files.createTempDirectory("sable-nodsync-test-");
            final java.nio.file.Path regionPath = tempDir.resolve("test.sable");
            try (var storageFile = new dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile(
                    regionPath, tempDir, 4096)) {
                if (GuardDiagnostics.snapshot().dsyncStripped() < 1L) {
                    helper.fail("Expected SubLevelStorageFileNoDsyncMixin to strip DSYNC, got " + GuardDiagnostics.snapshot());
                    return;
                }
            }

            // 2. Verify LaunchedPlungerServerHandlerGuardMixin prunes removed plungers from LEVEL_PLUNGERS.
            if (SableGuardMixinPlugin.isSimulatedDetected()) {
                final ServerLevel level = helper.getLevel();
                final EntityType<?> plungerType = BuiltInRegistries.ENTITY_TYPE.get(
                        ResourceLocation.parse("simulated:launched_plunger"));
                final Entity zombiePlunger = plungerType.create(level);
                if (zombiePlunger == null) {
                    helper.fail("Failed to create simulated:launched_plunger entity");
                    return;
                }
                final Class<?> handlerClass = Class.forName(
                        "dev.simulated_team.simulated.content.entities.launched_plunger.LaunchedPlungerServerHandler");
                final Method addPlunger = handlerClass.getMethod(
                        "addLaunchedPlunger", net.minecraft.world.level.Level.class, zombiePlunger.getClass());
                final Method tickAll = handlerClass.getMethod(
                        "physicsTickAllPlungers",
                        dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem.class,
                        double.class
                );
                // Discard first so addPlunger simulates a leaked removed entry still sitting in LEVEL_PLUNGERS.
                zombiePlunger.discard();
                addPlunger.invoke(null, level, zombiePlunger);

                final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
                tickAll.invoke(null, container.physicsSystem(), 0.025D);
                final long prunedAfterFirst = GuardDiagnostics.snapshot().zombiePlungersPruned();
                if (prunedAfterFirst < 1L) {
                    helper.fail("Expected zombie plunger to be pruned from LEVEL_PLUNGERS, got " + GuardDiagnostics.snapshot());
                    return;
                }
                // Second tick must find 0 zombie plungers left (no infinite loop!)
                tickAll.invoke(null, container.physicsSystem(), 0.025D);
                if (GuardDiagnostics.snapshot().zombiePlungersPruned() != prunedAfterFirst) {
                    helper.fail("Zombie plunger was not actually removed from LEVEL_PLUNGERS!");
                    return;
                }
            }

            helper.succeed();
        } catch (final Throwable ex) {
            helper.fail("subLevelStorageFileStripsDsyncAndPrunesZombiePlungers threw: " + ex);
        } finally {
            ConfigManager.overrideForTests(previous);
            if (tempDir != null) {
                try (var stream = java.nio.file.Files.walk(tempDir)) {
                    stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                        try {
                            java.nio.file.Files.deleteIfExists(p);
                        } catch (final java.io.IOException ignored) {
                        }
                    });
                } catch (final java.io.IOException ignored) {
                }
            }
        }
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    public static void physicsWatchdogMonitorsSoftFreezesAndRecoversCleanly(final GameTestHelper helper) {
        GuardDiagnostics.reset();
        dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.clearAll();
        final SableGuardConfig previous = ConfigManager.get();
        final SableGuardConfig fastTestCfg = new SableGuardConfig(
                true, true, false, SableGuardConfig.DEFAULT_VOID_FREEZE_DEPTH,
                true, true, SableGuardConfig.DEFAULT_SOFT_ALTITUDE_CEILING_Y, true, true,
                true, 10.0D, 15.0D, 5, 20.0D, true, 40, 4,
                true, previous.aviationGuardsEnabled(), true, true, true,
                true, true, SableGuardConfig.DEFAULT_MAX_MOTION_SPEED, true,
                SableGuardConfig.DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME, false,
                false, false, SableGuardConfig.DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK,
                512, 100, false
        );
        ConfigManager.overrideForTests(fastTestCfg);

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final BlockPos parkedPos = helper.absolutePos(new BlockPos(1, 3, 1));
        final BlockPos jammedPos = helper.absolutePos(new BlockPos(5, 3, 5));
        level.setBlockAndUpdate(parkedPos, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(jammedPos, Blocks.IRON_BLOCK.defaultBlockState());

        final ServerSubLevel parked = assemble(level, parkedPos, List.of(parkedPos));
        final ServerSubLevel jammed = assemble(level, jammedPos, List.of(jammedPos));
        parked.setName("ParkedShip");
        jammed.setName("JammedShip");

        helper.runAfterDelay(5, () -> {
            try {
                final var state = dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.getStateIfPresent(level.dimension());
                if (state == null || state.tracker.totalStepsMeasured() < 1L) {
                    helper.fail("Expected SubLevelPhysicsSystemGuardMixin to measure live physics steps");
                    return;
                }

                // Simulate jammed ship producing repeated high-impulse collisions & angular thrashing
                parked.latestLinearVelocity.zero();
                parked.latestAngularVelocity.zero();
                jammed.latestLinearVelocity.set(1.0D, 0.0D, 0.0D);
                jammed.latestAngularVelocity.set(0.0D, 20.0D, 0.0D);

                final var pipeline = container.physicsSystem().getPipeline();
                for (int i = 0; i < 20; i++) {
                    dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.recordSubLevelCollision(
                            level, jammed.getUniqueId(), 150.0D
                    );
                    dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.afterPhysicsTick(level, container, pipeline, 45.0D);
                }

                if (state.tracker.tier().level() < dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadPolicy.Tier.PROTECT_HALF.level()) {
                    helper.fail("Expected PhysicsWatchdog to escalate to PROTECT_HALF+, got " + state.tracker.tier());
                    return;
                }
                if (!(jammed instanceof dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess jammedFreeze)
                        || !jammedFreeze.sableGuard$isPhysicsFrozenNow()) {
                    helper.fail("Expected jammed suspect sub-level to be non-destructively soft-frozen");
                    return;
                }
                if (parked instanceof dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess parkedFreeze
                        && parkedFreeze.sableGuard$isPhysicsFrozenNow()) {
                    helper.fail("Stationary parked sub-level must NOT be falsely soft-frozen");
                    return;
                }
                // Rapier body must remain alive (never pipeline.remove!)
                if (jammed.isRemoved() || container.getSubLevel(jammed.getUniqueId()) != jammed) {
                    helper.fail("Soft-freeze must never remove the live ServerSubLevel");
                    return;
                }
                // Verify forces/wakeUps are safely blocked while frozen without throwing or crashing
                pipeline.wakeUp(jammed);
                pipeline.applyLinearAndAngularImpulse(jammed, new Vector3d(10.0, 0.0, 0.0), new Vector3d(0.0, 10.0, 0.0), true);

                // Verify beforePhysicsTick drops substeps 2 -> 1 and restores original cleanly
                final var cfgData = container.physicsSystem().getConfig();
                final int savedSubsteps = cfgData.substepsPerTick;
                cfgData.substepsPerTick = 2;
                boolean sawSkip = false;
                boolean sawSubstepReduce = false;
                for (int i = 0; i < 8; i++) {
                    final var plan = dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.beforePhysicsTick(level, cfgData);
                    if (plan.skipTick()) {
                        sawSkip = true;
                    } else if (plan.substepReduced()) {
                        sawSubstepReduce = true;
                        cfgData.substepsPerTick = plan.originalSubsteps();
                    }
                }
                cfgData.substepsPerTick = savedSubsteps;
                if (!sawSkip || !sawSubstepReduce) {
                    helper.fail("Expected both pacing skip and substep drop in Tier 2+, skip=" + sawSkip + " reduce=" + sawSubstepReduce);
                    return;
                }

                // Verify single-substep cap threshold
                if (!dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.shouldCapRemainingSubsteps(level, 25.0D)) {
                    helper.fail("Expected shouldCapRemainingSubsteps to trigger at 25ms >= 20ms cap");
                    return;
                }

                // Verify smooth recovery to NORMAL once fast ticks resume
                for (int i = 0; i < 60; i++) {
                    dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.afterPhysicsTick(level, container, pipeline, 1.0D);
                }
                if (state.tracker.tier() != dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadPolicy.Tier.NORMAL) {
                    helper.fail("Expected PhysicsWatchdog to recover to NORMAL, got " + state.tracker.tier());
                    return;
                }

                // Verify removal cleanly clears manual freeze
                jammedFreeze.sableGuard$setManualPhysicsFrozen(true);
                container.removeSubLevel(jammed, SubLevelRemovalReason.REMOVED);
                container.processSubLevelRemovals();
                if (jammedFreeze.sableGuard$isManuallyPhysicsFrozen()) {
                    helper.fail("Expected onSubLevelRemoved to clear manual physics freeze state");
                    return;
                }

                helper.succeed();
            } catch (final Throwable ex) {
                helper.fail("physicsWatchdogMonitorsSoftFreezesAndRecoversCleanly threw: " + ex);
            } finally {
                if (!parked.isRemoved()) {
                    container.removeSubLevel(parked, SubLevelRemovalReason.REMOVED);
                }
                if (!jammed.isRemoved()) {
                    container.removeSubLevel(jammed, SubLevelRemovalReason.REMOVED);
                }
                container.processSubLevelRemovals();
                dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.clearAll();
                ConfigManager.overrideForTests(previous);
            }
        });
    }

    @GameTest(template = "empty", batch = "level_accelerator_guard", timeoutTicks = 120)
    public static void levelAcceleratorAndVoxelNeighborhoodDoNotLoadUnloadedNeighbors(final GameTestHelper helper) {
        final SableGuardConfig previous = ConfigManager.get();
        ConfigManager.overrideForTests(withBypassCounters(true, false));
        GuardDiagnostics.reset();

        final ServerLevel level = helper.getLevel();
        final BlockPos origin = helper.absolutePos(new BlockPos(2, 64, 2));
        // Pick a far chunk coordinate far away from spawn/test chunks so adjacent chunk (cx+1, cz) is unloaded.
        final int farCx = (origin.getX() >> 4) + 120;
        final int farCz = (origin.getZ() >> 4) + 120;
        final int adjCx = farCx + 1;

        try {
            if (level.getChunkSource().getChunkNow(adjCx, farCz) != null) {
                helper.fail("Expected adjacent test chunk (" + adjCx + "," + farCz + ") to start unloaded");
                return;
            }
            final var loadedChunkAccess = level.getChunkSource().getChunk(farCx, farCz, ChunkStatus.FULL, true);
            if (!(loadedChunkAccess instanceof net.minecraft.world.level.chunk.LevelChunk loadedChunk)) {
                helper.fail("Failed to load test center chunk (" + farCx + "," + farCz + ")");
                return;
            }
            final BlockPos borderPos = new BlockPos((farCx << 4) + 15, 64, (farCz << 4) + 8);
            loadedChunk.setBlockState(borderPos, Blocks.STONE.defaultBlockState(), false);

            final var accelerator = new dev.ryanhcode.sable.util.LevelAccelerator(level);
            // 1. VoxelNeighborhoodState.getState on borderPos queries (borderPos.east()) in unloaded adjCx.
            final var state = dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState.getState(
                    accelerator, borderPos, loadedChunk);
            if (state == null) {
                helper.fail("VoxelNeighborhoodState.getState returned null");
                return;
            }
            if (level.getChunkSource().getChunkNow(adjCx, farCz) != null) {
                helper.fail("VoxelNeighborhoodState.getState synchronously loaded adjacent chunk (" + adjCx + "," + farCz + ")!");
                return;
            }
            if (GuardDiagnostics.snapshot().chunkReadGuardHits() < 1L) {
                helper.fail("Expected LevelAcceleratorChunkGuardMixin to record chunkReadGuardHits >= 1, got "
                        + GuardDiagnostics.snapshot());
                return;
            }
            // 2. Null-safe getBlockState and scoped getFluidState fallbacks never NPE.
            final var nullBlock = accelerator.getBlockState(null, borderPos);
            if (!nullBlock.isAir()) {
                helper.fail("Expected AIR fallback for null LevelChunk, got " + nullBlock);
                return;
            }
            final BlockPos adjPos = borderPos.east();
            dev.cerdavia.sableserverguard.chunk.SableNonLoadingScope.enter();
            final net.minecraft.world.level.material.FluidState fluid;
            try {
                fluid = accelerator.getFluidState(adjPos);
            } finally {
                dev.cerdavia.sableserverguard.chunk.SableNonLoadingScope.exit();
            }
            if (!fluid.isEmpty()) {
                helper.fail("Expected EMPTY fluid fallback for unloaded chunk, got " + fluid);
                return;
            }
            if (level.getChunkSource().getChunkNow(adjCx, farCz) != null) {
                helper.fail("Scoped LevelAccelerator.getFluidState loaded adjacent chunk!");
                return;
            }
            helper.succeed();
        } finally {
            ConfigManager.overrideForTests(previous);
        }
    }

    @GameTest(template = "empty", batch = "lifecycle", timeoutTicks = 120)
    public static void blockChangeFastSkipAndStationaryJamSoftFreezeWorkCleanly(final GameTestHelper helper) {
        final SableGuardConfig previous = ConfigManager.get();
        final SableGuardConfig testCfg = new SableGuardConfig(
                true, true, false, SableGuardConfig.DEFAULT_VOID_FREEZE_DEPTH,
                true, true, SableGuardConfig.DEFAULT_SOFT_ALTITUDE_CEILING_Y, true, true,
                true, 12.0D, 18.0D, 40, 25.0D, true, 100, 4,
                true, 16, 10, 100,
                true, previous.aviationGuardsEnabled(), true, true, true,
                true, true, SableGuardConfig.DEFAULT_MAX_MOTION_SPEED, true,
                SableGuardConfig.DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME, false,
                false, false, SableGuardConfig.DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK,
                512, 100, true
        );
        ConfigManager.overrideForTests(testCfg);
        GuardDiagnostics.reset();
        dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.clearAll();

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final var physicsSystem = container.physicsSystem();
        final var pipeline = physicsSystem.getPipeline();

        final BlockPos shipPos = helper.absolutePos(new BlockPos(2, 3, 2));
        level.setBlockAndUpdate(shipPos, Blocks.STONE.defaultBlockState());
        final ServerSubLevel ship = assemble(level, shipPos, List.of(shipPos));
        ship.setName("DockedCargo");

        try {
            // 1. Untracked far overworld section must fast-skip handleBlockChange.
            final var farSectionPos = net.minecraft.core.SectionPos.of((shipPos.getX() >> 4) + 50, 4, (shipPos.getZ() >> 4) + 50);
            final var dummySection = new net.minecraft.world.level.chunk.LevelChunkSection(
                    level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME));
            final long skipsBeforeUntracked = GuardDiagnostics.snapshot().blockChangeFastSkips();
            physicsSystem.handleBlockChange(
                    farSectionPos, dummySection, 8, 8, 8,
                    Blocks.STONE.defaultBlockState(), Blocks.DIRT.defaultBlockState());
            final long skipsAfterUntracked = GuardDiagnostics.snapshot().blockChangeFastSkips();
            if (skipsAfterUntracked <= skipsBeforeUntracked) {
                helper.fail("Expected untracked section handleBlockChange to fast-skip, before="
                        + skipsBeforeUntracked + ", after=" + skipsAfterUntracked);
                return;
            }

            // 2. Same-block physically equivalent change (Redstone Lamp LIT flip) vs shape-changing flip (Trapdoor OPEN).
            final var lampOff = Blocks.REDSTONE_LAMP.defaultBlockState();
            final var lampOn = lampOff.setValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT, true);
            if (!dev.cerdavia.sableserverguard.lifecycle.BlockChangePhysicsFilter.isSameBlockPhysicallyEquivalent(
                    level, shipPos, lampOff, lampOn)) {
                helper.fail("Expected RedstoneLamp LIT toggle to be classified as physically equivalent");
                return;
            }
            final var trapClosed = Blocks.OAK_TRAPDOOR.defaultBlockState();
            final var trapOpen = trapClosed.setValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN, true);
            if (dev.cerdavia.sableserverguard.lifecycle.BlockChangePhysicsFilter.isSameBlockPhysicallyEquivalent(
                    level, shipPos, trapClosed, trapOpen)) {
                helper.fail("TrapDoor OPEN toggle changes collision shape and must NOT be classified as equivalent");
                return;
            }

            // 3. Stationary high-collision sub-level auto soft-freezes even when dimension EMA is low (2.0ms < 12ms).
            ship.latestLinearVelocity.zero();
            ship.latestAngularVelocity.zero();
            for (int tick = 0; tick < 12; tick++) {
                for (int c = 0; c < 20; c++) {
                    dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.recordSubLevelCollision(
                            level, ship.getUniqueId(), 5.0D);
                }
                dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.afterPhysicsTick(
                        level, container, pipeline, 2.0D);
            }
            final var dimState = dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.getStateIfPresent(level.dimension());
            if (dimState == null || dimState.tracker.tier() != dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadPolicy.Tier.NORMAL) {
                helper.fail("Expected dimension watchdog tier to stay NORMAL at 2.0ms, got "
                        + (dimState == null ? "null" : dimState.tracker.tier()));
                return;
            }
            if (!(ship instanceof dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess pf)
                    || !pf.sableGuard$isPhysicsFrozenNow()) {
                helper.fail("Expected stationary high-collision sub-level to be auto soft-frozen");
                return;
            }
            if (GuardDiagnostics.snapshot().physicsStationaryJamFreezes() < 1L) {
                helper.fail("Expected physicsStationaryJamFreezes >= 1, got " + GuardDiagnostics.snapshot());
                return;
            }

            // 4. Plot block change immediately unfreezes automatic soft-freeze.
            final var plotChunk = ship.getPlot().getLoadedChunks().iterator().next().getChunk();
            final var plotSectionPos = net.minecraft.core.SectionPos.of(plotChunk.getPos().x, 4, plotChunk.getPos().z);
            physicsSystem.handleBlockChange(
                    plotSectionPos, dummySection, 1, 1, 1,
                    Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState());
            if (pf.sableGuard$isPhysicsFrozenNow()) {
                helper.fail("Expected plot block change to immediately unfreeze automatic stationary-jam soft-freeze");
                return;
            }

            // 5. Manual freeze must NOT be released by a plot block change.
            pf.sableGuard$setManualPhysicsFrozen(true);
            physicsSystem.handleBlockChange(
                    plotSectionPos, dummySection, 1, 1, 1,
                    Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState());
            if (!pf.sableGuard$isManuallyPhysicsFrozen()) {
                helper.fail("Manual freeze must remain active after plot block change");
                return;
            }
            pf.sableGuard$clearPhysicsFreeze();
            helper.succeed();
        } finally {
            if (!ship.isRemoved()) {
                container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED);
            }
            container.processSubLevelRemovals();
            dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.clearAll();
            ConfigManager.overrideForTests(previous);
        }
    }

    @GameTest(template = "empty", batch = "reentrancy_guard", timeoutTicks = 120)
    public static void fragileBlockCollisionReentrancyDoesNotDeadlockRapier(final GameTestHelper helper) {
        final SableGuardConfig previous = ConfigManager.get();
        ConfigManager.overrideForTests(SableGuardConfig.defaults());
        GuardDiagnostics.reset();
        dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.resetForTests();

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final var physicsSystem = container.physicsSystem();
        final var pipeline = physicsSystem.getPipeline();

        // Use a low-coordinate sky arena so Rapier's internal f32 solver has full sub-millimeter precision
        // (GameTestServer places empty templates at random +/-15M coords where f32 ULP >= 1.0 block).
        final BlockPos origin = new BlockPos(64, 100, 64);
        final BlockPos shipStart = origin.offset(0, 1, 1);
        final int baseCx = origin.getX() >> 4;
        final int baseCz = origin.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setChunkForced(baseCx + dx, baseCz + dz, true);
                level.getChunkSource().getChunk(baseCx + dx, baseCz + dz, ChunkStatus.FULL, true);
            }
        }
        final List<BlockPos> fragileWall = new ArrayList<>();
        // #sable:fragile includes minecraft:melon, minecraft:pumpkin, minecraft:ice, #minecraft:leaves (non-persistent).
        // Place a 2-thick fragile wall at dx=2..3 so the sub-level accelerates cleanly across the 1-block gap and impacts at >15 m/s.
        for (int dx = 2; dx <= 3; dx++) {
            for (int dy = -1; dy <= 3; dy++) {
                for (int dz = -1; dz <= 3; dz++) {
                    final BlockPos fp = origin.offset(dx, dy, dz);
                    level.setBlockAndUpdate(fp, Blocks.MELON.defaultBlockState());
                    fragileWall.add(fp);
                }
            }
        }
        // Place complex uncached voxel shapes adjacent to the fragile wall so breaking melon
        // forces RapierVoxelColliderBakery -> Rapier3D.newVoxelCollider(Native) if re-entered.
        final BlockPos adjacentComplexA = origin.offset(4, 1, 1);
        final BlockPos adjacentComplexB = origin.offset(2, 4, 1);
        level.setBlockAndUpdate(adjacentComplexA, Blocks.LECTERN.defaultBlockState());
        level.setBlockAndUpdate(adjacentComplexB, Blocks.BREWING_STAND.defaultBlockState());

        level.setBlockAndUpdate(shipStart, Blocks.IRON_BLOCK.defaultBlockState());
        final ServerSubLevel ram = assemble(level, shipStart, List.of(shipStart));
        ram.setName("FragileImpactRam");

        try {
            final RigidBodyHandle handle = RigidBodyHandle.of(ram);
            if (handle == null || !handle.isValid()) {
                helper.fail("Expected valid RigidBodyHandle for fragile-impact ram sub-level");
                return;
            }
            final var melonCb = dev.ryanhcode.sable.api.block.BlockWithSubLevelCollisionCallback.sable$getCallback(
                    Blocks.MELON.defaultBlockState());
            // Tick physicsSystem once first so Sable uploads the surrounding terrain chunk section into Rapier,
            // then drive the sub-level straight into the fragile melon wall well above 4.0 m/s.
            physicsSystem.tick(container);
            if (pipeline != null) {
                pipeline.wakeUp(ram);
            }
            handle.addLinearAndAngularVelocity(new Vector3d(18.0D, 0.5D, 0.0D), new Vector3d());

            int brokenFragile = 0;
            for (int tick = 0; tick < 15; tick++) {
                physicsSystem.tick(container);
                brokenFragile = 0;
                for (final BlockPos fp : fragileWall) {
                    if (level.getBlockState(fp).isAir()) {
                        brokenFragile++;
                    }
                }
                if (brokenFragile > 0) {
                    break;
                }
                if (pipeline != null) {
                    pipeline.wakeUp(ram);
                }
                handle.addLinearAndAngularVelocity(new Vector3d(6.0D, 0.5D, 0.0D), new Vector3d());
            }

            if (brokenFragile == 0) {
                final var p = ram.logicalPose().position();
                final var v = handle.getLinearVelocity();
                helper.fail(String.format(
                        "Expected high-speed ram to shatter melon during Rapier3D.step; cb=%s removed=%s pos=(%.2f,%.2f,%.2f) start=(%d,%d,%d) vel=(%.2f,%.2f,%.2f) deferred=%d",
                        melonCb, ram.isRemoved(), p.x(), p.y(), p.z(),
                        shipStart.getX(), shipStart.getY(), shipStart.getZ(),
                        v.x(), v.y(), v.z(),
                        GuardDiagnostics.snapshot().reentrantPhysicsOpsDeferred()
                ));
                return;
            }
            final long deferredAfterCrashTest = GuardDiagnostics.snapshot().reentrantPhysicsOpsDeferred();
            if (deferredAfterCrashTest < 1L) {
                helper.fail("Expected RapierPhysicsPipelineGuardMixin to defer re-entrant handleBlockChange during Rapier3D.step, got "
                        + GuardDiagnostics.snapshot());
                return;
            }
            if (dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.isInNativeStep()
                    || dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.pendingCountForTests() != 0) {
                helper.fail("RapierStepReentrancyGuard did not flush cleanly after Rapier3D.step");
                return;
            }

            // Also verify direct deferral & flush of onStatsChanged while inside a simulated native step bracket.
            if (pipeline != null) {
                dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.enterNativeStep();
                try {
                    pipeline.onStatsChanged(ram);
                    if (dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.pendingCountForTests() != 1) {
                        helper.fail("Expected onStatsChanged during native step to enqueue 1 deferred op");
                        return;
                    }
                } finally {
                    dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.exitNativeStepAndFlush();
                }
                if (dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.pendingCountForTests() != 0) {
                    helper.fail("Expected deferred onStatsChanged to flush on exitNativeStepAndFlush");
                    return;
                }
            }

            helper.succeed();
        } finally {
            if (!ram.isRemoved()) {
                container.removeSubLevel(ram, SubLevelRemovalReason.REMOVED);
            }
            container.processSubLevelRemovals();
            for (final BlockPos fp : fragileWall) {
                level.setBlockAndUpdate(fp, Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(adjacentComplexA, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(adjacentComplexB, Blocks.AIR.defaultBlockState());
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setChunkForced(baseCx + dx, baseCz + dz, false);
                }
            }
            dev.cerdavia.sableserverguard.lifecycle.RapierStepReentrancyGuard.resetForTests();
            ConfigManager.overrideForTests(previous);
        }
    }

    @GameTest(template = "empty", batch = "wave6_guard", timeoutTicks = 120)
    public static void unmannedPoweredJamAndGyroscopeSingleSubstepGuard(final GameTestHelper helper) {
        final SableGuardConfig previous = ConfigManager.get();
        final SableGuardConfig testCfg = new SableGuardConfig(
                true, true, false, SableGuardConfig.DEFAULT_VOID_FREEZE_DEPTH,
                true, true, SableGuardConfig.DEFAULT_SOFT_ALTITUDE_CEILING_Y, true, true,
                true, 12.0D, 18.0D, 40, 25.0D, true, 100, 4,
                true, 16, 10, 100,
                true, 16, 10, 200, 48.0D,
                true, previous.aviationGuardsEnabled(), true, true, true,
                true, true, SableGuardConfig.DEFAULT_MAX_MOTION_SPEED, true,
                SableGuardConfig.DEFAULT_MAX_LOCAL_BLOCK_SCAN_VOLUME, false,
                false, false, SableGuardConfig.DEFAULT_MAX_AREA_EFFECT_CLOUDS_PER_CHUNK,
                512, 100, true
        );
        ConfigManager.overrideForTests(testCfg);
        GuardDiagnostics.reset();
        dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.clearAll();

        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final var physicsSystem = container.physicsSystem();
        final var pipeline = physicsSystem.getPipeline();

        final BlockPos shipPos = helper.absolutePos(new BlockPos(2, 3, 2));
        level.setBlockAndUpdate(shipPos, Blocks.STONE.defaultBlockState());
        final ServerSubLevel ship = assemble(level, shipPos, List.of(shipPos));
        ship.setName("UnmannedMotorShip");

        try {
            // 1. Unmanned powered jammed ship (fg > 0, v < 0.05, w < 0.05, col >= 16, no nearby players)
            //    must auto soft-freeze without needing dimension EMA >= alertMs.
            final var propulsionGroup = dev.ryanhcode.sable.api.physics.force.ForceGroups.REGISTRY.iterator().next();
            ship.getOrCreateQueuedForceGroup(propulsionGroup);
            ship.latestLinearVelocity.zero();
            ship.latestAngularVelocity.zero();
            for (int tick = 0; tick < 12; tick++) {
                for (int c = 0; c < 20; c++) {
                    dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.recordSubLevelCollision(
                            level, ship.getUniqueId(), 10.0D);
                }
                dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.afterPhysicsTick(
                        level, container, pipeline, 2.0D);
            }
            if (!(ship instanceof dev.cerdavia.sableserverguard.access.PhysicsFrozenSubLevelAccess pf)
                    || !pf.sableGuard$isPhysicsFrozenNow()
                    || !pf.sableGuard$isUnmannedPoweredAutoFrozen()) {
                helper.fail("Expected unmanned powered jammed sub-level to be auto soft-frozen");
                return;
            }
            if (GuardDiagnostics.snapshot().physicsUnmannedPoweredJamFreezes() < 1L) {
                helper.fail("Expected physicsUnmannedPoweredJamFreezes >= 1, got " + GuardDiagnostics.snapshot());
                return;
            }

            // 2. Plot block change immediately unfreezes unmanned powered auto-freeze.
            final var dummySection = new net.minecraft.world.level.chunk.LevelChunkSection(
                    level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME));
            final var plotChunk = ship.getPlot().getLoadedChunks().iterator().next().getChunk();
            final var plotSectionPos = net.minecraft.core.SectionPos.of(plotChunk.getPos().x, 4, plotChunk.getPos().z);
            physicsSystem.handleBlockChange(
                    plotSectionPos, dummySection, 1, 1, 1,
                    Blocks.STONE.defaultBlockState(), Blocks.STONE.defaultBlockState());
            if (pf.sableGuard$isPhysicsFrozenNow() || pf.sableGuard$isUnmannedPoweredAutoFrozen()) {
                helper.fail("Expected plot block change to immediately clear unmanned powered auto-freeze");
                return;
            }

            // 3. PhysicsSubstepTracker must advance on every tickPipelinePhysics invocation.
            final long seqBefore = dev.cerdavia.sableserverguard.lifecycle.PhysicsSubstepTracker.currentPhysicsTickSeq();
            physicsSystem.tick(container);
            final long seqAfter = dev.cerdavia.sableserverguard.lifecycle.PhysicsSubstepTracker.currentPhysicsTickSeq();
            if (seqAfter <= seqBefore) {
                helper.fail("Expected PhysicsSubstepTracker to advance on physicsSystem.tick, before="
                        + seqBefore + ", after=" + seqAfter);
                return;
            }

            // 4. If Create: Aeroworks is present at runtime, verify AeroworksGyroscopeGuardMixin applies
            //    and prevents GyroscopeController#step from stalling when partial stays 1.0 across ticks.
            try {
                final Class<?> gyroCtrlClass = Class.forName("com.mred231.aeroworks.content.gyroscope.GyroscopeController");
                if (!SableGuardMixinPlugin.appliedMixins().contains("lifecycle.AeroworksGyroscopeGuardMixin")) {
                    helper.fail("Aeroworks present but lifecycle.AeroworksGyroscopeGuardMixin was not applied");
                    return;
                }
                final Method tickMethod = gyroCtrlClass.getMethod(
                        "tick", ServerSubLevel.class, double.class, RigidBodyHandle.class, double.class);
                final RigidBodyHandle handle = RigidBodyHandle.of(ship);
                final long stallsBefore = GuardDiagnostics.snapshot().gyroscopeStallsPrevented();

                // Tick A (single-substep partial = 1.0): 1st gyro executes, 2nd gyro deduplicates.
                dev.cerdavia.sableserverguard.lifecycle.PhysicsSubstepTracker.beginPhysicsTick();
                tickMethod.invoke(null, ship, 1.0D, handle, 0.05D);
                tickMethod.invoke(null, ship, 1.0D, handle, 0.05D);
                final long stallsAfterTickA = GuardDiagnostics.snapshot().gyroscopeStallsPrevented();

                // Tick B (single-substep partial = 1.0 again): 1st gyro must NOT stall (counter increments once),
                // 2nd gyro on same tick must still deduplicate (counter does NOT increment a second time).
                dev.cerdavia.sableserverguard.lifecycle.PhysicsSubstepTracker.beginPhysicsTick();
                tickMethod.invoke(null, ship, 1.0D, handle, 0.05D);
                final long stallsAfterTickBFirst = GuardDiagnostics.snapshot().gyroscopeStallsPrevented();
                tickMethod.invoke(null, ship, 1.0D, handle, 0.05D);
                final long stallsAfterTickBSecond = GuardDiagnostics.snapshot().gyroscopeStallsPrevented();

                if (stallsAfterTickA != stallsBefore
                        || stallsAfterTickBFirst != stallsBefore + 1L
                        || stallsAfterTickBSecond != stallsBefore + 1L) {
                    helper.fail(String.format(
                            "Unexpected Aeroworks gyroscope single-substep guard counts: before=%d, afterA=%d, afterB1=%d, afterB2=%d",
                            stallsBefore, stallsAfterTickA, stallsAfterTickBFirst, stallsAfterTickBSecond));
                    return;
                }
            } catch (final ClassNotFoundException ignored) {
                // Aeroworks not installed in this GameTest runtime; skip optional runtime assertion.
            } catch (final ReflectiveOperationException ex) {
                helper.fail("Failed reflecting Aeroworks GyroscopeController: " + ex);
                return;
            }

            helper.succeed();
        } finally {
            if (!ship.isRemoved()) {
                container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED);
            }
            container.processSubLevelRemovals();
            dev.cerdavia.sableserverguard.lifecycle.PhysicsOverloadGuard.clearAll();
            ConfigManager.overrideForTests(previous);
        }
    }

    @GameTest(template = "empty", batch = "waystone_held_move", timeoutTicks = 120)
    public static void snatchFollowsHeldShipBeforeNextSave(final GameTestHelper helper) {
        final ServerLevel level = helper.getLevel();
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final var map = container.getHoldingChunkMap();
        final BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(source, Blocks.STONE.defaultBlockState());
        final ServerSubLevel body = assemble(level, source, List.of(source));
        final UUID id = body.getUniqueId();
        map.saveAll();
        final var saved = body.getLastSerializationPointer();
        final var destination = new net.minecraft.world.level.ChunkPos(saved.chunkPos().x + 55, saved.chunkPos().z);
        map.moveToUnloaded(body, destination);
        container.processSubLevelRemovals();
        final var held = map.getHoldingSubLevel(id);
        if (held == null || !saved.equals(held.pointer()) || container.getSubLevel(id) != null) {
            helper.fail("Expected held body with previous save pointer before next save");
            return;
        }
        map.snatchAndLoad(saved, id);
        final var restored = container.getSubLevel(id);
        if (restored == null || map.getHoldingSubLevel(id) != null) {
            helper.fail("Stale chunk key failed to retrieve the currently held ship");
            return;
        }
        map.saveAll();
        final var slot = ((ServerSubLevel) restored).getLastSerializationPointer();
        final var persisted = map.getStorage().attemptLoadSubLevel(slot.chunkPos(), slot.local());
        if (persisted == null || !id.equals(persisted.uuid())) {
            helper.fail("Restored ship did not persist under its own UUID");
            return;
        }
        helper.succeed();
    }
}
