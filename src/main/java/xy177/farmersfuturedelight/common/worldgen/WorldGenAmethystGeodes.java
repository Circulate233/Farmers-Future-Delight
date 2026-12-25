package xy177.farmersfuturedelight.common.worldgen;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.google.common.base.Optional;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import xy177.farmersfuturedelight.common.FFDCompat;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.FFDMapIterators;
import xy177.farmersfuturedelight.common.block.BlockAmethystCluster;
import xy177.farmersfuturedelight.common.registry.FFDBlocks;
import xy177.farmersfuturedelight.common.registry.FFDItems;
import xy177.farmersfuturedelight.common.world.noise.FFDLegacyNormalNoise;

public final class WorldGenAmethystGeodes {
    private static final int SCAN_RADIUS = 16;
    private static final int INVALID_BLOCK_THRESHOLD = 1;
    private static final double FILLING = 1.7D;
    private static final double INNER_LAYER = 2.2D;
    private static final double MIDDLE_LAYER = 3.2D;
    private static final double OUTER_LAYER = 4.2D;
    private static final double BASE_CRACK_SIZE = 2.0D;
    private static final int CRACK_POINT_OFFSET = 2;
    private static final double NOISE_MULTIPLIER = 0.05D;
    private static final long FEATURE_SALT = 0x4F9939F508L;
    private static final int LEGACY_SHAPE_CACHE_SIZE = 16;

    private final long worldSeed;
    private final long xSeed;
    private final long zSeed;
    private final FFDLegacyNormalNoise shapeNoise;
    private final IBlockState amethystBlock;
    private final IBlockState buddingAmethyst;
    private final IBlockState calcite;
    private final IBlockState smoothBasalt;
    private final IBlockState[] crystals;
    private final Long2ObjectLinkedOpenHashMap<GeodeShape> legacyShapes =
            new Long2ObjectLinkedOpenHashMap<>(LEGACY_SHAPE_CACHE_SIZE);

    public WorldGenAmethystGeodes(long worldSeed) {
        this.worldSeed = worldSeed;
        Random seedRandom = new Random(worldSeed);
        xSeed = odd(seedRandom.nextLong());
        zSeed = odd(seedRandom.nextLong());
        shapeNoise = new FFDLegacyNormalNoise(worldSeed);
        amethystBlock = resolve(FFDBlocks.AMETHYST_BLOCK, "amethyst_block");
        buddingAmethyst = resolve(FFDBlocks.BUDDING_AMETHYST, "budding_amethyst");
        calcite = resolve(FFDBlocks.CALCITE, "calcite");
        smoothBasalt = resolve(FFDBlocks.SMOOTH_BASALT, "smooth_basalt");
        crystals = new IBlockState[] {
                resolve(FFDBlocks.SMALL_AMETHYST_BUD, "small_amethyst_bud"),
                resolve(FFDBlocks.MEDIUM_AMETHYST_BUD, "medium_amethyst_bud"),
                resolve(FFDBlocks.LARGE_AMETHYST_BUD, "large_amethyst_bud"),
                resolve(FFDBlocks.AMETHYST_CLUSTER, "amethyst_cluster")
        };
    }

    public void generateChunk(int targetChunkX, int targetChunkZ, Access access) {
        generateChunk(targetChunkX, targetChunkZ, access, FFDConfig.amethystGeodeMinY,
                FFDConfig.amethystGeodeMaxY, true);
    }

    public void generateChunk(int targetChunkX, int targetChunkZ, Access access,
                              int minimumY, int maximumY, boolean validatePoints) {
        if (!hasRequiredBlocks()) {
            return;
        }
        for (int sourceChunkX = targetChunkX - 1; sourceChunkX <= targetChunkX + 1; sourceChunkX++) {
            for (int sourceChunkZ = targetChunkZ - 1; sourceChunkZ <= targetChunkZ + 1; sourceChunkZ++) {
                Random random = randomForChunk(sourceChunkX, sourceChunkZ);
                if (random.nextInt(FFDConfig.amethystGeodeRarity) != 0) {
                    continue;
                }
                int originX = (sourceChunkX << 4) + random.nextInt(16);
                int originZ = (sourceChunkZ << 4) + random.nextInt(16);
                int originY = between(random, minimumY, maximumY);
                BlockPos origin = new BlockPos(originX, originY, originZ);
                long sourceKey = ((long) sourceChunkX << 32) | (sourceChunkZ & 0xFFFFFFFFL);
                place(origin, random, access, validatePoints, sourceKey);
            }
        }
    }

