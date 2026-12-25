package xy177.farmersfuturedelight.common.worldgen;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mirror;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeDesert;
import net.minecraft.world.biome.BiomeSwamp;
import net.minecraft.world.gen.structure.StructureBoundingBox;
import net.minecraft.world.gen.structure.template.ITemplateProcessor;
import net.minecraft.world.gen.structure.template.BlockRotationProcessor;
import net.minecraft.world.gen.structure.template.PlacementSettings;
import net.minecraft.world.gen.structure.template.Template;
import net.minecraft.world.gen.structure.template.TemplateManager;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.FFDEnumValues;
import xy177.farmersfuturedelight.core.FFDHeightHooks;

public final class WorldGenModernFossils {
    private static final long FEATURE_SALT = 0x6F7A5B2D11L;
    private static final ResourceLocation[] FOSSILS = fossils("");
    private static final ResourceLocation[] FOSSILS_COAL = fossils("_coal");

    private final long worldSeed;
    private final long xSeed;
    private final long zSeed;
    private final IBlockState diamondOverlay;

    public WorldGenModernFossils(long worldSeed, FFDModernStoneProvider stones) {
        this.worldSeed = worldSeed;
        Random seedRandom = new Random(worldSeed);
        xSeed = odd(seedRandom.nextLong());
        zSeed = odd(seedRandom.nextLong());
        diamondOverlay = stones.diamondOre();
    }

    public Frozen freeze(WorldServer world) {
        if (!world.isCallingFromMinecraftThread() || world.getSeed() != worldSeed) {
            throw new IllegalStateException("Fossil inputs must be captured on their world's server thread");
        }
        int rarity = FFDConfig.modernFossilRarity;
        FossilShape[][] variants = new FossilShape[FFDEnumValues.ROTATION_COUNT][FOSSILS.length];
        MinecraftServer server = world.getMinecraftServer();
        if (FFDHeightHooks.isExtended(world) && diamondOverlay != null && rarity > 0 && server != null) {
            TemplateManager manager = world.getSaveHandler().getStructureTemplateManager();
            for (int i = 0; i < FOSSILS.length; i++) {
                Template fossil = manager.getTemplate(server, FOSSILS[i]);
                Template overlay = manager.getTemplate(server, FOSSILS_COAL[i]);
                if (fossil == null || overlay == null) continue;
                for (int r = 0; r < FFDEnumValues.ROTATION_COUNT; r++) {
                    FossilShape shape = new FossilShape(fossil, overlay, FFDEnumValues.rotation(r), diamondOverlay);
                    if (!shape.base.isEmpty() || !shape.overlay.isEmpty()) variants[r][i] = shape;
                }
            }
        }
        return new Frozen(this, rarity, variants);
    }

    public static final class Frozen {
        private final WorldGenModernFossils generator;
        private final int rarity;
        private final FossilShape[][] shapes;
        private final boolean enabled;
        private final int minReadDx, minReadDz, maxReadDx, maxReadDz;
        private final int minWriteDx, minWriteDz, maxWriteDx, maxWriteDz;

        private Frozen(WorldGenModernFossils generator, int rarity, FossilShape[][] shapes) {
            this.generator = generator;
            this.rarity = rarity;
            this.shapes = shapes;
            int lowX = 0, lowZ = 0, highX = 0, highZ = 0;
            int writeLowX = 0, writeLowZ = 0, writeHighX = 0, writeHighZ = 0;
            boolean present = false;
            for (FossilShape[] variants : shapes) {
                for (FossilShape shape : variants) {
                    if (shape == null) continue;
                    present = true;
                    writeLowX = Math.min(writeLowX, Math.max(-1, shape.minX >> 4));
                    writeLowZ = Math.min(writeLowZ, Math.max(-1, shape.minZ >> 4));
                    writeHighX = Math.max(writeHighX, Math.min(1, (15 + shape.maxX) >> 4));
                    writeHighZ = Math.max(writeHighZ, Math.min(1, (15 + shape.maxZ) >> 4));
                    lowX = Math.min(lowX, Math.min(shape.anchorX, Math.min(shape.zeroX, shape.cornerX)) >> 4);
                    lowZ = Math.min(lowZ, Math.min(shape.anchorZ, Math.min(shape.zeroZ, shape.cornerZ)) >> 4);
                    highX = Math.max(highX, (15 + Math.max(shape.anchorX + shape.width - 1,
                            Math.max(shape.zeroX, shape.cornerX))) >> 4);
                    highZ = Math.max(highZ, (15 + Math.max(shape.anchorZ + shape.depth - 1,
                            Math.max(shape.zeroZ, shape.cornerZ))) >> 4);
                }
            }
            enabled = present;
            minReadDx = Math.min(lowX, writeLowX);
            minReadDz = Math.min(lowZ, writeLowZ);
            maxReadDx = Math.max(highX, writeHighX);
            maxReadDz = Math.max(highZ, writeHighZ);
            minWriteDx = writeLowX;
            minWriteDz = writeLowZ;
            maxWriteDx = writeHighX;
            maxWriteDz = writeHighZ;
        }

