package xy177.farmersfuturedelight.common.fluid;

import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.event.world.ChunkDataEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.ChunkWatchEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fluids.BlockFluidBase;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import xy177.farmersfuturedelight.api.WaterloggedBlockApi;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.block.WaterloggedPlantFluid;
import xy177.farmersfuturedelight.common.network.FFDNetwork;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

public final class FFDStoredFluidStates {
    public static final String TAG = "FFDContainedStates";
    private static final Map<World, StoredChunks> DATA = new WeakHashMap<>();
    private static final Map<Chunk, Long2ObjectMap<NBTTagCompound>> UNLOADED = new WeakHashMap<>();
    private static final Map<World, LongOpenHashSet> DIRTY = new WeakHashMap<>();
    private static final Set<Block> RENDER_HOSTS = ConcurrentHashMap.newKeySet();
    private static volatile ChunkIndex[] activeWorlds = new ChunkIndex[0];

    private FFDStoredFluidStates() {}

    public static long key(int x, int z) {
        return x & 0xffffffffL | (long) z << 32;
    }

    @Nullable
    private static Long2ObjectMap<NBTTagCompound> entries(World world, long key) {
        StoredChunks stored = DATA.get(world);
        return stored == null ? null : stored.chunks.get(key);
    }

    // All writes run under the class monitor. Only chunk membership is published to
    // readers. A positive lookup still rechecks the live entry and host under the lock.
    private static void store(World world, long key, @Nullable Long2ObjectMap<NBTTagCompound> entries) {
        StoredChunks stored = DATA.get(world);
        if (entries == null || entries.isEmpty()) {
            if (stored == null || stored.chunks.remove(key) == null) return;
            if (stored.chunks.isEmpty()) {
                DATA.remove(world);
                publishWorlds();
            } else {
                stored.index.update(key, false);
            }
        } else {
            boolean newWorld = stored == null;
            if (newWorld) stored = new StoredChunks(world);
            if (stored.chunks.put(key, entries) == null) stored.index.update(key, true);
            if (newWorld) {
                DATA.put(world, stored);
                publishWorlds();
            }
        }
    }

    private static void publishWorlds() {
        ArrayList<ChunkIndex> indexes = new ArrayList<>(DATA.size());
        for (StoredChunks stored : DATA.values()) indexes.add(stored.index);
        activeWorlds = indexes.toArray(new ChunkIndex[indexes.size()]);
    }

    private static boolean hasChunk(IBlockAccess access, BlockPos pos) {
        if (activeWorlds.length == 0) return false;
        World world = FFDFluidloggedData.resolveWorld(access);
        return world != null && hasChunk(world, key(pos.getX() >> 4, pos.getZ() >> 4));
    }

    private static boolean hasChunk(World world, long key) {
        for (ChunkIndex index : activeWorlds) {
            World owner = index.get();
            if (owner != null && (owner == world || world.equals(owner))) return index.contains(key);
        }
        return false;
    }

    private static final class StoredChunks {
        final Long2ObjectMap<Long2ObjectMap<NBTTagCompound>> chunks = new Long2ObjectOpenHashMap<>();
        final ChunkIndex index;

        StoredChunks(World world) {
            index = new ChunkIndex(world);
        }
    }

    // Do not retain the world, chunks or NBT from the published array. Each update
    // replaces just one immutable bucket, with no boxing or allocation on misses.
    private static final class ChunkIndex extends WeakReference<World> {
        private static final int BUCKETS = 64;
        private final AtomicReferenceArray<long[]> keys = new AtomicReferenceArray<>(BUCKETS);

        ChunkIndex(World world) {
            super(world);
        }

        boolean contains(long key) {
            long[] bucket = keys.get((int) HashCommon.mix(key) & (BUCKETS - 1));
            return bucket != null && Arrays.binarySearch(bucket, key) >= 0;
        }

