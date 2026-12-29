package dev.cerdavia.sableserverguard.gametest;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.physics.impl.none.StaticPhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.util.Unit;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.joml.Quaterniond;
import org.joml.Vector3dc;
import java.lang.reflect.Method;
import dev.cerdavia.sableserverguard.aviation.SableLaserRayHelper;
import dev.ryanhcode.sable.companion.math.Pose3d;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Vector3d;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import dev.cerdavia.sableserverguard.SableGuardMixinPlugin;
import dev.cerdavia.sableserverguard.SableServerGuard;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(SableServerGuard.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AviationGameTests {
    private AviationGameTests() {}

    private static boolean withoutSimulated(GameTestHelper helper) {
        if (SableGuardMixinPlugin.isSimulatedDetected()) return false;
        helper.succeed();
        return true;
    }

    @GameTest(template = "empty", batch = "magnet", timeoutTicks = 100)
    public static void distantMagnetSkipsParticles(GameTestHelper helper) throws ReflectiveOperationException {
        if (withoutSimulated(helper)) return;
        ServerLevel level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(5, 2, 2));
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simulated:redstone_magnet"));
        long before = AviationCounters.MAGNET_SKIPS.total();
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        level.setBlockAndUpdate(pos.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        var magnet = level.getBlockEntity(pos);
        magnet.getClass().getMethod("updateSignal").invoke(magnet);
        helper.runAfterDelay(50, () -> {
            helper.assertTrue(AviationCounters.MAGNET_SKIPS.total() > before, "Expected magnet particle suppression");
            helper.succeed();
        });
    }

    @GameTest(template = "empty", batch = "engine")
    public static void steadySuperheatDoesNotRebuildNetwork(GameTestHelper helper) throws ReflectiveOperationException {
        if (withoutSimulated(helper)) return;
        var pos = helper.absolutePos(new BlockPos(4, 3, 2));
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simulated:red_portable_engine"));
        helper.getLevel().setBlockAndUpdate(pos, block.defaultBlockState().setValue(BlockStateProperties.LIT, true));
        var engine = helper.getLevel().getBlockEntity(pos);
        var type = engine.getClass();
        type.getMethod("setCurrentBurnTime", int.class).invoke(engine, 400);
        type.getMethod("setSuperHeated", boolean.class).invoke(engine, true);
        long before = AviationCounters.ENGINE_SKIPS.total();
        for (int i = 0; i < 6; ++i) type.getMethod("tick").invoke(engine);
        helper.assertTrue(AviationCounters.ENGINE_SKIPS.total() - before >= 5, "Repeated engine rebuild");
        helper.assertTrue(Math.abs((Float) type.getMethod("getGeneratedSpeed").invoke(engine)) >= 63f,
                "Superheated engine lost speed");

        // Refuel inside tick so the HEAD capture sees hot, but the engine never stops burning.
        Object inventory = type.getField("inventory").get(engine);
        Object slot = inventory.getClass().getField("slot").get(inventory);
        slot.getClass().getMethod("setStack", ItemStack.class).invoke(slot, new ItemStack(Items.COAL));
        type.getMethod("setCurrentBurnTime", int.class).invoke(engine, 1);
        float hotSpeed = Math.abs((Float) type.getMethod("getSpeed").invoke(engine));
        type.getMethod("tick").invoke(engine);
        helper.assertTrue(!(Boolean) type.getMethod("isSuperHeated").invoke(engine)
                && (Integer) type.getMethod("getCurrentBurnTime").invoke(engine) > 0, "Expected regular fuel");
        float speed = Math.abs((Float) type.getMethod("getSpeed").invoke(engine));
        helper.assertTrue(speed > 0 && speed * 2 == hotSpeed, "Exiting superheat did not halve network speed");
        helper.succeed();
    }

    private static net.minecraft.world.level.block.state.BlockState createBlock(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:" + id)).defaultBlockState();
    }

    // Keep optional types out of method descriptors, including those scanned by NeoForge.
    private static BlockHitResult cast(Object host, Vec3 from, Vec3 to, float length) throws ReflectiveOperationException {
        var type = Class.forName("dev.simulated_team.simulated.content.blocks.lasers.LaserBehaviour");
        var smart = Class.forName("com.simibubi.create.foundation.blockEntity.SmartBlockEntity");
        var pair = Class.forName("net.createmod.catnip.data.Couple")
                .getMethod("create", Object.class, Object.class).invoke(null, from, to);
        Object laser = type.getConstructor(smart, Supplier.class, Supplier.class)
                .newInstance(host, (Supplier<Object>) () -> pair, (Supplier<Float>) () -> length);
        type.getMethod("tick").invoke(laser);
        return (BlockHitResult) type.getMethod("getBlockHitResult").invoke(laser);
    }

    @GameTest(template = "empty", batch = "rope")
    public static void ropeRequiresBothEndpoints(GameTestHelper helper) throws ReflectiveOperationException {
        if (withoutSimulated(helper)) return;
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos far = new BlockPos(300016, 64, 300016);
        String pkg = "dev.simulated_team.simulated.content.blocks.rope.strand.server.";
        var strand = Class.forName(pkg + "ServerRopeStrand");
        var point = Class.forName(pkg + "RopeAttachmentPoint");
        var attachment = Class.forName(pkg + "RopeAttachment");
        Object start = point.getField("START").get(null);
        Object end = point.getField("END").get(null);
        Object rope = strand.getConstructor(UUID.class, java.util.Collection.class).newInstance(
                UUID.randomUUID(), List.of(new Vector3d(0, 64, 0), new Vector3d(1, 64, 0)));
        var make = attachment.getConstructor(point, UUID.class, BlockPos.class);
        var add = strand.getMethod("addAttachment", ServerLevel.class, point, attachment);
        var loaded = strand.getMethod("areAttachmentsLoaded", ServerLevel.class);
        add.invoke(rope, level, start, make.newInstance(start, null, pos));
        add.invoke(rope, level, end, make.newInstance(end, null, pos.east()));
        helper.assertTrue((boolean) loaded.invoke(rope, level), "Loaded rope rejected");
        var chunks = level.getChunkSource();
        helper.assertTrue(chunks.getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null, "Far chunk already loaded");
        Object farEnd = make.newInstance(end, null, far);
        add.invoke(rope, level, end, farEnd);
        helper.assertTrue(!(boolean) loaded.invoke(rope, level), "Unloaded endpoint accepted");
        long before = AviationCounters.ROPE_READS_BLOCKED.total();
        var apply = strand.getDeclaredMethod("applyAttachment", attachment, ServerLevel.class);
        apply.setAccessible(true);
        apply.invoke(rope, farEnd, level);
        helper.assertTrue(chunks.getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null, "Rope loaded a distant chunk");
        helper.assertTrue(AviationCounters.ROPE_READS_BLOCKED.total() > before, "Missing guarded rope read");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "laser_clamps", timeoutTicks = 40)
    public static void simulatedLaserClampsBeforeUnloadedChunkAndPreservesLoadedHit(GameTestHelper helper) throws ReflectiveOperationException {
        if (withoutSimulated(helper)) return;
        long baseline = AviationCounters.LASER_CLAMPS.total();
        ServerLevel level = helper.getLevel();
        ServerChunkCache chunkSource = level.getChunkSource();

        // Place a real SmartBlockEntity (Create shaft) as host for LaserBehaviour well above arena floor
        BlockPos hostPos = helper.absolutePos(new BlockPos(1, 5, 1));
        BlockPos targetStone = hostPos.east(4);
        level.setBlockAndUpdate(hostPos, createBlock("shaft"));
        for (int dx = 1; dx <= 3; dx++) {
            level.setBlockAndUpdate(hostPos.east(dx), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(targetStone, Blocks.STONE.defaultBlockState());

        var hostBe = level.getBlockEntity(hostPos);
        if (hostBe == null) {
            helper.fail("Expected SmartBlockEntity at " + hostPos);
            return;
        }

        // Case 1: Fully loaded ray MUST hit targetStone with 0 clamps
        Vec3 from1 = Vec3.atCenterOf(hostPos).add(0.6, 0.0, 0.0);
        Vec3 to1 = Vec3.atCenterOf(hostPos).add(8.0, 0.0, 0.0);
        BlockHitResult hit1 = cast(hostBe, from1, to1, 16f);
        if (hit1 == null || hit1.getType() != HitResult.Type.BLOCK || !hit1.getBlockPos().equals(targetStone)) {
            helper.fail("Loaded laser failed to hit stone at " + targetStone
                + ", got type=" + (hit1 == null ? "null" : hit1.getType())
                + " pos=" + (hit1 == null ? "null" : hit1.getBlockPos())
                + " state=" + (hit1 == null ? "null" : level.getBlockState(hit1.getBlockPos()))
                + " clamped=" + (AviationCounters.LASER_CLAMPS.total() - baseline));
            return;
        }
        if ((AviationCounters.LASER_CLAMPS.total() - baseline) != 0) {
            helper.fail("Loaded laser should not be clamped, clamped=" + (AviationCounters.LASER_CLAMPS.total() - baseline));
            return;
        }

        // Case 2: Long ray aimed from loaded chunk into a verified unloaded chunk MUST clamp without loading it
        int startCx = hostPos.getX() >> 4;
        int startCz = hostPos.getZ() >> 4;
        int unloadedCx = startCx + 1;
        while (chunkSource.getChunkNow(unloadedCx, startCz) != null && unloadedCx < startCx + 64) {
            unloadedCx++;
        }
        if (chunkSource.getChunkNow(unloadedCx, startCz) != null) {
            helper.fail("Could not find unloaded chunk east of test arena");
            return;
        }

        Vec3 from2 = new Vec3(hostPos.getX() + 0.5, hostPos.getY() + 3.5, hostPos.getZ() + 0.5);
        Vec3 to2 = new Vec3((unloadedCx << 4) + 12.0, hostPos.getY() + 3.5, hostPos.getZ() + 0.5);
        cast(hostBe, from2, to2, 512f);

        if ((AviationCounters.LASER_CLAMPS.total() - baseline) < 1) {
            helper.fail("Expected far laser ray into unloaded chunk to be clamped");
            return;
        }
        if (chunkSource.getChunkNow(unloadedCx, startCz) != null) {
            helper.fail("Far laser synchronously loaded unloaded chunk (" + unloadedCx + "," + startCz + ")!");
            return;
        }

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "neighbours_pruned", timeoutTicks = 40)
    public static void rotationPropagatorPrunesUnloadedNeighborsBeforeSimulated(GameTestHelper helper) throws ReflectiveOperationException {
        if (withoutSimulated(helper)) return;
        long baseline = AviationCounters.NEIGHBOURS_PRUNED.total();
        ServerLevel level = helper.getLevel();
        ServerChunkCache chunkSource = level.getChunkSource();

        // Find the east-most loaded chunk in the arena whose +X neighbor is unloaded
        BlockPos origin = helper.absolutePos(new BlockPos(0, 2, 0));
        int cz = origin.getZ() >> 4;
        int loadedEdgeCx = origin.getX() >> 4;
        while (chunkSource.getChunkNow(loadedEdgeCx + 1, cz) != null && loadedEdgeCx < (origin.getX() >> 4) + 64) {
            loadedEdgeCx++;
        }
        int unloadedEastCx = loadedEdgeCx + 1;
        if (chunkSource.getChunkNow(loadedEdgeCx, cz) == null || chunkSource.getChunkNow(unloadedEastCx, cz) != null) {
            helper.fail("Could not locate loaded/unloaded chunk boundary at cz=" + cz);
            return;
        }

        // Construct a Z-axis Create LARGE_COGWHEEL right on the east edge (x % 16 == 15) of the loaded chunk.
        // Unlike plain Shafts (which only check 6 faces with isLoaded), Large Cogwheels emit diagonal
        // addPropagationLocations (x+1, y+-1, z) across the chunk boundary WITHOUT checking isLoaded —
        // which Simulated's ExtraKinetics mixin then passes straight to level.getBlockState(pos)!
        BlockPos edgeCogPos = new BlockPos((loadedEdgeCx << 4) + 15, origin.getY(), (cz << 4) + 8);
        var state = createBlock("large_cogwheel").setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
        var cogBe = ((net.minecraft.world.level.block.EntityBlock) state.getBlock()).newBlockEntity(edgeCogPos, state);
        cogBe.setLevel(level);

        if (chunkSource.getChunkNow(unloadedEastCx, cz) != null) {
            helper.fail("Precondition failed: unloadedEastCx was already loaded before handleAdded");
            return;
        }

        // Trigger RotationPropagator.handleAdded -> calls getPotentialNeighbourLocations ->
        // our priority-500 guard MUST prune diagonal unloaded positions BEFORE Simulated's ExtraKinetics inspects them!
        Class.forName("com.simibubi.create.content.kinetics.RotationPropagator")
                .getMethod("handleAdded", net.minecraft.world.level.Level.class, BlockPos.class,
                        Class.forName("com.simibubi.create.content.kinetics.base.KineticBlockEntity"))
                .invoke(null, level, edgeCogPos, cogBe);

        if ((AviationCounters.NEIGHBOURS_PRUNED.total() - baseline) < 1) {
            helper.fail("Expected unloaded neighbor on chunk boundary to be pruned, count="
                + (AviationCounters.NEIGHBOURS_PRUNED.total() - baseline));
            return;
        }
        if (chunkSource.getChunkNow(unloadedEastCx, cz) != null) {
            helper.fail("RotationPropagator + Simulated synchronously loaded unloaded neighbor chunk ("
                + unloadedEastCx + "," + cz + ")!");
            return;
        }

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "v138_sable_projected_laser_clamp", timeoutTicks = 60)
    public static void v138_sableProjectedLaserClampPreventsUnloadedChunkLoads(GameTestHelper helper) throws ReflectiveOperationException {
        if (withoutSimulated(helper)) return;
        long baseline = AviationCounters.LASER_CLAMPS.total();
        ServerLevel level = helper.getLevel();
        ServerChunkCache chunkSource = level.getChunkSource();

        BlockPos shipAnchor = helper.absolutePos(new BlockPos(2, 6, 2));
        BlockPos shaftWorldPos = shipAnchor.above();
        BlockPos planksWorldPos = shaftWorldPos.west();

        level.setBlockAndUpdate(shaftWorldPos, createBlock("shaft"));
        level.setBlockAndUpdate(planksWorldPos, Blocks.OAK_PLANKS.defaultBlockState());
        var blocks = List.of(shaftWorldPos, planksWorldPos);
        var subLevel = dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(
                level, shipAnchor, blocks, dev.ryanhcode.sable.companion.math.BoundingBox3i.from(blocks));
        var plotShaftPos = subLevel.getPlot().getLoadedChunks().stream()
                .flatMap(holder -> holder.getChunk().getBlockEntities().keySet().stream())
                .filter(pos -> level.getBlockState(pos).is(createBlock("shaft").getBlock()))
                .findFirst().orElseThrow();

        int startCx = shaftWorldPos.getX() >> 4;
        int startCz = shaftWorldPos.getZ() >> 4;
        int unloadedCx = startCx + 1;
        while (chunkSource.getChunkNow(unloadedCx, startCz) != null && unloadedCx < startCx + 64) {
            unloadedCx++;
        }
        if (chunkSource.getChunkNow(unloadedCx, startCz) != null) {
            subLevel.markRemoved();
            helper.fail("Could not find unloaded Overworld chunk east of arena");
            return;
        }
        final int targetUnloadedCx = unloadedCx;

        helper.runAfterDelay(2, () -> {
            BlockPos worldTargetStone = null;
            int targetStoneCx = 0;
            int targetStoneCz = 0;
            boolean targetChunkForcedByTest = false;
            try {
                if (subLevel.isRemoved()) {
                    helper.fail("Sable sub-level was unexpectedly removed before laser checks");
                    return;
                }
                var plotHostBe = level.getBlockEntity(plotShaftPos);
                if (plotHostBe == null) {
                    helper.fail("Expected SmartBlockEntity in Sable plot at " + plotShaftPos);
                    return;
                }

                // Snapshot pose and normalize orientation to identity for deterministic geometry checks
                Pose3d origPose = new Pose3d(subLevel.logicalPose());
                subLevel.logicalPose().orientation().identity();
                Vec3 plotFrom = Vec3.atCenterOf(plotShaftPos).add(0.6, 0.0, 0.0);

                // A. Loaded Overworld block hit from Sable ship: place target stone directly along the
                //    projected ray (4 blocks east of projected origin) and ensure clear air in between.
                Vec3 plotToLoaded = Vec3.atCenterOf(plotShaftPos).add(8.0, 0.0, 0.0);
                SableLaserRayHelper.WorldRay rayA =
                    SableLaserRayHelper.resolveToWorldSpace(level, plotFrom, plotToLoaded);
                if (rayA == null) {
                    helper.fail("Expected SableLaserRayHelper.resolveToWorldSpace to project rayA");
                    return;
                }
                worldTargetStone = BlockPos.containing(rayA.from().lerp(rayA.to(), 0.5));
                targetStoneCx = worldTargetStone.getX() >> 4;
                targetStoneCz = worldTargetStone.getZ() >> 4;
                if (chunkSource.getChunkNow(targetStoneCx, targetStoneCz) == null) {
                    level.setChunkForced(targetStoneCx, targetStoneCz, true);
                    targetChunkForcedByTest = true;
                }
                for (int step = 1; step <= 8; step++) {
                    BlockPos along = BlockPos.containing(rayA.from().lerp(rayA.to(), step / 16.0));
                    if (!along.equals(worldTargetStone) && !level.getBlockState(along).isAir()) {
                        level.setBlockAndUpdate(along, Blocks.AIR.defaultBlockState());
                    }
                }
                level.setBlockAndUpdate(worldTargetStone, Blocks.STONE.defaultBlockState());

                BlockHitResult hitA = cast(plotHostBe, plotFrom, plotToLoaded, 16f);
                if (hitA == null || hitA.getType() != HitResult.Type.BLOCK || !hitA.getBlockPos().equals(worldTargetStone)) {
                    helper.fail("SubLevel laser failed to hit loaded Overworld stone at " + worldTargetStone
                        + " (rayA=" + rayA.from() + " -> " + rayA.to() + ")"
                        + ", got type=" + (hitA == null ? "null" : hitA.getType())
                        + " pos=" + (hitA == null ? "null" : hitA.getBlockPos()));
                    return;
                }

                // B. Vertical plot-space laser (plotCx == endPlotCx && plotCz == endPlotCz!) on a
                //    90-degree Z-rotated ship projects horizontally +X straight into targetUnloadedCx!
                //    Before v1.3.8, ChunkRayClamper saw plotCx==endPlotCx and skipped clamping completely.
                double distToUnloaded = ((targetUnloadedCx << 4) + 12.0) - rayA.from().x;
                subLevel.logicalPose().orientation().identity().rotateZ(Math.PI / 2.0);
                Vec3 vertPlotFrom = Vec3.atCenterOf(plotShaftPos).add(0.0, -0.6, 0.0);
                Vec3 vertPlotTo = vertPlotFrom.add(0.0, -(distToUnloaded + 32.0), 0.0);
                SableLaserRayHelper.WorldRay rayB =
                    SableLaserRayHelper.resolveToWorldSpace(level, vertPlotFrom, vertPlotTo);
                if (rayB == null || (net.minecraft.util.Mth.floor(rayB.to().x) >> 4) < targetUnloadedCx) {
                    helper.fail("Test setup error: pitched vertical rayB did not reach targetUnloadedCx="
                        + targetUnloadedCx + ", rayB=" + rayB);
                    return;
                }

                long clampedBeforeB = (AviationCounters.LASER_CLAMPS.total() - baseline);
                cast(plotHostBe, vertPlotFrom, vertPlotTo, (float) (distToUnloaded + 32.0));
                if ((AviationCounters.LASER_CLAMPS.total() - baseline) <= clampedBeforeB) {
                    helper.fail("Expected pitched vertical SubLevel laser into unloaded Overworld chunk to be clamped!");
                    return;
                }
                if (chunkSource.getChunkNow(targetUnloadedCx, startCz) != null) {
                    helper.fail("Pitched vertical SubLevel laser synchronously loaded Overworld chunk ("
                        + targetUnloadedCx + "," + startCz + ")!");
                    return;
                }

                // C. Out-of-plot endpoint (toSub == null): 4096-block plot ray MUST project cleanly with
                //    fromSub's pose (world length ~4096) instead of leaving `to` unprojected at 20M+ coords.
                Vec3 outOfPlotTo = plotFrom.add(4096.0, 0.0, 0.0);
                SableLaserRayHelper.WorldRay projectedC =
                    SableLaserRayHelper.resolveToWorldSpace(level, plotFrom, outOfPlotTo);
                if (projectedC == null) {
                    helper.fail("Expected SableLaserRayHelper.resolveToWorldSpace to project plot ray");
                    return;
                }
                double projectedLen = projectedC.from().distanceTo(projectedC.to());
                if (Math.abs(projectedLen - 4096.0) > 1.0) {
                    helper.fail("Out-of-plot laser endpoint projected to wrong length: " + projectedLen);
                    return;
                }

                // D. Ship positioned over an unloaded Overworld chunk: castRay returns MISS with BlockPos
                //    in loaded plot chunk so OpticalSensorBlockEntity#checkFilter's unconditional
                //    level.getBlockState(hit.getBlockPos()) loads ZERO Overworld chunks!
                subLevel.logicalPose().position().set(
                    (targetUnloadedCx << 4) + 8.0,
                    80.0,
                    (startCz << 4) + 8.0
                );
                long clampedBeforeD = (AviationCounters.LASER_CLAMPS.total() - baseline);
                BlockHitResult hitD = cast(plotHostBe, plotFrom, plotToLoaded, 16f);
                if (hitD == null || hitD.getType() != HitResult.Type.MISS) {
                    helper.fail("Expected MISS when SubLevel is over unloaded Overworld chunk, got " + hitD);
                    return;
                }
                if ((AviationCounters.LASER_CLAMPS.total() - baseline) <= clampedBeforeD) {
                    helper.fail("Expected laserRaysClamped to increment when SubLevel origin is over unloaded chunk");
                    return;
                }
                // Simulate OpticalSensorBlockEntity#checkFilter unconditional getBlockState on MISS
                level.getBlockState(hitD.getBlockPos());
                if (chunkSource.getChunkNow(targetUnloadedCx, startCz) != null) {
                    helper.fail("MISS BlockPos from unloaded-origin SubLevel laser triggered synchronous Overworld chunk load!");
                    return;
                }

                // Restore pose cleanly before teardown
                subLevel.logicalPose().set(origPose);
                helper.succeed();
            } catch (Throwable t) {
                helper.fail("v138 Sable-projected laser test threw: " + t);
            } finally {
                if (!subLevel.isRemoved()) {
                    subLevel.markRemoved();
                }
                if (worldTargetStone != null) {
                    level.setBlockAndUpdate(worldTargetStone, Blocks.AIR.defaultBlockState());
                }
                if (targetChunkForcedByTest) {
                    level.setChunkForced(targetStoneCx, targetStoneCz, false);
                }
            }
        });
    }

    private static final class TestVelocityPipeline extends StaticPhysicsPipeline {
        final Vector3d linear = new Vector3d();
        final Vector3d angular = new Vector3d();

        @Override
        public Vector3d getLinearVelocity(PhysicsPipelineBody body, Vector3d dest) {
            return dest.set(this.linear);
        }

        @Override
        public Vector3d getAngularVelocity(PhysicsPipelineBody body, Vector3d dest) {
            return dest.set(this.angular);
        }

        @Override
        public void addLinearAndAngularVelocity(PhysicsPipelineBody body, Vector3dc deltaLin, Vector3dc deltaAng) {
            this.linear.add(deltaLin);
            this.angular.add(deltaAng);
        }
    }

    private static ChunkPos findUnloadedChunk(ServerLevel level, int baseCx, int baseCz) {
        ServerChunkCache src = level.getChunkSource();
        for (int off = 0; off < 64; off++) {
            int cx = baseCx + off * 3;
            int cz = baseCz + off * 3;
            if (src.getChunkNow(cx, cz) == null && src.getChunkNow(cx + 1, cz) == null) {
                return new ChunkPos(cx, cz);
            }
        }
        throw new AssertionError("Could not find unloaded chunk pair near " + baseCx + "," + baseCz);
    }

    @GameTest(template = "empty", batch = "sable_tickets", timeoutTicks = 40)
    public static void sableInhabitAndAddTicketNeverSyncLoadUnloadedChunk(GameTestHelper helper) {
        long waits = AviationCounters.TICKET_WAITS.total();
        long blocked = AviationCounters.BLOCKED_TICKETS.total();
        ServerLevel level = helper.getLevel();
        ServerChunkCache chunkSource = level.getChunkSource();
        ChunkPos far = findUnloadedChunk(level, 4200, 4200);

        PhysicsChunkTicketManager mgr = new PhysicsChunkTicketManager();
        DistanceManager dm = chunkSource.chunkMap.getDistanceManager();
        UUID fakeSubLevelId = UUID.randomUUID();
        long chunkLong = far.toLong();

        try {
            Method inhabit = PhysicsChunkTicketManager.class.getDeclaredMethod(
                "inhabitChunk",
                ServerLevel.class, DistanceManager.class, UUID.class, long.class, long.class, int.class, int.class
            );
            inhabit.setAccessible(true);
            inhabit.invoke(mgr, level, dm, fakeSubLevelId, level.getGameTime(), chunkLong, far.x, far.z);

            Method addTicket = PhysicsChunkTicketManager.class.getDeclaredMethod(
                "addTicket",
                Level.class, PhysicsPipeline.class, SectionPos.class, int.class, int.class, int.class, int.class, long.class
            );
            addTicket.setAccessible(true);
            Object res = addTicket.invoke(
                mgr, level, new StaticPhysicsPipeline(),
                SectionPos.of(far.x, 4, far.z), far.x, 4, far.z,
                level.getSectionIndexFromSectionY(4), level.getGameTime()
            );

            // Must NOT have synchronously generated/loaded the far chunk on main thread
            if (chunkSource.getChunkNow(far.x, far.z) != null) {
                helper.fail("Unloaded chunk " + far + " was synchronously loaded by inhabitChunk/addTicket!");
                return;
            }
            if (res != null) {
                helper.fail("Expected addTicket to return null for unready chunk, got " + res);
                return;
            }
            if ((AviationCounters.TICKET_WAITS.total() - waits) < 1 || (AviationCounters.BLOCKED_TICKETS.total() - blocked) < 1) {
                helper.fail("Expected async wait & blocked addTicket counters >= 1, got waits="
                    + (AviationCounters.TICKET_WAITS.total() - waits) + " blockedAdd=" + (AviationCounters.BLOCKED_TICKETS.total() - blocked));
                return;
            }
            // Async ticket MUST still have been registered in DistanceManager
            Method dbgMethod = DistanceManager.class.getDeclaredMethod("getTicketDebugString", long.class);
            dbgMethod.setAccessible(true);
            String ticketDbg = String.valueOf(dbgMethod.invoke(dm, chunkLong));
            if (!ticketDbg.contains("sable_sub_level_loaded")) {
                helper.fail("Expected DistanceManager to receive async SUB_LEVEL_LOADED ticket for " + far
                    + ", got debug=" + ticketDbg);
                return;
            }

            // Clean up forced inhabited ticket via expireForcedInhabitedChunks(gameTime + 100)
            Method expire = PhysicsChunkTicketManager.class.getDeclaredMethod(
                "expireForcedInhabitedChunks", long.class, DistanceManager.class
            );
            expire.setAccessible(true);
            expire.invoke(mgr, level.getGameTime() + 100L, dm);
        } catch (Exception e) {
            helper.fail("Reflection/invocation error: " + e);
            return;
        }

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "sable_tickets", timeoutTicks = 40)
    public static void sableSoftBrakeDampensVelocityAtUnloadedChunkEdge(GameTestHelper helper) {
        long brakes = AviationCounters.SOFT_BRAKES.total();
        ServerLevel level = helper.getLevel();
        ServerChunkCache chunkSource = level.getChunkSource();
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SubLevelPhysicsSystem physicsSystem = SubLevelPhysicsSystem.get(level);
        if (container == null || physicsSystem == null) {
            helper.fail("Sable container or physicsSystem not initialized on ServerLevel");
            return;
        }

        ChunkPos far = findUnloadedChunk(level, 4600, 4600);
        double worldX = (far.x << 4) + 8.0;
        double worldZ = (far.z << 4) + 8.0;

        ServerSubLevel sl = (ServerSubLevel) container.allocateNewSubLevel(
            new Pose3d(new Vector3d(worldX, 80.0, worldZ), new Quaterniond(), new Vector3d(), new Vector3d(1.0, 1.0, 1.0))
        );
        // Align rotationPoint to plotCenter so plotCenter maps exactly to (worldX, 80, worldZ) in world space
        BlockPos plotCenter = sl.getPlot().getCenterBlock();
        sl.logicalPose().rotationPoint().set(plotCenter.getX(), plotCenter.getY(), plotCenter.getZ());
        sl.getPlot().setBoundingBox(new BoundingBox3i(
            plotCenter.getX() - 2, plotCenter.getY() - 2, plotCenter.getZ() - 2,
            plotCenter.getX() + 2, plotCenter.getY() + 2, plotCenter.getZ() + 2
        ));
        sl.updateBoundingBox();
        container.addForceLoadTicket(sl, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);

        try {
            TestVelocityPipeline testPipe = new TestVelocityPipeline();
            testPipe.linear.set(30.0, -2.0, 0.0);
            testPipe.angular.set(0.0, 2.0, 0.0);

            PhysicsChunkTicketManager isolatedMgr = new PhysicsChunkTicketManager();
            isolatedMgr.update(level, container, physicsSystem, testPipe, 0.05);

            // Chunk must NOT be synchronously loaded on the main thread
            if (chunkSource.getChunkNow(far.x, far.z) != null) {
                helper.fail("update() synchronously loaded far chunk " + far);
                return;
            }
            if ((AviationCounters.SOFT_BRAKES.total() - brakes) < 1) {
                var bb = sl.boundingBox();
                helper.fail("Expected soft-brake to trigger at unloaded chunk edge, count=" + (AviationCounters.SOFT_BRAKES.total() - brakes)
                    + " bbox=[" + bb.minX() + "," + bb.minZ() + ".." + bb.maxX() + "," + bb.maxZ() + "] far=" + far);
                return;
            }
            if (testPipe.linear.length() > 3.5) {
                helper.fail("Expected linear speed damped from ~30 m/s to <3.5 m/s in 1 tick, got " + testPipe.linear);
                return;
            }

            // Second tick should dampen to near-zero hover
            isolatedMgr.update(level, container, physicsSystem, testPipe, 0.05);
            if (testPipe.linear.length() > 0.5) {
                helper.fail("Expected linear speed damped to <0.5 m/s after 2 ticks, got " + testPipe.linear);
                return;
            }

            // Expire tickets cleanly
            Method expire = PhysicsChunkTicketManager.class.getDeclaredMethod(
                "expireForcedInhabitedChunks", long.class, DistanceManager.class
            );
            expire.setAccessible(true);
            expire.invoke(isolatedMgr, level.getGameTime() + 100L, chunkSource.chunkMap.getDistanceManager());
        } catch (Exception e) {
            helper.fail("Soft-brake test threw: " + e);
            return;
        } finally {
            container.removeForceLoadTicket(sl, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
            container.removeSubLevel(sl, SubLevelRemovalReason.values()[0]);
            container.processSubLevelRemovals();
        }

        helper.succeed();
    }
}
