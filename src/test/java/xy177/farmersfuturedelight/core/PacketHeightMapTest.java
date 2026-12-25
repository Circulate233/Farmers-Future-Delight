package xy177.farmersfuturedelight.core;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameType;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.storage.WorldInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Standalone differential harness. Run main on the test runtime classpath, without a client. */
public final class PacketHeightMapTest {
    private static final List<BlockPos> calls = new ArrayList<>();
    private static int checked;

    private static final class TestWorld extends World {
        TestWorld(WorldType type) {
            super(null, new WorldInfo(new WorldSettings(1L, GameType.CREATIVE, false, false, type), "test"),
                    new WorldProviderSurface(), new Profiler(), true);
        }
        protected IChunkProvider createChunkProvider() { return null; }
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) { return false; }
    }

    private static final class Dynamic extends Block {
        Dynamic() { super(Material.GLASS); }
        @Override public int getLightOpacity(IBlockState state, IBlockAccess world, BlockPos pos) {
            if (!(world instanceof TestWorld)) throw new AssertionError("incorrect world");
            calls.add(pos);
            return ((pos.getX() ^ pos.getY() ^ pos.getZ()) & 3) == 1 ? 2 : 0;
        }
    }

    private static Chunk chunk(World world) throws Exception {
        Chunk chunk = new Chunk(world, -17, 41);
        Field field = Chunk.class.getDeclaredField("storageArrays");
        field.setAccessible(true);
        field.set(chunk, new ExtendedBlockStorage[FFDHeightHooks.sectionCount(world)]);
        return chunk;
    }

    private static ExtendedBlockStorage section(Chunk chunk, int y) {
        ExtendedBlockStorage[] array = chunk.getBlockStorageArray();
        int slot = FFDHeightHooks.storageIndex(y, chunk.getWorld());
        if (array[slot] == null) array[slot] = new ExtendedBlockStorage(y & ~15, true);
        return array[slot];
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void verifyAirRows(IBlockState stone) throws Exception {
        Method startsFor = PacketHeightMap.class.getDeclaredMethod("findStarts",
                ExtendedBlockStorage.class, IBlockState.class, int.class, int[].class);
        startsFor.setAccessible(true);
        IBlockState air = Blocks.AIR.getDefaultState();
        int[] starts = new int[16];
        ExtendedBlockStorage top = new ExtendedBlockStorage(304, true);
        top.setSkyLight(2, 15, 3, 5);
        require(!(boolean) startsFor.invoke(null, top, air, 16, starts), "light-only section scanned");
        top.set(7, 9, 6, stone);
        top.set(2, 14, 11, stone);
        require((boolean) startsFor.invoke(null, top, air, 12, starts), "clipped section skipped");
        for (int z = 0; z < 16; ++z) {
            require(starts[z] == (z == 6 ? 10 : 0), "invalid start for clipped row " + z);
        }
        // A legal network palette is not obliged to assign zero to air.
        Field palette = net.minecraft.world.chunk.BlockStateContainer.class.getDeclaredField("palette");
        palette.setAccessible(true);
        Object linear = palette.get(top.getData());
        Field states = linear.getClass().getDeclaredField("states");
        states.setAccessible(true);
        IBlockState[] entries = (IBlockState[]) states.get(linear);
        entries[0] = stone;
        entries[1] = air;
        require((boolean) startsFor.invoke(null, top, air, 16, starts), "non-air zero ignored");
        for (int start : starts) require(start == 16, "unsafe zero-word skip");
    }

    /** Independent exhaustive reference, without skipping null/empty sections or entire air rows. */
    private static void check(Chunk c, int upper) {
        int min = FFDHeightHooks.minY(c);
        int[] reference = new int[256];
        Arrays.fill(reference, min);
        calls.clear();
        for (int x = 0; x < 16; ++x) {
            for (int z = 0; z < 16; ++z) {
                for (int y = upper - 1; y >= min; --y) {
                    int wx = (c.x << 4) + x, wz = (c.z << 4) + z;
                    IBlockState state = FFDHeightHooks.getBlockState(c, wx, y, wz);
                    if (state != Blocks.AIR.getDefaultState()
                            && state.getLightOpacity(c.getWorld(), new BlockPos(wx, y, wz)) != 0) {
                        reference[z << 4 | x] = y + 1;
                        break;
                    }
                }
            }
        }
        List<BlockPos> expected = new ArrayList<>(calls);
        calls.clear();
        int[] rain = new int[256];
        Arrays.fill(c.getHeightMap(), 999);
        FFDHeightHooks.generateHeightMap(c, rain);
        require(Arrays.equals(reference, c.getHeightMap()), "height mismatch in case " + checked);
        require(expected.equals(calls), "dynamic opacity calls out of order or wrong position");
        require(c.needsSaving(false), "missing dirty flag");
        for (int v : rain) require(v == -999, "stale precipitation cache");
        ++checked;
    }

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        World extended = new TestWorld(new WorldType(FFDHeightHooks.WORLD_TYPE_NAME));
        World normal = new TestWorld(WorldType.DEFAULT);
        IBlockState dynamic = new Dynamic().getDefaultState();
        IBlockState stone = Blocks.STONE.getDefaultState();
        verifyAirRows(stone);
        Chunk c = chunk(extended);
        require(FFDHeightHooks.minY(c) == -64, "missing extended world");
        check(c, 320);
        ExtendedBlockStorage light = section(c, 319);
        light.setSkyLight(0, 15, 5, 6);
        light.setBlockLight(1, 15, 5, 7);
        check(c, 320);
        for (int y : new int[]{-64, -49, -32, -1, 0, 15, 255, 256, 302}) {
            section(c, y).set(y & 15, y & 15, (y >> 4) & 15, stone);
        }
        check(c, 320);
        require(light.getSkyLight(0, 15, 5) == 6 && light.getBlockLight(1, 15, 5) == 7, "lost light");
        // Direct writes can leave isEmpty() true, and a later partial packet can remove a previous top.
        light.getData().set(0, 15, 0, stone);
        require(light.isEmpty(), "expected stale ref count");
        check(c, 320);
        require(c.getHeightMap()[0] == 320, "lost upper boundary");
        light.getData().set(0, 15, 0, Blocks.AIR.getDefaultState());
        check(c, 320);
        require(c.getHeightMap()[0] < 320, "stale upper boundary");

        Random rng = new Random(0x466644123L);
        for (int width = 4; width <= 8; ++width) {
            for (int n = 0; n < 12; ++n) {
                c = chunk((n & 1) == 0 ? extended : normal);
                int yTop = (n & 1) == 0 ? 319 : 255;
                ExtendedBlockStorage top = section(c, yTop);
                // Grow a real Forge linear/hash palette, including 5/7-bit entries spanning words.
                for (int id = 0; id < (1 << (width - 1)); ++id) {
                    top.set(id & 15, 0, id >> 4, new Dynamic().getDefaultState());
                }
                Field bits = net.minecraft.world.chunk.BlockStateContainer.class.getDeclaredField("bits");
                bits.setAccessible(true);
                require(bits.getInt(top.getData()) == width, "fixture did not reach requested palette width");
                for (int i = 0; i < 80; ++i) {
                    int x = rng.nextInt(16), z = rng.nextInt(16);
                    int y = yTop - rng.nextInt(16);
                    section(c, y).set(x, y & 15, z, i % 3 == 0 ? dynamic : stone);
                }
                for (int i = 0; i < 96; ++i) {
                    int y = FFDHeightHooks.minY(c) + rng.nextInt(64);
                    section(c, y).set(rng.nextInt(16), y & 15, rng.nextInt(16), dynamic);
                }
                check(c, yTop + 1);
            }
        }

        Chunk foreign = new Chunk(normal, 0, 0) {
            @Override public int getBlockLightOpacity(BlockPos pos) { return pos.getY() == 9 ? 1 : 0; }
        };
        FFDHeightHooks.generateHeightMap(foreign, new int[256]);
        for (int value : foreign.getHeightMap()) require(value == 10, "lost custom chunk lookup");

        c = chunk(normal);
        c.getBlockStorageArray()[0] = new ExtendedBlockStorage(0, true) {
            @Override public IBlockState get(int x, int y, int z) {
                return y == 13 ? stone : super.get(x, y, z);
            }
        };
        check(c, 16);
        require(c.getHeightMap()[0] == 14, "lost custom storage lookup");
        c = chunk(normal);
        section(c, 128).set(1, 0, 3, stone);
        section(c, 128).set(1, 1, 3, dynamic);
        section(c, 128).set(1, 3, 3, stone);
        int[] clipped = new int[256];
        calls.clear();
        require(PacketHeightMap.scan(c, normal, 0, 129, Blocks.AIR.getDefaultState(), clipped),
                "partial upper section rejected");
        require(clipped[49] == 129 && calls.isEmpty(), "read beyond partial upper section");
        c = chunk(new TestWorld(WorldType.DEBUG_ALL_BLOCK_STATES));
        section(c, 63).set(8, 15, 9, stone);
        check(c, 64);
        require(c.getHeightMap()[9 << 4 | 8] != 64, "debug world must ignore the physical section");
        System.out.println("PacketHeightMap differential checks passed (" + checked + " complete height maps)");
    }
}
