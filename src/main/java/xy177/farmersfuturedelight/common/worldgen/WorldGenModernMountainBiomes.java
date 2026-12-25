package xy177.farmersfuturedelight.common.worldgen;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.BlockPumpkin;
import net.minecraft.block.BlockSnow;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.gen.NoiseGeneratorPerlin;
import net.minecraft.world.gen.feature.WorldGenBigTree;
import net.minecraft.world.gen.feature.WorldGenBirchTree;
import net.minecraft.world.gen.feature.WorldGenPumpkin;
import net.minecraft.world.gen.feature.WorldGenTaiga1;
import net.minecraft.world.gen.feature.WorldGenTaiga2;
import net.minecraft.world.gen.feature.WorldGenerator;
import xy177.farmersfuturedelight.common.registry.FFDBlocks;
import xy177.farmersfuturedelight.common.registry.FFDItems;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiome;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeManager;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;
import xy177.farmersfuturedelight.core.FFDHeightHooks;

import java.util.Random;

public final class WorldGenModernMountainBiomes {
    private static final int WORLDGEN_FLAGS = 2 | 16;
    private static final long RANDOM_SALT = 0x4D4F554E5441494EL;

    private final DecorationSeed decorationSeed;
    private final NoiseGeneratorPerlin biomeInfoNoise;
    private final NoiseGeneratorPerlin meadowFlowerNoise;
    private final NoiseGeneratorPerlin temperatureNoise;

    public WorldGenModernMountainBiomes(long worldSeed) {
        this.decorationSeed = new DecorationSeed(worldSeed);
        biomeInfoNoise = new NoiseGeneratorPerlin(new Random(2345L), 1);
        meadowFlowerNoise = new NoiseGeneratorPerlin(new Random(2345L ^ 0x5DEECE66DL), 1);
        temperatureNoise = new NoiseGeneratorPerlin(new Random(1234L), 1);
    }

    public void generate(World world, int chunkX, int chunkZ) {
        if (world instanceof WorldServer && ((WorldServer) world).isCallingFromMinecraftThread()
            && FFDHeightHooks.isExtended(world)
            && !FFDVerticalBiomeManager.hasMountainCandidates(world, chunkX, chunkZ)) {
            return;
        }
        Random random = chunkRandom(chunkX, chunkZ);
        generateMeadow(world, random, chunkX, chunkZ);
        generateGrove(world, random, chunkX, chunkZ);
        freezeTopLayer(world, chunkX, chunkZ);
    }

    public void generateMeadow(World world, Random random, int chunkX, int chunkZ) {
        generateMeadow(world, random, chunkX, chunkZ, null);
    }

    private void generateMeadow(IBlockAccess area, Random random, int chunkX, int chunkZ,
                                BeeNestTreeGeneration.Settings hiveSettings) {
        int startX = chunkX << 4;
        int startZ = chunkZ << 4;
        double noise = biomeInfoNoise.getValue(startX / 200.0D, startZ / 200.0D);

        if (noise > -0.8D && random.nextInt(32) < 7) {
            generatePlantPatch(area, random, startX, startZ, 96, 7, 3,
                    FFDVerticalBiome.MEADOW, Blocks.DOUBLE_PLANT.getStateFromMeta(2));
        }

        int grassGroups = noise < -0.8D ? 5 : 10;
        for (int group = 0; group < grassGroups; group++) {
            generatePlantPatch(area, random, startX, startZ, 16, 7, 3,
                    FFDVerticalBiome.MEADOW, Blocks.TALLGRASS.getStateFromMeta(1));
        }

        int flowerX = startX + random.nextInt(16);
        int flowerZ = startZ + random.nextInt(16);
        BlockPos flowerOrigin = surfacePosition(area, flowerX, flowerZ);
        for (int attempt = 0; attempt < 96; attempt++) {
            BlockPos pos = flowerOrigin.add(triangle(random, 6), triangle(random, 2),
                    triangle(random, 6));
            if (isInChunk(pos, chunkX, chunkZ)) {
                placeMeadowPlant(area, pos);
            }
        }

        if (random.nextInt(100) == 0) {
            int treeX = startX + 4 + random.nextInt(8);
            int treeZ = startZ + 4 + random.nextInt(8);
            BlockPos treePos = surfacePosition(area, treeX, treeZ);
            if (surfaceBiome(area, treePos.down()) == FFDVerticalBiome.MEADOW
                    && canGrowTreeOn(area.getBlockState(treePos.down()))) {
                IBlockState snow = removeSnowLayer(area, treePos);
                boolean oak = random.nextBoolean();
                boolean grown;
                if (area instanceof World) {
                    WorldGenerator tree = oak ? new WorldGenBigTree(false) : new WorldGenBirchTree(false, true);
                    grown = BeeNestTreeGeneration.generate(tree, (World) area, random, treePos, 1.0F);
                } else {
                    grown = BeeNestTreeGeneration.generatePrivate(oak ? MountainTrees::largeOak : MountainTrees::birch,
                            (FFDFeature.Editor) area, random, treePos, 1.0F, hiveSettings);
                }
                if (!grown) restoreSnowLayer(area, treePos, snow);
            }
        }
    }

