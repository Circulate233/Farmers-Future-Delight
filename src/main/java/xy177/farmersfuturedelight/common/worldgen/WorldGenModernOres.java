package xy177.farmersfuturedelight.common.worldgen;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.function.IntSupplier;
import javax.annotation.Nullable;
import net.minecraft.block.BlockSilverfish;
import net.minecraft.block.BlockStone;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.common.BiomeDictionary;
import xy177.farmersfuturedelight.api.IntIntFunction;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.registry.FFDBlocks;
import xy177.farmersfuturedelight.common.registry.FFDDeepslateOreCompat;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiome;
import xy177.farmersfuturedelight.common.world.noise.FFDXoroshiroRandom;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;

public final class WorldGenModernOres {
    private static final int MIN_Y = FFDModernWorldgenData.MIN_Y;
    private static final int MAX_Y = FFDModernWorldgenData.MIN_Y
            + FFDModernWorldgenData.HEIGHT - 1;

    private final long worldSeed;
    private final FFDModernStoneProvider stones;

    public WorldGenModernOres(long worldSeed, FFDModernStoneProvider stones) {
        this.worldSeed = worldSeed;
        this.stones = stones;
    }

    public void generateChunk(int chunkX, int chunkZ, Access access) {
        generateChunk(chunkX, chunkZ, access, null);
    }

    public void generateChunk(int chunkX, int chunkZ, Access access, @Nullable SurfacePlan plan) {
        int originRadius = originRadius();
        if (plan != null && (plan.chunkX != chunkX || plan.chunkZ != chunkZ || plan.radius != originRadius
                || plan.seed != worldSeed)) throw new IllegalArgumentException("Foreign ore surface plan");
        for (int originChunkX = chunkX - originRadius;
             originChunkX <= chunkX + originRadius; originChunkX++) {
            for (int originChunkZ = chunkZ - originRadius;
                 originChunkZ <= chunkZ + originRadius; originChunkZ++) {
                generateFromOrigin(originChunkX, originChunkZ, access, plan);
            }
        }
    }

    public void generateFromOrigin(int chunkX, int chunkZ, Access access) {
        generateFromOrigin(chunkX, chunkZ, access, null);
    }

