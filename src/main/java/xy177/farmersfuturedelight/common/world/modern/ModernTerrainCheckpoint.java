package xy177.farmersfuturedelight.common.world.modern;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import xy177.farmersfuturedelight.common.world.FFDGeneratedBlockEntities;
import xy177.farmersfuturedelight.common.world.FFDGeneratedFluidTicks;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiome;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeData;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeSampler;
import xy177.farmersfuturedelight.common.world.deep.DeepCaves;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Climate;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Input;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Kernel;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.ResumeInput;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Terrain;
import xy177.farmersfuturedelight.common.world.modern.ModernTerrainPipeline.DecorationTerrain;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernSurfaceRules;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;
import xy177.farmersfuturedelight.common.worldgen.FFDStructureBeard;
import xy177.farmersfuturedelight.common.worldgen.WorldGenModernCarvers;
import xy177.farmersfuturedelight.common.worldgen.WorldGenModernOres;
import xy177.farmersfuturedelight.core.FFDHeightHooks;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.util.BitSet;
import java.util.concurrent.CancellationException;

final class ModernTerrainCheckpoint {
    private static final int VERSION = 1;
    private static final int CLIMATE = 1, TERRAIN = 2;
    private static final int MIN_Y = FFDModernWorldgenData.MIN_Y;
    private static final int MAX_Y = MIN_Y + FFDModernWorldgenData.HEIGHT;
    private static final int LOCAL_MASK = (1 << 20) - 1;

    private ModernTerrainCheckpoint() {}

    private static int maxY(Kernel kernel) {
        return kernel.deep ? ModernProtoChunk.DEEP_CAVES_TOP + 1 : MAX_Y;
    }

    private static int flags(Kernel kernel) {
        return (kernel.extended ? 1 : 0) | (kernel.deep ? 2 : 0) | (kernel.sky ? 4 : 0) | (kernel.mapFeatures ? 8 : 0);
    }

    private static byte[] beard(FFDStructureBeard confirmed) {
        MessageDigest digest = ModernGenerationRules.digest();
        confirmed.updateFingerprint(digest);
        return digest.digest();
    }

    private static final class Writer extends DataOutputStream {
        Writer(int type, Kernel kernel, int x, int z) throws IOException {
            super(new ByteArrayOutputStream(type == TERRAIN ? 98304 : 4096));
            writeInt(VERSION);
            writeByte(type);
            writeLong(kernel.seed);
            writeInt(kernel.dimension);
            writeInt(x);
            writeInt(z);
            writeByte(flags(kernel));
            writeInt(kernel.seaLevel);
            writeInt(MIN_Y);
            writeInt(maxY(kernel));
            writeInt(kernel.deep ? DeepCaves.OFFSET : 0);
            write(kernel.rules);
        }

        NBTTagCompound finish() {
            byte[] data = ((ByteArrayOutputStream) out).toByteArray();
            NBTTagCompound result = new NBTTagCompound();
            result.setInteger("Version", VERSION);
            result.setByteArray("Data", data);
            result.setByteArray("Digest", ModernGenerationRules.digest().digest(data));
            return result;
        }
    }

    private static final class Reader extends DataInputStream {
        final NBTSizeTracker budget;

        Reader(int type, Kernel kernel, int x, int z, NBTTagCompound tag) throws IOException {
            super(new ByteArrayInputStream(payload(tag)));
            budget = new NBTSizeTracker(Math.max(2097152L, available() * 32L));
            if (readInt() != VERSION || readUnsignedByte() != type || readLong() != kernel.seed
                    || readInt() != kernel.dimension || readInt() != x || readInt() != z
                    || readUnsignedByte() != flags(kernel) || readInt() != kernel.seaLevel
                    || readInt() != MIN_Y || readInt() != maxY(kernel) || readInt() != (kernel.deep ? DeepCaves.OFFSET : 0)) {
                throw new IOException("Foreign FFD generation page");
            }
            requireDigest(kernel.rules, "Changed FFD generation rules");
        }

        private static byte[] payload(NBTTagCompound tag) throws IOException {
            if (tag == null || !tag.hasKey("Version", 3) || tag.getInteger("Version") != VERSION
                    || !tag.hasKey("Data", 7) || !tag.hasKey("Digest", 7)) {
                throw new IOException("Unsupported FFD page format");
            }
            byte[] data = tag.getByteArray("Data");
            if (!MessageDigest.isEqual(ModernGenerationRules.digest().digest(data), tag.getByteArray("Digest"))) {
                throw new IOException("Damaged FFD generation page");
            }
            return data;
        }

        void requireDigest(byte[] expected, String message) throws IOException {
            byte[] actual = new byte[expected.length];
            readFully(actual);
            if (!MessageDigest.isEqual(expected, actual)) throw new IOException(message);
        }

