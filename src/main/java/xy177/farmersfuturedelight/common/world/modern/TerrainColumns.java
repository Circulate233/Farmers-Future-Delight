package xy177.farmersfuturedelight.common.world.modern;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import xy177.farmersfuturedelight.api.IWaterloggableBlock;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Height;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Terrain;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.BitSet;

final class TerrainColumns {
    private final Terrain terrain;
    private final int[] values = new int[8 * 256];
    private final BitSet invalid = new BitSet(256);
    final BitSet dirty = new BitSet(256);
    int faces;

    TerrainColumns(Terrain terrain) {
        this.terrain = terrain;
        for (int column = 0; column < 256; column++) {
            scan(column);
            values[column] = values[512 + column];
            values[256 + column] = values[768 + column];
        }
    }

    TerrainColumns(Terrain terrain, DataInput in) throws IOException {
        this.terrain = terrain;
        int min = terrain.minY(), max = terrain.maxYExclusive();
        for (int i = 0; i < values.length; i++) {
            int height = in.readShort();
            if (i >= 1536 && height == Short.MIN_VALUE) height = Integer.MIN_VALUE;
            else if (height < min || height > max || i >= 1536 && height == max) {
                throw new IOException("Invalid terrain column height");
            }
            values[i] = height;
        }
        for (int i = 0; i < 256; i++) {
            int base = values[1536 + i], top = values[1792 + i];
            if (base > top || base == Integer.MIN_VALUE && top != Integer.MIN_VALUE) {
                throw new IOException("Invalid water column");
            }
        }
        invalid.or(ModernTerrainCheckpoint.readBits(in, 256));
        dirty.or(ModernTerrainCheckpoint.readBits(in, 256));
        faces = in.readUnsignedByte();
        if (faces >= 64) throw new IOException("Invalid terrain face mask");
        for (int i = invalid.nextSetBit(0); i >= 0; i = invalid.nextSetBit(i + 1)) {
            if (!dirty.get(i)) throw new IOException("Untracked terrain column");
        }
    }

    void writeFrozen(DataOutput out) throws IOException {
        for (int value : values) out.writeShort(value == Integer.MIN_VALUE ? Short.MIN_VALUE : value);
        ModernTerrainCheckpoint.writeBits(out, invalid);
        ModernTerrainCheckpoint.writeBits(out, dirty);
        out.writeByte(faces);
    }

    void changed(int x, int y, int z) {
        int column = z << 4 | x;
        dirty.set(column);
        invalid.set(column);
        if (x == 0) faces |= 1 << EnumFacing.WEST.getIndex();
        if (x == 15) faces |= 1 << EnumFacing.EAST.getIndex();
        if (z == 0) faces |= 1 << EnumFacing.NORTH.getIndex();
        if (z == 15) faces |= 1 << EnumFacing.SOUTH.getIndex();
        if (y == terrain.minY()) faces |= 1 << EnumFacing.DOWN.getIndex();
        if (y == terrain.maxYExclusive() - 1) faces |= 1 << EnumFacing.UP.getIndex();
    }

    private int index(int x, int z, int kind) {
        if ((x | z) >>> 4 != 0) throw new IndexOutOfBoundsException("Column " + x + "," + z);
        int column = z << 4 | x;
        if (kind >= 2 && invalid.get(column)) scan(column);
        return (kind << 8) + column;
    }

    int height(Height kind, int x, int z) { return values[index(x, z, kind.ordinal())]; }
    int waterBaseY(int x, int z) { return values[index(x, z, 6)]; }
    int waterTopY(int x, int z) { return values[index(x, z, 7)]; }

    void finish() {
        for (int i = invalid.nextSetBit(0); i >= 0; i = invalid.nextSetBit(i + 1)) scan(i);
    }

    private void scan(int column) {
        int x = column & 15, z = column >>> 4;
        int min = terrain.minY();
        int surface = min, floor = min, motion = min, noLeaves = min;
        int waterBase = Integer.MIN_VALUE, waterTop = Integer.MIN_VALUE;
        ExtendedBlockStorage[] sections = terrain.sections();
        outer:
        for (int i = sections.length - 1; i >= 0; i--) {
            ExtendedBlockStorage section = sections[i];
            if (section == null || section.isEmpty()) {
                waterBase = waterTop = Integer.MIN_VALUE;
                continue;
            }
            int low = min + (i << 4);
            for (int y = Math.min(low + 15, terrain.maxYExclusive() - 1); y >= low; y--) {
                IBlockState state = section.get(x, y & 15, z);
                Material material = state.getMaterial();
                if (material == Material.AIR) {
                    waterBase = waterTop = Integer.MIN_VALUE;
                    continue;
                }
                if (surface == min) surface = y + 1;
                boolean solid = material.blocksMovement();
                boolean fluid = !solid && (material.isLiquid() || state.getBlock() instanceof IWaterloggableBlock
                        && ((IWaterloggableBlock) state.getBlock()).isWaterloggedState(state)
                        || terrain.storedFluid(x, y, z) != null);
                if (solid && floor == min) floor = y + 1;
                if (solid || fluid) {
                    if (motion == min) motion = y + 1;
                    if (noLeaves == min && material != Material.LEAVES) noLeaves = y + 1;
                }
                if (solid && material != Material.LEAVES) break outer;
                if ((state.getBlock() == Blocks.WATER || state.getBlock() == Blocks.FLOWING_WATER)
                        && state.getValue(BlockLiquid.LEVEL) == 0) {
                    if (waterBase == Integer.MIN_VALUE) waterTop = y;
                    waterBase = y;
                } else {
                    waterBase = waterTop = Integer.MIN_VALUE;
                }
            }
        }
        values[512 + column] = surface;
        values[768 + column] = floor;
        values[1024 + column] = motion;
        values[1280 + column] = noLeaves;
        values[1536 + column] = waterBase;
        values[1792 + column] = waterTop;
        invalid.clear(column);
    }
}
