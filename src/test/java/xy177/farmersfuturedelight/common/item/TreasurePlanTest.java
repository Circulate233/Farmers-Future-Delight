package xy177.farmersfuturedelight.common.item;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.init.Biomes;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeProvider;
import net.minecraft.world.storage.MapData;
import net.minecraft.world.storage.WorldSavedData;
import xy177.farmersfuturedelight.common.item.FFDTreasureMaps.Preview;
import xy177.farmersfuturedelight.common.item.FFDTreasureMaps.Sampler;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.common.world.modern.ModernMapPreview;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

public final class TreasurePlanTest {
    private static final long SEED = 3527129814L;

    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        Fixture world = new Fixture();
        AtomicInteger reads = new AtomicInteger();
        Sampler sampler = new Sampler(SEED, 0, (x, z) -> {
            reads.incrementAndGet();
            return at(x, z);
        });
        ArrayDeque<Runnable> jobs = new ArrayDeque<>();
        BlockPos.MutableBlockPos target = new BlockPos.MutableBlockPos(-65, 7, 448);
        CompletableFuture<Preview> a = sampler.request(target, jobs::add);
        CompletableFuture<Preview> b = sampler.request(target.west(), jobs::add);
        CompletableFuture<Preview> cancelled = sampler.request(target.west(2), jobs::add);
        cancelled.cancel(false);
        check(jobs.size() == 1 && reads.get() == 0 && world.stores == 0);
        target.setPos(900, 0, 900);
        Thread worker = new Thread(jobs.remove());
        worker.start();
        worker.join();
        Preview preview = a.get();
        check(preview.target().equals(new BlockPos(-65, 7, 448)) && !preview.target().equals(b.get().target()));
        check(reads.get() == 16384 && Arrays.equals(preview.colors(), b.get().colors()));
        check(sampler.request(preview.target(), jobs::add).isDone() && jobs.isEmpty());
        MapData vanilla = new MapData("test");
        vanilla.scale = 2;
        vanilla.calculateMapCenter(-65, 448, 2);
        new ModernMapPreview().draw(vanilla, new BiomeProvider() {
            @Override public Biome getBiome(BlockPos pos) { return at(pos.getX(), pos.getZ()); }
        }, null, null);
        check(vanilla.xCenter == preview.centerX() && vanilla.zCenter == preview.centerZ());
        check(Arrays.equals(vanilla.colors, preview.colors()));
        NBTTagCompound saved = preview.save();
        Preview restored = Preview.restore(saved);
        saved.getByteArray("Colors")[0] = 100;
        check(restored.colors()[0] == 0 && preview.colors()[0] == 0);
        saved.removeTag("Seed");
        reject(() -> Preview.restore(saved));
        ItemStack first = FFDTreasureMaps.installReserved(world, 37, "first", restored);
        check(first.getMetadata() == 37 && first.getTagCompound().getTagList("Decorations", 10).tagCount() == 1);
        check(world.stores == 2 && world.ids == 0);
        MapData data = (MapData) world.saved.get("map_37");
        check(data.trackingPosition && data.unlimitedTracking && Arrays.equals(data.colors, vanilla.colors));
        data.colors[0] = 98;
        FFDTreasureMaps.installReserved(world, 37, "first", restored);
        check(world.stores == 2 && data.colors[0] == 98);
        reject(() -> FFDTreasureMaps.installReserved(world, 37, "second", restored));
        reject(() -> FFDTreasureMaps.installReserved(world, 37, "first", b.join()));
        Fixture reopened = new Fixture();
        FFDTreasureMaps.Receipt receipt = new FFDTreasureMaps.Receipt("ffd_treasure_37");
        receipt.readFromNBT(world.saved.get("ffd_treasure_37").writeToNBT(new NBTTagCompound()));
        reopened.saved.put("ffd_treasure_37", receipt);
        FFDTreasureMaps.installReserved(reopened, 37, "first", restored);
        check(reopened.stores == 1 && reopened.ids == 0);
        FFDTreasureMaps.installReserved(reopened, 37, "first", restored);
        check(reopened.stores == 1);
        reopened.saved.put("map_38", vanilla);
        reject(() -> FFDTreasureMaps.installReserved(reopened, 38, "first", restored));
        check(sampler.request(target, job -> { throw new RejectedExecutionException(); }).isCompletedExceptionally());
        CompletableFuture<Preview> retired = sampler.request(target, jobs::add);
        check(jobs.size() == 1);
        sampler.close();
        jobs.remove().run();
        check(retired.isCompletedExceptionally() && reads.get() == 16384);
        System.out.println("Treasure preview OK, 16384 exact samples, shared/cancelled, replay, recovery, collision, zero new IDs");
    }

    private static Biome at(int x, int z) {
        return ((x >> 4) * 965599 ^ (z >> 4) * 104729) >>> 30 == 2 ? Biomes.OCEAN : Biomes.PLAINS;
    }

    static final class Fixture extends GenerationWorld {
        final Object2ObjectOpenHashMap<String, WorldSavedData> saved = new Object2ObjectOpenHashMap<>();
        int ids, stores;
        @Override public int getUniqueDataId(String name) { return ids++; }
        @Override public void setData(String key, WorldSavedData value) { saved.put(key, value); stores++; }
        @Override public WorldSavedData loadData(Class<? extends WorldSavedData> type, String key) { return saved.get(key); }
    }

    private static void reject(Runnable run) {
        try {
            run.run();
            throw new AssertionError();
        } catch (IllegalStateException | IllegalArgumentException expected) { }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