        int count(int bytesPerEntry, int maximum) throws IOException {
            int count = readInt();
            if (count < 0 || count > maximum || count > available() / bytesPerEntry) {
                throw new IOException("Invalid terrain record count");
            }
            return count;
        }

        boolean flag() throws IOException {
            int flag = readUnsignedByte();
            if (flag > 1) throw new IOException("Invalid terrain record flag");
            return flag != 0;
        }

        void finish() throws IOException {
            if (available() != 0) throw new IOException("Unexpected trailing terrain data");
        }
    }

    static NBTTagCompound writeClimate(Climate climate, FFDVerticalBiomeData initial) {
        try {
            Writer out = new Writer(CLIMATE, climate.kernel, climate.chunkX(), climate.chunkZ());
            writeSnapshot(out, climate.snapshot);
            CompressedStreamTools.write(initial.toNBT(), out);
            return out.finish();
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot save FFD climate", failure);
        }
    }

    static Climate readClimate(Kernel kernel, int x, int z, NBTTagCompound tag) {
        try {
            Reader in = new Reader(CLIMATE, kernel, x, z, tag);
            ModernGenerationInput snapshot = readSnapshot(in, kernel, x, z, kernel.climateRadius, FFDStructureBeard.EMPTY);
            FFDVerticalBiomeData initial = readVertical(in, true);
            in.finish();
            return new Climate(kernel, snapshot, initial);
        } catch (CancellationException expired) {
            throw expired;
        } catch (IOException | RuntimeException failure) {
            throw new IllegalArgumentException("Invalid FFD climate for " + x + "," + z, failure);
        }
    }

    private static void writeSnapshot(DataOutput out, ModernGenerationInput input) throws IOException {
        out.writeByte(input.capturedRadius());
        TerrainPalette.writeBiomes(out, input);
        if (input.surface != null) {
            input.surface.writeFrozen(out);
            input.surfaceOres.writeFrozen(out);
        }
    }

    private static ModernGenerationInput readSnapshot(Reader in, Kernel kernel, int x, int z, int radius,
                                                       FFDStructureBeard confirmed) throws IOException {
        if (in.readUnsignedByte() != radius) throw new IOException("Changed biome capture radius");
        Biome[] biomes = TerrainPalette.readBiomes(in, radius);
        if (kernel.deep) {
            for (Biome biome : biomes) if (biome != Biomes.PLAINS) throw new IOException("Invalid deep biome");
            return new ModernGenerationInput(x, z, Biomes.PLAINS, confirmed, kernel.mapFeatures);
        }
        FFDModernSurfaceRules.SurfaceInput surface = kernel.extended
                ? FFDModernSurfaceRules.SurfaceInput.readFrozen(in, x, z) : null;
        WorldGenModernOres.SurfacePlan ores = kernel.extended
                ? WorldGenModernOres.SurfacePlan.readFrozen(in, kernel.seed, x, z) : null;
        return new ModernGenerationInput(x, z, radius, kernel.mapFeatures, biomes, surface, ores, kernel.seaLevel);
    }

    private static FFDVerticalBiomeData readVertical(Reader in, boolean initial) throws IOException {
        NBTTagCompound data = CompressedStreamTools.read(in, in.budget);
        if (!data.hasKey("Palette", 9) || !data.hasKey("CaveGeneration", 3)
                || data.getInteger("CaveGeneration") != FFDVerticalBiomeSampler.CURRENT_CAVE_GENERATION
                || initial && (data.hasKey("Overrides") || data.hasKey("TrialCaveVinesPending") || data.hasKey("ZoomSeed"))) {
            throw new IOException("Invalid vertical climate");
        }
        NBTTagList names = data.getTagList("Palette", 8);
        for (int i = 0, count = names.tagCount(); i < count; i++) {
            String name = names.getStringTagAt(i);
            if (!name.isEmpty() && FFDVerticalBiome.byRegistryName(new ResourceLocation(name)) == FFDVerticalBiome.NONE) {
                throw new IOException("Unknown vertical biome " + name);
            }
        }
        NBTTagCompound overrides = data.getCompoundTag("Overrides");
        int lower = (MIN_Y >> 2) * 16;
        for (String name : overrides.getKeySet()) {
            ResourceLocation id = new ResourceLocation(name);
            if (FFDVerticalBiome.byRegistryName(id) == FFDVerticalBiome.NONE && !ForgeRegistries.BIOMES.containsKey(id)) {
                throw new IOException("Unknown override biome " + name);
            }
            for (int index : overrides.getIntArray(name)) {
                if (index < lower || index >= lower + FFDVerticalBiomeData.ENTRY_COUNT) {
                    throw new IOException("Out-of-range vertical biome override");
                }
            }
        }
        FFDVerticalBiomeData vertical = FFDVerticalBiomeData.fromNBT(data);
        if (!data.equals(vertical.toNBT())) throw new IOException("Lossy vertical biome record");
        return vertical;
    }

