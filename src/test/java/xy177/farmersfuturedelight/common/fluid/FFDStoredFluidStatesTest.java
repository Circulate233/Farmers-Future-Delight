package xy177.farmersfuturedelight.common.fluid;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import xy177.farmersfuturedelight.FarmerFutureDelight;
import xy177.farmersfuturedelight.proxy.CommonProxy;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Standalone Forge 1.12.2 replay. Use --reference with the old class to skip the lock test. */
public final class FFDStoredFluidStatesTest {
    private static final BlockPos POS = new BlockPos(-31, -53, 35);
    private static final BlockPos HIGH = new BlockPos(-26, 310, 39);
    private static final NBTTagCompound EMPTY = new NBTTagCompound();
    private static long checksum;

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        FixtureWorld server = new FixtureWorld(false);
        FixtureWorld client = new FixtureWorld(true);
        IBlockState water = Blocks.WATER.getDefaultState().withProperty(BlockLiquid.LEVEL, 4);
        IBlockState lava = Blocks.LAVA.getDefaultState();
        FixtureChunk chunk = new FixtureChunk(server);
        expect(server, POS, null);
        FFDStoredFluidStates.put(chunk, POS, water);
        expect(server, POS, water);
        check(FFDStoredFluidStates.level(server, POS) == 4, "lost fluid level");
        check(!FFDStoredFluidStates.has(server, POS, Blocks.DIRT.getDefaultState()), "wrong host matched");
        check(FFDStoredFluidStates.get(server, POS, Blocks.DIRT.getDefaultState()) == null, "wrong host decoded");
        if (args.length == 0 || !args[0].equals("--reference")) missesAvoidMonitor(server, client);

        NBTTagCompound high = packet(server, HIGH, lava);
        read(server, HIGH, high, false);
        high.getTagList("Entries", 10).getCompoundTagAt(0).setString("Host", "changed");
        read(server, HIGH, EMPTY, false);
        expect(server, POS, water);
        expect(server, HIGH, lava);
        read(client, POS, packet(client, POS, lava), true);
        expect(client, POS, lava);
        clientAccess(server, client, water, lava);
        FFDStoredFluidStates.unload(new ChunkEvent.Unload(chunk));
        expect(server, POS, null);
        expect(client, POS, lava);
        FFDStoredFluidStates.reload(new ChunkEvent.Load(chunk));
        expect(server, POS, water);
        expect(server, HIGH, lava);
        check(server.scheduled == 2, "server did not reschedule retained entries");
        FixtureChunk remote = new FixtureChunk(client);
        FFDStoredFluidStates.unload(new ChunkEvent.Unload(remote));
        FFDStoredFluidStates.reload(new ChunkEvent.Load(remote));
        expect(client, POS, null);

