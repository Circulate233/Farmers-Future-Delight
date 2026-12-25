package xy177.farmersfuturedelight.common.world;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.block.BlockVine;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import xy177.farmersfuturedelight.common.block.BlockGlowLichen;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiome;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeData;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeManager;
import xy177.farmersfuturedelight.common.world.modern.ModernSectionContents;
import xy177.farmersfuturedelight.common.worldgen.GlowLichenSupport;
import xy177.farmersfuturedelight.core.FFDHeightHooks;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.util.Arrays;
import java.util.Random;

public final class PlantCandidatesTest {
    public static void main(String[] args) throws Exception {
        TransformedSections.run(PlantCandidatesTest.class);
    }

    public static void execute() {
        Bootstrap.register();
        masks();
        Fixture world = new Fixture();
        IBlockState vine = Blocks.VINE.getDefaultState().withProperty(BlockVine.NORTH, true);
        world.write(8, 24, 8, vine);
        world.write(10, -5, 9, vine);
        world.write(7, 24, 8, vine);
        world.write(24, 24, 8, vine);
        world.mutate = () -> {
            world.write(8, 23, 8, vine);
            world.write(8, 25, 8, vine);
            world.write(8, -20, 8, vine);
            world.write(16, 5, 13, vine);
            world.write(10, -5, 9, Blocks.AIR.getDefaultState());
        };
        GeneratedVineSupport.validate(world, 0, 0, world::read);
        expect(world.changed, at(8, 24, 8), at(8, 23, 8), at(8, -20, 8), at(16, 5, 13));
        check(world.reads < 100);
        world.changed.clear();
        GeneratedVineSupport.validate(world, 0, 0, world::read);
        expect(world.changed, at(8, 25, 8));
        check(world.getBlockState(new BlockPos(7, 24, 8)) == vine);
        check(world.getBlockState(new BlockPos(24, 24, 8)) == vine);
        System.out.println("Vines OK: packed layers, descending order, mutation, 2x2 clipping, reads=" + world.reads);
        lichen();
    }

    private static void masks() {
        Random random = new Random(3527129814L);
        for (int repeat = 0; repeat < 60; repeat++) {
            ExtendedBlockStorage section = new ExtendedBlockStorage(-32, true);
            int[] mask = new int[256];
            for (int i = 0; i < 2048; i++) {
                int col = random.nextInt(256);
                int y = random.nextInt(16);
                IBlockState state = random.nextInt(3) == 0 ? Blocks.VINE.getStateFromMeta(random.nextInt(16))
                        : Blocks.STONE.getStateFromMeta(random.nextInt(7));
                section.set(col & 15, y, col >> 4, state);
                if (state.getBlock() == Blocks.VINE) mask[col] |= 1 << y;
                else mask[col] &= ~(1 << y);
            }
            ModernSectionContents.Layers layers = ModernSectionContents.layers(section, Blocks.VINE);
            for (int i = 0; i < 256; i++) check(mask[i] == layers.mask(i & 15, i >> 4));
        }
    }