    static NBTTagCompound writeTerrain(Terrain terrain, int applied, Int2ObjectLinkedOpenHashMap<IBlockState> stored) {
        try {
            Input input = terrain.input;
            ModernProtoChunk proto = terrain.proto;
            DecorationTerrain decoration = proto.decorationTerrain;
            Writer out = new Writer(TERRAIN, input.kernel, input.chunkX, input.chunkZ);
            out.write(beard(input.confirmed));
            out.writeByte(terrain.completedLayers());
            out.writeByte(applied);
            writeSnapshot(out, input.snapshot);
            NBTTagCompound initial = terrain.initial.toNBT(), current = terrain.verticalBiomes().toNBT();
            CompressedStreamTools.write(initial, out);
            boolean changed = !initial.equals(current);
            out.writeBoolean(changed);
            if (changed) CompressedStreamTools.write(current, out);
            proto.noise.writeFrozen(out);
            writeHeights(out, proto.surfaceHeights());
            writeHeights(out, decoration.oceanFloorY);
            writeBits(out, terrain.carved);
            TerrainPalette.Writer palette = new TerrainPalette.Writer(out);
            palette.sections(terrain);
            IntArrayList ticks = proto.fluidUpdates();
            int[] positions = ticks.elements();
            int count = ticks.size();
            out.writeInt(count);
            for (int i = 0; i < count; i++) out.writeInt(positions[i]);
            IntSet support = (IntSet) decoration.generatedGlowLichen;
            out.writeInt(support.size());
            for (IntIterator it = support.iterator(); it.hasNext(); ) out.writeInt(it.nextInt());
            long[] overlay = decoration.decorationOverlay.keySet().toLongArray();
            LongArrays.quickSort(overlay);
            out.writeInt(overlay.length);
            for (long key : overlay) {
                out.writeLong(key);
                palette.state(decoration.decorationOverlay.get(key));
            }
            out.writeInt(stored == null ? 0 : stored.size());
            if (stored != null) {
                ObjectIterator<Int2ObjectMap.Entry<IBlockState>> it = stored.int2ObjectEntrySet().fastIterator();
                while (it.hasNext()) {
                    Int2ObjectMap.Entry<IBlockState> entry = it.next();
                    out.writeInt(entry.getIntKey());
                    palette.state(entry.getValue());
                }
            }
            proto.blockEntities().visit((x, y, z, state, data) -> {
                try {
                    if (x >> 4 != input.chunkX || z >> 4 != input.chunkZ || y < MIN_Y || y >= terrain.maxYExclusive()) {
                        throw new IOException("Foreign terrain block entity");
                    }
                    out.writeBoolean(true);
                    out.writeInt(FFDHeightHooks.packLocalBlockChange(x, y, z));
                    palette.state(state);
                    CompressedStreamTools.write(data, out);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
            out.writeBoolean(false);
            terrain.columns.writeFrozen(out);
            return out.finish();
        } catch (IOException | UncheckedIOException failure) {
            throw new IllegalStateException("Cannot save FFD terrain", failure);
        }
    }

    static Terrain readTerrain(ResumeInput binding, NBTTagCompound tag) {
        Kernel kernel = binding.kernel;
        int x = binding.chunkX, z = binding.chunkZ;
        try {
            Reader in = new Reader(TERRAIN, kernel, x, z, tag);
            in.requireDigest(beard(binding.confirmed), "Changed structure outline");
            int next = in.readUnsignedByte(), applied = in.readUnsignedByte();
            if (next > ModernGenerationBridge.LAYERS || applied >>> next != 0) throw new IOException("Invalid layer cursor");
            int radius = kernel.deep || kernel.extended ? 0 : kernel.radius;
            ModernGenerationInput snapshot = readSnapshot(in, kernel, x, z, radius, binding.confirmed);
            Input input = new Input(binding, snapshot, null);
            FFDVerticalBiomeData initial = readVertical(in, true);
            FFDVerticalBiomeData current = in.flag() ? readVertical(in, false) : initial.copy();
            ModernNoiseChunk noise = new ModernNoiseChunk(x, z, in);
            int top = maxY(kernel);
            int[] surfaces = readHeights(in, top), oceanFloor = readHeights(in, MAX_Y);
            BitSet carved = readBits(in, WorldGenModernCarvers.maskIndex(0, top, 0));
            TerrainPalette.Reader palette = new TerrainPalette.Reader(in, in.budget);
            ExtendedBlockStorage[] sections = palette.sections(kernel, MIN_Y, top);
            int[] ticks = new int[in.count(4, Integer.MAX_VALUE)];
            for (int i = 0; i < ticks.length; i++) {
                int key = in.readInt();
                checkLocal(key & ~FFDGeneratedFluidTicks.EXPLICIT, MAX_Y);
                ticks[i] = key;
            }
            ModernProtoChunk proto = new ModernProtoChunk(kernel.minimum, kernel.maximum, noise, binding.confirmed,
                    sections, surfaces, IntArrayList.wrap(ticks));
            int volume = (top - MIN_Y) << 8;
            int candidates = in.count(4, FFDModernWorldgenData.HEIGHT << 8);
            IntLinkedOpenHashSet support = new IntLinkedOpenHashSet(candidates);
            for (int i = 0; i < candidates; i++) {
                int key = in.readInt();
                checkLocal(key, MAX_Y);
                if (!support.add(key)) throw new IOException("Duplicate lichen position");
            }
            int neighbors = in.count(12, Integer.MAX_VALUE);
            Long2ObjectOpenHashMap<IBlockState> overlay = new Long2ObjectOpenHashMap<>(neighbors);
            for (int i = 0; i < neighbors; i++) {
                long key = in.readLong();
                int blockX = (int) (key >> 38), blockY = (int) (key << 52 >> 52), blockZ = (int) (key << 26 >> 38);
                if (blockY < MIN_Y || blockY >= MAX_Y || blockX >> 4 == x && blockZ >> 4 == z
                        || overlay.put(key, palette.state()) != null) {
                    throw new IOException("Invalid neighbor decoration");
                }
            }
            proto.decorationTerrain = new DecorationTerrain(snapshot, current, oceanFloor, support, overlay, null);
            int fluids = in.count(8, volume);
            Int2ObjectLinkedOpenHashMap<IBlockState> stored = fluids == 0 ? null : new Int2ObjectLinkedOpenHashMap<>(fluids);
            for (int i = 0; i < fluids; i++) {
                int key = in.readInt();
                IBlockState host = host(sections, key, top), fluid = palette.state();
                if (!Terrain.canStore(host, fluid) || stored.put(key, fluid) != null) {
                    throw new IOException("Invalid stored terrain fluid");
                }
            }
            IntOpenHashSet entities = null;
            while (in.flag()) {
                if (entities == null) entities = new IntOpenHashSet();
                int key = in.readInt();
                IBlockState host = host(sections, key, top), expected = palette.state();
                if (!entities.add(key) || host.getBlock() != expected.getBlock() || !FFDGeneratedBlockEntities.hasTileEntity(host)
                        || !proto.blockEntities().stage((x << 4) + (key >> 12 & 15), FFDHeightHooks.unpackLocalBlockY(key),
                                (z << 4) + (key >> 8 & 15), expected, CompressedStreamTools.read(in, in.budget))) {
                    throw new IOException("Invalid terrain block entity");
                }
            }
            Terrain result = new Terrain(input, proto, carved, initial, next, applied, stored, in);
            in.finish();
            return result;
        } catch (CancellationException expired) {
            throw expired;
        } catch (IOException | RuntimeException failure) {
            throw new IllegalArgumentException("Invalid FFD terrain for " + x + "," + z, failure);
        }
    }

    private static void checkLocal(int key, int top) throws IOException {
        int y = FFDHeightHooks.unpackLocalBlockY(key);
        if ((key & ~LOCAL_MASK) != 0 || y < MIN_Y || y >= top) throw new IOException("Invalid terrain position");
    }

    private static IBlockState host(ExtendedBlockStorage[] sections, int key, int top) throws IOException {
        checkLocal(key, top);
        int y = FFDHeightHooks.unpackLocalBlockY(key);
        ExtendedBlockStorage section = sections[(y - MIN_Y) >> 4];
        return section == null ? Blocks.AIR.getDefaultState() : section.get(key >> 12 & 15, y & 15, key >> 8 & 15);
    }

    private static void writeHeights(DataOutput out, int[] heights) throws IOException {
        for (int y : heights) out.writeShort(y);
    }

    private static int[] readHeights(DataInput in, int top) throws IOException {
        int[] heights = new int[256];
        for (int i = 0; i < heights.length; i++) {
            int y = in.readShort();
            if (y < MIN_Y - 1 || y >= top) throw new IOException("Invalid native surface height");
            heights[i] = y;
        }
        return heights;
    }

    static void writeBits(DataOutput out, BitSet bits) throws IOException {
        byte[] bytes = bits.toByteArray();
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    static BitSet readBits(DataInput in, int limit) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > (limit + 7) / 8) throw new IOException("Invalid terrain mask size");
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        BitSet bits = BitSet.valueOf(bytes);
        if (bits.length() > limit) throw new IOException("Invalid terrain mask index");
        return bits;
    }
}
