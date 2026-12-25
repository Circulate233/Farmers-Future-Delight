package xy177.farmersfuturedelight.common.world.modern;

import net.minecraft.init.Biomes;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemMap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeProvider;
import net.minecraft.world.storage.MapData;
import net.minecraft.world.storage.WorldSavedData;
import xy177.farmersfuturedelight.common.item.FFDTreasureMaps;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.common.world.biome.FFDModernBiomeResolver;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;

import java.util.Arrays;

public final class ModernMapPreviewTest {
    private static final long SEED = 3527129814L;
    private static final Thread OWNER = Thread.currentThread();

    public static void main(String[] args) {
        Bootstrap.register();
        Fixture world = new Fixture();
        Source provider = world.source;
        ModernMapPreview preview = provider.preview;
        int[][] centers = {{-65, 448}, {0, 0}, {-836, 840}, {7012, -513}, {8384, -775},
                {-65, 448}, {4912, -1913}, {-65, 448}};
        for (int[] center : centers) {
            Trace expected = new Trace(center[0], center[1]);
            world.data = expected;
            ItemMap.renderBiomePreviewMap(world, new ItemStack(Items.FILLED_MAP));
            Trace actual = new Trace(center[0], center[1]);
            preview.draw(actual, provider, null, null);
            compare(expected, actual);
        }
        check(provider.reads == 7 * 16384);
        check(provider.full == centers.length * 512 * 512);
        preview.clear();
        preview.draw(new Trace(-65, 448), provider, null, null);
        check(provider.reads == 8 * 16384);
        provider.clear = true;
        preview.draw(new Trace(22222, -33333), provider, null, null);
        preview.draw(new Trace(22222, -33333), provider, null, null);
        check(provider.reads == 10 * 16384);
        ModernGenerationSettings settings = ModernGenerationSettings.read(
                "{\"ffdGenerator\":\"modern_v1\",\"ffdGenerationWorkers\":2}");
        FFDModernBiomeResolver resolver = new FFDModernBiomeResolver(new FFDModernWorldgenData(SEED), SEED, true);
        provider.resolver = resolver;
        try (ModernGenerationScheduler scheduler = new ModernGenerationScheduler(SEED, true, null, settings)) {
            Trace parallel = new Trace(235 * 16, 150 * 16);
            preview.draw(parallel, provider, resolver, scheduler);
            int prepared = provider.prepared;
            preview.clear();
            Trace serial = new Trace(235 * 16, 150 * 16);
            preview.draw(serial, provider, resolver, null);
            compare(serial, parallel);
            boolean parallelEnabled = Boolean.parseBoolean(System.getProperty("ffd.worldgen.parallelMaps", "true"));
            check((parallelEnabled ? prepared > 0 : prepared == 0) && prepared == provider.prepared);
            check(scheduler.statistics().getLong("pending") == 0);
        }
        provider.resolver = null;
        ItemStack treasure = FFDTreasureMaps.create(world, new BlockPos(-65, 7, 448));
        check(treasure.getItem() == Items.FILLED_MAP && world.ids == 1 && world.stores == 1);
        check(treasure.getTagCompound().getTagList("Decorations", 10).tagCount() == 1);
        check(world.data.scale == 2 && world.data.trackingPosition && world.data.unlimitedTracking);
        System.out.println("Map preview OK: 262144 -> 16384 reads, warm=0, identical colors and dirty order, "
                + "worker climate samples=" + provider.prepared + ", ids=1, targets=1");
    }

    private static void compare(Trace expected, Trace actual) {
        check(expected.dirty == actual.dirty && expected.count == actual.count);
        check(Arrays.equals(expected.colors, actual.colors));
    }

    private static final class Trace extends MapData {
        long dirty;
        int count;
        Trace(int x, int z) {
            super("map_0");
            scale = 2;
            calculateMapCenter(x, z, scale);
            Arrays.fill(colors, (byte) 117);
        }
        @Override public void updateMapData(int x, int y) {
            check(Thread.currentThread() == OWNER);
            count++;
            dirty = dirty * 31337L + (x * 128 + y) * 256L + colors[y * 128 + x];
        }
    }

    private static final class Fixture extends GenerationWorld {
        final Source source = new Source();
        int ids, stores;
        MapData data;
        @Override public BiomeProvider getBiomeProvider() { return source; }
        @Override public int getUniqueDataId(String name) { return ids++; }
        @Override public void setData(String key, WorldSavedData data) { this.data = (MapData) data; stores++; }
        @Override public WorldSavedData loadData(Class<? extends WorldSavedData> type, String key) { return data; }
    }

    private static final class Source extends BiomeProvider {
        final ModernMapPreview preview = new ModernMapPreview();
        FFDModernBiomeResolver resolver;
        int full, reads, prepared;
        boolean clear;
        private Biome at(int x, int z) {
            int k = (x >> 4) * 961748927 + (z >> 4) * 104729;
            return (k >>> 13 & 15) > 5 ? Biomes.OCEAN : Biomes.PLAINS;
        }
        @Override public Biome getBiome(BlockPos pos) {
            check(Thread.currentThread() == OWNER);
            reads++;
            if (clear) {
                clear = false;
                preview.clear();
            }
            int x = pos.getX(), z = pos.getZ();
            if (resolver == null) return at(x, z);
            FFDModernBiomeResolver.Sample sample = preview.preparedSample(x, z);
            FFDModernBiomeResolver.Sample reference = resolver.sampleFuzzy(x, z);
            if (sample != null) {
                check(sample.sampleX == reference.sampleX && sample.sampleZ == reference.sampleZ
                        && sample.biome == reference.biome && sample.role == reference.role);
                prepared++;
            } else sample = reference;
            return sample.fallbackBiome();
        }
        @Override public Biome[] getBiomes(Biome[] old, int x, int z, int width, int height, boolean cache) {
            check(!cache);
            full += width * height;
            Biome[] result = new Biome[width * height];
            for (int row = 0; row < height; row++) for (int column = 0; column < width; column++) {
                result[column + row * width] = at(x + column, z + row);
            }
            return result;
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
