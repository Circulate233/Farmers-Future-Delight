package xy177.farmersfuturedelight.common.worldgen;

import net.minecraft.block.Block;
import net.minecraft.block.BlockVine;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Mirror;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import xy177.farmersfuturedelight.api.IWaterloggableBlock;
import xy177.farmersfuturedelight.api.WaterloggedBlockApi;
import xy177.farmersfuturedelight.common.block.BlockGlowLichen;
import xy177.farmersfuturedelight.common.block.BlockSculkVein;
import xy177.farmersfuturedelight.common.item.FFDTreasureMaps;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiome;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Height;
import xy177.farmersfuturedelight.core.FFDHeightHooks;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Random;

public final class FFDFeature {
    public static final String TILE = "farmers_future_delight:template_tile";
    public static final String NOTIFY = "farmers_future_delight:template_notify";
    public static final String ENTITY = "farmers_future_delight:template_entity";
    public static final String FLUID = "farmers_future_delight:contained_fluid";
    public static final String TICK = "farmers_future_delight:fluid_tick";
    public static final String BLOCK_TICK = "farmers_future_delight:block_tick";
    public static final String BEES = "farmers_future_delight:bees";
    public static final String TREASURE = "farmers_future_delight:treasure";
    private static final EnumFacing[] HORIZONTAL = EnumFacing.Plane.HORIZONTAL.facings();

    public enum SupportKind { GLOW_LICHEN, VINE, SCULK_VEIN }

    private FFDFeature() {}

    public static Random worldGeneratorRandom(long seed, int chunkX, int chunkZ) {
        Random random = new Random(seed);
        long seedX = random.nextLong() >> 3;
        long seedZ = random.nextLong() >> 3;
        random.setSeed((seedX * chunkX + seedZ * chunkZ) ^ seed);
        return random;
    }

    public interface View extends IBlockAccess {
        long seed();
        int chunkX();
        int chunkZ();
        int minY();
        int maxYExclusive();
        int surfaceBiomeId(int x, int z);
        int height(Height kind, int x, int z);
        int waterBaseY(int x, int z);
        int waterTopY(int x, int z);
        IBlockState get(int x, int y, int z);

        default int verticalBiomeId(int x, int y, int z) {
            throw new IllegalStateException("Missing frozen vertical biome data");
        }

        default FFDVerticalBiome verticalBiome(int x, int y, int z) {
            return FFDVerticalBiome.byId(verticalBiomeId(x, y, z));
        }

        default boolean hasFluid(int x, int y, int z) {
            if (y < minY() || y >= maxYExclusive()) return false;
            IBlockState state = get(x, y, z);
            if (WaterloggedBlockApi.isWaterlogged(state)
                    || WaterloggedBlockApi.getFluidForBlock(state.getBlock()) != null) return true;
            IBlockState replacement = fluidReplacement(x, y, z, state);
            return replacement != null && WaterloggedBlockApi.getFluidForBlock(replacement.getBlock()) != null;
        }

        default int legacyHeight(int x, int z) {
            int minimum = minY();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, minimum, z);
            for (int y = height(Height.WORLD_SURFACE, x, z) - 1; y >= minimum; y--) {
                pos.setY(y);
                if (get(x, y, z).getLightOpacity(this, pos) != 0) return y + 1;
            }
            return minimum;
        }

        default IBlockState fluidReplacement(int x, int y, int z, IBlockState host) {
            return WaterloggedBlockApi.getReplacementState(host);
        }

        default Biome surface(int x, int z) {
            int id = surfaceBiomeId(x, z);
            Biome biome = Biome.getBiome(id);
            if (biome == null) throw new IllegalStateException("Unknown surface biome " + id);
            return biome;
        }