    private void generateFromOrigin(int chunkX, int chunkZ, Access access, @Nullable SurfacePlan plan) {
        placeCount(chunkX, chunkZ, 0x01L, FFDConfig.modernDirtCount,
                HeightRange.uniform(0, 160), Vein.DIRT, 33, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x02L, FFDConfig.modernGravelCount,
                HeightRange.uniform(MIN_Y, MAX_Y), Vein.GRAVEL, 33, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x03L, FFDConfig.modernGraniteLowerCount,
                HeightRange.uniform(0, 60), Vein.GRANITE, 64, 0.0F, Filter.ANY, access);
        placeRarity(chunkX, chunkZ, 0x04L, FFDConfig.modernGraniteUpperRarity,
                HeightRange.uniform(64, 128), Vein.GRANITE, 64, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x05L, FFDConfig.modernDioriteLowerCount,
                HeightRange.uniform(0, 60), Vein.DIORITE, 64, 0.0F, Filter.ANY, access);
        placeRarity(chunkX, chunkZ, 0x06L, FFDConfig.modernDioriteUpperRarity,
                HeightRange.uniform(64, 128), Vein.DIORITE, 64, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x07L, FFDConfig.modernAndesiteLowerCount,
                HeightRange.uniform(0, 60), Vein.ANDESITE, 64, 0.0F, Filter.ANY, access);
        placeRarity(chunkX, chunkZ, 0x08L, FFDConfig.modernAndesiteUpperRarity,
                HeightRange.uniform(64, 128), Vein.ANDESITE, 64, 0.0F, Filter.ANY, access);
        if (stones.hasTuff()) {
            placeCount(chunkX, chunkZ, 0x09L, FFDConfig.modernTuffCount,
                    HeightRange.uniform(MIN_Y, 0), Vein.TUFF, 64, 0.0F, Filter.ANY, access);
        }

        placeCount(chunkX, chunkZ, 0x11L, FFDConfig.modernCoalUpperCount,
                HeightRange.uniform(136, MAX_Y), Vein.COAL, 17, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x12L, FFDConfig.modernCoalLowerCount,
                HeightRange.trapezoid(0, 192), Vein.COAL, 17, 0.5F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x13L, FFDConfig.modernIronUpperCount,
                HeightRange.trapezoid(80, 384), Vein.IRON, 9, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x14L, FFDConfig.modernIronMiddleCount,
                HeightRange.trapezoid(-24, 56), Vein.IRON, 9, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x15L, FFDConfig.modernIronSmallCount,
                HeightRange.uniform(MIN_Y, 72), Vein.IRON, 4, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x16L, FFDConfig.modernGoldCount,
                HeightRange.trapezoid(-64, 32), Vein.GOLD, 9, 0.5F, Filter.ANY, access);
        placeRandomCount(chunkX, chunkZ, 0x17L, FFDConfig.modernGoldLowerMaxCount,
                HeightRange.uniform(-64, -48), Vein.GOLD, 9, 0.5F, Filter.ANY, access);
        placeSurface(chunkX, chunkZ, SurfaceOre.EXTRA_GOLD, access, plan);
        placeCount(chunkX, chunkZ, 0x19L, FFDConfig.modernRedstoneCount,
                HeightRange.uniform(MIN_Y, 15), Vein.REDSTONE, 8, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x1AL, FFDConfig.modernRedstoneLowerCount,
                HeightRange.trapezoid(MIN_Y - 32, MIN_Y + 32),
                Vein.REDSTONE, 8, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x1BL, FFDConfig.modernDiamondCount,
                HeightRange.trapezoid(MIN_Y - 80, MIN_Y + 80),
                Vein.DIAMOND, 4, 0.5F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x1CL, FFDConfig.modernDiamondBuriedCount,
                HeightRange.trapezoid(MIN_Y - 80, MIN_Y + 80),
                Vein.DIAMOND, 8, 1.0F, Filter.ANY, access);
        placeRarity(chunkX, chunkZ, 0x1DL, FFDConfig.modernDiamondLargeRarity,
                HeightRange.trapezoid(MIN_Y - 80, MIN_Y + 80),
                Vein.DIAMOND, 12, 0.7F, Filter.ANY, access);
        if (FFDConfig.modernDiamondCount > 0) {
            placeCount(chunkX, chunkZ, 0x23L, 2,
                    HeightRange.uniform(MIN_Y, -4), Vein.DIAMOND, 8, 0.5F, Filter.ICE_CAVES, access);
        }
        placeCount(chunkX, chunkZ, 0x1EL, FFDConfig.modernLapisCount,
                HeightRange.trapezoid(-32, 32), Vein.LAPIS, 7, 0.0F, Filter.ANY, access);
        placeCount(chunkX, chunkZ, 0x1FL, FFDConfig.modernLapisBuriedCount,
                HeightRange.uniform(MIN_Y, 64), Vein.LAPIS, 7, 1.0F, Filter.ANY, access);
        if (stones.hasCopperOre()) {
            placeCount(chunkX, chunkZ, 0x20L, FFDConfig.modernCopperCount,
                    HeightRange.trapezoid(-16, 112), Vein.COPPER, 10, 0.0F, Filter.ANY, access);
        }
        placeSurface(chunkX, chunkZ, SurfaceOre.EMERALD, access, plan);
        if (stones.hasDeepBase()) {
            placeSurface(chunkX, chunkZ, SurfaceOre.INFESTED, access, plan);
        }
        if (stones.hasDeepBase()) {
            for (FFDDeepslateOreCompat.Generation generation
                    : FFDDeepslateOreCompat.generations()) {
                placeCompatCount(chunkX, chunkZ, generation, access);
            }
        }
    }

    public static int originRadius() {
        return Math.max(1, (maximumReach(scaledSize(64)) + 15) / 16);
    }

    private enum SurfaceOre {
        EXTRA_GOLD(0x18L, () -> FFDConfig.modernGoldExtraCount, HeightRange.uniform(32, 256), Vein.GOLD, 9, Filter.BADLANDS),
        EMERALD(0x21L, () -> FFDConfig.modernEmeraldCount, HeightRange.trapezoid(-16, 480), Vein.EMERALD, 3, Filter.MOUNTAIN),
        INFESTED(0x22L, () -> FFDConfig.modernInfestedCount, HeightRange.uniform(MIN_Y, 63), Vein.INFESTED, 9, Filter.MOUNTAIN);