        void update(long key, boolean add) {
            int slot = (int) HashCommon.mix(key) & (BUCKETS - 1);
            long[] bucket = keys.get(slot);
            if (bucket == null) {
                keys.set(slot, new long[] {key});
                return;
            }
            int at = Arrays.binarySearch(bucket, key);
            if (add) {
                at = -at - 1;
                long[] next = new long[bucket.length + 1];
                System.arraycopy(bucket, 0, next, 0, at);
                next[at] = key;
                System.arraycopy(bucket, at, next, at + 1, bucket.length - at);
                keys.set(slot, next);
            } else if (bucket.length == 1) {
                keys.set(slot, null);
            } else {
                long[] next = new long[bucket.length - 1];
                System.arraycopy(bucket, 0, next, 0, at);
                System.arraycopy(bucket, at + 1, next, at, bucket.length - at - 1);
                keys.set(slot, next);
            }
        }
    }

    @Nullable
    public static IBlockState get(IBlockAccess access, BlockPos pos) {
        return get(access, pos, null);
    }

    @Nullable
    public static IBlockState get(IBlockAccess access, BlockPos pos, @Nullable IBlockState currentState) {
        return hasChunk(access, pos) ? getStoredState(access, pos, currentState) : null;
    }

    @Nullable
    public static IBlockState getStoredState(IBlockAccess access, BlockPos pos) {
        return get(access, pos, null);
    }

    @Nullable
    private static NBTTagCompound matchingEntry(IBlockAccess access, BlockPos pos,
                                                @Nullable IBlockState currentState) {
        World world = FFDFluidloggedData.resolveWorld(access);
        if (world == null) return null;
        Long2ObjectMap<NBTTagCompound> data = entries(world, key(pos.getX() >> 4, pos.getZ() >> 4));
        NBTTagCompound entry = data == null ? null : data.get(pos.toLong());
        if (entry == null) return null;
        IBlockState host = currentState == null ? access.getBlockState(pos) : currentState;
        return entry.getString("Host").equals(String.valueOf(host.getBlock().getRegistryName())) ? entry : null;
    }

    @Nullable
    private static synchronized IBlockState getStoredState(IBlockAccess access, BlockPos pos,
                                                           @Nullable IBlockState currentState) {
        NBTTagCompound entry = matchingEntry(access, pos, currentState);
        if (entry == null) return null;
        try {
            IBlockState fluid = NBTUtil.readBlockState(entry.getCompoundTag("State"));
            return WaterloggedBlockApi.getFluidForBlock(fluid.getBlock()) == null
                    ? Blocks.AIR.getDefaultState() : fluid;
        } catch (RuntimeException invalid) {
            return Blocks.AIR.getDefaultState();
        }
    }

    public static boolean has(IBlockAccess access, BlockPos pos) {
        return has(access, pos, null);
    }

    public static boolean has(IBlockAccess access, BlockPos pos, @Nullable IBlockState currentState) {
        if (!hasChunk(access, pos)) return false;
        synchronized (FFDStoredFluidStates.class) {
            return matchingEntry(access, pos, currentState) != null;
        }
    }

    public static int level(IBlockAccess access, BlockPos pos) {
        IBlockState state = get(access, pos);
        if (state == null) return 0;
        if (state.getPropertyKeys().contains(BlockLiquid.LEVEL))
            return state.getValue(BlockLiquid.LEVEL);
        if (state.getPropertyKeys().contains(BlockFluidBase.LEVEL))
            return state.getValue(BlockFluidBase.LEVEL);
        return state.getBlock().getMetaFromState(state);
    }

    public static IBlockState changed(IBlockState old, Chunk chunk, BlockPos pos, IBlockState next) {
        if (old == null) return null;
        World world = chunk.getWorld();
        if (old.getBlock() != next.getBlock()
            || WaterloggedBlockApi.isWaterlogged(old) && !WaterloggedBlockApi.isWaterlogged(next)) {
            remove(world, pos);
            if (!world.isRemote) FFDFluidMigration.hostChanged(chunk, pos);
        }
        if (world.isRemote) return old;
        Fluid fluid = WaterloggedBlockApi.getFluidForBlock(old.getBlock());
        if (fluid != null && WaterloggedPlantFluid.isSourceFluid(old)
            && FFDConfig.isAdditionalWaterloggingBlock(next.getBlock()) && FFDConfig.isFluidAllowed(fluid)) {
            put(chunk, pos, old);
            sync(world, pos);
            world.scheduleUpdate(pos, next.getBlock(), WaterloggedBlockApi.fluidTickRate(world, fluid));
        }
        return old;
    }