    public void generateGrove(World world, Random random, int chunkX, int chunkZ) {
        generateGrove(world, random, chunkX, chunkZ, FFDItems.effectiveBlock(FFDBlocks.POWDER_SNOW), Blocks.PUMPKIN);
    }

    private void generateGrove(IBlockAccess area, Random random, int chunkX, int chunkZ, Block powderSnow, Block pumpkin) {
        int startX = chunkX << 4;
        int startZ = chunkZ << 4;
        int treeCount = 10 + (random.nextInt(10) == 0 ? 1 : 0);
        for (int attempt = 0; attempt < treeCount; attempt++) {
            int x = startX + 4 + random.nextInt(8);
            int z = startZ + 4 + random.nextInt(8);
            BlockPos treePos = surfacePosition(area, x, z);
            if (surfaceBiome(area, treePos.down()) != FFDVerticalBiome.GROVE) {
                continue;
            }
            IBlockState surface = area.getBlockState(treePos.down());
            if (!isSnowSurface(surface, powderSnow)) {
                continue;
            }

            IBlockState snow = removeSnowLayer(area, treePos);
            FFDFeatureAccess.set(area, treePos.down(), Blocks.DIRT.getDefaultState(), WORLDGEN_FLAGS);
            boolean tallCanopy = random.nextInt(3) == 0;
            boolean grown;
            if (area instanceof World) {
                WorldGenerator tree = tallCanopy ? new WorldGenTaiga2(false) : new WorldGenTaiga1();
                grown = tree.generate((World) area, random, treePos);
            } else {
                grown = MountainTrees.spruce((FFDFeature.Editor) area, random, treePos, tallCanopy);
            }
            if (!grown) {
                FFDFeatureAccess.set(area, treePos.down(), surface, WORLDGEN_FLAGS);
                restoreSnowLayer(area, treePos, snow);
            }
        }

        if (random.nextInt(300) == 0) {
            int x = startX + random.nextInt(16);
            int z = startZ + random.nextInt(16);
            BlockPos pos = surfacePosition(area, x, z);
            FFDVerticalBiome biome = surfaceBiome(area, pos.down());
            if ((biome == FFDVerticalBiome.GROVE || biome == FFDVerticalBiome.SNOWY_SLOPES)
                    && area.getBlockState(pos.down()).getBlock() == Blocks.GRASS) {
                if (area instanceof World) new WorldGenPumpkin().generate((World) area, random, pos);
                else placePumpkins((FFDFeature.Editor) area, random, pos, pumpkin);
            }
        }
    }

    public void freezeTopLayer(World world, int chunkX, int chunkZ) {
        freezeTopLayer((IBlockAccess) world, chunkX, chunkZ);
    }

    private void freezeTopLayer(IBlockAccess area, int chunkX, int chunkZ) {
        int startX = chunkX << 4;
        int startZ = chunkZ << 4;
        for (int offsetX = 0; offsetX < 16; offsetX++) {
            for (int offsetZ = 0; offsetZ < 16; offsetZ++) {
                BlockPos top = surfacePosition(area, startX + offsetX, startZ + offsetZ);
                BlockPos surface = top.down();
                FFDVerticalBiome biome = surfaceBiome(area, surface);
                if (!biome.isMountain()) {
                    continue;
                }

                IBlockState state = area.getBlockState(surface);
                if (temperatureAt(biome, top) >= 0.15D) {
                    if (area.getBlockState(top).getBlock() == Blocks.SNOW_LAYER) {
                        FFDFeatureAccess.set(area, top, Blocks.AIR.getDefaultState(), WORLDGEN_FLAGS);
                    }
                    if (state.getBlock() == Blocks.ICE) {
                        FFDFeatureAccess.set(area, surface, Blocks.WATER.getDefaultState(), WORLDGEN_FLAGS);
                    }
                    continue;
                }
                if (state.getBlock() == Blocks.WATER
                        && state.getValue(BlockLiquid.LEVEL) == 0) {
                    FFDFeatureAccess.set(area, surface, Blocks.ICE.getDefaultState(), WORLDGEN_FLAGS);
                }
                if (area.isAirBlock(top) && canPlaceSnow(area, top)) {
                    FFDFeatureAccess.set(area, top, Blocks.SNOW_LAYER.getDefaultState(), WORLDGEN_FLAGS);
                }
            }
        }
    }

