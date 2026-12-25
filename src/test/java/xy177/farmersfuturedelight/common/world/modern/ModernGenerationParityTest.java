package xy177.farmersfuturedelight.common.world.modern;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.common.worldgen.FFDModernStoneProvider;
import xy177.farmersfuturedelight.common.worldgen.FFDStructureBeard;
import xy177.farmersfuturedelight.core.FFDHeightHooks;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

public final class ModernGenerationParityTest {
    private static final int[][] COORDS = {{0, 0}, {-17, 7}, {235, 150}, {245, 153}, {14, 4}, {220, 143}};
    private static final long SEED = 3527129814L;
    private static final long[] EXPECTED = {
            3138564903989492158L, 4048303961494482535L, -6804384964299903845L,
            7354431372266192997L, 1550782168058259681L, 3978470036174618787L
    };

    public static void main(String[] args) throws Exception {
        TransformedSections.run(ModernGenerationParityTest.class);
    }

    public static void execute() {
        Bootstrap.register();
        FFDConfig.modernOreVeinSizePercent = 100;
        FFDConfig.deepslateTransitionMaxY = 8;
        FFDConfig.modernDirtCount = 7;
        FFDConfig.modernCoalLowerCount = 8;
        FFDConfig.modernIronMiddleCount = 6;
        FFDConfig.modernDiamondCount = 5;
        GenerationWorld world = new GenerationWorld();
        FFDModernStoneProvider stones = new FFDModernStoneProvider();
        long[] baseline = generate(world, stones, 0);
        check(Arrays.equals(EXPECTED, baseline));
        check(Arrays.equals(baseline, generate(world, stones, 2)));
        if (!Boolean.getBoolean("ffd.test.baseline")) stages(world, stones, baseline);
        System.out.println("Terrain fingerprint: " + Arrays.toString(baseline));
    }

    private static void stages(GenerationWorld world, FFDModernStoneProvider stones, long[] baseline) {
        Thread owner = Thread.currentThread();
        AtomicInteger prepared = new AtomicInteger();
        AtomicInteger generated = new AtomicInteger();
        AtomicInteger onOwner = new AtomicInteger();
        AtomicInteger committed = new AtomicInteger();
        ModernTerrainStage.register((w, input) -> {
            check(w == world && Thread.currentThread() == owner);
            prepared.incrementAndGet();
            return terrain -> {
                if (Thread.currentThread() == owner) onOwner.incrementAndGet();
                generated.incrementAndGet();
                check(terrain.biomeAt(terrain.chunkX() << 4, terrain.chunkZ() << 4) == Biomes.PLAINS);
                ExtendedBlockStorage expected = terrain.sections()[0];
                return chunk -> {
                    check(Thread.currentThread() == owner);
                    check(chunk.getBlockStorageArray()[FFDHeightHooks.storageIndexForChunk(-64, chunk)] == expected);
                    committed.incrementAndGet();
                };
            };
        });
        check(Arrays.equals(baseline, generate(world, stones, 2)));
        int expected = ModernTerrainStage.enabled() ? COORDS.length : 0;
        check(prepared.get() == expected && generated.get() == expected && committed.get() == expected);
        check(onOwner.get() == 0);
        check(Arrays.equals(baseline, generate(world, stones, 0)));
        check(onOwner.get() == expected && generated.get() == expected * 2
                && prepared.get() == expected * 2 && committed.get() == expected * 2);
        System.out.println("Terrain handoffs: worker=" + (generated.get() - onOwner.get()) + ", owner=" + onOwner.get());
    }

    private static long[] generate(GenerationWorld world, FFDModernStoneProvider stones, int workers) {
        ModernGenerationSettings settings = ModernGenerationSettings.read(
                "{\"ffdGenerator\":\"modern_v1\",\"ffdGenerationWorkers\":" + workers + "}");
        long[] result = new long[COORDS.length];
        try (ModernGenerationScheduler scheduler = new ModernGenerationScheduler(SEED, true, stones, settings,
                (x, z) -> new ModernGenerationInput(x, z, Biomes.PLAINS, FFDStructureBeard.EMPTY, true))) {
            scheduler.enableStructureDecoration(world);
            for (int[] pos : COORDS) check(scheduler.offerTerrainHint(pos[0], pos[1]) == (workers > 0));
            for (int i = 0; i < COORDS.length; i++) {
                int x = COORDS[i][0], z = COORDS[i][1];
                ModernProtoChunk proto = scheduler.take(x, z);
                check(proto.hasTerrain());
                int[] fluids = proto.fluidUpdates().elements();
                long hash = Arrays.hashCode(proto.surfaceHeights());
                for (int j = 0, n = proto.fluidUpdates().size(); j < n; j++) hash = hash * 31 + fluids[j];
                Chunk chunk = world.chunk(x, z);
                proto.commitTo(chunk);
                for (int y = -64; y < 320; y++) {
                    ExtendedBlockStorage section = chunk.getBlockStorageArray()[FFDHeightHooks.storageIndexForChunk(y, chunk)];
                    for (int column = 0; column < 256; column++) {
                        IBlockState state = section == null ? Blocks.AIR.getDefaultState()
                                : section.get(column & 15, y & 15, column >>> 4);
                        hash = hash * 31 + Block.getStateId(state);
                        if ((y & 3) == 0 && (column & 51) == 0) {
                            hash = hash * 31 + proto.verticalBiomes().get(column & 15, y, column >>> 4).id();
                        }
                    }
                }
                result[i] = hash;
                check(!scheduler.offerTerrainHint(x, z));
            }
        }
        return result;
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
