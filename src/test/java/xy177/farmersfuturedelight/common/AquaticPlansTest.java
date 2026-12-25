package xy177.farmersfuturedelight.common;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.fml.common.Loader;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Height;
import xy177.farmersfuturedelight.common.worldgen.FFDFeature;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Random;

public final class AquaticPlansTest {
    private static final long SEED = 3527129814L;
    private static final int X = -1, Z = 0;
    private static final int MIN = -17, MAX = 3;

    public static void main(String[] args) throws Exception {
        TransformedSections.run(AquaticPlansTest.class);
    }

    public static void execute() throws Exception {
        Bootstrap.register();
        Field mods = Loader.class.getDeclaredField("namedMods");
        mods.setAccessible(true);
        mods.set(Loader.instance(), Collections.emptyMap());
        FFDConfig.kelpMode = FFDConfig.seagrassMode = FFDConfig.seaPickleMode = FFDConfig.FeatureMode.ENABLED;
        FFDConfig.seagrassNormalAttempts = 180;
        FFDConfig.seagrassNormalTallPercent = 54;
        FFDConfig.kelpWorldgenMaxBodyHeight = 32;
        FFDConfig.kelpColdNoiseRatio = FFDConfig.kelpWarmNoiseRatio = 320;
        for (int i = 3; i < 128; i++) {
            if (FFDWorldGenerator.kelpAttempts(X, Z, 320, i) > 40) {
                FFDConfig.kelpNoiseScale = i;
                break;
            }
        }
        check(FFDConfig.kelpNoiseScale > 0);
        FFDAquaticFeatures features = new FFDAquaticFeatures(SEED, null, true, true, false, null);
        int blocks = 0, objects = 0;
        for (int run = 0; run < 12; run++) {
            AquaticColumnsTest.Fixture fixture = new AquaticColumnsTest.Fixture();
            for (int x = -16; x < 0; x++) for (int z = 0; z < 16; z++) {
                for (int y = MIN - 1; y <= MAX; y++) fixture.write(x, y, z, water(x, y, z));
            }
            Random live = new Random(SEED + run), detached = new Random(SEED + run);
            FFDWorldGenerator original = new FFDWorldGenerator();
            original.generateKelp(live, X, Z, fixture, Biomes.OCEAN);
            original.generateSeagrass(live, X, Z, fixture, FFDWorldGenerator.getSeagrassSettings(Biomes.OCEAN));
            Page page = new Page();
            int next = features.plants(page, page, detached, 0, null, null);
            check(next == page.objects && next > 0);
            check(live.nextLong() == detached.nextLong());
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int x = -16; x < 0; x++) for (int z = 0; z < 16; z++) {
                for (int y = MIN; y <= MAX; y++) {
                    pos.setPos(x, y, z);
                    IBlockState actual = page.writes.get(pos.toLong());
                    if (actual == null) actual = water(x, y, z);
                    if (actual != fixture.getBlockState(pos)) throw new AssertionError("Mismatched " + pos);
                }
            }
            blocks += page.writes.size();
            objects += page.objects;
        }
        Page denied = new Page();
        check(features.plants(denied, denied, new Random(SEED), 0, (x, y, z) -> false,
                (x, y, z) -> false) == 0 && denied.writes.isEmpty());
        System.out.println("Aquatic plan OK, live and private blocks plus RNG, objects=" + objects + ", writes=" + blocks);
    }

    private static IBlockState water(int x, int y, int z) {
        if (y < MIN) return (x + z) % 7 == 0 ? Blocks.MAGMA.getDefaultState() : Blocks.STONE.getDefaultState();
        return y <= top(x, z) ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
    }

    private static int top(int x, int z) { return (x + z) % 5 == 0 ? MIN : MAX; }

    private static final class Page extends FFDFeature.Plan implements FFDFeature.View, FFDFeature.ObjectPlan {
        final Long2ObjectOpenHashMap<IBlockState> writes = new Long2ObjectOpenHashMap<>();
        int objects;
        @Override public int chunkX() { return X; }
        @Override public int chunkZ() { return Z; }
        @Override public int minY() { return -64; }
        @Override public int maxYExclusive() { return 320; }
        @Override public long seed() { return SEED; }
        @Override public int surfaceBiomeId(int x, int z) { return Biome.getIdForBiome(Biomes.OCEAN); }
        @Override public int height(Height kind, int x, int z) { throw new AssertionError("unexpected height read"); }
        @Override public int waterBaseY(int x, int z) { return MIN; }
        @Override public int waterTopY(int x, int z) { return top(x, z); }
        @Override public IBlockState get(int x, int y, int z) {
            check((x >> 4) == X && (z >> 4) == Z);
            return water(x, y, z);
        }
        @Override public FFDFeature.ObjectPlan atomic(int ordinal) { check(ordinal == objects++); return this; }
        @Override public FFDFeature.ObjectPlan compose(int ordinal) { throw new AssertionError(); }
        @Override public void set(int x, int y, int z, IBlockState expected, IBlockState next) {
            check(expected == water(x, y, z) && expected.getBlock() == Blocks.WATER);
            check(writes.put(new BlockPos(x, y, z).toLong(), next) == null);
        }
        @Override public void reserve(int x, int y, int z) { throw new AssertionError(); }
        @Override public void effect(int id, String type, int x, int y, int z, IBlockState state, NBTTagCompound payload) {
            throw new AssertionError();
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
