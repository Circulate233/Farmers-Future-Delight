package xy177.farmersfuturedelight.common;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.fml.relauncher.Side;
import xy177.farmersfuturedelight.common.block.BlockBubbleColumn;
import xy177.farmersfuturedelight.common.registry.FFDBlocks;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.util.EnumSet;

public final class BubbleColumnEventsTest {
    public static void main(String[] args) throws Exception {
        TransformedSections.run(BubbleColumnEventsTest.class);
    }

    public static void execute() {
        Bootstrap.register();
        ForgeRegistries.BLOCKS.register(FFDBlocks.BUBBLE_COLUMN);
        check(FFDCompat.isBlockRegistered(FFDBlocks.BUBBLE_COLUMN));
        check(FFDBlocks.BUBBLE_COLUMN.getBlockState().getValidStates().size() == 2);
        check(bubble(true).getValue(BlockLiquid.LEVEL) == 0 && bubble(false).getValue(BlockLiquid.LEVEL) == 0);
        unloadBeforeTick();
        changesAndBoundaries();
        queueOrder();
        System.out.println("Bubble columns OK: unloaded targets skipped, adjacent loaded column refreshed,"
                + " upward/downward, water restoration, height limits, ordered deduplication, reentry and mid-write unload");
    }

    private static void unloadBeforeTick() {
        Fixture world = new Fixture();
        BlockPos removed = new BlockPos((1516 << 4) + 15, 63, -1324 << 4);
        BlockPos kept = removed.east();
        world.load(removed);
        world.load(kept);
        world.seed(removed, Blocks.MAGMA.getDefaultState());
        world.seed(kept, Blocks.SOUL_SAND.getDefaultState());
        world.seed(kept.up(), Blocks.WATER.getDefaultState());
        FFDBubbleColumnEvents.onFluidPlace(new BlockEvent.FluidPlaceBlockEvent(world, removed, kept,
                Blocks.MAGMA.getDefaultState()));
        world.unload(removed);
        int reads = world.reads;
        world.tick(TickEvent.Phase.START);
        check(world.reads == reads);
        world.tick(TickEvent.Phase.END);
        world.expect(kept.up());
        check(world.state(kept.up()) == bubble(false));
        check(!world.isBlockLoaded(removed));
        reads = world.reads;
        BlockBubbleColumn.refreshFromChange(world, removed);
        BlockBubbleColumn.refreshColumn(world, removed);
        check(!BlockBubbleColumn.isOpenAbove(world, removed));
        FFDBubbleColumnEvents.onNeighborNotify(notify(world, removed, Blocks.STONE.getDefaultState()));
        world.tick(TickEvent.Phase.END);
        check(world.reads == reads && !world.isBlockLoaded(removed));
        world.load(removed);
        world.tick(TickEvent.Phase.END);
        check(world.reads == reads);
    }

    private static BlockEvent.NeighborNotifyEvent notify(Fixture world, BlockPos pos, IBlockState state) {
        return new BlockEvent.NeighborNotifyEvent(world, pos, state, EnumSet.of(EnumFacing.UP), false);
    }