        @Override default IBlockState getBlockState(BlockPos pos) {
            int y = pos.getY();
            return y < minY() || y >= maxYExclusive() ? Blocks.AIR.getDefaultState() : get(pos.getX(), y, pos.getZ());
        }
        @Override default Biome getBiome(BlockPos pos) { return surface(pos.getX(), pos.getZ()); }
        @Override default boolean isAirBlock(BlockPos pos) {
            IBlockState state = getBlockState(pos);
            return state.getBlock().isAir(state, this, pos);
        }
        @Override default boolean isSideSolid(BlockPos pos, EnumFacing side, boolean fallback) {
            return getBlockState(pos).isSideSolid(this, pos, side);
        }
        @Override default int getStrongPower(BlockPos pos, EnumFacing side) {
            return getBlockState(pos).getStrongPower(this, pos, side);
        }
        @Override default WorldType getWorldType() { return WorldType.DEFAULT; }
        @Override default TileEntity getTileEntity(BlockPos pos) {
            throw new IllegalStateException("Block entities have not been installed");
        }
        @Override default int getCombinedLight(BlockPos pos, int light) {
            throw new IllegalStateException("Initial lighting has not run");
        }
    }

    static boolean heightMatch(Height kind, IBlockState state) {
        Material material = state.getMaterial();
        if (kind == Height.WORLD_SURFACE || kind == Height.WORLD_SURFACE_WG) return material != Material.AIR;
        boolean solid = material.blocksMovement();
        if (kind == Height.OCEAN_FLOOR || kind == Height.OCEAN_FLOOR_WG) return solid;
        if (kind == Height.MOTION_BLOCKING_NO_LEAVES && material == Material.LEAVES) return false;
        return solid || material.isLiquid() || state.getBlock() instanceof IWaterloggableBlock
                && ((IWaterloggableBlock) state.getBlock()).isWaterloggedState(state);
    }

    public interface Editor extends View {
        void set(int x, int y, int z, IBlockState state);
        void effect(String type, BlockPos pos, NBTTagCompound data);
        default void set(BlockPos pos, IBlockState state) { set(pos.getX(), pos.getY(), pos.getZ(), state); }
    }

    @FunctionalInterface
    public interface Extensions {
        void component(Editor area, int index, NBTTagCompound component);
        default boolean canPlace(Editor area, BlockPos pos, IBlockState state) {
            throw new IllegalArgumentException("Unregistered plant " + state.getBlock().getRegistryName() + " at " + pos);
        }
    }

    public abstract static class Plan {
        private int effects;

        public abstract ObjectPlan atomic(int ordinal);
        public abstract ObjectPlan compose(int ordinal);
        public final int nextEffect() { return effects++; }
    }

    public interface ObjectPlan {
        void set(int x, int y, int z, IBlockState expected, IBlockState next);
        void reserve(int x, int y, int z);
        void effect(int ordinal, String type, int x, int y, int z, IBlockState expected, NBTTagCompound data);
    }

    public static int validateSupports(View source, Plan plan, int ordinal, SupportKind kind,
                                              int[] packedPositions, boolean lushVines) {
        if (source == null || plan == null || kind == null || packedPositions == null || ordinal < 0) {
            throw new IllegalArgumentException("Invalid FFD support validation input");
        }
        ObjectPlan object = plan.compose(ordinal);
        int changed = 0;
        int originX = source.chunkX() << 4, originZ = source.chunkZ() << 4;
        for (int i = 0, count = packedPositions.length; i < count; i++) {
            int packed = packedPositions[i];
            int x = originX + (packed >> 12 & 15);
            int z = originZ + (packed >> 8 & 15);
            int y = FFDHeightHooks.unpackLocalBlockY(packed);
            IBlockState state = source.get(x, y, z);
            IBlockState next = supportState(source, kind, state, x, y, z, lushVines);
            if (next == state) continue;
            Fluid retained = null;
            if (kind != SupportKind.VINE && next.getBlock() != Blocks.AIR && !next.getMaterial().isLiquid()) {
                IBlockState fluid = source.fluidReplacement(x, y, z, state);
                retained = WaterloggedBlockApi.getFluidForBlock(fluid.getBlock());
            }
            object.set(x, y, z, state, next);
            changed++;
            if (retained != null && (retained != FluidRegistry.WATER || !WaterloggedBlockApi.isWaterlogged(next))) {
                NBTTagCompound data = new NBTTagCompound();
                data.setString("Fluid", retained.getName());
                object.effect(plan.nextEffect(), FLUID, x, y, z, next, data);
            } else if (next.getMaterial().isLiquid() || retained != null && next.getBlock() != state.getBlock()) {
                NBTTagCompound data = new NBTTagCompound();
                data.setBoolean("Explicit", false);
                object.effect(plan.nextEffect(), TICK, x, y, z, next, data);
            }
        }
        return changed;
    }

    private static IBlockState supportState(View source, SupportKind kind, IBlockState state,
                                            int x, int y, int z, boolean lushVines) {
        if (kind == SupportKind.VINE) {
            if (!lushVines || state.getBlock() != Blocks.VINE) return state;
            IBlockState next = state;
            BlockPos pos = new BlockPos(x, y, z);
            IBlockState above = source.getBlockState(pos.up());
            for (EnumFacing face : HORIZONTAL) {
                if (state.getValue(BlockVine.getPropertyFor(face))
                        && !MapGenLushCaves.isClassicVineSupport(source, pos.offset(face), face.getOpposite())
                        && !(above.getBlock() == Blocks.VINE
                        && above.getValue(BlockVine.getPropertyFor(face)))) {
                    next = next.withProperty(BlockVine.getPropertyFor(face), false);
                }
            }
            return BlockVine.getNumGrownFaces(next) == 0 ? Blocks.AIR.getDefaultState() : next;
        }
        boolean glow = kind == SupportKind.GLOW_LICHEN;
        if (glow ? !BlockGlowLichen.isGlowLichen(state) : !(state.getBlock() instanceof BlockSculkVein)) return state;
        int oldMask = glow ? BlockGlowLichen.getFaceMask(state) : BlockSculkVein.mask(state);
        BlockPos pos = new BlockPos(x, y, z);
        int validMask = oldMask;
        if (glow) {
            for (EnumFacing face : EnumFacing.VALUES) {
                int bit = BlockGlowLichen.faceBit(face);
                if ((validMask & bit) == 0) continue;
                BlockPos supportPos = pos.offset(face);
                IBlockState support = source.getBlockState(supportPos);
                EnumFacing side = face.getOpposite();
                if (!support.isSideSolid(source, supportPos, side)
                        && support.getBlockFaceShape(source, supportPos, side) != BlockFaceShape.SOLID) validMask &= ~bit;
            }
        } else validMask = BlockSculkVein.supportedMask(source, pos, oldMask);
        if (validMask == 0) return WaterloggedBlockApi.restoredFluidState(source.fluidReplacement(x, y, z, state));
        if (validMask == oldMask) return state;
        return glow ? BlockGlowLichen.stateFor(validMask, BlockGlowLichen.isWaterlogged(state))
                : BlockSculkVein.stateFor(validMask, source.hasFluid(x, y, z));
    }

    public static NBTTagCompound notification(Block block, boolean markTileDirty) {
        NBTTagCompound data = new NBTTagCompound();
        data.setString("Block", Objects.requireNonNull(block.getRegistryName()).toString());
        if (markTileDirty) data.setBoolean("MarkTileDirty", true);
        return data;
    }

    public static void applyNotification(WorldServer world, BlockPos pos, NBTTagCompound payload) {
        if (!world.isCallingFromMinecraftThread()) throw new IllegalStateException("Template notification requires the world thread");
        ResourceLocation id = new ResourceLocation(payload.getString("Block"));
        if (!Block.REGISTRY.containsKey(id)) throw new IllegalArgumentException("Unknown template block " + id);
        Block block = Block.REGISTRY.getObject(id);
        if (payload.getBoolean("Added")) {
            IBlockState state = world.getBlockState(pos);
            if (state.getBlock() == block) block.onBlockAdded(world, pos, state);
            return;
        }
        if (payload.getBoolean("ObserversOnly")) {
            world.updateObservingBlocksAt(pos, block);
            return;
        }
        if (payload.getBoolean("BlockUpdate")) {
            IBlockState state = world.getBlockState(pos);
            if (state.getBlock() == block) world.notifyBlockUpdate(pos, state, state, 2);
            return;
        }
        if (payload.getBoolean("Trial")) TrialTemplatePlacement.notifyPlaced(world, pos, block);
        else world.notifyNeighborsRespectDebug(pos, block, payload.getBoolean("Observers"));
        if (payload.getBoolean("Comparator")) world.updateComparatorOutputLevel(pos, world.getBlockState(pos).getBlock());
        if (payload.getBoolean("MarkTileDirty")) {
            TileEntity tile = world.getTileEntity(pos);
            if (tile != null) tile.markDirty();
        }
    }

    public static void applyTile(World world, BlockPos pos, IBlockState expected, TileEntity tile, NBTTagCompound payload) {
        if (world.isRemote || world instanceof WorldServer && !((WorldServer) world).isCallingFromMinecraftThread()
                || tile.getWorld() != world || !pos.equals(tile.getPos())) {
            throw new IllegalStateException("Mismatched structure tile");
        }
        NBTTagCompound tag = payload.getCompoundTag("Data").copy();
        boolean vanillaTemplate = payload.getBoolean("VanillaTemplate");
        ResourceLocation id = TileEntity.getKey(tile.getClass());
        if (payload.hasKey("TileSteps", 9)) {
            tag = FFDStructureProcessors.applyTileSteps(world, tag, payload.getTagList("TileSteps", 10));
        } else if (!vanillaTemplate && id != null && !id.toString().equals(tag.getString("id"))) {
            tag = FFDStructureBlockStates.tileData(world, expected, tag);
            if (tag == null) throw new IllegalStateException("Unsupported structure tile");
        }
        tag.setInteger("x", pos.getX());
        tag.setInteger("y", pos.getY());
        tag.setInteger("z", pos.getZ());
        tile.readFromNBT(tag);
        if (payload.hasKey("Mirror", 8)) tile.mirror(Mirror.valueOf(payload.getString("Mirror")));
        else if (vanillaTemplate) tile.mirror(Mirror.NONE);
        tile.rotate(Rotation.valueOf(payload.getString("Rotation")));
        tile.markDirty();
    }

    public static NBTTagCompound treasurePayload(int slot, FFDTreasureMaps.Preview preview) {
        if (slot < 0) throw new IllegalArgumentException("Invalid treasure slot");
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("Slot", slot);
        payload.setTag("Preview", preview.save());
        return payload;
    }

    public static NBTTagCompound beesPayload(NBTTagList bees) {
        NBTTagCompound payload = new NBTTagCompound();
        payload.setTag("Bees", bees);
        return payload;
    }

    public static NBTTagCompound beesPayload(int count, long seed) {
        if (count < 0) throw new IllegalArgumentException("Invalid bee count");
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("Count", count);
        payload.setLong("Seed", seed);
        return payload;
    }

    public static NBTTagCompound beesPayload(int[] ticks) {
        NBTTagCompound payload = new NBTTagCompound();
        payload.setIntArray("Ticks", ticks.clone());
        return payload;
    }

    public static NBTTagCompound blockTickPayload(int delay, int priority) {
        if (delay < 0) throw new IllegalArgumentException("Invalid block tick delay");
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("Delay", delay);
        payload.setInteger("Priority", priority);
        return payload;
    }

    @FunctionalInterface
    public interface PositionTest {
        boolean test(int x, int y, int z);
    }
}