    public void place(BlockPos origin, Random random, Access access,
                       boolean validatePoints, long sourceKey) {
        int pointCount = between(random, FFDConfig.amethystGeodeDistributionMin,
                FFDConfig.amethystGeodeDistributionMax);
        double layerAdjustment = pointCount / (double) FFDConfig.amethystGeodeOuterWallMax;
        double innerAir = inverseSqrt(FILLING);
        double amethystLayer = inverseSqrt(INNER_LAYER + layerAdjustment);
        double calciteLayer = inverseSqrt(MIDDLE_LAYER + layerAdjustment);
        double basaltLayer = inverseSqrt(OUTER_LAYER + layerAdjustment);
        double crackSize = inverseSqrt(BASE_CRACK_SIZE + random.nextDouble() / 2.0D
                + (pointCount > 3 ? layerAdjustment : 0.0D));
        boolean generateCrack = random.nextFloat() < FFDConfig.amethystGeodeCrackChance;

        ObjectArrayList<Point> points = new ObjectArrayList<>(pointCount);
        int invalidPoints = 0;
        for (int i = 0; i < pointCount; i++) {
            BlockPos pointPos = origin.add(
                    between(random, FFDConfig.amethystGeodeOuterWallMin,
                            FFDConfig.amethystGeodeOuterWallMax),
                    between(random, FFDConfig.amethystGeodeOuterWallMin,
                            FFDConfig.amethystGeodeOuterWallMax),
                    between(random, FFDConfig.amethystGeodeOuterWallMin,
                            FFDConfig.amethystGeodeOuterWallMax));
            if (validatePoints && isInvalid(access.getState(pointPos))
                    && ++invalidPoints > INVALID_BLOCK_THRESHOLD) {
                return;
            }
            points.add(new Point(pointPos, between(random, FFDConfig.amethystGeodePointOffsetMin,
                    FFDConfig.amethystGeodePointOffsetMax)));
        }

        ObjectArrayList<BlockPos> crackPoints = new ObjectArrayList<>(3);
        if (generateCrack) {
            int crackOffset = pointCount * 2 + 1;
            switch (random.nextInt(4)) {
                case 0:
                    addCrackPoints(crackPoints, origin, crackOffset, 0);
                    break;
                case 1:
                    addCrackPoints(crackPoints, origin, 0, crackOffset);
                    break;
                case 2:
                    addCrackPoints(crackPoints, origin, crackOffset, crackOffset);
                    break;
                default:
                    addCrackPoints(crackPoints, origin, 0, 0);
                    break;
            }
        }

        GeodeShape shape = validatePoints ? null : legacyShape(
                sourceKey, origin, points, crackPoints, basaltLayer);
        Map<BlockPos, IBlockState> staged = new Object2ObjectLinkedOpenHashMap<>(256);
        Set<BlockPos> openedCracks = new HashSet<>();
        ObjectArrayList<BlockPos> potentialCrystals = new ObjectArrayList<>();
        int index = 0;
        for (int x = origin.getX() - SCAN_RADIUS; x <= origin.getX() + SCAN_RADIUS; x++) {
            for (int y = origin.getY() - SCAN_RADIUS; y <= origin.getY() + SCAN_RADIUS; y++) {
                for (int z = origin.getZ() - SCAN_RADIUS; z <= origin.getZ() + SCAN_RADIUS; z++) {
                    int sampleIndex = index++;
                    double noise = shape == null ? shapeNoise.sample(x, y, z) * NOISE_MULTIPLIER : 0.0D;
                    double shellPotential = shape == null
                            ? potential(x, y, z, points, noise) : shape.shell[sampleIndex];
                    if (shellPotential < basaltLayer) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(x, y, z);
                    if (shellPotential >= innerAir) {
                        stage(access, staged, pos, Blocks.AIR.getDefaultState());
                        continue;
                    }
                    if (generateCrack && (shape == null
                            ? potential(x, y, z, crackPoints, CRACK_POINT_OFFSET, noise)
                            : shape.cracks[sampleIndex]) >= crackSize) {
                        stage(access, staged, pos, Blocks.AIR.getDefaultState());
                        openedCracks.add(pos);
                        continue;
                    }
                    if (shellPotential >= amethystLayer) {
                        boolean budding = random.nextFloat() < FFDConfig.amethystGeodeBuddingChance;
                        stage(access, staged, pos, budding ? buddingAmethyst : amethystBlock);
                        if (budding && random.nextFloat() < FFDConfig.amethystGeodeBudPlacementChance) {
                            potentialCrystals.add(pos);
                        }
                    } else if (shellPotential >= calciteLayer) {
                        stage(access, staged, pos, calcite);
                    } else {
                        stage(access, staged, pos, smoothBasalt);
                    }
                }
            }
        }

        Object[] supports = potentialCrystals.elements();
        for (int i = 0, count = potentialCrystals.size(); i < count; i++) {
            BlockPos supportPos = (BlockPos) supports[i];
            if (!validatePoints && (!access.isTargetChunk(supportPos)
                    || stateAt(access, staged, supportPos).getBlock() != buddingAmethyst.getBlock())) {
                continue;
            }
            IBlockState crystal = crystal(random.nextInt(4));
            if (crystal == null) {
                continue;
            }
            for (EnumFacing direction : EnumFacing.VALUES) {
                BlockPos placePos = supportPos.offset(direction);
                IBlockState placeState = stateAt(access, staged, placePos);
                if (!canClusterGrowAt(placeState)) {
                    continue;
                }
                IBlockState placed = withProperty(crystal, "level", "0");
                placed = withProperty(placed, "facing", direction.getName());
                placed = withProperty(placed, "waterlogged",
                        Boolean.toString(isSourceWater(placeState)));
                staged.put(placePos, placed);
                break;
            }
        }

        commit(access, staged, openedCracks);
    }