    private static void lichen() {
        Fixture world = new Fixture();
        IBlockState lichen = new BlockGlowLichen("test_lichen", 0).getDefaultState()
                .withProperty(BlockGlowLichen.DOWN, true);
        world.write(1, 4, 1, lichen);
        world.write(1, 7, 1, lichen);
        world.write(5, 3, 5, lichen);
        world.mutate = () -> {
            world.write(1, 1, 1, lichen);
            world.write(1, 5, 1, lichen);
            world.write(1, 7, 1, Blocks.AIR.getDefaultState());
            world.write(2, 4, 9, lichen);
            world.write(3, 21, 1, lichen);
            world.write(17, 8, 3, lichen);
        };
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, null);
        expect(world.changed, at(1, 4, 1), at(1, 5, 1), at(2, 4, 9), at(5, 3, 5),
                at(3, 21, 1), at(17, 8, 3));
        world.changed.clear();
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, null);
        expect(world.changed, at(1, 1, 1));
        world.changed.clear();
        world.write(1, 1, 1, lichen);
        world.mutate = () -> {
            world.chunks[0].getBlockStorageArray()[0] = new ExtendedBlockStorage(0, true);
            world.write(9, 8, 3, lichen);
        };
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, null);
        expect(world.changed, at(1, 1, 1), at(9, 8, 3));
        world.changed.clear();
        for (int i = 0; i < 96; i++) world.write(i >> 4, 5, i & 15, lichen);
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, null);
        check(world.changed.size() == 96);
        long[] dense = world.changed.elements();
        for (int i = 0; i < 96; i++) check(dense[i] == at(i >> 4, 5, i & 15));
        world.changed.clear();
        world.write(10, 15, 2, Blocks.STONE.getDefaultState());
        world.write(10, 16, 2, lichen);
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, null);
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, null);
        check(world.changed.isEmpty());
        world.write(10, 15, 2, Blocks.AIR.getDefaultState());
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, null);
        expect(world.changed, at(10, 16, 2));
        world.changed.clear();
        IBlockState wet = new BlockGlowLichen("wet_test_lichen", 4).getDefaultState()
                .withProperty(BlockGlowLichen.DOWN, true);
        world.write(12, 9, 12, wet);
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, key -> true);
        check(world.changed.isEmpty());
        GlowLichenSupport.validateLoadedRegion(world, 0, 0, key -> false);
        expect(world.changed, at(12, 9, 12));
        check(world.getBlockState(new BlockPos(12, 9, 12)).getBlock() == Blocks.FLOWING_WATER);
        System.out.println("Lichen OK: x/z/y, sparse and dense, additions, removal, replacement, support across sections");
    }

    private static long at(int x, int y, int z) { return new BlockPos(x, y, z).toLong(); }

    private static void expect(LongArrayList actual, long... expected) {
        if (!Arrays.equals(actual.toLongArray(), expected)) throw new AssertionError(actual + " != " + Arrays.toString(expected));
    }

    private static final class Fixture extends GenerationWorld {
        final Chunk[] chunks = new Chunk[4];
        final LongArrayList changed = new LongArrayList();
        Runnable mutate;
        int reads;
        Fixture() {
            int[] raw = new int[FFDVerticalBiomeData.ENTRY_COUNT];
            Arrays.fill(raw, FFDVerticalBiome.LUSH_CAVES.id());
            for (int i = 0; i < 4; i++) {
                chunks[i] = chunk(i >> 1, i & 1);
                chunks[i].markLoaded(true);
                chunks[i].setTerrainPopulated(true);
                FFDVerticalBiomeManager.put(this, i >> 1, i & 1, new FFDVerticalBiomeData(raw));
            }
            chunkProvider = new IChunkProvider() {
                @Override public Chunk getLoadedChunk(int x, int z) {
                    return (x | z) >>> 1 == 0 ? chunks[x * 2 + z] : null;
                }
                @Override public Chunk provideChunk(int x, int z) {
                    Chunk chunk = getLoadedChunk(x, z);
                    check(chunk != null);
                    return chunk;
                }
                @Override public boolean tick() { return false; }
                @Override public String makeString() { return ""; }
                @Override public boolean isChunkGeneratedAt(int x, int z) { return true; }
            };
        }

        @Override public boolean isAreaLoaded(BlockPos min, BlockPos max) { return true; }
        @Override protected boolean isChunkLoaded(int x, int z, boolean empty) { return (x | z) >>> 1 == 0; }
        @Override public IBlockState getBlockState(BlockPos pos) {
            Chunk c = chunkProvider.provideChunk(pos.getX() >> 4, pos.getZ() >> 4);
            return ChunkGeneratorModern.getDirect(c, pos.getX() & 15, pos.getY(), pos.getZ() & 15);
        }

        IBlockState read(Chunk c, int x, int y, int z) {
            reads++;
            return ChunkGeneratorModern.getDirect(c, x, y, z);
        }

        void write(int x, int y, int z, IBlockState state) {
            ExtendedBlockStorage[] array = chunks[(x >> 4) * 2 + (z >> 4)].getBlockStorageArray();
            int slot = FFDHeightHooks.storageIndex(y, this);
            if (array[slot] == null) array[slot] = new ExtendedBlockStorage(y & ~15, true);
            array[slot].set(x & 15, y & 15, z & 15, state);
        }

        @Override public boolean setBlockState(BlockPos pos, IBlockState state, int flags) {
            changed.add(pos.toLong());
            write(pos.getX(), pos.getY(), pos.getZ(), state);
            Runnable callback = mutate;
            mutate = null;
            if (callback != null) callback.run();
            return true;
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
