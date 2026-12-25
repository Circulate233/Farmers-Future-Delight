package xy177.farmersfuturedelight.common.world.modern;

import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import xy177.farmersfuturedelight.common.world.FFDGeneratedBlockEntities;
import xy177.farmersfuturedelight.common.world.biome.FFDModernBiomeResolver;
import xy177.farmersfuturedelight.common.world.terrain.FFDBiomeTerrainBridge;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernSurfaceRules;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;
import xy177.farmersfuturedelight.common.worldgen.WorldGenModernOres;

public final class ModernTerrainBuffer implements IBlockAccess {
    private final ExtendedBlockStorage[] sections;
    private final ModernGenerationInput input;
    private final boolean skylight;
    private final Function<BlockPos, Biome> biomeReader;
    final FFDGeneratedBlockEntities.Pending blockEntities;
    ModernProtoChunk.StructureInputs structureInputs;
    private StateReader neighbors;
    private StateReader blockReader;
    private ModernGenerationBridge.Terrain tracking;

    void track(ModernGenerationBridge.Terrain terrain) {
        tracking = terrain;
    }

    @FunctionalInterface
    public interface StateReader {
        IBlockState get(int blockX, int blockY, int blockZ);
    }

    public ModernTerrainBuffer(ExtendedBlockStorage[] sections, ModernGenerationInput input, boolean skylight) {
        this(sections, input, skylight, new FFDGeneratedBlockEntities.Pending());
    }

    ModernTerrainBuffer(ExtendedBlockStorage[] sections, ModernGenerationInput input, boolean skylight,
                        FFDGeneratedBlockEntities.Pending blockEntities) {
        this.sections = sections;
        this.input = input;
        this.skylight = skylight;
        this.blockEntities = blockEntities;
        biomeReader = null;
    }

    public ModernTerrainBuffer(Function<BlockPos, Biome> biomeReader) {
        sections = new ExtendedBlockStorage[0];
        input = null;
        skylight = false;
        blockEntities = new FFDGeneratedBlockEntities.Pending();
        this.biomeReader = biomeReader;
    }

    public ExtendedBlockStorage[] getBlockStorageArray() {
        return sections;
    }

    public boolean hasSkylight() {
        return skylight;
    }

    boolean isMapFeaturesEnabled() {
        return input == null || input.mapFeaturesEnabled;
    }

    int seaLevel() { return input == null ? FFDModernWorldgenData.SEA_LEVEL : input.seaLevel; }

    @Nullable WorldGenModernOres.SurfacePlan surfaceOres() { return input == null ? null : input.surfaceOres; }

    @Nullable FFDModernSurfaceRules.SurfaceInput extendedSurface() { return input == null ? null : input.surface; }

    FFDModernBiomeResolver.Sample surfaceSample(FFDBiomeTerrainBridge bridge, int x, int z) {
        return input == null ? bridge.sample(x, z) : input.surfaceSample(bridge, x, z);
    }

    public void setNeighborReader(StateReader neighbors) {
        this.neighbors = neighbors;
    }

    public void setBlockReader(StateReader blockReader) {
        this.blockReader = blockReader;
    }

    boolean protectedAt(int localX, int blockY, int localZ) {
        return tracking != null && (blockY >= tracking.maxYExclusive() || blockY < tracking.minY()
                || tracking.protectedAt(localX, blockY, localZ));
    }

    public void setState(int localX, int blockY, int localZ, IBlockState state) {
        int logical = (blockY - FFDModernWorldgenData.MIN_Y) >> 4;
        if (logical < 0 || logical >= sections.length || protectedAt(localX, blockY, localZ)) return;
        ExtendedBlockStorage section = sections[logical];
        if (section == null) {
            if (state.getMaterial() == net.minecraft.block.material.Material.AIR) return;
            section = new ExtendedBlockStorage(blockY >> 4 << 4, skylight);
            sections[logical] = section;
        }
        if (tracking != null) {
            IBlockState before = section.get(localX & 15, blockY & 15, localZ & 15);
            if (before == state) return;
            section.set(localX & 15, blockY & 15, localZ & 15, state);
            tracking.written(localX & 15, blockY, localZ & 15, before, state);
            return;
        }
        if (input != null) {
            blockEntities.blockChanged((input.chunkX << 4) + (localX & 15), blockY,
                    (input.chunkZ << 4) + (localZ & 15), state);
        }
        section.set(localX & 15, blockY & 15, localZ & 15, state);
    }

    public IBlockState stateAt(int localX, int blockY, int localZ) {
        int logical = (blockY - FFDModernWorldgenData.MIN_Y) >> 4;
        if (logical < 0 || logical >= sections.length) return Blocks.AIR.getDefaultState();
        ExtendedBlockStorage section = sections[logical];
        return section == null ? Blocks.AIR.getDefaultState() : section.get(localX & 15, blockY & 15, localZ & 15);
    }

    @Nullable
    @Override
    public TileEntity getTileEntity(BlockPos position) {
        return null;
    }

    @Override
    public int getCombinedLight(BlockPos position, int lightValue) {
        return lightValue << 4;
    }

    @Override
    public IBlockState getBlockState(BlockPos position) {
        if (blockReader != null) return blockReader.get(position.getX(), position.getY(), position.getZ());
        if (position.getX() >> 4 != input.chunkX || position.getZ() >> 4 != input.chunkZ) {
            return neighbors == null ? Blocks.AIR.getDefaultState()
                    : neighbors.get(position.getX(), position.getY(), position.getZ());
        }
        return stateAt(position.getX(), position.getY(), position.getZ());
    }

    @Override
    public boolean isAirBlock(BlockPos position) {
        return getBlockState(position).getMaterial() == net.minecraft.block.material.Material.AIR;
    }

    @Override
    public Biome getBiome(BlockPos position) {
        return biomeReader == null ? input.biomeAt(position.getX(), position.getZ()) : biomeReader.apply(position);
    }

    @Override
    public int getStrongPower(BlockPos position, EnumFacing direction) {
        return 0;
    }

    @Override
    public WorldType getWorldType() {
        return WorldType.DEFAULT;
    }

    @Override
    public boolean isSideSolid(BlockPos position, EnumFacing side, boolean defaultValue) {
        return getBlockState(position).isSideSolid(this, position, side);
    }
}