        static final SurfaceOre[] ORDER = values();
        final long salt;
        final IntSupplier count;
        final HeightRange height;
        final Vein vein;
        final int size;
        final Filter filter;

        SurfaceOre(long salt, IntSupplier count, HeightRange height, Vein vein, int size, Filter filter) {
            this.salt = salt;
            this.count = count;
            this.height = height;
            this.vein = vein;
            this.size = size;
            this.filter = filter;
        }
    }

    public static final class SurfacePlan {
        private final long seed;
        private final int chunkX, chunkZ, radius, width;
        private final double[][][] veins;

        private SurfacePlan(long seed, int x, int z, int radius) {
            this.seed = seed;
            chunkX = x;
            chunkZ = z;
            this.radius = radius;
            width = radius * 2 + 1;
            veins = new double[width * width * SurfaceOre.ORDER.length][][];
        }

        private int index(int x, int z, SurfaceOre ore) {
            return ((x - chunkX + radius) * width + z - chunkZ + radius) * SurfaceOre.ORDER.length + ore.ordinal();
        }

        public void writeFrozen(DataOutput out) throws IOException {
            out.writeLong(seed);
            out.writeInt(chunkX);
            out.writeInt(chunkZ);
            out.writeInt(radius);
            for (double[][] group : veins) {
                out.writeInt(group == null ? 0 : group.length);
                if (group != null) {
                    for (double[] geometry : group) for (double value : geometry) out.writeDouble(value);
                }
            }
        }

        public static SurfacePlan readFrozen(DataInput in, long seed, int x, int z) throws IOException {
            int radius = originRadius();
            if (in.readLong() != seed || in.readInt() != x || in.readInt() != z || in.readInt() != radius) {
                throw new IOException("Foreign ore surface plan");
            }
            SurfacePlan plan = new SurfacePlan(seed, x, z, radius);
            for (int i = 0; i < plan.veins.length; i++) {
                int count = in.readInt();
                if (count == 0) continue;
                SurfaceOre ore = SurfaceOre.ORDER[i % SurfaceOre.ORDER.length];
                if (count < 0 || count > ore.count.getAsInt() || i == plan.index(x, z, ore)) {
                    throw new IOException("Invalid frozen ore attempts");
                }
                int origin = i / SurfaceOre.ORDER.length;
                int minX = (x - radius + origin / plan.width) << 4;
                int minZ = (z - radius + origin % plan.width) << 4;
                int size = scaledSize(ore.size), length = size * 4, reach = maximumReach(size);
                double[][] group = plan.veins[i] = new double[count][];
                for (int j = 0; j < count; j++) {
                    double[] geometry = group[j] = new double[length];
                    for (int k = 0; k < length; k += 4) {
                        double sx = geometry[k] = in.readDouble();
                        double sy = geometry[k + 1] = in.readDouble();
                        double sz = geometry[k + 2] = in.readDouble();
                        double r = geometry[k + 3] = in.readDouble();
                        if (!(sx >= minX - reach && sx <= minX + 15 + reach
                                && sz >= minZ - reach && sz <= minZ + 15 + reach
                                && sy >= ore.height.minimum - 2 && sy <= ore.height.maximum
                                && (r == -1.0D || r >= 0.5D && r <= 0.5D + size / 16.0D))) {
                            throw new IOException("Invalid frozen ore geometry");
                        }
                    }
                }
            }
            return plan;
        }
    }