    private static void changesAndBoundaries() {
        Fixture world = new Fixture();
        BlockPos base = new BlockPos(-1, -64, -17);
        world.load(base);
        world.seed(base, Blocks.SOUL_SAND.getDefaultState());
        world.seed(base.up(), Blocks.WATER.getDefaultState());
        world.seed(base.up(2), Blocks.FLOWING_WATER.getDefaultState());
        IBlockState flowing = Blocks.FLOWING_WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 5);
        world.seed(base.up(3), flowing);
        world.legacyHeight = true;
        FFDBubbleColumnEvents.onNeighborNotify(notify(world, base, world.state(base)));
        world.legacyHeight = false;
        world.tick(TickEvent.Phase.END);
        world.expect(base.up(), base.up(2));
        check(world.state(base.up()) == bubble(false) && world.state(base.up(2)) == bubble(false));
        check(world.state(base.up(3)) == flowing);
        world.seed(base, Blocks.MAGMA.getDefaultState());
        BlockBubbleColumn.refreshFromChange(world, base);
        world.expect(base.up(), base.up(2));
        check(world.state(base.up()) == bubble(true) && world.state(base.up(2)) == bubble(true));
        world.seed(base, Blocks.STONE.getDefaultState());
        FFDBubbleColumnEvents.onNeighborNotify(notify(world, base, world.state(base)));
        world.tick(TickEvent.Phase.END);
        world.expect(base.up(), base.up(2));
        check(world.state(base.up()) == Blocks.WATER.getDefaultState());
        check(world.state(base.up(2)) == Blocks.WATER.getDefaultState());
        world.seed(base, bubble(true));
        BlockBubbleColumn.refreshColumn(world, base);
        world.expect(base);
        BlockPos top = new BlockPos(-1, 319, -17);
        world.seed(top.down(), Blocks.MAGMA.getDefaultState());
        world.seed(top, Blocks.WATER.getDefaultState());
        check(FFDBubbleColumnEvents.isRelevantChange(world, top, Blocks.STONE.getDefaultState()));
        BlockBubbleColumn.refreshFromChange(world, top.down());
        world.expect(top);
        check(world.state(top) == bubble(true) && BlockBubbleColumn.isOpenAbove(world, top));
        check(!BlockBubbleColumn.isOpenAbove(world, top.down()));
    }

    private static void queueOrder() {
        Fixture world = new Fixture();
        BlockPos a = new BlockPos(0, 0, 0);
        BlockPos b = new BlockPos(15, 31, 15);
        BlockPos c = new BlockPos(1, 50, 2);
        world.load(a);
        FFDBubbleColumnEvents.queue(world, a.up(4096));
        FFDBubbleColumnEvents.queue(world, a.east(1 << 26));
        FFDBubbleColumnEvents.queue(world, a.south(1 << 26));
        world.tick(TickEvent.Phase.END);
        check(world.reads == 0);
        for (BlockPos pos : new BlockPos[]{a, b, c}) {
            world.seed(pos, Blocks.MAGMA.getDefaultState());
            world.seed(pos.up(), Blocks.WATER.getDefaultState());
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(b);
        FFDBubbleColumnEvents.queue(world, cursor);
        FFDBubbleColumnEvents.queue(world, cursor.setPos(a));
        FFDBubbleColumnEvents.queue(world, cursor.setPos(b));
        cursor.setPos(c);
        world.callback = () -> {
            world.seed(b.up(), Blocks.WATER.getDefaultState());
            FFDBubbleColumnEvents.queue(world, c);
        };
        world.tick(TickEvent.Phase.END);
        world.expect(b.up(), a.up());
        check(world.state(c.up()) == Blocks.WATER.getDefaultState());
        world.tick(TickEvent.Phase.END);
        world.expect(c.up());
        world.seed(a.up(), Blocks.WATER.getDefaultState());
        world.seed(a.up(2), Blocks.WATER.getDefaultState());
        world.callback = () -> world.unload(a);
        FFDBubbleColumnEvents.queue(world, a.up());
        FFDBubbleColumnEvents.queue(world, b);
        world.tick(TickEvent.Phase.END);
        world.expect(a.up());
        check(!world.isBlockLoaded(a));
    }

    private static IBlockState bubble(boolean drag) {
        return FFDBlocks.BUBBLE_COLUMN.getDefaultState().withProperty(BlockBubbleColumn.DRAG, drag);
    }

    private static final class Fixture extends GenerationWorld {
        final Long2ObjectOpenHashMap<Chunk> loaded = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<IBlockState> states = new Long2ObjectOpenHashMap<>();
        final LongArrayList writes = new LongArrayList();
        int reads;
        boolean legacyHeight;
        Runnable callback;

        Fixture() {
            states.defaultReturnValue(Blocks.AIR.getDefaultState());
            chunkProvider = new IChunkProvider() {
                @Override public Chunk getLoadedChunk(int x, int z) { return loaded.get(ChunkPos.asLong(x, z)); }
                @Override public Chunk provideChunk(int x, int z) {
                    Chunk chunk = getLoadedChunk(x, z);
                    if (chunk == null) throw new AssertionError("synchronous reload of " + x + ", " + z);
                    return chunk;
                }
                @Override public boolean tick() { return false; }
                @Override public String makeString() { return ""; }
                @Override public boolean isChunkGeneratedAt(int x, int z) { return true; }
            };
        }

        void load(BlockPos at) {
            int x = at.getX() >> 4, z = at.getZ() >> 4;
            Chunk chunk = new Chunk(this, x, z) {
                @Override public IBlockState getBlockState(BlockPos pos) {
                    reads++;
                    return state(pos);
                }
            };
            chunk.markLoaded(true);
            loaded.put(ChunkPos.asLong(x, z), chunk);
        }

        void unload(BlockPos pos) {
            loaded.remove(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4)).markLoaded(false);
        }

        @Override protected boolean isChunkLoaded(int x, int z, boolean empty) {
            return loaded.containsKey(ChunkPos.asLong(x, z));
        }

        @Override public IBlockState getBlockState(BlockPos pos) {
            if (isOutsideBuildHeight(pos)) throw new AssertionError("outside build height " + pos);
            return super.getBlockState(pos);
        }

        @Override public boolean isOutsideBuildHeight(BlockPos pos) {
            return legacyHeight ? super.isOutsideBuildHeight(pos) : pos.getY() < -64 || pos.getY() >= 320;
        }

        void seed(BlockPos pos, IBlockState state) { states.put(pos.toLong(), state); }
        IBlockState state(BlockPos pos) { return states.get(pos.toLong()); }
        void tick(TickEvent.Phase phase) {
            FFDBubbleColumnEvents.onWorldTick(new TickEvent.WorldTickEvent(Side.SERVER, phase, this));
        }

        @Override public boolean setBlockState(BlockPos pos, IBlockState state, int flags) {
            check(isBlockLoaded(pos) && !isOutsideBuildHeight(pos) && flags == 2);
            writes.add(pos.toLong());
            seed(pos, state);
            Runnable next = callback;
            callback = null;
            if (next != null) next.run();
            return true;
        }

        void expect(BlockPos... positions) {
            check(writes.size() == positions.length);
            long[] data = writes.elements();
            for (int i = 0; i < positions.length; i++) check(data[i] == positions[i].toLong());
            writes.clear();
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