    public void generatePlantPatch(World world, Random random, int startX, int startZ,
                                    int attempts, int horizontalOffset, int verticalOffset,
                                    FFDVerticalBiome biome, IBlockState plant) {
        generatePlantPatch((IBlockAccess) world, random, startX, startZ, attempts, horizontalOffset, verticalOffset, biome, plant);
    }

    private void generatePlantPatch(IBlockAccess area, Random random, int startX, int startZ,
                                    int attempts, int horizontalOffset, int verticalOffset,
                                    FFDVerticalBiome biome, IBlockState plant) {
        int originX = startX + random.nextInt(16);
        int originZ = startZ + random.nextInt(16);
        BlockPos origin = surfacePosition(area, originX, originZ);
        for (int attempt = 0; attempt < attempts; attempt++) {
            BlockPos pos = origin.add(triangle(random, horizontalOffset),
                    triangle(random, verticalOffset), triangle(random, horizontalOffset));
            if (isInChunk(pos, startX >> 4, startZ >> 4)
                    && surfaceBiome(area, pos.down()) == biome) {
                placePlant(area, pos, plant);
            }
        }
    }

    public void placeMeadowPlant(World world, BlockPos pos) {
        placeMeadowPlant((IBlockAccess) world, pos);
    }

    private void placeMeadowPlant(IBlockAccess area, BlockPos pos) {
        if (surfaceBiome(area, pos.down()) != FFDVerticalBiome.MEADOW) {
            return;
        }
        double noise = meadowFlowerNoise.getValue(pos.getX() / 8.0D, pos.getZ() / 8.0D);
        int selection = Math.floorMod((int) Math.floor((noise + 1.0D) * 4.0D), 7);
        IBlockState state;
        switch (selection) {
            case 0:
                state = Blocks.TALLGRASS.getStateFromMeta(1);
                break;
            case 1:
                state = Blocks.RED_FLOWER.getStateFromMeta(2);
                break;
            case 2:
                state = Blocks.RED_FLOWER.getStateFromMeta(0);
                break;
            case 3:
                state = Blocks.RED_FLOWER.getStateFromMeta(3);
                break;
            case 4:
                state = Blocks.YELLOW_FLOWER.getDefaultState();
                break;
            case 5:
                state = Blocks.RED_FLOWER.getStateFromMeta(8);
                break;
            default:
                state = Blocks.TALLGRASS.getStateFromMeta(1);
                break;
        }
        placePlant(area, pos, state);
    }

    public static void placePlant(World world, BlockPos pos, IBlockState state) {
        placePlant((IBlockAccess) world, pos, state);
    }

    private static void placePlant(IBlockAccess area, BlockPos pos, IBlockState state) {
        IBlockState replaced = area.getBlockState(pos);
        if (!area.isAirBlock(pos) && replaced.getBlock() != Blocks.SNOW_LAYER
                || !canSupportPlant(area.getBlockState(pos.down()))) {
            return;
        }
        IBlockState snow = removeSnowLayer(area, pos);
        boolean allowed = area instanceof World ? state.getBlock().canPlaceBlockAt((World) area, pos)
                : area.getBlockState(pos).getBlock().isReplaceable(area, pos) && FFDFeatureAccess.supports(area, pos, state);
        if (!allowed) {
            restoreSnowLayer(area, pos, snow);
            return;
        }
        if (state.getBlock() == Blocks.DOUBLE_PLANT) {
            if (!area.isAirBlock(pos.up())) {
                restoreSnowLayer(area, pos, snow);
                return;
            }
            if (area instanceof World) {
                Blocks.DOUBLE_PLANT.placeAt((World) area, pos, BlockDoublePlant.EnumPlantType.GRASS, WORLDGEN_FLAGS);
            } else {
                IBlockState base = Blocks.DOUBLE_PLANT.getDefaultState();
                FFDFeatureAccess.set(area, pos, base.withProperty(BlockDoublePlant.HALF, BlockDoublePlant.EnumBlockHalf.LOWER)
                        .withProperty(BlockDoublePlant.VARIANT, BlockDoublePlant.EnumPlantType.GRASS), WORLDGEN_FLAGS);
                FFDFeatureAccess.set(area, pos.up(), base.withProperty(BlockDoublePlant.HALF,
                        BlockDoublePlant.EnumBlockHalf.UPPER), WORLDGEN_FLAGS);
            }
            return;
        }
        if (!FFDFeatureAccess.set(area, pos, state, WORLDGEN_FLAGS)) {
            restoreSnowLayer(area, pos, snow);
        }
    }

