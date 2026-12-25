package xy177.farmersfuturedelight.common.worldgen;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Mirror;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.structure.StructureBoundingBox;
import net.minecraft.world.gen.structure.template.ITemplateProcessor;
import net.minecraft.world.gen.structure.template.PlacementSettings;
import net.minecraft.world.gen.structure.template.Template;
import xy177.farmersfuturedelight.common.world.GenerationWorld;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Random;

public final class TrialTemplatePlacementTest {
    private static final Rotation[] ROTATIONS = Rotation.values();
    private static final Mirror[] MIRRORS = Mirror.values();

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        Field size = Template.class.getDeclaredField("size");
        Field blocks = Template.class.getDeclaredField("blocks");
        size.setAccessible(true);
        blocks.setAccessible(true);
        Template template = new Template();
        size.set(template, new BlockPos(12, 12, 12));
        @SuppressWarnings("unchecked")
        List<Template.BlockInfo> list = (List<Template.BlockInfo>) blocks.get(template);
        Block[] palette = {Blocks.AIR, Blocks.CHEST, Blocks.STONE, Blocks.OAK_STAIRS, Blocks.STRUCTURE_BLOCK,
                Blocks.TRIPWIRE_HOOK, Blocks.TORCH, Blocks.SAND, Blocks.REDSTONE_WIRE};
        for (int i = 0; i < 512; i++) {
            Block block = palette[i % palette.length];
            NBTTagCompound tile = block == Blocks.CHEST ? new NBTTagCompound() : null;
            if (tile != null) tile.setLong("LootTableSeed", 3527129814L + i);
            list.add(new Template.BlockInfo(new BlockPos(i & 7, i >> 6, i >> 3 & 7), block.getDefaultState(), tile));
        }
        Fixture left = new Fixture();
        Fixture right = new Fixture();
        int checked = 0;
        for (Rotation rotation : ROTATIONS) for (Mirror mirror : MIRRORS) for (int mask = 0; mask < 8; mask++) {
            PlacementSettings settings = new PlacementSettings().setIgnoreEntities(true).setMirror(mirror)
                    .setRotation(rotation).setIgnoreStructureBlock((mask & 1) != 0)
                    .setReplacedBlock((mask & 2) == 0 ? null : Blocks.STONE);
            if ((mask & 4) != 0) settings.setBoundingBox(new StructureBoundingBox(-21, -22, 101, -11, -15, 110));
            BlockPos origin = new BlockPos(-16, -18, 106);
            left.calls.clear();
            right.calls.clear();
            Random a = new Random(checked++);
            Random b = new Random(checked - 1);
            template.addBlocksToWorld(left, origin, left.processor(a), settings, 2);
            TrialTemplatePlacement.place(right, list, origin, right.processor(b), settings, 2);
            check(left.calls.equals(right.calls) && a.nextLong() == b.nextLong());
        }
        for (Rotation rotation : ROTATIONS) for (Mirror mirror : MIRRORS) {
            BlockPos origin = new BlockPos(-1024, -51, 1298);
            PlacementSettings settings = new PlacementSettings().setIgnoreEntities(true).setMirror(mirror)
                    .setRotation(rotation).setBoundingBox(new StructureBoundingBox(-1027, -50, 1293, -1021, -48, 1300));
            left.calls.clear();
            right.calls.clear();
            Random a = new Random(checked++);
            Random b = new Random(checked - 1);
            template.addBlocksToWorld(left, origin, left.processor(a), settings, 2);
            TrialTemplatePlacement.place(right, list, origin, right.processor(b), settings, 2);
            check(!left.calls.isEmpty() && left.calls.equals(right.calls) && a.nextLong() == b.nextLong());
        }
        check(TrialTemplatePlacement.passive(Blocks.STONE.getDefaultState()));
        check(!TrialTemplatePlacement.passive(Blocks.TORCH.getDefaultState()));
        check(!TrialTemplatePlacement.passive(Blocks.CHEST.getDefaultState()));
        check(!TrialTemplatePlacement.passive(Blocks.TRIPWIRE_HOOK.getDefaultState()));
        left.calls.clear();
        BlockPos at = new BlockPos(8, 8, 8);
        TrialTemplatePlacement.notifyInterior(left, at, Blocks.STONE, new BlockPos.MutableBlockPos());
        check(left.calls.isEmpty());
        check(!TrialTemplatePlacement.needsSupportCheck(left, at, Blocks.STONE.getDefaultState()));
        check(TrialTemplatePlacement.needsSupportCheck(left, new BlockPos(0, 8, 8), Blocks.STONE.getDefaultState()));
        ExtendedBlockStorage section = left.chunk.getBlockStorageArray()[0];
        section.set(8, 9, 8, Blocks.TORCH.getDefaultState());
        check(TrialTemplatePlacement.needsSupportCheck(left, at, Blocks.STONE.getDefaultState()));
        check(!TrialTemplatePlacement.needsSupportCheck(left, at, Blocks.AIR.getDefaultState()));
        section.set(8, 9, 8, Blocks.AIR.getDefaultState());
        left.chunk.getBlockStorageArray()[0].set(8, 7, 8, Blocks.TRIPWIRE_HOOK.getDefaultState());
        TrialTemplatePlacement.notifyInterior(left, at, Blocks.STONE, new BlockPos.MutableBlockPos());
        check(left.calls.size() == 4 && left.calls.get(0).equals(at.down().toString())
                && left.calls.get(1).equals(at.up().toString()));
        System.out.println("Trial placement OK: " + checked + " vanilla traces including processor, tile NBT, order and RNG");
    }

    private static final class Fixture extends GenerationWorld {
        final ObjectArrayList<String> calls = new ObjectArrayList<>();
        final Chunk chunk = chunk(0, 0);
        final TileEntity tile = new TileEntity() {
            @Override public void readFromNBT(NBTTagCompound nbt) { calls.add("tile " + nbt); }
            @Override public void mirror(Mirror mirror) { calls.add("mirror " + mirror); }
            @Override public void rotate(Rotation rotation) { calls.add("rotate " + rotation); }
            @Override public void markDirty() { calls.add("dirty"); }
        };

        Fixture() {
            chunk.markLoaded(true);
            chunk.getBlockStorageArray()[0] = new ExtendedBlockStorage(0, true);
            chunkProvider = new IChunkProvider() {
                @Override public Chunk getLoadedChunk(int x, int z) { return chunk; }
                @Override public Chunk provideChunk(int x, int z) { throw new AssertionError(); }
                @Override public boolean tick() { return false; }
                @Override public String makeString() { return ""; }
                @Override public boolean isChunkGeneratedAt(int x, int z) { return false; }
            };
        }

        ITemplateProcessor processor(Random random) {
            return (w, pos, block) -> {
                calls.add("process " + pos);
                if (random.nextInt(7) == 0) return null;
                return new Template.BlockInfo(block.pos, block.blockState,
                        block.tileentityData == null ? null : block.tileentityData.copy());
            };
        }

        @Override public boolean setBlockState(BlockPos pos, IBlockState state, int flags) {
            calls.add("place " + pos + state + flags);
            return pos.getX() % 3 != 0;
        }
        @Override public TileEntity getTileEntity(BlockPos pos) { calls.add("get " + pos); return tile; }
        @Override public IBlockState getBlockState(BlockPos pos) { return Blocks.STONE.getDefaultState(); }
        @Override public void notifyNeighborsRespectDebug(BlockPos pos, Block block, boolean observers) {
            calls.add("notify " + pos + block + observers);
        }
        @Override public void neighborChanged(BlockPos pos, Block block, BlockPos source) { calls.add(pos.toString()); }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
