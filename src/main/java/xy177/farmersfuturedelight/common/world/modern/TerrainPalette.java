package xy177.farmersfuturedelight.common.world.modern;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

final class TerrainPalette {
    private TerrainPalette() {}

    static void writeBiomes(DataOutput out, ModernGenerationInput snapshot) throws IOException {
        int radius = snapshot.capturedRadius();
        int width = (radius * 2 + 1) << 4;
        int minX = (snapshot.chunkX - radius) << 4, minZ = (snapshot.chunkZ - radius) << 4;
        Reference2IntOpenHashMap<Biome> palette = new Reference2IntOpenHashMap<>();
        palette.defaultReturnValue(-1);
        int[] cells = new int[width * width];
        for (int z = 0, pos = 0; z < width; z++) for (int x = 0; x < width; x++) {
            Biome biome = snapshot.biomeAt(minX + x, minZ + z);
            int entry = palette.getInt(biome);
            if (entry == -1) {
                entry = palette.size();
                palette.put(biome, entry);
            }
            cells[pos++] = entry;
        }
        int count = palette.size();
        Biome[] biomes = new Biome[count];
        for (ObjectIterator<Reference2IntMap.Entry<Biome>> it = palette.reference2IntEntrySet().fastIterator(); it.hasNext(); ) {
            Reference2IntMap.Entry<Biome> entry = it.next();
            biomes[entry.getIntValue()] = entry.getKey();
        }
        out.writeInt(count);
        for (Biome biome : biomes) {
            int id = Biome.getIdForBiome(biome);
            if (id < 0 || biome.getRegistryName() == null) throw new IOException("Unregistered surface biome");
            out.writeInt(id);
            out.writeUTF(biome.getRegistryName().toString());
        }
        writeCells(out, cells, count);
    }

    static Biome[] readBiomes(DataInput in, int radius) throws IOException {
        int width = (radius * 2 + 1) << 4;
        int count = in.readInt();
        if (count < 1 || count > width * width) throw new IOException("Invalid climate palette size");
        Biome[] palette = new Biome[count];
        for (int i = 0; i < count; i++) {
            int id = in.readInt();
            Biome value = id < 0 ? null : Biome.getBiome(id);
            if (value == null || value.getRegistryName() == null || Biome.getIdForBiome(value) != id
                    || !value.getRegistryName().toString().equals(in.readUTF())) {
                throw new IOException("Surface biome binding changed at ID " + id);
            }
            palette[i] = value;
        }
        Biome[] result = new Biome[width * width];
        if (count == 1) java.util.Arrays.fill(result, palette[0]);
        else {
            int[] cells = new int[result.length];
            readCells(in, cells, count);
            for (int i = 0; i < result.length; i++) result[i] = palette[cells[i]];
        }
        return result;
    }

    private static void writeCells(DataOutput out, int[] cells, int count) throws IOException {
        if (count == 1) return;
        int width = 32 - Integer.numberOfLeadingZeros(count - 1);
        int bits = 0, value = 0;
        for (int cell : cells) {
            value |= cell << bits;
            bits += width;
            while (bits >= 8) {
                out.writeByte(value);
                value >>>= 8;
                bits -= 8;
            }
        }
    }

    private static void readCells(DataInput in, int[] cells, int count) throws IOException {
        int width = 32 - Integer.numberOfLeadingZeros(count - 1);
        int mask = (1 << width) - 1;
        int bits = 0, value = 0;
        for (int i = 0; i < cells.length; i++) {
            while (bits < width) {
                value |= in.readUnsignedByte() << bits;
                bits += 8;
            }
            int cell = value & mask;
            if (cell >= count) throw new IOException("Terrain palette index out of bounds");
            cells[i] = cell;
            value >>>= width;
            bits -= width;
        }
    }

    static final class Writer {
        private final DataOutput out;
        private final Reference2IntOpenHashMap<IBlockState> states = new Reference2IntOpenHashMap<>();

        Writer(DataOutput out) {
            this.out = out;
            states.defaultReturnValue(-1);
        }

        void state(IBlockState state) throws IOException {
            int id = states.getInt(state);
            if (id >= 0) {
                out.writeInt(id);
                return;
            }
            id = states.size();
            states.put(state, id);
            out.writeInt(id);
            Block block = state.getBlock();
            if (block.getRegistryName() == null || Block.REGISTRY.getObject(block.getRegistryName()) != block) {
                throw new IOException("Unregistered terrain block");
            }
            CompressedStreamTools.write(NBTUtil.writeBlockState(new NBTTagCompound(), state), out);
        }