    public static boolean canSupportPlant(IBlockState state) {
        return state.getBlock() == Blocks.GRASS || state.getBlock() == Blocks.DIRT;
    }

    public static boolean canGrowTreeOn(IBlockState state) {
        return canSupportPlant(state);
    }

    public static void clearSnowLayer(World world, BlockPos pos) {
        if (world.getBlockState(pos).getBlock() == Blocks.SNOW_LAYER) {
            world.setBlockState(pos, Blocks.AIR.getDefaultState(), WORLDGEN_FLAGS);
        }
    }

    public static IBlockState removeSnowLayer(World world, BlockPos pos) {
        return removeSnowLayer((IBlockAccess) world, pos);
    }

    private static IBlockState removeSnowLayer(IBlockAccess area, BlockPos pos) {
        IBlockState state = area.getBlockState(pos);
        if (state.getBlock() == Blocks.SNOW_LAYER
                && FFDFeatureAccess.set(area, pos, Blocks.AIR.getDefaultState(), WORLDGEN_FLAGS)) {
            return state;
        }
        return null;
    }

    public static void restoreSnowLayer(World world, BlockPos pos, IBlockState state) {
        restoreSnowLayer((IBlockAccess) world, pos, state);
    }

    private static void restoreSnowLayer(IBlockAccess area, BlockPos pos, IBlockState state) {
        if (state != null && area.isAirBlock(pos)) {
            FFDFeatureAccess.set(area, pos, state, WORLDGEN_FLAGS);
        }
    }

    public static boolean isSnowSurface(IBlockState state) {
        return isSnowSurface(state, FFDItems.effectiveBlock(FFDBlocks.POWDER_SNOW));
    }

    private static boolean isSnowSurface(IBlockState state, Block powderSnow) {
        return state.getBlock() == Blocks.SNOW || state.getBlock() == powderSnow;
    }

    public static boolean isSurfaceBiome(World world, BlockPos airPos, FFDVerticalBiome biome) {
        return surfaceBiome(world, airPos.down()) == biome;
    }

    public static FFDVerticalBiome surfaceBiome(World world, BlockPos pos) {
        return surfaceBiome((IBlockAccess) world, pos);
    }

    private static FFDVerticalBiome surfaceBiome(IBlockAccess area, BlockPos pos) {
        FFDVerticalBiome sampled = area instanceof World ? FFDVerticalBiomeManager.getBiome((World) area, pos)
                : ((FFDFeature.View) area).verticalBiome(pos.getX(), pos.getY(), pos.getZ());
        if (!sampled.isMountain()) {
            return sampled;
        }
        Biome legacyBiome = FFDFeatureAccess.biome(area, pos);
        return FFDVerticalBiome.adaptSurface(sampled, legacyBiome, pos);
    }

    public static BlockPos surfacePosition(World world, int x, int z) {
        return surfacePosition((IBlockAccess) world, x, z);
    }

    private static BlockPos surfacePosition(IBlockAccess area, int x, int z) {
        int y = area instanceof World ? FFDHeightHooks.getWorldHeight((World) area, x, z)
                : FFDTerrainFeatures.opacityHeight((FFDFeature.View) area, x, z);
        y = Math.max(FFDFeatureAccess.minY(area) + 1, Math.min(FFDFeatureAccess.maxY(area) - 1, y));
        return new BlockPos(x, y, z);
    }