        public boolean enabled() { return enabled; }
        public int minReadDx() { return minReadDx; }
        public int minReadDz() { return minReadDz; }
        public int maxReadDx() { return maxReadDx; }
        public int maxReadDz() { return maxReadDz; }
        public int minWriteDx() { return minWriteDx; }
        public int minWriteDz() { return minWriteDz; }
        public int maxWriteDx() { return maxWriteDx; }
        public int maxWriteDz() { return maxWriteDz; }

        public boolean candidate(int sourceX, int sourceZ) {
            return draw(sourceX, sourceZ) != null;
        }

        public boolean mayWrite(int sourceX, int sourceZ, int targetX, int targetZ) {
            if (Math.abs((long) targetX - sourceX) > 1 || Math.abs((long) targetZ - sourceZ) > 1) return false;
            Origin origin = draw(sourceX, sourceZ);
            return origin != null && origin.shape.intersects(origin, targetX, targetZ);
        }

        public boolean plan(FFDFeature.View source, FFDFeature.Plan plan, int ordinal) {
            int sourceX = source.chunkX(), sourceZ = source.chunkZ();
            if (!enabled) return false;
            if (source.seed() != generator.worldSeed) throw new IllegalArgumentException("Fossil world seed mismatch");
            Origin origin = draw(sourceX, sourceZ);
            if (origin == null || !isFossilBiome(source.surface((sourceX << 4) + 8, (sourceZ << 4) + 8))) return false;
            FossilShape shape = origin.shape;
            int top = origin.y;
            for (int x = 0; x < shape.width; x++) {
                for (int z = 0; z < shape.depth; z++) {
                    int height = FFDTerrainFeatures.opacityHeight(source, origin.x + shape.anchorX + x,
                            origin.z + shape.anchorZ + z);
                    if (height > FFDHeightHooks.MIN_Y) top = Math.min(top, height);
                }
            }
            int y = burialY(top, origin.random);
            if (shape.emptyCorners(source, origin.x, y, origin.z) > 4) return false;

            FFDFeatureBuffer area = new FFDFeatureBuffer(source);
            for (int targetX = sourceX - 1; targetX <= sourceX + 1; targetX++) {
                for (int targetZ = sourceZ - 1; targetZ <= sourceZ + 1; targetZ++) {
                    if (!shape.intersects(origin, targetX, targetZ)) continue;
                    // Forge clips each slice before the integrity roll.
                    Random random = placementRandom(sourceX, sourceZ);
                    shape.base.place(area, origin.x, y, origin.z, targetX, targetZ, random, 0.9F);
                    shape.overlay.place(area, origin.x, y, origin.z, targetX, targetZ, random, 0.1F);
                    shape.base.notifications(area, origin.x, y, origin.z, targetX, targetZ);
                    shape.base.actors(area, origin.x, y, origin.z, targetX, targetZ);
                    shape.overlay.notifications(area, origin.x, y, origin.z, targetX, targetZ);
                    shape.overlay.actors(area, origin.x, y, origin.z, targetX, targetZ);
                }
            }
            if (area.isEmpty()) return false;
            area.emit(plan, plan.atomic(ordinal));
            return true;
        }