    public GeodeShape legacyShape(long sourceKey, BlockPos origin, List<Point> points,
                                   List<BlockPos> crackPoints, double basaltLayer) {
        GeodeShape shape = legacyShapes.getAndMoveToLast(sourceKey);
        if (shape != null && shape.matches(origin, points, crackPoints, basaltLayer)) {
            return shape;
        }
        int length = (SCAN_RADIUS * 2 + 1) * (SCAN_RADIUS * 2 + 1) * (SCAN_RADIUS * 2 + 1);
        double[] shell = new double[length];
        double[] cracks = crackPoints.isEmpty() ? null : new double[length];
        int index = 0;
        for (int x = origin.getX() - SCAN_RADIUS; x <= origin.getX() + SCAN_RADIUS; x++) {
            for (int y = origin.getY() - SCAN_RADIUS; y <= origin.getY() + SCAN_RADIUS; y++) {
                for (int z = origin.getZ() - SCAN_RADIUS; z <= origin.getZ() + SCAN_RADIUS; z++) {
                    double noise = shapeNoise.sample(x, y, z) * NOISE_MULTIPLIER;
                    shell[index] = potential(x, y, z, points, noise);
                    if (cracks != null && shell[index] >= basaltLayer) {
                        cracks[index] = potential(x, y, z, crackPoints, CRACK_POINT_OFFSET, noise);
                    }
                    index++;
                }
            }
        }
        shape = new GeodeShape(origin, points, crackPoints, basaltLayer, shell, cracks);
        legacyShapes.putAndMoveToLast(sourceKey, shape);
        if (legacyShapes.size() > LEGACY_SHAPE_CACHE_SIZE) legacyShapes.removeFirst();
        return shape;
    }