    public SurfacePlan captureSurface(int chunkX, int chunkZ, IntIntFunction<Biome> biomeAt) {
        int radius = originRadius();
        SurfacePlan plan = new SurfacePlan(worldSeed, chunkX, chunkZ, radius);
        int minX = chunkX << 4, minZ = chunkZ << 4;
        for (int cx = chunkX - radius; cx <= chunkX + radius; cx++) {
            for (int cz = chunkZ - radius; cz <= chunkZ + radius; cz++) {
                if (cx == chunkX && cz == chunkZ) continue;
                for (SurfaceOre ore : SurfaceOre.ORDER) {
                    if (ore == SurfaceOre.INFESTED && !stones.hasDeepBase()) continue;
                    int count = ore.count.getAsInt();
                    if (count <= 0) continue;
                    FFDXoroshiroRandom random = random(cx, cz, ore.salt);
                    int size = scaledSize(ore.size);
                    ObjectArrayList<double[]> veins = null;
                    for (int attempt = 0; attempt < count; attempt++) {
                        int x = (cx << 4) + random.nextInt(16);
                        int y = ore.height.sample(random);
                        int z = (cz << 4) + random.nextInt(16);
                        if (!ore.filter.matches(biomeAt.apply(x, z))
                                || !reaches(x, y, z, size, minX, minX + 15, minZ, minZ + 15)) continue;
                        if (veins == null) veins = new ObjectArrayList<>(2);
                        veins.add(geometry(x, y, z, size, random));
                    }
                    if (veins != null) plan.veins[plan.index(cx, cz, ore)] = veins.toArray(new double[veins.size()][]);
                }
            }
        }
        return plan;
    }

    private void placeSurface(int x, int z, SurfaceOre ore, Access access, @Nullable SurfacePlan plan) {
        if (plan == null || x == plan.chunkX && z == plan.chunkZ) {
            placeCount(x, z, ore.salt, ore.count.getAsInt(), ore.height, ore.vein, ore.size, 0.0F, ore.filter, access);
            return;
        }
        double[][] veins = plan.veins[plan.index(x, z, ore)];
        if (veins != null) {
            for (double[] spheres : veins) placeGeometry(spheres, ore.vein, 0.0F, access, null, false);
        }
    }

    public void placeCount(int chunkX, int chunkZ, long salt, int count,
                            HeightRange height, Vein vein, int size,
                            float discardChance, Filter filter, Access access) {
        FFDXoroshiroRandom random = random(chunkX, chunkZ, salt);
        placeAttempts(chunkX, chunkZ, count, height, vein, size,
                discardChance, filter, access, random);
    }

    public void placeRandomCount(int chunkX, int chunkZ, long salt, int maximumCount,
                                  HeightRange height, Vein vein, int size,
                                  float discardChance, Filter filter, Access access) {
        FFDXoroshiroRandom random = random(chunkX, chunkZ, salt);
        int count = maximumCount <= 0 ? 0 : random.nextInt(maximumCount + 1);
        placeAttempts(chunkX, chunkZ, count, height, vein, size,
                discardChance, filter, access, random);
    }

    public void placeRarity(int chunkX, int chunkZ, long salt, int rarity,
                             HeightRange height, Vein vein, int size,
                             float discardChance, Filter filter, Access access) {
        FFDXoroshiroRandom random = random(chunkX, chunkZ, salt);
        if (rarity <= 0 || random.nextInt(rarity) != 0) {
            return;
        }
        placeAttempts(chunkX, chunkZ, 1, height, vein, size,
                discardChance, filter, access, random);
    }

    public void placeAttempts(int chunkX, int chunkZ, int count, HeightRange height,
                               Vein vein, int size, float discardChance,
                               Filter filter, Access access, FFDXoroshiroRandom random) {
        int scaledSize = scaledSize(size);
        int startX = chunkX << 4;
        int startZ = chunkZ << 4;
        WorldGenVerticalCaveBiomes.Access caves = access.caveBiomes();
        boolean hasIceCaves = count > 0 && filter != Filter.BADLANDS && filter != Filter.MOUNTAIN
                && caves.containsPlanningBiome(chunkX, chunkZ, FFDVerticalBiome.ICE_CAVES);
        if (filter == Filter.ICE_CAVES && !hasIceCaves) return;
        for (int attempt = 0; attempt < count; attempt++) {
            int x = startX + random.nextInt(16);
            int y = height.sample(random);
            int z = startZ + random.nextInt(16);
            boolean iceCave = hasIceCaves && caves.getBiome(x, y, z) == FFDVerticalBiome.ICE_CAVES;
            if (filter == Filter.ICE_CAVES ? !iceCave
                    : filter != Filter.ANY && !filter.matches(access.getBiome(x, z))) continue;
            if (iceCave && (vein == Vein.DIRT || vein == Vein.GRANITE)) continue;
            if (iceCave && vein.clearsIceForOre()) {
                generateVein(x, y, z, scaledSize(20), Vein.ICE_ORE_HOST, 0.0F, access, random, true);
            }
            generateVein(x, y, z, scaledSize, vein, discardChance, access, random, iceCave);
        }
    }