    public static boolean mayContain(Block block) {
        return RENDER_HOSTS.contains(block)
            || FFDConfig.isAdditionalWaterloggingBlock(block);
    }

    public static synchronized void put(Chunk chunk, BlockPos pos, IBlockState fluid) {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setLong("Pos", pos.toLong());
        Block host = chunk.getBlockState(pos).getBlock();
        entry.setString("Host", String.valueOf(host.getRegistryName()));
        entry.setTag("State", NBTUtil.writeBlockState(new NBTTagCompound(), fluid));
        long key = key(chunk.x, chunk.z);
        Long2ObjectMap<NBTTagCompound> data = entries(chunk.getWorld(), key);
        if (data == null) {
            data = new Long2ObjectLinkedOpenHashMap<>(1);
            data.put(pos.toLong(), entry);
            store(chunk.getWorld(), key, data);
        } else {
            data.put(pos.toLong(), entry);
        }
        RENDER_HOSTS.add(host);
        chunk.markDirty();
    }

    public static void set(World world, BlockPos pos, IBlockState fluid) {
        put(world.getChunkFromBlockCoords(pos), pos, fluid);
        sync(world, pos);
    }

    public static void remove(World world, BlockPos pos) {
        if (hasChunk(world, pos)) removeStored(world, pos);
    }

    private static synchronized void removeStored(World world, BlockPos pos) {
        long key = key(pos.getX() >> 4, pos.getZ() >> 4);
        Long2ObjectMap<NBTTagCompound> data = entries(world, key);
        if (data != null && data.remove(pos.toLong()) != null) {
            if (data.isEmpty()) store(world, key, null);
            if (world.isBlockLoaded(pos)) {
                world.getChunkFromBlockCoords(pos).markDirty();
                sync(world, pos);
            }
        }
    }

    public static synchronized void sync(World world, BlockPos pos) {
        if (!world.isRemote) {
            DIRTY.computeIfAbsent(world, ignored -> new LongOpenHashSet())
                    .add(key(pos.getX() >> 4, pos.getZ() >> 4));
            world.checkLight(pos);
        } else {
            world.markBlockRangeForRenderUpdate(pos, pos);
        }
    }