    public static void commit(Access access, Map<BlockPos, IBlockState> staged,
                               Set<BlockPos> openedCracks) {
        for (Iterator<? extends Map.Entry<BlockPos, IBlockState>> it = FFDMapIterators.fastIterator(staged);
             it.hasNext(); ) {
            Map.Entry<BlockPos, IBlockState> entry = it.next();
            BlockPos pos = entry.getKey();
            if (!access.isTargetChunk(pos)) {
                continue;
            }
            IBlockState state = entry.getValue();
            access.setState(pos, state);
            if (isWaterlogged(state)) {
                access.markFluidUpdate(pos);
            }
        }
        for (BlockPos crack : openedCracks) {
            for (EnumFacing direction : EnumFacing.VALUES) {
                BlockPos adjacent = crack.offset(direction);
                if (!access.isTargetChunk(adjacent)) {
                    continue;
                }
                IBlockState state = stateAt(access, staged, adjacent);
                if (isFluid(state) || isWaterlogged(state)) {
                    access.markFluidUpdate(adjacent);
                }
            }
        }
    }

    public static void stage(Access access, Map<BlockPos, IBlockState> staged,
                              BlockPos pos, IBlockState state) {
        if (canReplace(stateAt(access, staged, pos))) {
            staged.put(pos, state);
        }
    }

    public static IBlockState stateAt(Access access, Map<BlockPos, IBlockState> staged,
                                       BlockPos pos) {
        IBlockState state = staged.get(pos);
        return state == null ? access.getState(pos) : state;
    }

    public static boolean canReplace(IBlockState state) {
        Block block = state.getBlock();
        return block != Blocks.BEDROCK && block != Blocks.MOB_SPAWNER
                && block != Blocks.CHEST && block != Blocks.END_PORTAL_FRAME;
    }

    public static boolean isInvalid(IBlockState state) {
        Block block = state.getBlock();
        return block == Blocks.AIR || block == Blocks.BEDROCK
                || block == Blocks.WATER || block == Blocks.FLOWING_WATER
                || block == Blocks.LAVA || block == Blocks.FLOWING_LAVA
                || block == Blocks.ICE || block == Blocks.PACKED_ICE;
    }

    public static boolean canClusterGrowAt(IBlockState state) {
        return state.getBlock() == Blocks.AIR || isSourceWater(state);
    }

    public static boolean isSourceWater(IBlockState state) {
        Block block = state.getBlock();
        return (block == Blocks.WATER || block == Blocks.FLOWING_WATER)
                && state.getPropertyKeys().contains(BlockLiquid.LEVEL)
                && state.getValue(BlockLiquid.LEVEL) == 0;
    }

    public static boolean isFluid(IBlockState state) {
        Block block = state.getBlock();
        return block == Blocks.WATER || block == Blocks.FLOWING_WATER
                || block == Blocks.LAVA || block == Blocks.FLOWING_LAVA;
    }

    public static double potential(BlockPos pos, List<Point> points, double noise) {
        return potential(pos.getX(), pos.getY(), pos.getZ(), points, noise);
    }

    private static double potential(int x, int y, int z, List<Point> points, double noise) {
        double sum = 0.0D;
        Object[] array = points instanceof ObjectArrayList ? ((ObjectArrayList<?>) points).elements() : null;
        for (int i = 0, count = points.size(); i < count; i++) {
            Point point = array == null ? points.get(i) : (Point) array[i];
            double dx = x - point.pos.getX();
            double dy = y - point.pos.getY();
            double dz = z - point.pos.getZ();
            sum += inverseSqrt(dx * dx + dy * dy + dz * dz + point.offset) + noise;
        }
        return sum;
    }

    public static double potential(BlockPos pos, List<BlockPos> points, int offset, double noise) {
        return potential(pos.getX(), pos.getY(), pos.getZ(), points, offset, noise);
    }

    private static double potential(int x, int y, int z, List<BlockPos> points, int offset, double noise) {
        double sum = 0.0D;
        Object[] array = points instanceof ObjectArrayList ? ((ObjectArrayList<?>) points).elements() : null;
        for (int i = 0, count = points.size(); i < count; i++) {
            BlockPos point = array == null ? points.get(i) : (BlockPos) array[i];
            double dx = x - point.getX();
            double dy = y - point.getY();
            double dz = z - point.getZ();
            sum += inverseSqrt(dx * dx + dy * dy + dz * dz + offset) + noise;
        }
        return sum;
    }

