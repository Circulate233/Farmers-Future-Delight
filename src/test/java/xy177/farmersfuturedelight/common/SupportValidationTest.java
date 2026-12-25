package xy177.farmersfuturedelight.common;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.BlockVine;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import xy177.farmersfuturedelight.common.block.BlockGlowLichen;
import xy177.farmersfuturedelight.common.block.BlockSculkVein;
import xy177.farmersfuturedelight.common.registry.FFDBlocks;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Height;
import xy177.farmersfuturedelight.common.worldgen.FFDFeature;
import xy177.farmersfuturedelight.core.FFDHeightHooks;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.util.Arrays;

public final class SupportValidationTest {
    public static void main(String[] args) throws Exception {
        TransformedSections.run(SupportValidationTest.class);
    }

    public static void execute() {
        Bootstrap.register();
        Page page = new Page();
        int glow = FFDHeightHooks.packLocalBlockChange(1, 1, 1);
        int vine = FFDHeightHooks.packLocalBlockChange(2, 1, 2);
        int sculk = FFDHeightHooks.packLocalBlockChange(3, 1, 3);
        page.states.put(key(1, 1, 1), BlockGlowLichen.stateFor(BlockGlowLichen.faceBit(EnumFacing.DOWN), false));
        page.states.put(key(2, 1, 2), Blocks.VINE.getDefaultState().withProperty(BlockVine.NORTH, true));
        page.states.put(key(3, 1, 3), BlockSculkVein.faces(FFDBlocks.SCULK_VEIN.getDefaultState(),
                BlockSculkVein.bit(EnumFacing.DOWN)));
        check(FFDFeature.validateSupports(page, page, 0, FFDFeature.SupportKind.GLOW_LICHEN,
                new int[]{glow}, false) == 1);
        check(page.writes.get(key(1, 1, 1)).getBlock() == Blocks.AIR);
        check(FFDFeature.validateSupports(page, page, 1, FFDFeature.SupportKind.VINE,
                new int[]{vine}, true) == 1);
        check(page.writes.get(key(2, 1, 2)).getBlock() == Blocks.AIR);
        check(FFDFeature.validateSupports(page, page, 2, FFDFeature.SupportKind.SCULK_VEIN,
                new int[]{sculk}, false) == 1);
        check(page.writes.get(key(3, 1, 3)) != null);
        page.states.put(key(1, 0, 1), Blocks.STONE.getDefaultState());
        page.states.put(key(1, 1, 1), BlockGlowLichen.stateFor(BlockGlowLichen.faceBit(EnumFacing.DOWN), false));
        check(FFDFeature.validateSupports(page, page, 3, FFDFeature.SupportKind.GLOW_LICHEN,
                new int[]{glow}, false) == 0);
        System.out.println("Support validation OK, lichen/vine/sculk removal and retained support");
    }

    private static void check(boolean value) { if (!value) throw new AssertionError(); }

    private static long key(int x, int y, int z) {
        return ((long) x << 38) ^ ((long) z << 12) ^ (y & 4095L);
    }

    private static final class Page extends FFDFeature.Plan implements FFDFeature.View, FFDFeature.ObjectPlan {
        final Long2ObjectOpenHashMap<IBlockState> states = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<IBlockState> writes = new Long2ObjectOpenHashMap<>();
        @Override public long seed() { return 1; }
        @Override public int chunkX() { return 0; }
        @Override public int chunkZ() { return 0; }
        @Override public int minY() { return -64; }
        @Override public int maxYExclusive() { return 320; }
        @Override public int surfaceBiomeId(int x, int z) { return Biome.getIdForBiome(net.minecraft.init.Biomes.PLAINS); }
        @Override public int height(Height kind, int x, int z) { return 0; }
        @Override public int waterBaseY(int x, int z) { return Integer.MIN_VALUE; }
        @Override public int waterTopY(int x, int z) { return Integer.MIN_VALUE; }
        @Override public IBlockState get(int x, int y, int z) {
            IBlockState state = states.get(key(x, y, z));
            return state == null ? Blocks.AIR.getDefaultState() : state;
        }
        @Override public FFDFeature.ObjectPlan atomic(int ordinal) { return this; }
        @Override public FFDFeature.ObjectPlan compose(int ordinal) { return this; }
        @Override public void set(int x, int y, int z, IBlockState expected, IBlockState next) {
            writes.put(key(x, y, z), next);
        }
        @Override public void reserve(int x, int y, int z) {}
        @Override public void effect(int id, String type, int x, int y, int z, IBlockState expected, NBTTagCompound data) {}
    }
}
