package xy177.farmersfuturedelight.common.world.modern;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.biome.BiomeProvider;
import net.minecraft.world.biome.BiomeProviderSingle;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.IChunkGenerator;
import net.minecraft.world.gen.structure.StructureBoundingBox;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.Loader;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.fluid.FFDStoredFluidStates;
import xy177.farmersfuturedelight.common.world.ChunkGeneratorModern;
import xy177.farmersfuturedelight.common.world.FFDWorldTypes;
import xy177.farmersfuturedelight.common.world.biome.FFDChunkBiomes;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeManager;
import xy177.farmersfuturedelight.common.world.deep.WorldProviderDeepCaves;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Height;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Input;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Layer;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Terrain;
import xy177.farmersfuturedelight.common.worldgen.FFDStructureBeard;
import xy177.farmersfuturedelight.core.FFDHeightHooks;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ModernGenerationBridgeTest {
    private static final long SEED = 3527129814L;
    private static final String SETTINGS = "{\"ffdGenerator\":\"modern_v1\",\"ffdGenerationWorkers\":2}";
    private static final Thread OWNER = Thread.currentThread();
    private static final Layer[] LAYERS = Layer.values();

    public static void main(String[] args) throws Exception {
        TransformedSections.run(ModernGenerationBridgeTest.class);
    }

    public static void execute() throws Exception {
        Bootstrap.register();
        Field mods = Loader.class.getDeclaredField("namedMods");
        mods.setAccessible(true);
        mods.set(Loader.instance(), Collections.emptyMap());
        FFDWorldTypes.register();
        FFDConfig.modernOreVeinSizePercent = 100;
        FFDConfig.deepslateTransitionMaxY = 8;
        FFDConfig.modernDirtCount = 5;
        FFDConfig.modernIronMiddleCount = 6;
        FFDConfig.waterloggingMode = FFDConfig.FeatureMode.ENABLED;
        FFDConfig.waterloggingAdditionalBlocks = new String[]{"minecraft:glass"};
        check(FluidRegistry.WATER.getBlock() != null);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            exercise(workers, false);
            exercise(workers, true);
        } finally {
            workers.shutdownNow();
            check(workers.awaitTermination(30, TimeUnit.SECONDS));
        }
    }

    private static void exercise(ExecutorService workers, boolean deep) throws Exception {
        Fixture world = new Fixture(deep);
        IChunkGenerator generator = world.generator();
        ModernGenerationScheduler old = ((ModernGenerationBridge.Source) generator).generationScheduler();
        check(ModernGenerationBridge.supports(generator));
        check(!ModernGenerationBridge.supports(null));
        Input stale;
        try (ModernGenerationBridge bridge = ModernGenerationBridge.open(world, generator)) {
            check(old.isClosed() && !old.offerTerrainHint(3, 5));
            reject(() -> old.take(1, 2));
            reject(() -> ModernGenerationBridge.open(world, generator));
            generator.populate(1, 2);
            reject(() -> bridge.capture(Integer.MIN_VALUE, 0, 3, FFDStructureBeard.EMPTY));
            FFDStructureBeard wrong = FFDStructureBeard.thin(4, 5, -64, 320, Collections.singletonList(
                    new StructureBoundingBox(64, 8, 80, 68, 13, 84)));
            reject(() -> bridge.capture(1, 2, 3, wrong));
            int cx = deep ? 0 : -17, cz = deep ? 0 : 7;
            FFDStructureBeard outline = bridge.structures(cx, cz);
            check(outline == FFDStructureBeard.EMPTY);
            Input input = bridge.capture(cx, cz, 17, outline);
            stale = bridge.capture(cx, cz, 19, outline);
            Future<Terrain> a = workers.submit(() -> {
                reject(() -> bridge.capture(cx, cz, 5, outline));
                return ModernGenerationBridge.generate(input);
            });
            Future<Terrain> b = workers.submit(() -> ModernGenerationBridge.generate(stale));
            Terrain terrain = a.get(100, TimeUnit.SECONDS);
            Terrain peer = b.get(100, TimeUnit.SECONDS);
            check(terrain.sections() != peer.sections());
            check(bridge.accepts(terrain, 17) && !bridge.accepts(terrain, 19));
            check(terrain.deepCaves() == deep && terrain.yOffset() == (deep ? 64 : 0));
            check(terrain.sections().length == (deep ? 9 : 24));
            check(terrain.minY() == -64 && terrain.maxYExclusive() == (deep ? 65 : 320));
            check(terrain.chunkX() == cx && terrain.chunkZ() == cz);
            check(FFDVerticalBiomeManager.storedData(world, cx, cz) == null);
            reject(() -> terrain.stateAt(16, 0, 0));
            reject(() -> terrain.setState(1, -65, 1, Blocks.GOLD_BLOCK.getDefaultState()));
            reject(() -> terrain.apply(Layer.ORE));
            reject(terrain::seal);
            if (deep) {
                Terrain guarded = workers.submit(() -> ModernGenerationBridge.generate(input)).get(100, TimeUnit.SECONDS);
                guarded.skip(Layer.ROCK);
                guarded.skip(Layer.ORE);
                guarded.skip(Layer.UNDER);
                guarded.setState(8, 60, 8, Blocks.CHEST.getDefaultState());
                NBTTagCompound chest = new NBTTagCompound();
                chest.setInteger("Test", 37);
                guarded.blockEntity(8, 60, 8, chest);
                guarded.setState(9, 60, 8, Blocks.WATER.getDefaultState());
                guarded.setState(9, 60, 8, Blocks.GLASS.getDefaultState());
                guarded.protect((x, y, z) -> (x == 8 || x == 9) && y == 60 && z == 8);
                guarded.onChange((x, y, z, before, state) -> {
                    check((x != 8 && x != 9) || y != 60 || z != 8);
                    reject(() -> guarded.setState(8, 60, 8, Blocks.AIR.getDefaultState()));
                });
                workers.submit(() -> guarded.apply(Layer.WATER)).get(100, TimeUnit.SECONDS);
                check(guarded.stateAt(8, 60, 8).getBlock() == Blocks.CHEST);
                check(guarded.stateAt(9, 60, 8).getBlock() == Blocks.GLASS);
                check(guarded.storedFluid(9, 60, 8) == Blocks.WATER.getDefaultState());
                AtomicInteger tiles = new AtomicInteger();
                guarded.visitBlockEntities((x, y, z, state, data) -> {
                    check(x == 8 && z == 8 && y == 60 && data.getInteger("Test") == 37);
                    tiles.incrementAndGet();
                });
                check(tiles.get() == 1);
                guarded.skip(Layer.COVER);
                guarded.seal();
                reject(() -> guarded.protect(null));
            }
            long base = fingerprint(terrain);
            check(base == fingerprint(peer));
            for (Layer layer : LAYERS) {
                workers.submit(() -> terrain.apply(layer)).get(100, TimeUnit.SECONDS);
                peer.apply(layer);
                check(fingerprint(terrain) == fingerprint(peer));
                reject(() -> terrain.apply(layer));
            }
            for (int y = terrain.minY(); y < terrain.maxYExclusive(); y++) {
                terrain.setState(6, y, 7, Blocks.AIR.getDefaultState());
            }
            check(terrain.waterBaseY(6, 7) == Integer.MIN_VALUE && terrain.waterTopY(6, 7) == Integer.MIN_VALUE);
            check(terrain.height(Height.WORLD_SURFACE, 6, 7) == -64);
            terrain.setState(6, -18, 7, Blocks.STONE.getDefaultState());
            for (int y = -17; y <= 2; y++) terrain.setState(6, y, 7, Blocks.WATER.getDefaultState());
            check(terrain.waterBaseY(6, 7) == -17 && terrain.waterTopY(6, 7) == 2);
            check(terrain.height(Height.OCEAN_FLOOR, 6, 7) == -17 && terrain.height(Height.WORLD_SURFACE, 6, 7) == 3);
            terrain.setState(6, -12, 7, Blocks.AIR.getDefaultState());
            check(terrain.waterBaseY(6, 7) == -17 && terrain.waterTopY(6, 7) == -13);
            terrain.setState(6, -17, 7, Blocks.AIR.getDefaultState());
            check(terrain.waterBaseY(6, 7) == Integer.MIN_VALUE);
            int top = terrain.maxYExclusive() - 1;
            int frozen = terrain.height(Height.WORLD_SURFACE_WG, 15, 0);
            IBlockState initial = terrain.stateAt(15, top, 0);
            IBlockState swap = initial.getBlock() == Blocks.AIR ? Blocks.GOLD_BLOCK.getDefaultState() : Blocks.AIR.getDefaultState();
            AtomicInteger changes = new AtomicInteger();
            terrain.onChange((x, y, z, before, after) -> {
                check(before != after && terrain.stateAt(x, y, z) == after);
                changes.incrementAndGet();
            });
            terrain.setState(15, top, 0, swap);
            terrain.setState(15, top, 0, swap);
            check(terrain.height(Height.WORLD_SURFACE, 15, 0) == (deep ? top : top + 1));
            terrain.setState(15, top, 0, initial);
            check(changes.get() == 2 && terrain.height(Height.WORLD_SURFACE_WG, 15, 0) == frozen);
            for (int y = top; y >= top - 5; y--) terrain.setState(4, y, 4, Blocks.AIR.getDefaultState());
            terrain.setState(4, top - 5, 4, Blocks.STONE.getDefaultState());
            terrain.setState(4, top - 4, 4, Blocks.WATER.getDefaultState());
            terrain.setState(4, top - 3, 4, Blocks.WATER.getDefaultState());
            check(terrain.waterBaseY(4, 4) == top - 4 && terrain.waterTopY(4, 4) == top - 3);
            int packed = FFDHeightHooks.packLocalBlockChange(4, top - 4, 4);
            terrain.markFluidUpdate(4, top - 4, 4, false);
            terrain.markFluidUpdate(4, top - 4, 4, false);
            terrain.setState(4, top - 4, 4, Blocks.GLASS.getDefaultState());
            check(terrain.storedFluid(4, top - 4, 4) == Blocks.WATER.getDefaultState());
            terrain.setState(4, top - 3, 4, Blocks.CHEST.getDefaultState());
            NBTTagCompound nbt = new NBTTagCompound();
            nbt.setInteger("Test", 37);
            terrain.blockEntity(4, top - 3, 4, nbt);
            nbt.setInteger("Test", 99);
            terrain.visitBlockEntities((x, y, z, state, data) -> {
                check(data.getInteger("Test") == 37 && x == (cx << 4) + 4 && y == top - 3 && z == (cz << 4) + 4);
            });
            terrain.setState(4, top - 3, 4, Blocks.STONE.getDefaultState());
            terrain.visitBlockEntities((x, y, z, state, data) -> { throw new AssertionError("obsolete TE"); });
            terrain.seal();
            check(Arrays.stream(terrain.fluidUpdates()).filter(i -> i == packed).count() == 1);
            check(terrain.isSealed() && terrain.dirtyFaces() != 0 && terrain.dirtyColumns().length > 0);
            reject(() -> terrain.setState(1, 0, 0, Blocks.DIRT.getDefaultState()));
            reject(terrain::seal);
            check(FFDVerticalBiomeManager.storedData(world, cx, cz) == null);
            Chunk target = world.empty(cx, cz);
            reject(() -> bridge.installInto(terrain, 18, target));
            reject(() -> bridge.installInto(terrain, 17, world.empty(cx + 1, cz)));
            check(!target.isLoaded() && !target.isLightPopulated());
            if (deep) terrain.sections()[7].setBlockLight(8, 12, 8, 13);
            bridge.installInto(terrain, 17, target);
            check(!bridge.accepts(terrain, 17));
            reject(() -> bridge.installInto(terrain, 17, world.empty(cx, cz)));
            check(!target.isLoaded() && !target.isLightPopulated() && !target.isTerrainPopulated());
            check(Arrays.equals(FFDChunkBiomes.copyIds(target), terrain.biomeIds()));
            check(FFDVerticalBiomeManager.storedData(world, cx, cz) != null);
            BlockPos host = new BlockPos((cx << 4) + 4, top - 4 + terrain.yOffset(), (cz << 4) + 4);
            check(FFDStoredFluidStates.has(world, host, Blocks.GLASS.getDefaultState()));
            for (int i = 0; i < terrain.sections().length; i++) {
                int y = terrain.minY() + (i << 4) + terrain.yOffset();
                int slot = deep ? i : FFDHeightHooks.storageIndexForChunk(y, target);
                ExtendedBlockStorage stored = target.getBlockStorageArray()[slot];
                check(stored == null || stored.getYLocation() == y);
            }
            if (deep) {
                check(target.getBlockStorageArray()[7].getBlockLight(8, 12, 8) == 13);
                check(target.getBlockStorageArray()[8].get(7, 0, 7).getBlock() == Blocks.BEDROCK);
                check(target.getBlockStorageArray()[7].get(8, 12, 8).getBlock() == Blocks.AIR);
            }
            int max = FFDConfig.deepslateTransitionMaxY;
            FFDConfig.deepslateTransitionMaxY++;
            check(!bridge.accepts(peer, 19));
            reject(() -> ModernGenerationBridge.generate(stale));
            FFDConfig.deepslateTransitionMaxY = max;
            System.out.println("Bridge OK deep=" + deep + ", base=" + base + ", stages=" + fingerprint(peer)
                    + ", writes=" + changes + ", no provider, publish or light");
        }
        reject(() -> ModernGenerationBridge.generate(stale));
    }

    static long fingerprint(Terrain terrain) {
        long hash = Arrays.hashCode(terrain.biomeIds());
        for (int y = terrain.minY(); y < terrain.maxYExclusive(); y++) {
            for (int col = 0; col < 256; col++) hash = hash * 31 + Block.getStateId(terrain.stateAt(col & 15, y, col >> 4));
        }
        for (int packed : terrain.fluidUpdates()) hash = hash * 31 + packed;
        return hash * 31 + terrain.verticalBiomes().toNBT().hashCode();
    }

    static final class Fixture extends World {
        final BiomeProvider biomes = new BiomeProviderSingle(Biomes.PLAINS);
        final boolean deep;
        Fixture(boolean deep) {
            super(null, new WorldInfo(new WorldSettings(SEED, GameType.CREATIVE, false, false, FFDWorldTypes.EXTENDED)
                    .setGeneratorOptions(SETTINGS), "private"), deep ? new WorldProviderDeepCaves()
                    : new WorldProviderSurface(), new Profiler(), false);
            this.deep = deep;
            provider.setWorld(this);
        }
        IChunkGenerator generator() {
            return deep ? provider.createChunkGenerator() : new ChunkGeneratorModern(this, SEED, false, SETTINGS,
                    ModernGenerationSettings.read(SETTINGS));
        }
        Chunk empty(int x, int z) {
            Chunk chunk = new Chunk(this, x, z);
            try {
                Field field = Chunk.class.getDeclaredField("storageArrays");
                field.setAccessible(true);
                field.set(chunk, new ExtendedBlockStorage[deep ? 16 : 24]);
            } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            return chunk;
        }
        @Override public long getSeed() { check(Thread.currentThread() == OWNER); return SEED; }
        @Override public BiomeProvider getBiomeProvider() { check(Thread.currentThread() == OWNER); return biomes; }
        @Override public Chunk getChunkFromChunkCoords(int x, int z) { throw new AssertionError("provider read"); }
        @Override public IBlockState getBlockState(BlockPos pos) { throw new AssertionError("live read"); }
        @Override public boolean setBlockState(BlockPos pos, IBlockState state, int flags) { throw new AssertionError("live write"); }
        @Override public boolean checkLight(BlockPos pos) { throw new AssertionError("early light"); }
        @Override public void scheduleUpdate(BlockPos pos, Block block, int delay) { throw new AssertionError("early tick"); }
        @Override protected boolean isChunkLoaded(int x, int z, boolean empty) { return false; }
        @Override protected IChunkProvider createChunkProvider() { return null; }
    }

    static void reject(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Should have rejected invalid input");
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException expected) { }
    }

    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
