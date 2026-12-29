package dev.cerdavia.sableserverguard.gametest;

import dev.cerdavia.sableserverguard.SableGuardMixinPlugin;
import dev.cerdavia.sableserverguard.SableServerGuard;
import dev.cerdavia.sableserverguard.diagnostics.AviationCounters;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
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
        helper.succeed();
    }
}