        private Origin draw(int sourceX, int sourceZ) {
            if (!enabled) return null;
            Random random = generator.randomForChunk(sourceX, sourceZ);
            if (random.nextInt(rarity) != 0) return null;
            int x = (sourceX << 4) + random.nextInt(16);
            int z = (sourceZ << 4) + random.nextInt(16);
            int y = between(random, FFDHeightHooks.MIN_Y, -8);
            int rotation = random.nextInt(FFDEnumValues.ROTATION_COUNT);
            FossilShape shape = shapes[rotation][random.nextInt(FOSSILS.length)];
            return shape == null ? null : new Origin(x, y, z, shape, random);
        }

        private Random placementRandom(int chunkX, int chunkZ) {
            Random random = generator.randomForChunk(chunkX, chunkZ);
            random.nextInt(rarity);
            random.nextInt(16);
            random.nextInt(16);
            between(random, FFDHeightHooks.MIN_Y, -8);
            random.nextInt(FFDEnumValues.ROTATION_COUNT);
            random.nextInt(FOSSILS.length);
            random.nextInt(10);
            return random;
        }
    }

    private static final class Origin {
        private final int x, y, z;
        private final FossilShape shape;
        private final Random random;

        private Origin(int x, int y, int z, FossilShape shape, Random random) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.shape = shape;
            this.random = random;
        }
    }

    private static final class FossilShape {
        private final int width, depth, height, anchorX, anchorZ, zeroX, zeroZ, cornerX, cornerZ;
        private final int minX, minZ, maxX, maxZ;
        private final FossilLayer base, overlay;

        private FossilShape(Template fossil, Template coal, Rotation rotation, IBlockState diamond) {
            BlockPos size = fossil.transformedSize(rotation);
            width = size.getX();
            height = size.getY();
            depth = size.getZ();
            anchorX = -width / 2;
            anchorZ = -depth / 2;
            BlockPos zero = fossil.getZeroPositionWithTransform(new BlockPos(anchorX, 0, anchorZ), Mirror.NONE, rotation);
            zeroX = zero.getX();
            zeroZ = zero.getZ();
            cornerX = zeroX + width - 1;
            cornerZ = zeroZ + depth - 1;
            PlacementSettings settings = new PlacementSettings().setRotation(rotation);
            base = new FossilLayer(fossil, zero, settings, null);
            overlay = new FossilLayer(coal, zero, settings, diamond);
            minX = Math.min(base.minX, overlay.minX);
            minZ = Math.min(base.minZ, overlay.minZ);
            maxX = Math.max(base.maxX, overlay.maxX);
            maxZ = Math.max(base.maxZ, overlay.maxZ);
        }

        private boolean intersects(Origin origin, int targetX, int targetZ) {
            return targetX >= ((origin.x + minX) >> 4) && targetX <= ((origin.x + maxX) >> 4)
                    && targetZ >= ((origin.z + minZ) >> 4) && targetZ <= ((origin.z + maxZ) >> 4);
        }

        private int emptyCorners(FFDFeature.View source, int x, int y, int z) {
            int result = 0;
            for (int corner = 0; corner < 8; corner++) {
                int blockX = x + ((corner & 1) == 0 ? zeroX : cornerX);
                int blockY = (corner & 2) == 0 ? y : y + height - 1;
                int blockZ = z + ((corner & 4) == 0 ? zeroZ : cornerZ);
                if (blockY >= source.minY() && blockY < source.maxYExclusive()
                        && isEmptyCorner(source.get(blockX, blockY, blockZ).getBlock())) result++;
            }
            return result;
        }
    }

    private static final class FossilLayer {
        private final Template.BlockInfo[] blocks;
        private final Template.EntityInfo[] entities;
        private final Block[] notifyBlocks;
        private final String rotation;
        private final int minX, minZ, maxX, maxZ;

        private FossilLayer(Template template, BlockPos zero, PlacementSettings settings, IBlockState diamond) {
            Rotation turn = settings.getRotation();
            rotation = turn.name();
            int lowX = Integer.MAX_VALUE, lowZ = Integer.MAX_VALUE;
            int highX = Integer.MIN_VALUE, highZ = Integer.MIN_VALUE;
            BlockPos size = template.getSize();
            boolean active = size.getX() >= 1 && size.getY() >= 1 && size.getZ() >= 1;
            blocks = new Template.BlockInfo[active ? template.blocks.size() : 0];
            notifyBlocks = new Block[blocks.length];
            entities = new Template.EntityInfo[active ? template.entities.size() : 0];
            for (int i = 0; i < blocks.length; i++) {
                Template.BlockInfo block = template.blocks.get(i);
                BlockPos pos = zero.add(Template.transformedBlockPos(settings, block.pos));
                IBlockState state = diamond != null && block.blockState.getBlock() == Blocks.COAL_ORE
                        ? diamond : block.blockState;
                notifyBlocks[i] = block.blockState.getBlock();
                blocks[i] = new Template.BlockInfo(pos, state.withMirror(Mirror.NONE).withRotation(turn),
                        block.tileentityData == null ? null : block.tileentityData.copy());
                lowX = Math.min(lowX, pos.getX());
                lowZ = Math.min(lowZ, pos.getZ());
                highX = Math.max(highX, pos.getX());
                highZ = Math.max(highZ, pos.getZ());
            }
            for (int i = 0; i < entities.length; i++) {
                Template.EntityInfo entity = template.entities.get(i);
                Vec3d local = FFDJigsawEntities.transform(entity.pos, Mirror.NONE, turn)
                        .addVector(zero.getX(), 0, zero.getZ());
                BlockPos pos = new BlockPos(local);
                entities[i] = new Template.EntityInfo(local, pos, entity.entityData.copy());
                lowX = Math.min(lowX, pos.getX());
                lowZ = Math.min(lowZ, pos.getZ());
                highX = Math.max(highX, pos.getX());
                highZ = Math.max(highZ, pos.getZ());
            }
            minX = lowX;
            minZ = lowZ;
            maxX = highX;
            maxZ = highZ;
        }

        private boolean isEmpty() { return minX == Integer.MAX_VALUE; }

        private void place(FFDFeatureBuffer area, int x, int y, int z, int chunkX, int chunkZ,
                           Random random, float integrity) {
            int minY = area.minY(), maxY = area.maxYExclusive();
            for (Template.BlockInfo block : blocks) {
                int blockX = x + block.pos.getX(), blockY = y + block.pos.getY(), blockZ = z + block.pos.getZ();
                if ((blockX >> 4) != chunkX || (blockZ >> 4) != chunkZ || blockY < minY || blockY >= maxY) continue;
                if (random.nextFloat() > integrity || block.blockState.getBlock() == Blocks.STRUCTURE_BLOCK) continue;
                if (block.tileentityData != null && block.blockState.getBlock().hasTileEntity(block.blockState)) {
                    area.set(blockX, blockY, blockZ, block.blockState);
                    NBTTagCompound payload = new NBTTagCompound();
                    payload.setTag("Data", block.tileentityData.copy());
                    payload.setString("Rotation", rotation);
                    payload.setBoolean("VanillaTemplate", true);
                    area.effect(FFDFeature.TILE, new BlockPos(blockX, blockY, blockZ), payload);
                } else if (area.get(blockX, blockY, blockZ) != block.blockState) {
                    area.set(blockX, blockY, blockZ, block.blockState);
                }
            }
        }

        private void actors(FFDFeatureBuffer area, int x, int y, int z, int chunkX, int chunkZ) {
            int minY = area.minY(), maxY = area.maxYExclusive();
            for (Template.EntityInfo entity : entities) {
                int blockX = x + entity.blockPos.getX(), blockY = y + entity.blockPos.getY(), blockZ = z + entity.blockPos.getZ();
                if ((blockX >> 4) != chunkX || (blockZ >> 4) != chunkZ || blockY < minY || blockY >= maxY) continue;
                NBTTagCompound payload = new NBTTagCompound();
                payload.setTag("Data", entity.entityData.copy());
                payload.setDouble("X", x + entity.pos.x);
                payload.setDouble("Y", y + entity.pos.y);
                payload.setDouble("Z", z + entity.pos.z);
                payload.setString("Rotation", rotation);
                payload.setBoolean("VanillaTemplate", true);
                area.effect(FFDFeature.ENTITY, new BlockPos(blockX, blockY, blockZ), payload);
            }
        }

        private void notifications(FFDFeatureBuffer area, int x, int y, int z, int chunkX, int chunkZ) {
            int minY = area.minY(), maxY = area.maxYExclusive();
            for (int i = 0; i < blocks.length; i++) {
                Template.BlockInfo block = blocks[i];
                int blockX = x + block.pos.getX(), blockY = y + block.pos.getY(), blockZ = z + block.pos.getZ();
                if ((blockX >> 4) != chunkX || (blockZ >> 4) != chunkZ || blockY < minY || blockY >= maxY) continue;
                NBTTagCompound payload = new NBTTagCompound();
                payload.setString("Block", notifyBlocks[i].getRegistryName().toString());
                if (block.tileentityData != null) payload.setBoolean("MarkTileDirty", true);
                area.effect(FFDTerrainFeatures.FOSSIL_NOTIFY, new BlockPos(blockX, blockY, blockZ), payload);
            }
        }
    }

    public void generateChunk(World world, int targetChunkX, int targetChunkZ) {
        if (!FFDHeightHooks.isExtended(world) || diamondOverlay == null
                || FFDConfig.modernFossilRarity <= 0) {
            return;
        }
        for (int sourceChunkX = targetChunkX - 1; sourceChunkX <= targetChunkX + 1; sourceChunkX++) {
            for (int sourceChunkZ = targetChunkZ - 1; sourceChunkZ <= targetChunkZ + 1; sourceChunkZ++) {
                Biome biome = world.getBiome(new BlockPos((sourceChunkX << 4) + 8, 0,
                        (sourceChunkZ << 4) + 8));
                if (!isFossilBiome(biome)) {
                    continue;
                }
                Random random = randomForChunk(sourceChunkX, sourceChunkZ);
                if (random.nextInt(FFDConfig.modernFossilRarity) != 0) {
                    continue;
                }
                int originX = (sourceChunkX << 4) + random.nextInt(16);
                int originZ = (sourceChunkZ << 4) + random.nextInt(16);
                int originY = between(random, FFDHeightHooks.MIN_Y, -8);
                place(world, new BlockPos(originX, originY, originZ),
                        targetChunkX, targetChunkZ, random);
            }
        }
    }

    public boolean place(World world, BlockPos origin, int targetChunkX, int targetChunkZ,
                          Random random) {
        MinecraftServer server = world.getMinecraftServer();
        if (server == null) {
            return false;
        }
        Rotation rotation = FFDEnumValues.rotation(random.nextInt(FFDEnumValues.ROTATION_COUNT));
        int index = random.nextInt(FOSSILS.length);
        TemplateManager manager = world.getSaveHandler().getStructureTemplateManager();
        Template fossil = manager.getTemplate(server, FOSSILS[index]);
        Template overlay = manager.getTemplate(server, FOSSILS_COAL[index]);
        if (fossil == null || overlay == null) {
            return false;
        }
        BlockPos size = fossil.transformedSize(rotation);
        BlockPos anchor = origin.add(-size.getX() / 2, 0, -size.getZ() / 2);
        int targetY = origin.getY();
        for (int x = 0; x < size.getX(); x++) {
            for (int z = 0; z < size.getZ(); z++) {
                int height = FFDHeightHooks.getWorldHeight(world,
                        anchor.getX() + x, anchor.getZ() + z);
                if (height > FFDHeightHooks.MIN_Y) {
                    targetY = Math.min(targetY, height);
                }
            }
        }
        targetY = burialY(targetY, random);
        BlockPos zero = fossil.getZeroPositionWithTransform(
                new BlockPos(anchor.getX(), targetY, anchor.getZ()),
                Mirror.NONE, rotation);

        BlockPos max = zero.add(size).add(-1, -1, -1);
        if (countEmptyCorners(world, zero, max) > 4) {
            return false;
        }

        StructureBoundingBox bounds = new StructureBoundingBox(
                targetChunkX << 4, FFDHeightHooks.MIN_Y, targetChunkZ << 4,
                (targetChunkX << 4) + 15, FFDHeightHooks.maxYExclusive(world) - 1,
                (targetChunkZ << 4) + 15);
        PlacementSettings settings = new PlacementSettings()
                .setRotation(rotation)
                .setBoundingBox(bounds)
                .setRandom(random)
                .setIntegrity(0.9F);
        fossil.addBlocksToWorld(world, zero, settings, 20);
        settings.setIntegrity(0.1F);
        final BlockRotationProcessor overlayIntegrity = new BlockRotationProcessor(zero, settings);
        ITemplateProcessor diamondProcessor = new ITemplateProcessor() {
            @Override
            public Template.BlockInfo processBlock(World processWorld, BlockPos processPos,
                                                    Template.BlockInfo info) {
                Template.BlockInfo accepted = overlayIntegrity.processBlock(
                        processWorld, processPos, info);
                if (accepted == null) {
                    return null;
                }
                return accepted.blockState.getBlock() == Blocks.COAL_ORE
                        ? new Template.BlockInfo(accepted.pos, diamondOverlay,
                        accepted.tileentityData) : accepted;
            }
        };
        overlay.addBlocksToWorld(world, zero, diamondProcessor, settings, 20);
        return true;
    }

    public static int countEmptyCorners(World world, BlockPos min, BlockPos max) {
        int empty = 0;
        for (int x : new int[]{min.getX(), max.getX()}) {
            for (int y : new int[]{min.getY(), max.getY()}) {
                for (int z : new int[]{min.getZ(), max.getZ()}) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!world.isBlockLoaded(pos, false)) {
                        continue;
                    }
                    IBlockState state = world.getBlockState(pos);
                    if (isEmptyCorner(state.getBlock())) {
                        empty++;
                    }
                }
            }
        }
        return empty;
    }

    private static int burialY(int minimumHeight, Random random) {
        return Math.max(minimumHeight - 15 - random.nextInt(10), FFDHeightHooks.MIN_Y + 10);
    }

    private static boolean isEmptyCorner(Block block) {
        return block == Blocks.AIR || block == Blocks.WATER || block == Blocks.FLOWING_WATER
                || block == Blocks.LAVA || block == Blocks.FLOWING_LAVA;
    }

    public static boolean isFossilBiome(Biome biome) {
        if (biome == null) {
            return false;
        }
        if (biome instanceof BiomeDesert || biome instanceof BiomeSwamp) {
            return true;
        }
        ResourceLocation id = biome == null ? null : biome.getRegistryName();
        if (id == null) {
            return false;
        }
        String path = id.getResourcePath();
        return "desert".equals(path) || "desert_hills".equals(path)
                || "swampland".equals(path) || "mangrove_swamp".equals(path);
    }

    public Random randomForChunk(int chunkX, int chunkZ) {
        long seed = ((long) chunkX * xSeed + (long) chunkZ * zSeed) ^ worldSeed ^ FEATURE_SALT;
        return new Random(seed);
    }

    public static ResourceLocation[] fossils(String suffix) {
        return new ResourceLocation[]{
                new ResourceLocation("fossils/fossil_spine_01" + suffix),
                new ResourceLocation("fossils/fossil_spine_02" + suffix),
                new ResourceLocation("fossils/fossil_spine_03" + suffix),
                new ResourceLocation("fossils/fossil_spine_04" + suffix),
                new ResourceLocation("fossils/fossil_skull_01" + suffix),
                new ResourceLocation("fossils/fossil_skull_02" + suffix),
                new ResourceLocation("fossils/fossil_skull_03" + suffix),
                new ResourceLocation("fossils/fossil_skull_04" + suffix)
        };
    }

    public static int between(Random random, int min, int max) {
        return min + random.nextInt(max - min + 1);
    }

    public static long odd(long value) {
        return value / 2L * 2L + 1L;
    }

}