    boolean planCanopy(FFDFeature.View source, FFDFeature.Plan plan, int ordinal, Block powderSnow, Block pumpkin,
                       BeeNestTreeGeneration.Settings hiveSettings) {
        int x = source.chunkX(), z = source.chunkZ();
        Random random = chunkRandom(x, z);
        FFDFeatureBuffer area = new FFDFeatureBuffer(source);
        generateMeadow(area, random, x, z, hiveSettings);
        generateGrove(area, random, x, z, powderSnow, pumpkin);
        if (area.isEmpty()) return false;
        area.emitNet(plan, plan.atomic(ordinal));
        return true;
    }

    boolean planCover(FFDFeature.View source, FFDFeature.Plan plan, int ordinal) {
        FFDFeatureBuffer area = new FFDFeatureBuffer(source);
        freezeTopLayer(area, source.chunkX(), source.chunkZ());
        if (area.isEmpty()) return false;
        area.emit(plan, plan.compose(ordinal));
        return true;
    }

    private static boolean canPlaceSnow(IBlockAccess area, BlockPos pos) {
        if (area instanceof World) return Blocks.SNOW_LAYER.canPlaceBlockAt((World) area, pos);
        BlockPos ground = pos.down();
        IBlockState support = area.getBlockState(ground);
        Block block = support.getBlock();
        return block != Blocks.ICE && block != Blocks.PACKED_ICE && block != Blocks.BARRIER
                && (support.getBlockFaceShape(area, ground, EnumFacing.UP) == BlockFaceShape.SOLID
                || block.isLeaves(support, area, ground)
                || block == Blocks.SNOW_LAYER && support.getValue(BlockSnow.LAYERS) == 8);
    }

    private static void placePumpkins(FFDFeature.Editor area, Random random, BlockPos origin, Block pumpkin) {
        for (int attempt = 0; attempt < 64; attempt++) {
            BlockPos pos = origin.add(random.nextInt(8) - random.nextInt(8), random.nextInt(4) - random.nextInt(4),
                    random.nextInt(8) - random.nextInt(8));
            BlockPos ground = pos.down();
            if (!area.isAirBlock(pos) || area.getBlockState(ground).getBlock() != Blocks.GRASS
                    || !area.getBlockState(pos).getBlock().isReplaceable(area, pos)
                    || !area.isSideSolid(ground, EnumFacing.UP, true)) continue;
            EnumFacing facing = EnumFacing.Plane.HORIZONTAL.random(random);
            IBlockState state = pumpkin.getDefaultState();
            if (pumpkin == Blocks.PUMPKIN) state = state.withProperty(BlockPumpkin.FACING, facing);
            if (FFDFeatureAccess.set(area, pos, state, 2) && pumpkin == Blocks.PUMPKIN) {
                area.effect(FFDTerrainFeatures.PUMPKIN_PLACED, pos, new NBTTagCompound());
            }
        }
    }

    public Random chunkRandom(int chunkX, int chunkZ) {
        return decorationSeed.random(chunkX, chunkZ, RANDOM_SALT);
    }

    public static int triangle(Random random, int radius) {
        return random.nextInt(radius + 1) - random.nextInt(radius + 1);
    }

    public static boolean isInChunk(BlockPos pos, int chunkX, int chunkZ) {
        return (pos.getX() >> 4) == chunkX && (pos.getZ() >> 4) == chunkZ;
    }

    public double temperatureAt(FFDVerticalBiome biome, BlockPos pos) {
        double temperature;
        if (biome == FFDVerticalBiome.MEADOW) {
            temperature = 0.5D;
        } else if (biome == FFDVerticalBiome.GROVE) {
            temperature = -0.2D;
        } else if (biome == FFDVerticalBiome.SNOWY_SLOPES) {
            temperature = -0.3D;
        } else if (biome == FFDVerticalBiome.JAGGED_PEAKS
                || biome == FFDVerticalBiome.FROZEN_PEAKS) {
            temperature = -0.7D;
        } else if (biome == FFDVerticalBiome.STONY_PEAKS) {
            temperature = 1.0D;
        } else {
            return 1.0D;
        }
        int snowLevel = FFDModernWorldgenData.SEA_LEVEL + 17;
        if (pos.getY() <= snowLevel) {
            return temperature;
        }
        double noise = temperatureNoise.getValue(pos.getX() / 8.0D, pos.getZ() / 8.0D) * 8.0D;
        return temperature - (noise + pos.getY() - snowLevel) * 0.05D / 40.0D;
    }
}
