package xy177.farmersfuturedelight.common.world.modern;

import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeProvider;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import xy177.farmersfuturedelight.common.world.FFDGeneratedBlockEntities;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.core.FFDHeightHooks;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class ModernTerrainStageTest {
    private static final Thread OWNER = Thread.currentThread();

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        GenerationWorld world = new GenerationWorld();
        Biome[] biomes = new Biome[48 * 48];
        Arrays.fill(biomes, Biomes.DESERT);
        ModernGenerationInput input = new ModernGenerationInput(-17, 7, 1, biomes);
        Arrays.fill(biomes, Biomes.PLAINS);
        check(ModernTerrainWork.prepare(world, input, false) == null);
        int[] reads = {0};
        ModernGenerationInput captured = ModernGenerationInput.capture(-17, 7, 1, new BiomeProvider() {
            @Override
            public Biome[] getBiomes(Biome[] old, int x, int z, int width, int length) {
                check(width == 16 && length == 16);
                check(x == (-18 + reads[0] % 3) * 16 && z == (6 + reads[0] / 3) * 16);
                reads[0]++;
                Biome[] tile = new Biome[256];
                Arrays.fill(tile, x == -272 && z == 112 ? Biomes.RIVER : Biomes.FOREST);
                return tile;
            }
        }, false);
        check(reads[0] == 9 && !captured.mapFeaturesEnabled);
        check(captured.biomeAt(-288, 96) == Biomes.FOREST && captured.biomeAt(-241, 143) == Biomes.FOREST);
        for (Biome biome : captured.biomes()) check(biome == Biomes.RIVER);
        AtomicInteger prepared = new AtomicInteger();
        AtomicInteger generated = new AtomicInteger();
        AtomicInteger delivered = new AtomicInteger();
        AtomicReference<ModernTerrainStage.Terrain> retained = new AtomicReference<>();
        ModernTerrainStage.register((w, in) -> in.chunkX != 0 ? null : terrain -> {
            check(terrain.deepCaves() && terrain.minY() == -64 && terrain.maxYExclusive() == 65);
            expect(IndexOutOfBoundsException.class, () -> terrain.stateAt(0, 65, 0));
            return null;
        });
        ModernGenerationInput deep = new ModernGenerationInput(0, 0, new Biome[256]);
        ModernTerrainWork.prepare(world, deep, true).generate(new ModernTerrainBuffer(new ExtendedBlockStorage[24], deep, false));
        ModernTerrainStage stage = (w, in) -> {
            check(w == world && Thread.currentThread() == OWNER);
            prepared.incrementAndGet();
            return terrain -> {
                check(terrain.chunkX() == -17 && terrain.chunkZ() == 7);
                check(terrain.minY() == -64 && terrain.maxYExclusive() == 320);
                check(!terrain.deepCaves() && terrain.sections().length == 24);
                check(terrain.biomeAt(-273, 128) == Biomes.DESERT);
                expect(IndexOutOfBoundsException.class, () -> terrain.setState(16, 0, 0, Blocks.STONE.getDefaultState()));
                expect(IndexOutOfBoundsException.class, () -> terrain.stateAt(0, -65, 0));
                expect(IndexOutOfBoundsException.class, () -> terrain.stateAt(0, 320, 0));
                check(terrain.stateAt(0, -64, 15).getBlock() == Blocks.AIR);
                terrain.setState(0, -64, 15, Blocks.GOLD_ORE.getDefaultState());
                retained.set(terrain);
                int run = generated.incrementAndGet();
                return chunk -> {
                    check(Thread.currentThread() == OWNER && chunk.getWorld() == w);
                    check(chunk.getBlockStorageArray()[FFDHeightHooks.storageIndexForChunk(-64, chunk)]
                            .get(0, 0, 15).getBlock() == Blocks.GOLD_ORE);
                    check(chunk.getBlockStorageArray()[FFDHeightHooks.storageIndexForChunk(319, chunk)]
                            .get(15, 15, 0).getBlock() == Blocks.IRON_ORE);
                    delivered.addAndGet(run);
                };
            };
        };
        ModernTerrainStage.register(stage);
        ModernTerrainStage.register(stage);
        ModernTerrainStage.register((w, in) -> null);
        ModernTerrainStage.register((w, in) -> terrain -> {
            check(terrain.stateAt(0, -64, 15).getBlock() == Blocks.GOLD_ORE);
            terrain.setState(15, 319, 0, Blocks.IRON_ORE.getDefaultState());
            return null;
        });
        ModernTerrainWork work = ModernTerrainWork.prepare(world, input, false);
        ExtendedBlockStorage[] sections = new ExtendedBlockStorage[24];
        FutureTask<Void> job = new FutureTask<>(() -> {
            work.generate(new ModernTerrainBuffer(sections, input, true));
            expect(IllegalStateException.class, () -> work.commit(null));
            return null;
        });
        new Thread(job).start();
        job.get();
        check(prepared.get() == 1 && generated.get() == 1 && delivered.get() == 0);
        check(sections[0] != null && sections[23] != null);
        expect(IllegalStateException.class, () -> retained.get().stateAt(0, -64, 15));
        expect(IllegalStateException.class, () -> retained.get().sections());
        expect(IllegalStateException.class, () -> work.commit(world.chunk(0, 7)));
        Chunk match = world.chunk(-17, 7);
        for (int i = 0; i < sections.length; i++) {
            match.getBlockStorageArray()[FFDHeightHooks.storageIndexForChunk(-64 + i * 16, match)] = sections[i];
        }
        work.commit(match);
        expect(IllegalStateException.class, () -> work.commit(match));
        check(delivered.get() == 1);
        ModernTerrainWork discarded = ModernTerrainWork.prepare(world, input, false);
        discarded.generate(new ModernTerrainBuffer(new ExtendedBlockStorage[24], input, true));
        discarded.finishFallback(world.chunk(-17, 7), true, new FFDGeneratedBlockEntities.Pending());
        check(delivered.get() == 4 && generated.get() == 3 && prepared.get() == 3);
        ModernTerrainWork paused = ModernTerrainWork.prepare(world, input, false);
        paused.finishFallback(world.chunk(-17, 7), true, new FFDGeneratedBlockEntities.Pending());
        check(delivered.get() == 8 && generated.get() == 4 && prepared.get() == 4);
        ModernTerrainStage.register((w, in) -> terrain -> { throw new IllegalArgumentException(); });
        ModernTerrainWork failed = ModernTerrainWork.prepare(world, input, false);
        expect(IllegalArgumentException.class,
                () -> failed.generate(new ModernTerrainBuffer(new ExtendedBlockStorage[24], input, true)));
        expect(IllegalStateException.class, () -> failed.commit(match));
        check(delivered.get() == 8);
        verifyQueue();
        System.out.println("Terrain stages OK: owner, worker, fallback, discard, failure, bounds and hint priority");
    }

    private static void verifyQueue() throws Exception {
        ModernGenerationSettings settings = ModernGenerationSettings.read(
                "{\"ffdGenerator\":\"modern_v1\",\"ffdGenerationWorkers\":1,\"ffdGenerationCapacity\":6}");
        ModernGenerationScheduler scheduler = new ModernGenerationScheduler(0, true, null, settings);
        CountDownLatch gate = new CountDownLatch(1);
        Field field = ModernGenerationScheduler.class.getDeclaredField("executor");
        field.setAccessible(true);
        ThreadPoolExecutor executor = (ThreadPoolExecutor) field.get(scheduler);
        executor.execute(() -> {
            try { gate.await(); } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
        });
        try {
            check(scheduler.offerTerrainHint(11, 0, Integer.MAX_VALUE));
            check(scheduler.offerTerrainHint(12, 0, Integer.MIN_VALUE));
            check(scheduler.offerTerrainHint(13, 0, Integer.MIN_VALUE));
            check(scheduler.offerTerrainHint(14, 0, 0));
            check(!scheduler.offerTerrainHint(11, 0, -1));
            check(scheduler.offer(15, 0));
            check(!scheduler.requestReady(14, 0));
            FutureTask<Boolean> foreign = new FutureTask<>(() -> scheduler.offerTerrainHint(16, 0, -1));
            new Thread(foreign).start();
            check(!foreign.get());
            for (int x : new int[]{14, 15, 12, 13, 11}) {
                Runnable task = executor.getQueue().remove();
                Field coordinate = task.getClass().getDeclaredField("chunkX");
                coordinate.setAccessible(true);
                check(coordinate.getInt(task) == x);
            }
        } finally {
            scheduler.close();
            gate.countDown();
        }
        check(!scheduler.offerTerrainHint(0, 0, -1));
    }

    private static void expect(Class<? extends RuntimeException> type, Runnable action) {
        try { action.run(); } catch (RuntimeException thrown) {
            if (type.isInstance(thrown)) return;
            throw thrown;
        }
        throw new AssertionError(type);
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
