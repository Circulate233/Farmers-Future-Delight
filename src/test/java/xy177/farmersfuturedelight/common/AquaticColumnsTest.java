package xy177.farmersfuturedelight.common;

import com.google.common.io.ByteStreams;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.fluids.FluidRegistry;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import xy177.farmersfuturedelight.common.fluid.FFDStoredFluidStates;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeData;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeManager;
import xy177.farmersfuturedelight.core.FFDGameplayHooks;
import xy177.farmersfuturedelight.core.FFDHeightHooks;
import xy177.farmersfuturedelight.core.FFDHeightTransformer;
import xy177.farmersfuturedelight.core.FFDSectionChanges;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.io.InputStream;
import java.util.Objects;
import java.util.Random;

public final class AquaticColumnsTest {
    public static void main(String[] args) throws Exception {
        TransformedSections.run(AquaticColumnsTest.class);
    }

    public static void execute() throws Exception {
        Bootstrap.register();
        Fixture world = new Fixture();
        int bottom = FFDHeightHooks.minY(world);
        check(bottom == -64);
        IBlockState water = Blocks.WATER.getDefaultState();
        IBlockState flowing = Blocks.FLOWING_WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 4);
        IBlockState stone = Blocks.STONE.getDefaultState();
        for (int x = -16; x < 0; x++) for (int z = 0; z < 16; z++) {
            for (int y = -64; y < 64; y++) world.write(x, y, z, y < -32 ? stone : water);
        }
        try (AquaticColumns columns = new AquaticColumns(world)) {
            BlockPos pos = columns.base(-16, 0);
            check(pos.getY() == -32);
            check(columns.kelpHeight(pos, 128) == 94);
            int before = world.reads;
            for (int i = 0; i < 1000; i++) {
                check(columns.base(-16, 0) == pos);
                check(columns.kelpHeight(pos, 80) == 80);
            }
            check(before == world.reads && world.tops == 1);
            world.write(-15, 44, 0, stone);
            check(columns.base(-16, 0) == pos);
            world.write(-16, 26, 0, stone);
            check(columns.base(-16, 0).getY() == 27);
            world.section(26).getData().set(0, 10, 0, water);
            check(columns.base(-16, 0).getY() == -32);
            try (AquaticColumns inner = new AquaticColumns(world)) {
                check(inner.base(-16, 0).getY() == -32);
                world.write(-16, -24, 0, stone);
            }
            check(columns.base(-16, 0).getY() == -23);
            check(columns.surface(-8, 8) == Biomes.OCEAN && columns.surface(-8, 8) == Biomes.OCEAN);
            check(world.biomeReads == 1);
            world.biome = Biomes.FOREST;
            FFDVerticalBiomeManager.put(world, -1, 0,
                    new FFDVerticalBiomeData(new int[FFDVerticalBiomeData.ENTRY_COUNT]));
            check(columns.surface(-8, 8) == Biomes.FOREST && world.biomeReads == 2);
            Random random = new Random(3527129814L);
            for (int i = 0; i < 4096; i++) {
                int x = random.nextInt(16) - 16;
                int z = random.nextInt(16);
                if ((i & 3) == 0) {
                    int y = random.nextInt(128) - 64;
                    world.write(x, y, z, (i & 8) != 0 ? stone : (i & 4) != 0 ? water : flowing);
                }
                BlockPos expected = reference(world, x, z);
                BlockPos actual = columns.base(x, z);
                check(Objects.equals(expected, actual));
                if (actual == null) continue;
                int requested = random.nextInt(140);
                int cells = 0;
                while (cells < requested + 1 && FFDWorldGenerator.isSourceWater(world, expected.up(cells))
                        && FFDWorldGenerator.isSourceWater(world, expected.up(cells + 1))) cells++;
                check(columns.kelpHeight(actual, requested) == Math.min(requested, cells - 1));
            }
            columns.base(-4, 6);
            world.chunk.getBlockStorageArray()[2] = new ExtendedBlockStorage(32, true);
            world.write(-4, 37, 6, stone);
            for (int y = 38; y < 64; y++) world.write(-4, y, 6, water);
            check(columns.base(-4, 6).getY() == 38);
        }
        for (ExtendedBlockStorage section : world.chunk.getBlockStorageArray()) {
            if (section != null) check(((FFDSectionChanges.Access) section.getData()).ffd$swapColumns(null) == null);
        }
        BlockPos at = new BlockPos(-1, 50, 5);
        world.write(-1, 50, 5, water);
        world.chunk.setLightPopulated(true);
        check(!FFDWorldGenerator.placeAquaticBlock(world, at, water, 18));
        check(world.chunk.isLightPopulated());
        check(FFDWorldGenerator.placeAquaticBlock(world, at, flowing, 18));
        check(world.chunk.isLightPopulated());
        check(FFDWorldGenerator.placeAquaticBlock(world, at, Blocks.GLOWSTONE.getDefaultState(), 18));
        check(!world.chunk.isLightPopulated());
        world.chunk.setLightPopulated(true);
        world.ready = true;
        check(FFDWorldGenerator.placeAquaticBlock(world, at, water, 18));
        check(world.chunk.isLightPopulated());
        checkChunkHook(world, at, water, stone);
        System.out.println("Aquatic OK: transformed containers, 4096 columns, 1000 repeat hits, direct writes,"
                + " nested scopes, replacement, biome invalidation, optical changes, no neighbor loads");
    }

    private static void checkChunkHook(Fixture world, BlockPos pos, IBlockState water, IBlockState stone) throws Exception {
        byte[] transformed;
        try (InputStream input = Chunk.class.getResourceAsStream("Chunk.class")) {
            transformed = FFDHeightTransformer.transformChunk(ByteStreams.toByteArray(input));
        }
        int exits = 0, hooks = 0;
        String descriptor = Type.getMethodDescriptor(FFDGameplayHooks.class.getMethod("onChunkBlockChanged",
                IBlockState.class, Chunk.class, BlockPos.class, IBlockState.class));
        for (MethodNode method : FFDHeightTransformer.read(transformed).methods) {
            if (!"setBlockState".equals(method.name)) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn.getOpcode() == Opcodes.ARETURN) {
                    exits++;
                    check(insn.getPrevious() instanceof MethodInsnNode);
                    MethodInsnNode call = (MethodInsnNode) insn.getPrevious();
                    check("onChunkBlockChanged".equals(call.name) && descriptor.equals(call.desc));
                }
                if (insn instanceof MethodInsnNode && "onChunkBlockChanged".equals(((MethodInsnNode) insn).name)) hooks++;
            }
        }
        check(exits > 0 && exits == hooks);
        Chunk chunk = new Chunk(world, -1, 0) {
            @Override public IBlockState getBlockState(BlockPos at) { return world.getBlockState(at); }
        };
        FFDConfig.waterloggingMode = FFDConfig.FeatureMode.ENABLED;
        FFDConfig.waterloggingAdditionalBlocks = new String[]{"minecraft:stone"};
        check(FluidRegistry.WATER.getBlock() != null);
        world.write(pos.getX(), pos.getY(), pos.getZ(), stone);
        check(FFDGameplayHooks.onChunkBlockChanged(null, chunk, pos, stone) == null && world.updates == 0);
        check(FFDGameplayHooks.onChunkBlockChanged(water, chunk, pos, stone) == water);
        check(FFDStoredFluidStates.has(world, pos, stone) && world.updates == 1 && world.lights == 1);
        IBlockState door = Blocks.TRAPDOOR.getDefaultState();
        check(FFDGameplayHooks.onChunkBlockChanged(stone, chunk, pos, door) == stone);
        check(!FFDStoredFluidStates.has(world, pos, stone) && world.updates == 1);
        check(FFDTrapdoorPower.setPowered(chunk, pos, true));
        check(FFDGameplayHooks.onChunkBlockChanged(door, chunk, pos, water) == door);
        check(!FFDTrapdoorPower.setPowered(chunk, pos, false));
        System.out.println("Chunk hook OK: " + exits + " transformed returns, stored water, one scheduled tick, trapdoor reset");
    }

    private static BlockPos reference(Fixture world, int x, int z) {
        BlockPos pos = world.getTopSolidOrLiquidBlock(new BlockPos(x, 0, z));
        while (pos.getY() > -64 && !FFDWorldGenerator.isSourceWater(world, pos)) {
            if (world.getBlockState(pos).getMaterial() != Material.WATER) return null;
            pos = pos.down();
        }
        if (!FFDWorldGenerator.isSourceWater(world, pos)) return null;
        while (pos.getY() > -64 && FFDWorldGenerator.isSourceWater(world, pos.down())) pos = pos.down();
        return pos;
    }

    static final class Fixture extends GenerationWorld {
        final Chunk chunk = chunk(-1, 0);
        int reads, tops, biomeReads, lights, updates;
        boolean ready;
        Biome biome = Biomes.OCEAN;
        Fixture() {
            chunk.markLoaded(true);
            chunkProvider = new IChunkProvider() {
                @Override public Chunk getLoadedChunk(int x, int z) { check(x == -1 && z == 0); return chunk; }
                @Override public Chunk provideChunk(int x, int z) { throw new AssertionError("neighbor load"); }
                @Override public boolean tick() { return false; }
                @Override public String makeString() { return ""; }
                @Override public boolean isChunkGeneratedAt(int x, int z) { return false; }
            };
        }

        ExtendedBlockStorage section(int y) {
            int index = FFDHeightHooks.storageIndex(y, this);
            ExtendedBlockStorage[] array = chunk.getBlockStorageArray();
            if (array[index] == null) array[index] = new ExtendedBlockStorage(y & ~15, true);
            return array[index];
        }

        void write(int x, int y, int z, IBlockState state) {
            section(y).set(x & 15, y & 15, z & 15, state);
        }

        @Override public void scheduleUpdate(BlockPos pos, Block block, int delay) { updates++; }
        @Override public boolean checkLight(BlockPos pos) { lights++; return true; }
        @Override public boolean isAreaLoaded(BlockPos pos, int radius, boolean empty) { return ready; }
        @Override public Biome getBiome(BlockPos pos) { biomeReads++; return biome; }
        @Override public IBlockState getBlockState(BlockPos pos) {
            reads++;
            int y = pos.getY();
            if (y < -64 || y >= 64) return Blocks.AIR.getDefaultState();
            return section(y).get(pos.getX() & 15, y & 15, pos.getZ() & 15);
        }
        @Override public boolean setBlockState(BlockPos pos, IBlockState state, int flags) {
            if (getBlockState(pos) == state) return false;
            write(pos.getX(), pos.getY(), pos.getZ(), state);
            return true;
        }
        @Override public BlockPos getTopSolidOrLiquidBlock(BlockPos pos) {
            tops++;
            for (int y = 63; y >= -64; y--) {
                BlockPos below = new BlockPos(pos.getX(), y, pos.getZ());
                if (getBlockState(below).getMaterial().blocksMovement()) return below.up();
            }
            return new BlockPos(pos.getX(), -64, pos.getZ());
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