    @SubscribeEvent
    public static synchronized void flush(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END
                || event.world.isRemote) return;
        LongOpenHashSet dirty = DIRTY.remove(event.world);
        if (dirty == null) return;
        for (LongIterator it = dirty.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            FFDNetwork.sendStoredFluidChunk(event.world, (int) key, (int) (key >> 32),
                    snapshot(event.world, (int) key, (int) (key >> 32)));
        }
    }

    public static synchronized NBTTagCompound snapshot(World world, int x, int z) {
        return encode(entries(world, key(x, z)));
    }

    public static NBTTagCompound encode(Long2ObjectMap<NBTTagCompound> entries) {
        NBTTagList list = new NBTTagList();
        if (entries != null) for (NBTTagCompound entry : entries.values()) list.appendTag(entry.copy());
        NBTTagCompound result = new NBTTagCompound();
        result.setTag("Entries", list);
        return result;
    }

    public static void read(World world, int x, int z, NBTTagCompound root, boolean replace) {
        NBTTagList list = root.getTagList("Entries", Constants.NBT.TAG_COMPOUND);
        if (list.tagCount() == 0 && (!replace || !hasChunk(world, key(x, z)))) return;
        readEntries(world, x, z, list, replace);
    }

    private static synchronized void readEntries(World world, int x, int z, NBTTagList list, boolean replace) {
        long key = key(x, z);
        Long2ObjectMap<NBTTagCompound> entries = replace ? null : entries(world, key);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            BlockPos pos = BlockPos.fromLong(entry.getLong("Pos"));
            if ((pos.getX() >> 4) != x || (pos.getZ() >> 4) != z) continue;
            if (entries == null) entries = new Long2ObjectLinkedOpenHashMap<>(Math.min(128, list.tagCount()));
            entries.put(pos.toLong(), entry.copy());
            Block block = Block.getBlockFromName(entry.getString("Host"));
            if (block != null) RENDER_HOSTS.add(block);
        }
        store(world, key, entries);
    }

    public static void receive(World world, int x, int z, NBTTagCompound root, boolean replace) {
        if (root.hasKey("Policy", 10))
            FFDConfig.receiveFluidPolicy(world, root.getCompoundTag("Policy"));
        if (!root.hasKey("Entries", 9)) return;
        read(world, x, z, root, replace);
        world.markBlockRangeForRenderUpdate(x << 4, -64, z << 4, (x << 4) + 15, 319,
                (z << 4) + 15);
    }

    @SubscribeEvent
    public static void load(ChunkDataEvent.Load event) {
        read(event.getWorld(), event.getChunk().x, event.getChunk().z,
                event.getData().getCompoundTag(TAG), true);
        FFDFluidMigration.load(event);
    }

    @SubscribeEvent
    public static void save(ChunkDataEvent.Save event) {
        if (event.getWorld().isRemote) return;
        Chunk chunk = event.getChunk();
        synchronized (FFDFluidMigration.class) {
            NBTTagCompound root;
            synchronized (FFDStoredFluidStates.class) {
                Long2ObjectMap<NBTTagCompound> unloaded = UNLOADED.get(chunk);
                root = encode(unloaded == null ? entries(event.getWorld(), key(chunk.x, chunk.z)) : unloaded);
            }
            event.getData().setTag(TAG, root);
            FFDFluidMigration.save(event);
        }
    }

    @SubscribeEvent
    public static void watch(ChunkWatchEvent.Watch event) {
        Chunk chunk = event.getChunkInstance();
        if (chunk != null) FFDNetwork.sendStoredFluidChunk(event.getPlayer(), chunk.x, chunk.z,
                snapshot(chunk.getWorld(), chunk.x, chunk.z));
    }

    @SubscribeEvent
    public static synchronized void unload(ChunkEvent.Unload event) {
        long key = key(event.getChunk().x, event.getChunk().z);
        Long2ObjectMap<NBTTagCompound> entries = entries(event.getWorld(), key);
        if (entries != null) store(event.getWorld(), key, null);
        if (!event.getWorld().isRemote) {
            UNLOADED.put(event.getChunk(), entries == null ? Long2ObjectMaps.emptyMap() : entries);
        }
    }

    @SubscribeEvent
    public static void reload(ChunkEvent.Load event) {
        Chunk chunk = event.getChunk();
        World world = event.getWorld();
        long[] positions = null;
        synchronized (FFDStoredFluidStates.class) {
            long key = key(chunk.x, chunk.z);
            Long2ObjectMap<NBTTagCompound> retained = UNLOADED.remove(chunk);
            if (retained != null) store(world, key, retained);
            if (!world.isRemote) {
                Long2ObjectMap<NBTTagCompound> loaded = entries(world, key);
                if (loaded != null) positions = loaded.keySet().toLongArray();
            }
        }
        if (positions != null) for (long packed : positions) {
            BlockPos pos = BlockPos.fromLong(packed);
            world.scheduleUpdate(pos, chunk.getBlockState(pos).getBlock(), 5);
        }
        FFDFluidMigration.queue(chunk);
    }

    @SubscribeEvent
    public static void unloadWorld(WorldEvent.Unload event) {
        World world = event.getWorld();
        synchronized (FFDFluidMigration.class) {
            synchronized (FFDStoredFluidStates.class) {
                if (DATA.remove(world) != null) publishWorlds();
                DIRTY.remove(world);
                UNLOADED.keySet().removeIf(chunk -> chunk.getWorld() == world);
            }
            FFDFluidMigration.unload(world);
        }
    }
}