    public static void addCrackPoints(List<BlockPos> points, BlockPos origin, int x, int z) {
        points.add(origin.add(x, 7, z));
        points.add(origin.add(x, 5, z));
        points.add(origin.add(x, 1, z));
    }

    public IBlockState crystal(int index) {
        return crystals[index];
    }

    public boolean hasRequiredBlocks() {
        return amethystBlock != null && buddingAmethyst != null
                && calcite != null && smoothBasalt != null;
    }

    public static IBlockState resolve(Block local, String path) {
        if (FFDConfig.amethystMode == FFDConfig.FeatureMode.DISABLED) {
            return null;
        }
        if (FFDItems.isBlockRegistered(local)) {
            return local.getDefaultState();
        }
        return FFDCompat.getExternalBlockState(FFDCompat.Feature.AMETHYST, path);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static IBlockState withProperty(IBlockState state, String name, String value) {
        for (IProperty property : state.getPropertyKeys()) {
            if (!name.equals(property.getName())) {
                continue;
            }
            Optional parsed = property.parseValue(value);
            if (parsed.isPresent()) {
                return state.withProperty(property, (Comparable) parsed.get());
            }
        }
        return state;
    }

    public static boolean isWaterlogged(IBlockState state) {
        if (BlockAmethystCluster.isWaterlogged(state)) {
            return true;
        }
        for (IProperty<?> property : state.getPropertyKeys()) {
            if ("waterlogged".equals(property.getName())
                    && Boolean.TRUE.equals(state.getValue(property))) {
                return true;
            }
        }
        return false;
    }

    public Random randomForChunk(int chunkX, int chunkZ) {
        long seed = ((long) chunkX * xSeed + (long) chunkZ * zSeed) ^ worldSeed ^ FEATURE_SALT;
        return new Random(seed);
    }

    public static int between(Random random, int min, int max) {
        return min + random.nextInt(max - min + 1);
    }

    public static long odd(long value) {
        return value / 2L * 2L + 1L;
    }

    public static double inverseSqrt(double value) {
        return 1.0D / Math.sqrt(value);
    }

    public interface Access {
        IBlockState getState(BlockPos pos);

        boolean isTargetChunk(BlockPos pos);

        void setState(BlockPos pos, IBlockState state);

        void markFluidUpdate(BlockPos pos);
    }

    private static final class Point {
        private final BlockPos pos;
        private final int offset;

        private Point(BlockPos pos, int offset) {
            this.pos = pos;
            this.offset = offset;
        }
    }

    private static final class GeodeShape {
        private final BlockPos origin;
        private final List<Point> points;
        private final List<BlockPos> crackPoints;
        private final double basaltLayer;
        private final double[] shell;
        private final double[] cracks;

        private GeodeShape(BlockPos origin, List<Point> points, List<BlockPos> crackPoints,
                           double basaltLayer, double[] shell, double[] cracks) {
            this.origin = origin;
            this.points = points;
            this.crackPoints = crackPoints;
            this.basaltLayer = basaltLayer;
            this.shell = shell;
            this.cracks = cracks;
        }

        public boolean matches(BlockPos candidateOrigin, List<Point> candidatePoints,
                                List<BlockPos> candidateCracks, double candidateBasaltLayer) {
            int count = points.size();
            if (!origin.equals(candidateOrigin) || basaltLayer != candidateBasaltLayer
                    || count != candidatePoints.size()
                    || !crackPoints.equals(candidateCracks)) {
                return false;
            }
            Object[] stored = points instanceof ObjectArrayList ? ((ObjectArrayList<?>) points).elements() : null;
            Object[] current = candidatePoints instanceof ObjectArrayList
                    ? ((ObjectArrayList<?>) candidatePoints).elements() : null;
            for (int i = 0; i < count; i++) {
                Point a = stored == null ? points.get(i) : (Point) stored[i];
                Point b = current == null ? candidatePoints.get(i) : (Point) current[i];
                if (!a.pos.equals(b.pos) || a.offset != b.offset) {
                    return false;
                }
            }
            return true;
        }
    }
}