    public void placeCompatCount(int chunkX, int chunkZ,
                                  FFDDeepslateOreCompat.Generation generation, Access access) {
        FFDXoroshiroRandom random = random(chunkX, chunkZ, generation.salt());
        int count = generation.count();
        int size = scaledSize(generation.size());
        HeightRange height = new HeightRange(generation.minY(), generation.maxY(),
            generation.trapezoid(), generation.plateau());
        int startX = chunkX << 4;
        int startZ = chunkZ << 4;
        for (int attempt = 0; attempt < count; attempt++) {
            int x = startX + random.nextInt(16);
            int y = height.sample(random);
            int z = startZ + random.nextInt(16);
            generateCompatVein(x, y, z, size, generation.state(), MIN_Y,
                    -1, generation.discardChance(), access, random);
        }
    }

    public void generateCompatVein(int originX, int originY, int originZ, int size,
                                    IBlockState replacement, int minimumY, int maximumY,
                                    float discardChance, Access access,
                                    FFDXoroshiroRandom random) {
        int reach = maximumReach(size);
        if (originX + reach < access.targetMinX() || originX - reach > access.targetMaxX()
                || originZ + reach < access.targetMinZ() || originZ - reach > access.targetMaxZ()
                || originY + reach < minimumY || originY - reach > maximumY) {
            return;
        }
        float angle = random.nextFloat() * (float) Math.PI;
        float horizontalRadius = size / 8.0F;
        double startX = originX + Math.sin(angle) * horizontalRadius;
        double endX = originX - Math.sin(angle) * horizontalRadius;
        double startZ = originZ + Math.cos(angle) * horizontalRadius;
        double endZ = originZ - Math.cos(angle) * horizontalRadius;
        double startY = originY + random.nextInt(3) - 2;
        double endY = originY + random.nextInt(3) - 2;
        double[] spheres = new double[size * 4];
        for (int index = 0; index < size; index++) {
            float progress = index / (float) size;
            double centerX = lerp(progress, startX, endX);
            double centerY = lerp(progress, startY, endY);
            double centerZ = lerp(progress, startZ, endZ);
            double randomScale = random.nextDouble() * size / 16.0D;
            double radius = ((Math.sin(Math.PI * progress) + 1.0D) * randomScale + 1.0D) / 2.0D;
            int offset = index * 4;
            spheres[offset] = centerX;
            spheres[offset + 1] = centerY;
            spheres[offset + 2] = centerZ;
            spheres[offset + 3] = radius;
        }
        removeContainedSpheres(spheres, size);
        for (int index = 0; index < size; index++) {
            int offset = index * 4;
            double radius = spheres[offset + 3];
            if (radius < 0.0D) {
                continue;
            }
            double centerX = spheres[offset];
            double centerY = spheres[offset + 1];
            double centerZ = spheres[offset + 2];
            int minX = Math.max(access.targetMinX(), floor(centerX - radius));
            int maxX = Math.min(access.targetMaxX(), floor(centerX + radius));
            int minY = Math.max(minimumY, floor(centerY - radius));
            int maxY = Math.min(maximumY, floor(centerY + radius));
            int minZ = Math.max(access.targetMinZ(), floor(centerZ - radius));
            int maxZ = Math.min(access.targetMaxZ(), floor(centerZ + radius));
            for (int x = minX; x <= maxX; x++) {
                double normalizedX = (x + 0.5D - centerX) / radius;
                double xSquared = normalizedX * normalizedX;
                if (xSquared >= 1.0D) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    double normalizedY = (y + 0.5D - centerY) / radius;
                    double xySquared = xSquared + normalizedY * normalizedY;
                    if (xySquared >= 1.0D) {
                        continue;
                    }
                    for (int z = minZ; z <= maxZ; z++) {
                        double normalizedZ = (z + 0.5D - centerZ) / radius;
                        if (xySquared + normalizedZ * normalizedZ >= 1.0D) {
                            continue;
                        }
                        IBlockState current = access.getState(x, y, z);
                        if (stones.isDeepslateBase(current)
                                && (discardChance <= 0.0F
                                || random.nextFloat() >= discardChance
                                || !isAdjacentToAir(access, x, y, z))) {
                            access.setState(x, y, z, replacement);
                        }
                    }
                }
            }
        }
    }

    public void generateVein(int originX, int originY, int originZ, int size,
                              Vein vein, float discardChance, Access access,
                              FFDXoroshiroRandom random, boolean iceCave) {
        if (!reaches(originX, originY, originZ, size, access.targetMinX(), access.targetMaxX(),
                access.targetMinZ(), access.targetMaxZ())) return;
        placeGeometry(geometry(originX, originY, originZ, size, random), vein, discardChance, access, random, iceCave);
    }

    private static boolean reaches(int x, int y, int z, int size, int minX, int maxX, int minZ, int maxZ) {
        int reach = maximumReach(size);
        return x + reach >= minX && x - reach <= maxX && z + reach >= minZ && z - reach <= maxZ
                && y + reach >= MIN_Y && y - reach <= MAX_Y;
    }

    private static double[] geometry(int originX, int originY, int originZ, int size, FFDXoroshiroRandom random) {
        float angle = random.nextFloat() * (float) Math.PI;
        float horizontalRadius = size / 8.0F;
        double startX = originX + Math.sin(angle) * horizontalRadius;
        double endX = originX - Math.sin(angle) * horizontalRadius;
        double startZ = originZ + Math.cos(angle) * horizontalRadius;
        double endZ = originZ - Math.cos(angle) * horizontalRadius;
        double startY = originY + random.nextInt(3) - 2;
        double endY = originY + random.nextInt(3) - 2;
        double[] spheres = new double[size * 4];

        for (int index = 0; index < size; index++) {
            float progress = index / (float) size;
            double centerX = lerp(progress, startX, endX);
            double centerY = lerp(progress, startY, endY);
            double centerZ = lerp(progress, startZ, endZ);
            double randomScale = random.nextDouble() * size / 16.0D;
            double radius = ((Math.sin(Math.PI * progress) + 1.0D) * randomScale + 1.0D) / 2.0D;
            int offset = index * 4;
            spheres[offset] = centerX;
            spheres[offset + 1] = centerY;
            spheres[offset + 2] = centerZ;
            spheres[offset + 3] = radius;
        }

        removeContainedSpheres(spheres, size);
        return spheres;
    }

    private void placeGeometry(double[] spheres, Vein vein, float discardChance, Access access,
                               @Nullable FFDXoroshiroRandom random, boolean iceCave) {
        int size = spheres.length >> 2;
        for (int index = 0; index < size; index++) {
            int offset = index * 4;
            double radius = spheres[offset + 3];
            if (radius < 0.0D) {
                continue;
            }
            double centerX = spheres[offset];
            double centerY = spheres[offset + 1];
            double centerZ = spheres[offset + 2];
            int minX = Math.max(access.targetMinX(), floor(centerX - radius));
            int maxX = Math.min(access.targetMaxX(), floor(centerX + radius));
            int minY = Math.max(MIN_Y, floor(centerY - radius));
            int maxY = Math.min(MAX_Y, floor(centerY + radius));
            int minZ = Math.max(access.targetMinZ(), floor(centerZ - radius));
            int maxZ = Math.min(access.targetMaxZ(), floor(centerZ + radius));

            for (int x = minX; x <= maxX; x++) {
                double normalizedX = (x + 0.5D - centerX) / radius;
                double xSquared = normalizedX * normalizedX;
                if (xSquared >= 1.0D) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    double normalizedY = (y + 0.5D - centerY) / radius;
                    double xySquared = xSquared + normalizedY * normalizedY;
                    if (xySquared >= 1.0D) {
                        continue;
                    }
                    for (int z = minZ; z <= maxZ; z++) {
                        double normalizedZ = (z + 0.5D - centerZ) / radius;
                        if (xySquared + normalizedZ * normalizedZ >= 1.0D) {
                            continue;
                        }
                        IBlockState current = access.getState(x, y, z);
                        IBlockState replacement = replacement(current, vein, y, iceCave);
                        if (replacement == null || discardChance > 0.0F
                                && random.nextFloat() < discardChance
                                && isAdjacentToAir(access, x, y, z)) {
                            continue;
                        }
                        access.setState(x, y, z, replacement);
                    }
                }
            }
        }
    }

    public static void removeContainedSpheres(double[] spheres, int size) {
        for (int first = 0; first < size - 1; first++) {
            int firstOffset = first * 4;
            if (spheres[firstOffset + 3] <= 0.0D) {
                continue;
            }
            for (int second = first + 1; second < size; second++) {
                int secondOffset = second * 4;
                if (spheres[secondOffset + 3] <= 0.0D) {
                    continue;
                }
                double dx = spheres[firstOffset] - spheres[secondOffset];
                double dy = spheres[firstOffset + 1] - spheres[secondOffset + 1];
                double dz = spheres[firstOffset + 2] - spheres[secondOffset + 2];
                double radiusDifference = spheres[firstOffset + 3] - spheres[secondOffset + 3];
                if (radiusDifference * radiusDifference <= dx * dx + dy * dy + dz * dz) {
                    continue;
                }
                if (radiusDifference > 0.0D) {
                    spheres[secondOffset + 3] = -1.0D;
                } else {
                    spheres[firstOffset + 3] = -1.0D;
                }
            }
        }
    }

    public IBlockState replacement(IBlockState current, Vein vein, int y, boolean iceCave) {
        boolean deep = stones.isDeepBase(current);
        boolean baseStone = current.getBlock() == Blocks.STONE || deep;
        boolean iceHost = iceCave && (current.getBlock() == Blocks.PACKED_ICE
                || current.getBlock() == FFDBlocks.CALCITE);
        boolean tuff = iceCave && stones.hasTuff() && current.getBlock() == stones.tuff().getBlock();
        if (vein == Vein.ICE_ORE_HOST) {
            if (!iceHost && !tuff) return null;
            return y < 4 && stones.hasDeepBase() ? stones.deepslate() : Blocks.STONE.getDefaultState();
        }
        if (iceHost && (vein == Vein.GRAVEL || vein == Vein.ANDESITE || vein == Vein.DIORITE)) {
            baseStone = true;
        }
        if (tuff) {
            baseStone = true;
            deep = y < 4 && stones.hasDeepBase();
        }
        if (!baseStone) {
            return null;
        }
        switch (vein) {
            case DIRT:
                return Blocks.DIRT.getDefaultState();
            case GRAVEL:
                return Blocks.GRAVEL.getDefaultState();
            case GRANITE:
                return Blocks.STONE.getDefaultState().withProperty(BlockStone.VARIANT,
                        BlockStone.EnumType.GRANITE);
            case DIORITE:
                return Blocks.STONE.getDefaultState().withProperty(BlockStone.VARIANT,
                        BlockStone.EnumType.DIORITE);
            case ANDESITE:
                return Blocks.STONE.getDefaultState().withProperty(BlockStone.VARIANT,
                        BlockStone.EnumType.ANDESITE);
            case TUFF:
                return stones.tuff();
            case COAL:
                return deep ? stones.coalOre()
                        : Blocks.COAL_ORE.getDefaultState();
            case IRON:
                return deep ? stones.ironOre()
                        : Blocks.IRON_ORE.getDefaultState();
            case COPPER:
                IBlockState copper = stones.normalCopperOre();
                if (copper == null) {
                    return null;
                }
                return deep ? stones.copperOre() : copper;
            case GOLD:
                return deep ? stones.goldOre()
                        : Blocks.GOLD_ORE.getDefaultState();
            case REDSTONE:
                return deep ? stones.redstoneOre()
                        : Blocks.REDSTONE_ORE.getDefaultState();
            case LAPIS:
                return deep ? stones.lapisOre()
                        : Blocks.LAPIS_ORE.getDefaultState();
            case DIAMOND:
                return deep ? stones.diamondOre()
                        : Blocks.DIAMOND_ORE.getDefaultState();
            case EMERALD:
                return deep ? stones.emeraldOre()
                        : Blocks.EMERALD_ORE.getDefaultState();
            case INFESTED:
                return deep ? stones.infestedDeepslate()
                        : Blocks.MONSTER_EGG.getDefaultState().withProperty(BlockSilverfish.VARIANT,
                                BlockSilverfish.EnumType.STONE);
            default:
                return null;
        }
    }

    public static boolean isAdjacentToAir(Access access, int x, int y, int z) {
        return access.getState(x - 1, y, z).getBlock() == Blocks.AIR
                || access.getState(x + 1, y, z).getBlock() == Blocks.AIR
                || access.getState(x, y - 1, z).getBlock() == Blocks.AIR
                || access.getState(x, y + 1, z).getBlock() == Blocks.AIR
                || access.getState(x, y, z - 1).getBlock() == Blocks.AIR
                || access.getState(x, y, z + 1).getBlock() == Blocks.AIR;
    }

    public FFDXoroshiroRandom random(int chunkX, int chunkZ, long salt) {
        long mixed = mix64(worldSeed ^ salt * 0x9E3779B97F4A7C15L
                ^ (long) chunkX * 341873128712L ^ (long) chunkZ * 132897987541L);
        return new FFDXoroshiroRandom(mixed);
    }

    public static int scaledSize(int size) {
        return Math.max(1, Math.round(size * FFDConfig.modernOreVeinSizePercent / 100.0F));
    }

    public static int maximumReach(int size) {
        return (int) Math.ceil(size / 8.0D + size / 16.0D + 1.0D);
    }

    public static double lerp(double amount, double start, double end) {
        return start + amount * (end - start);
    }

    public static int floor(double value) {
        int integer = (int) value;
        return value < integer ? integer - 1 : integer;
    }

    public static long mix64(long value) {
        value = (value ^ value >>> 30) * 0xBF58476D1CE4E5B9L;
        value = (value ^ value >>> 27) * 0x94D049BB133111EBL;
        return value ^ value >>> 31;
    }

    public interface Access {
        IBlockState getState(int x, int y, int z);

        void setState(int x, int y, int z, IBlockState state);

        Biome getBiome(int x, int z);
        WorldGenVerticalCaveBiomes.Access caveBiomes();

        int targetMinX();

        int targetMaxX();

        int targetMinZ();

        int targetMaxZ();
    }

    private enum Vein {
        DIRT,
        GRAVEL,
        GRANITE,
        DIORITE,
        ANDESITE,
        TUFF,
        COAL,
        IRON,
        COPPER,
        GOLD,
        REDSTONE,
        LAPIS,
        DIAMOND,
        EMERALD,
        INFESTED,
        ICE_ORE_HOST;

        boolean clearsIceForOre() {
            return this == COAL || this == IRON || this == COPPER || this == GOLD
                    || this == REDSTONE || this == LAPIS || this == DIAMOND;
        }
    }

    private enum Filter {
        ANY {
            @Override
            boolean matches(Biome biome) {
                return true;
            }
        },
        BADLANDS {
            @Override
            boolean matches(Biome biome) {
                return BiomeDictionary.hasType(biome, BiomeDictionary.Type.MESA);
            }
        },
        MOUNTAIN {
            @Override
            boolean matches(Biome biome) {
                return BiomeDictionary.hasType(biome, BiomeDictionary.Type.MOUNTAIN);
            }
        },
        ICE_CAVES {
            @Override
            boolean matches(Biome biome) {
                return false;
            }
        };

        abstract boolean matches(Biome biome);
    }

    private static final class HeightRange {
        private final int minimum;
        private final int maximum;
        private final boolean trapezoid;
        private final int plateau;

        private HeightRange(int minimum, int maximum, boolean trapezoid, int plateau) {
            this.minimum = minimum;
            this.maximum = maximum;
            this.trapezoid = trapezoid;
            this.plateau = plateau;
        }

        static HeightRange uniform(int minimum, int maximum) {
            return new HeightRange(minimum, maximum, false, 0);
        }

        static HeightRange trapezoid(int minimum, int maximum) {
            return new HeightRange(minimum, maximum, true, 0);
        }

        int sample(FFDXoroshiroRandom random) {
            int range = maximum - minimum;
            if (!trapezoid || range <= 0 || plateau >= range) {
                return minimum + (range <= 0 ? 0 : random.nextInt(range + 1));
            }
            int middle = (range - plateau) / 2;
            return minimum + random.nextInt(range - middle + 1) + random.nextInt(middle + 1);
        }
    }
}