        void sections(ModernGenerationBridge.Terrain terrain) throws IOException {
            ExtendedBlockStorage[] sections = terrain.sections();
            int[] cells = new int[4096];
            IBlockState[] entries = new IBlockState[4096];
            Reference2IntOpenHashMap<IBlockState> local = new Reference2IntOpenHashMap<>();
            local.defaultReturnValue(-1);
            for (int i = 0; i < sections.length; i++) {
                terrain.input.kernel.check();
                ExtendedBlockStorage section = sections[i];
                if (section == null) {
                    out.writeShort(0);
                    continue;
                }
                if (section.getYLocation() != terrain.minY() + (i << 4)
                        || terrain.hasSkyLight() != (section.getSkyLight() != null)) {
                    throw new IOException("Changed section layout at " + i);
                }
                local.clear();
                int count = 0;
                for (int pos = 0; pos < 4096; pos++) {
                    IBlockState value = section.get(pos & 15, pos >> 8, pos >> 4 & 15);
                    int id = local.getInt(value);
                    if (id == -1) {
                        id = count++;
                        local.put(value, id);
                        entries[id] = value;
                    }
                    cells[pos] = id;
                }
                out.writeShort(count);
                for (int index = 0; index < count; index++) state(entries[index]);
                writeCells(out, cells, count);
                writeLight(section.getBlockLight());
                if (terrain.hasSkyLight()) writeLight(section.getSkyLight());
            }
        }

        private void writeLight(NibbleArray light) throws IOException {
            byte[] data = light.getData();
            if (data.length != 2048) throw new IOException("Invalid light array length");
            for (byte value : data) {
                if (value != 0) {
                    out.writeByte(1);
                    out.write(data);
                    return;
                }
            }
            out.writeByte(0);
        }
    }

    static final class Reader {
        private final DataInput in;
        private final NBTSizeTracker size;
        private final ObjectArrayList<IBlockState> states = new ObjectArrayList<>();

        Reader(DataInput in, NBTSizeTracker size) {
            this.in = in;
            this.size = size;
        }

        IBlockState state() throws IOException {
            int id = in.readInt();
            int count = states.size();
            if (id < 0 || id > count) throw new IOException("Unknown terrain state");
            if (id < count) return states.get(id);
            NBTTagCompound tag = CompressedStreamTools.read(in, size);
            IBlockState value = NBTUtil.readBlockState(tag);
            if (!tag.equals(NBTUtil.writeBlockState(new NBTTagCompound(), value))) {
                throw new IOException("Missing or changed block state " + tag.getString("Name"));
            }
            states.add(value);
            return value;
        }

        ExtendedBlockStorage[] sections(ModernGenerationBridge.Kernel kernel, int minY, int maxY) throws IOException {
            ExtendedBlockStorage[] result = new ExtendedBlockStorage[(maxY - minY + 15) >> 4];
            int[] cells = new int[4096];
            IBlockState[] palette = new IBlockState[4096];
            for (int i = 0; i < result.length; i++) {
                kernel.check();
                int count = in.readUnsignedShort();
                if (count == 0) continue;
                if (count > 4096) throw new IOException("Invalid section palette size");
                for (int index = 0; index < count; index++) palette[index] = state();
                ExtendedBlockStorage section = new ExtendedBlockStorage(minY + (i << 4), kernel.sky);
                if (count > 1) readCells(in, cells, count);
                for (int pos = 0; pos < 4096; pos++) {
                    IBlockState value = palette[count == 1 ? 0 : cells[pos]];
                    if (value != Blocks.AIR.getDefaultState()) section.set(pos & 15, pos >> 8, pos >> 4 & 15, value);
                }
                readLight(section.getBlockLight());
                if (kernel.sky) readLight(section.getSkyLight());
                result[i] = section;
            }
            return result;
        }

        private void readLight(NibbleArray light) throws IOException {
            int flag = in.readUnsignedByte();
            if (flag == 1) in.readFully(light.getData());
            else if (flag != 0) throw new IOException("Invalid light array marker");
        }
    }
}