        read(server, HIGH, packet(server, HIGH, Blocks.STONE.getDefaultState()), true);
        expect(server, POS, null);
        expect(server, HIGH, Blocks.AIR.getDefaultState());
        read(server, POS, EMPTY, true);
        expect(server, HIGH, null);
        // A host without a registry entry cannot be excluded using the render-host set.
        server.host = new Block(Material.ROCK).getDefaultState();
        read(server, POS, packet(server, POS, water), true);
        expect(server, POS, water);
        FFDStoredFluidStates.remove(server, POS);
        expect(server, POS, null);
        server.host = Blocks.STONE.getDefaultState();
        manyChunks(server, water);
        FFDStoredFluidStates.put(chunk, POS, water);
        FFDStoredFluidStates.unload(new ChunkEvent.Unload(chunk));
        read(server, HIGH.add(16, 0, 0), packet(server, HIGH.add(16, 0, 0), lava), true);
        read(client, POS, packet(client, POS, water), true);
        FFDStoredFluidStates.unloadWorld(new WorldEvent.Unload(server));
        FFDStoredFluidStates.reload(new ChunkEvent.Load(chunk));
        expect(server, POS, null);
        expect(server, HIGH.add(16, 0, 0), null);
        expect(client, POS, water);
        FFDStoredFluidStates.unloadWorld(new WorldEvent.Unload(client));
        expect(client, POS, null);
        System.out.println("Stored fluid replay passed, checksum " + Long.toHexString(checksum));
    }

    private static void missesAvoidMonitor(FixtureWorld server, FixtureWorld unrelated) throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> check(FFDStoredFluidStates.has(server, POS), "worker warmup")).get();
            BlockPos empty = POS.add(16, 0, 0);
            synchronized (FFDStoredFluidStates.class) {
                worker.submit(() -> {
                    for (int i = 0; i < 1000; i++) {
                        check(!FFDStoredFluidStates.has(server, empty), "empty chunk");
                        check(FFDStoredFluidStates.get(server, empty) == null, "empty chunk decode");
                        check(!FFDStoredFluidStates.has(unrelated, POS), "unrelated world");
                        check(FFDStoredFluidStates.getStoredState(unrelated, POS) == null, "unrelated decode");
                        FFDStoredFluidStates.remove(server, empty);
                        read(server, empty, EMPTY, true);
                    }
                }).get(5, TimeUnit.SECONDS);
            }
        } finally {
            worker.shutdownNow();
        }
    }

    private static void clientAccess(World server, World client, IBlockState water, IBlockState lava) {
        CommonProxy old = FarmerFutureDelight.proxy;
        class FixtureProxy extends CommonProxy {
            World current;
            @Override public World getClientWorld() { return current; }
        }
        FixtureProxy proxy = new FixtureProxy();
        IBlockAccess slice = (IBlockAccess) Proxy.newProxyInstance(FFDStoredFluidStatesTest.class.getClassLoader(),
                new Class<?>[] {IBlockAccess.class}, (ignored, method, args) -> {
                    if ("getBlockState".equals(method.getName())) return Blocks.STONE.getDefaultState();
                    throw new AssertionError(method);
                });
        try {
            FarmerFutureDelight.proxy = proxy;
            check(FFDStoredFluidStates.get(slice, POS) == null, "missing client world");
            proxy.current = server;
            check(FFDStoredFluidStates.get(slice, POS) == water, "first slice world");
            proxy.current = client;
            check(FFDStoredFluidStates.get(slice, POS) == lava, "stale slice world");
        } finally {
            FarmerFutureDelight.proxy = old;
        }
    }

    private static void manyChunks(World world, IBlockState water) {
        List<BlockPos> positions = new ArrayList<>();
        for (int i = -160; i <= 160; i++) positions.add(new BlockPos(i * 16, 63, i * -48));
        Collections.shuffle(positions, new Random(777));
        for (BlockPos pos : positions) {
            read(world, pos, packet(world, pos, water), true);
            read(world, pos, packet(world, pos, water), false);
        }
        for (BlockPos pos : positions) expect(world, pos, water);
        Collections.shuffle(positions, new Random(333));
        for (int i = 0; i < positions.size(); i++) {
            BlockPos pos = positions.get(i);
            if ((i & 1) == 0) read(world, pos, EMPTY, true);
            else FFDStoredFluidStates.remove(world, pos);
            expect(world, pos, null);
            if (i + 1 < positions.size()) expect(world, positions.get(i + 1), water);
        }
    }

    private static void expect(World world, BlockPos pos, IBlockState expected) {
        check(FFDStoredFluidStates.has(world, pos) == (expected != null), "presence at " + pos);
        check(FFDStoredFluidStates.get(world, pos) == expected, "decode at " + pos);
        check(FFDStoredFluidStates.getStoredState(world, pos) == expected, "direct lookup at " + pos);
        NBTTagCompound snapshot = FFDStoredFluidStates.snapshot(world, pos.getX() >> 4, pos.getZ() >> 4);
        checksum = checksum * 31 + snapshot.hashCode();
    }

    private static NBTTagCompound packet(World world, BlockPos pos, IBlockState fluid) {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setLong("Pos", pos.toLong());
        entry.setString("Host", String.valueOf(world.getBlockState(pos).getBlock().getRegistryName()));
        entry.setTag("State", NBTUtil.writeBlockState(new NBTTagCompound(), fluid));
        NBTTagList list = new NBTTagList();
        list.appendTag(entry);
        NBTTagCompound root = new NBTTagCompound();
        root.setTag("Entries", list);
        return root;
    }

    private static void read(World world, BlockPos pos, NBTTagCompound packet, boolean replace) {
        FFDStoredFluidStates.read(world, pos.getX() >> 4, pos.getZ() >> 4, packet, replace);
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static final class FixtureWorld extends World {
        IBlockState host = Blocks.STONE.getDefaultState();
        int scheduled;
        FixtureWorld(boolean remote) { super(null, null, new WorldProviderSurface(), new Profiler(), remote); }
        @Override public IChunkProvider createChunkProvider() { return null; }
        @Override public boolean isChunkLoaded(int x, int z, boolean empty) { return false; }
        @Override public IBlockState getBlockState(BlockPos pos) { return host; }
        @Override public void scheduleUpdate(BlockPos pos, Block block, int delay) { scheduled++; }
    }

    private static final class FixtureChunk extends Chunk {
        FixtureChunk(World world) { super(world, POS.getX() >> 4, POS.getZ() >> 4); }
        @Override public IBlockState getBlockState(BlockPos pos) { return getWorld().getBlockState(pos); }
    }
}
