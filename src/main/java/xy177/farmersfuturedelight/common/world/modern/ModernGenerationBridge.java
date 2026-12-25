package xy177.farmersfuturedelight.common.world.modern;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraft.world.gen.IChunkGenerator;
import net.minecraftforge.fluids.IFluidBlock;
import xy177.farmersfuturedelight.api.WaterloggedBlockApi;
import xy177.farmersfuturedelight.api.biome.VerticalBiomeRegistry;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.block.WaterloggedPlantFluid;
import xy177.farmersfuturedelight.common.fluid.FFDStoredFluidStates;
import xy177.farmersfuturedelight.common.world.ChunkGeneratorExtended;
import xy177.farmersfuturedelight.common.world.biome.FFDChunkBiomes;
import xy177.farmersfuturedelight.common.world.biome.FFDModernBiomeProvider;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeManager;
import xy177.farmersfuturedelight.common.worldgen.FFDStructurePlans;
import xy177.farmersfuturedelight.common.world.FFDGeneratedBlockEntities;
import xy177.farmersfuturedelight.common.world.FFDGeneratedFluidTicks;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiome;
import xy177.farmersfuturedelight.common.world.biome.FFDVerticalBiomeData;
import xy177.farmersfuturedelight.common.world.deep.DeepCaves;
import xy177.farmersfuturedelight.common.world.terrain.FFDBiomeTerrainBridge;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernSurfaceRules;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;
import xy177.farmersfuturedelight.common.worldgen.FFDModernStoneProvider;
import xy177.farmersfuturedelight.common.worldgen.FFDStructureBeard;
import xy177.farmersfuturedelight.common.worldgen.WorldGenModernCarvers;
import xy177.farmersfuturedelight.common.worldgen.WorldGenModernOres;
import xy177.farmersfuturedelight.core.FFDHeightHooks;

import java.io.DataInput;
import java.io.IOException;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Objects;
import java.util.concurrent.CancellationException;

public final class ModernGenerationBridge implements AutoCloseable {
    public interface Source extends ModernGenerationLifecycle.ScheduledGenerator { }

    public static final class ExtendedSource {
        private final World owner;
        private final long seed;
        private final FFDModernStoneProvider stones;
        private final FFDBiomeTerrainBridge climate;
        private final FFDModernSurfaceRules surface;
        private final WorldGenModernOres ores;
        private volatile ModernGenerationBridge active;
        private boolean started;

        public ExtendedSource(World owner, long seed, FFDModernStoneProvider stones, FFDBiomeTerrainBridge climate,
                              FFDModernSurfaceRules surface, WorldGenModernOres ores) {
            this.owner = owner;
            this.seed = seed;
            this.stones = stones;
            this.climate = climate;
            this.surface = surface;
            this.ores = ores;
        }

        public void beginStandalone() {
            if (active != null) throw new IllegalStateException("Extended terrain belongs to the external provider");
            started = true;
        }

        private ModernGenerationBridge open(World world, IChunkGenerator generator) {
            if (owner != world || seed != world.getSeed()) throw new IllegalArgumentException("Foreign extended generator");
            if (started || active != null) throw new IllegalStateException("Extended terrain generation has already started");
            ModernGenerationBridge result = new ModernGenerationBridge(world, seed, world.provider.hasSkyLight(),
                    false, stones, this);
            result.generator = generator;
            active = result;
            return result;
        }
    }

    @FunctionalInterface
    public interface ChangeListener {
        void changed(int localX, int logicalY, int localZ, IBlockState before, IBlockState after);
    }

    @FunctionalInterface
    public interface Protection {
        boolean protectedAt(int localX, int logicalY, int localZ);
    }

    public enum Layer { ROCK, ORE, UNDER, WATER, COVER }
    public enum Height {
        WORLD_SURFACE_WG, OCEAN_FLOOR_WG, WORLD_SURFACE, OCEAN_FLOOR, MOTION_BLOCKING, MOTION_BLOCKING_NO_LEAVES
    }

    static final int LAYERS = Layer.values().length;
    private final Thread owner = Thread.currentThread();
    private final World world;
    private final BiomeProvider provider;
    private final int seaLevel;
    private final boolean mapFeatures;
    private final ExtendedSource extended;
    private final Kernel kernel;
    private IChunkGenerator generator;
    private FFDStructurePlans plans;

    ModernGenerationBridge(World world, long seed, boolean sky, boolean deep, FFDModernStoneProvider stones) {
        this(world, seed, sky, deep, stones, null);
    }

    private ModernGenerationBridge(World world, long seed, boolean sky, boolean deep, FFDModernStoneProvider stones,
                                   ExtendedSource extended) {
        this.world = world;
        this.extended = extended;
        provider = world.getBiomeProvider();
        seaLevel = world.getSeaLevel();
        mapFeatures = world.getWorldInfo().isMapFeaturesEnabled();
        synchronized (FFDConfig.class) {
            boolean stableSurface = provider instanceof FFDModernBiomeProvider
                    && ((FFDModernBiomeProvider) provider).resolver().hasStableTies();
            kernel = new Kernel(seed, sky, deep, stones, extended != null, world.provider.getDimension(),
                    seaLevel, mapFeatures, stableSurface);
        }
    }

    public static boolean supports(IChunkGenerator generator) {
        return generator instanceof ChunkGeneratorExtended || generator instanceof Source;
    }

    public static ModernGenerationBridge open(World world, IChunkGenerator generator) {
        if (!supports(generator) || world.isRemote) throw new IllegalArgumentException("Expected an FFD server generator");
        if (world instanceof WorldServer) {
            WorldServer server = (WorldServer) world;
            if (!server.isCallingFromMinecraftThread()) throw new IllegalStateException("Opening generation off owner");
            ChunkProviderServer provider = server.getChunkProvider();
            if (provider != null && provider.chunkGenerator != generator) {
                throw new IllegalArgumentException("Generator is not installed in this world");
            }
        }
        if (generator instanceof ChunkGeneratorExtended) {
            return ((ChunkGeneratorExtended) generator).generationSource().open(world, generator);
        }
        ModernGenerationBridge bridge = ((Source) generator).generationScheduler().handOff(world);
        bridge.generator = generator;
        return bridge;
    }

    public static boolean managed(World world) {
        return world instanceof WorldServer && managed(((WorldServer) world).getChunkProvider());
    }

    static boolean managed(ChunkProviderServer provider) {
        if (provider == null) return false;
        if (provider.chunkGenerator instanceof ChunkGeneratorExtended) {
            return ((ChunkGeneratorExtended) provider.chunkGenerator).generationSource().active != null;
        }
        return provider.chunkGenerator instanceof Source
                && ((Source) provider.chunkGenerator).generationScheduler().externallyManaged();
    }

    static boolean unload(World world) {
        if (!managed(world)) return false;
        IChunkGenerator generator = ((WorldServer) world).getChunkProvider().chunkGenerator;
        if (generator instanceof ChunkGeneratorExtended) {
            ((ChunkGeneratorExtended) generator).generationSource().active.close();
        } else ((Source) generator).generationScheduler().bridge().close();
        return true;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Generation inputs require the world thread");
    }

    private boolean current() {
        if (world instanceof WorldServer) {
            ChunkProviderServer chunks = ((WorldServer) world).getChunkProvider();
            if (chunks == null || chunks.chunkGenerator != generator) return false;
        }
        return kernel.current() && world.getSeed() == kernel.seed && world.getBiomeProvider() == provider
                && world.getSeaLevel() == seaLevel && mapFeatures == world.getWorldInfo().isMapFeaturesEnabled()
                && world.provider.getDimension() == kernel.dimension && world.provider.hasSkyLight() == kernel.sky;
    }

    private void checkCurrent() {
        checkOwner();
        if (!current()) throw new IllegalStateException("Stale FFD generation binding");
    }

    public FFDStructurePlans structurePlans() {
        checkCurrent();
        if (plans == null) {
            try (FFDHeightHooks.WorldgenHeightScope ignored = FFDHeightHooks.enterExtendedWorldgenHeight()) {
                FFDStructurePlans layout = new FFDStructurePlans(world, generator, kernel.deep, this::checkCurrent);
                checkCurrent();
                plans = layout;
            }
        }
        return plans;
    }

    public FFDStructureBeard structures(int chunkX, int chunkZ) {
        checkCurrent();
        checkCoordinate(chunkX, chunkZ);
        if (!mapFeatures) return FFDStructureBeard.EMPTY;
        FFDStructurePlans layout = structurePlans();
        return layout.plan(chunkX, chunkZ, layout::start).beard();
    }

    public ResumeInput captureResume(int chunkX, int chunkZ, long attempt, FFDStructureBeard confirmed) {
        checkCurrent();
        checkCoordinate(chunkX, chunkZ);
        if (!confirmed.targets(chunkX, chunkZ) || !mapFeatures && !confirmed.isEmpty()) {
            throw new IllegalArgumentException("Invalid structure outline for " + chunkX + "," + chunkZ);
        }
        return new ResumeInput(kernel, chunkX, chunkZ, attempt, confirmed);
    }

    private ModernGenerationInput snapshot(int chunkX, int chunkZ, int radius, FFDStructureBeard confirmed) {
        return kernel.deep
                ? new ModernGenerationInput(chunkX, chunkZ, Biomes.PLAINS, confirmed, mapFeatures)
                : extended == null
                        ? ModernGenerationInput.capture(chunkX, chunkZ, radius, provider, mapFeatures, seaLevel)
                        : ModernGenerationInput.captureExtended(chunkX, chunkZ, provider, mapFeatures, extended.climate,
                                seaLevel, extended.surface, extended.ores);
    }

    public Input capture(int chunkX, int chunkZ, long attempt, FFDStructureBeard confirmed) {
        ResumeInput binding = captureResume(chunkX, chunkZ, attempt, confirmed);
        Input input = new Input(binding, snapshot(chunkX, chunkZ, kernel.radius, confirmed), null);
        checkCurrent();
        return input;
    }

    public Climate captureClimate(int chunkX, int chunkZ) {
        checkCurrent();
        checkCoordinate(chunkX, chunkZ);
        Climate result = new Climate(kernel, snapshot(chunkX, chunkZ, kernel.climateRadius, FFDStructureBeard.EMPTY), null);
        checkCurrent();
        return result;
    }

    public Climate restoreClimate(int chunkX, int chunkZ, NBTTagCompound data) {
        checkCurrent();
        checkCoordinate(chunkX, chunkZ);
        Climate result = ModernTerrainCheckpoint.readClimate(kernel, chunkX, chunkZ, data);
        checkCurrent();
        return result;
    }

    public Input capture(Climate climate, long attempt, FFDStructureBeard confirmed) {
        ResumeInput binding = captureResume(climate.chunkX(), climate.chunkZ(), attempt, confirmed);
        if (climate.kernel != kernel) throw new IllegalArgumentException("Foreign climate binding");
        ModernGenerationInput snapshot = kernel.deep
                ? new ModernGenerationInput(binding.chunkX, binding.chunkZ, Biomes.PLAINS, confirmed, mapFeatures)
                : kernel.extended ? climate.snapshot
                : ModernGenerationInput.capture(binding.chunkX, binding.chunkZ, kernel.radius, provider,
                        mapFeatures, seaLevel, climate.snapshot);
        Input input = new Input(binding, snapshot, climate);
        checkCurrent();
        return input;
    }

    static void checkCoordinate(int x, int z) {
        if (x < -1875000 || x >= 1875000 || z < -1875000 || z >= 1875000) {
            throw new IllegalArgumentException("Chunk outside the world at " + x + "," + z);
        }
    }

    public boolean accepts(Terrain terrain, long attempt) {
        checkOwner();
        return terrain != null && terrain.input.kernel == kernel && terrain.attempt() == attempt
                && !terrain.failed && !terrain.installed && current();
    }

    public void installInto(Terrain terrain, long attempt, Chunk target) {
        if (!accepts(terrain, attempt) || !terrain.sealed || target.isLoaded()
                || target.getWorld() != world || target.x != terrain.chunkX() || target.z != terrain.chunkZ()) {
            throw new IllegalStateException("Invalid FFD terrain installation");
        }
        ExtendedBlockStorage[] source = terrain.sections();
        ExtendedBlockStorage[] storage = target.getBlockStorageArray();
        for (ExtendedBlockStorage section : storage) {
            if (section != null) throw new IllegalStateException("Target chunk already has sections");
        }
        ExtendedBlockStorage[] prepared = new ExtendedBlockStorage[storage.length];
        int used = 0;
        for (int i = 0; i < source.length; i++) {
            int logicalY = terrain.minY() + (i << 4);
            int physicalY = logicalY + terrain.yOffset();
            int slot = terrain.deepCaves() ? i : FFDHeightHooks.storageIndexForChunk(physicalY, target);
            if (slot < 0 || slot >= storage.length || (used & 1 << slot) != 0) {
                throw new IllegalStateException("Unsupported chunk height layout");
            }
            used |= 1 << slot;
            ExtendedBlockStorage section = source[i];
            if (section == null) continue;
            if (section.getYLocation() != logicalY) throw new IllegalStateException("Section base changed");
            if (logicalY == physicalY) {
                prepared[slot] = section;
            } else {
                ExtendedBlockStorage moved = new ExtendedBlockStorage(physicalY, terrain.hasSkyLight());
                int depth = Math.min(16, terrain.maxYExclusive() - logicalY);
                for (int y = 0; y < depth; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    IBlockState state = section.get(x, y, z);
                    if (state.getBlock() != Blocks.AIR) moved.set(x, y, z, state);
                }
                moved.setBlockLight(section.getBlockLight());
                if (section.getSkyLight() != null) moved.setSkyLight(section.getSkyLight());
                prepared[slot] = moved;
            }
        }
        NBTTagCompound fluids = terrain.storedFluids();
        FFDChunkBiomes.setCheckedIds(target, terrain.input.biomeIds);
        terrain.installed = true;
        System.arraycopy(prepared, 0, storage, 0, storage.length);
        FFDVerticalBiomeManager.put(world, target.x, target.z, terrain.vertical);
        FFDStoredFluidStates.read(world, target.x, target.z, fluids, true);
    }

    public static Terrain generate(Input input) {
        Kernel kernel = input.kernel;
        ModernNoiseContext context = kernel.acquire();
        boolean complete = false;
        try {
            ModernProtoChunk proto = ModernProtoChunk.generate(context, input.chunkX(), input.chunkZ(), kernel.sky,
                    input.confirmed, kernel.deep ? 9 : FFDModernWorldgenData.HEIGHT >> 4);
            FFDVerticalBiomeData initial = input.climate == null
                    ? context.verticalSampler().sampleChunk(input.chunkX, input.chunkZ)
                    : input.climate.initial(context);
            BitSet mask = context.pipeline().terrain(proto, input.snapshot, kernel.sky, initial);
            Terrain result = new Terrain(input, proto, mask, initial);
            kernel.check();
            complete = true;
            return result;
        } finally {
            kernel.release(context, complete);
        }
    }

    public static Terrain resume(ResumeInput input, NBTTagCompound checkpoint) {
        input.kernel.check();
        Terrain result = ModernTerrainCheckpoint.readTerrain(input, checkpoint);
        input.kernel.check();
        return result;
    }

    public static Terrain resume(Input input, NBTTagCompound checkpoint) {
        return resume((ResumeInput) input, checkpoint);
    }

    @Override
    public void close() {
        checkOwner();
        plans = null;
        kernel.close();
    }

    public static class ResumeInput {
        final Kernel kernel;
        final int chunkX, chunkZ;
        final FFDStructureBeard confirmed;
        final long attempt;

        private ResumeInput(Kernel kernel, int chunkX, int chunkZ, long attempt, FFDStructureBeard confirmed) {
            this.kernel = kernel;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.attempt = attempt;
            this.confirmed = confirmed;
        }

        public int chunkX() { return chunkX; }
        public int chunkZ() { return chunkZ; }
        public long attempt() { return attempt; }
        public long seed() { return kernel.seed; }
        public boolean deepCaves() { return kernel.deep; }
    }

    public static final class Input extends ResumeInput {
        final ModernGenerationInput snapshot;
        private final Climate climate;
        private final int[] biomeIds;

        Input(ResumeInput binding, ModernGenerationInput snapshot, Climate climate) {
            super(binding.kernel, binding.chunkX, binding.chunkZ, binding.attempt, binding.confirmed);
            this.snapshot = snapshot;
            this.climate = climate;
            biomeIds = climate == null ? surfaceIds(snapshot) : climate.biomeIds;
        }

        public Biome biomeAt(int blockX, int blockZ) { return snapshot.biomeAt(blockX, blockZ); }
    }

    private static int[] surfaceIds(ModernGenerationInput snapshot) {
        int[] ids = new int[256];
        for (int i = 0; i < ids.length; i++) {
            Biome biome = snapshot.biomeAt((snapshot.chunkX << 4) + (i & 15), (snapshot.chunkZ << 4) + (i >> 4));
            int id = Biome.getIdForBiome(biome);
            if (id < 0) throw new IllegalArgumentException("Unregistered surface biome at column " + i);
            ids[i] = id;
        }
        return ids;
    }

    public static final class Climate {
        final Kernel kernel;
        final ModernGenerationInput snapshot;
        private final int[] biomeIds;
        private volatile FFDVerticalBiomeData vertical;

        Climate(Kernel kernel, ModernGenerationInput snapshot, FFDVerticalBiomeData vertical) {
            this.kernel = kernel;
            this.snapshot = snapshot;
            this.vertical = vertical;
            biomeIds = surfaceIds(snapshot);
        }

        public int chunkX() { return snapshot.chunkX; }
        public int chunkZ() { return snapshot.chunkZ; }
        public boolean deepCaves() { return kernel.deep; }
        public int yOffset() { return kernel.deep ? DeepCaves.OFFSET : 0; }
        public int[] biomeIds() { return biomeIds.clone(); }

        public int biomeId(int localX, int localZ) {
            if ((localX | localZ) >>> 4 != 0) throw new IndexOutOfBoundsException("Outside climate tile");
            return biomeIds[localZ << 4 | localX];
        }

        private FFDVerticalBiomeData initial(ModernNoiseContext context) {
            FFDVerticalBiomeData result = vertical;
            if (result != null) return result;
            synchronized (this) {
                if (vertical == null) {
                    FFDVerticalBiomeData sampled = context.verticalSampler().sampleChunk(chunkX(), chunkZ());
                    kernel.check();
                    vertical = sampled;
                }
                return vertical;
            }
        }

        private FFDVerticalBiomeData initial() {
            kernel.check();
            FFDVerticalBiomeData result = vertical;
            if (result != null) return result;
            ModernNoiseContext context = kernel.acquire();
            boolean complete = false;
            try {
                result = initial(context);
                complete = true;
                return result;
            } finally {
                kernel.release(context, complete);
            }
        }

        public FFDVerticalBiomeData verticalBiomes() { return initial().copy(); }

        public FFDVerticalBiome noiseBiome(int quartX, int logicalQuartY, int quartZ) {
            kernel.check();
            int cell = logicalQuartY - FFDModernWorldgenData.MIN_Y / FFDVerticalBiomeData.CELL_SIZE;
            if (cell < 0 || cell >= FFDVerticalBiomeData.CELLS_Y) return FFDVerticalBiome.NONE;
            FFDVerticalBiomeData frozen = vertical;
            if (frozen != null && quartX >> 2 == chunkX() && quartZ >> 2 == chunkZ()) {
                return frozen.getClampedNoiseBiome(quartX, logicalQuartY, quartZ);
            }
            FFDVerticalBiome cached = kernel.cache.cachedVerticalBiome(quartX, logicalQuartY, quartZ);
            if (cached != null) return cached;
            ModernNoiseContext context = kernel.acquire();
            boolean complete = false;
            try {
                FFDVerticalBiome result = context.verticalSampler().predictBiome(quartX, logicalQuartY, quartZ);
                kernel.check();
                complete = true;
                return result;
            } finally {
                kernel.release(context, complete);
            }
        }

        public NBTTagCompound save() {
            NBTTagCompound result = ModernTerrainCheckpoint.writeClimate(this, initial());
            kernel.check();
            return result;
        }
    }

    static final class Kernel {
        final long seed;
        final boolean sky;
        final boolean deep;
        final boolean extended;
        final int dimension, seaLevel, climateRadius;
        final boolean mapFeatures;
        final byte[] rules;
        final FFDModernStoneProvider stones;
        final int radius = WorldGenModernOres.originRadius();
        final long epoch = FFDConfig.generationEpoch();
        final int revision = FFDConfig.configurationRevision();
        final long terrainRevision = VerticalBiomeRegistry.terrainRevision();
        final String[] fluidHosts = FFDConfig.waterloggingAdditionalBlocks;
        final String[] fluidList = FFDConfig.fluidloggingFluidList;
        final FFDConfig.FeatureMode fluidMode = FFDConfig.waterloggingMode;
        final FFDConfig.FluidloggingScope fluidScope = FFDConfig.fluidloggingScope;
        final int minimum = FFDConfig.deepslateTransitionMinY;
        final int maximum = FFDConfig.deepslateTransitionMaxY;
        final int oreScale = FFDConfig.modernOreVeinSizePercent;
        final FFDVerticalBiome[] sampling = FFDVerticalBiome.samplingEntries();
        final FFDVerticalBiome[] features = FFDVerticalBiome.featureEntries();
        final ModernGenerationCache cache = new ModernGenerationCache();
        final ObjectArrayList<ModernNoiseContext> idle = new ObjectArrayList<>();
        private volatile boolean closed;
        private int inUse;

        Kernel(long seed, boolean sky, boolean deep, FFDModernStoneProvider stones, boolean extended,
               int dimension, int seaLevel, boolean mapFeatures, boolean stableSurface) {
            this.seed = seed;
            this.sky = sky;
            this.deep = deep;
            this.extended = extended;
            this.stones = stones;
            this.dimension = dimension;
            this.seaLevel = seaLevel;
            this.mapFeatures = mapFeatures;
            climateRadius = deep || extended || stableSurface ? 0 : radius;
            rules = ModernGenerationRules.snapshot(this);
        }

        boolean current() {
            return !closed && FFDConfig.generationEpoch() == epoch && FFDConfig.configurationRevision() == revision
                    && minimum == FFDConfig.deepslateTransitionMinY && maximum == FFDConfig.deepslateTransitionMaxY
                    && oreScale == FFDConfig.modernOreVeinSizePercent
                    && terrainRevision == VerticalBiomeRegistry.terrainRevision()
                    && fluidMode == FFDConfig.waterloggingMode && fluidScope == FFDConfig.fluidloggingScope
                    && Arrays.equals(fluidHosts, FFDConfig.waterloggingAdditionalBlocks)
                    && Arrays.equals(fluidList, FFDConfig.fluidloggingFluidList)
                    && sampling == FFDVerticalBiome.samplingEntries() && features == FFDVerticalBiome.featureEntries();
        }

        void check() {
            if (!current() || Thread.currentThread().isInterrupted()) {
                throw new CancellationException("Expired FFD terrain input");
            }
        }

        ModernNoiseContext acquire() {
            synchronized (this) {
                check();
                inUse++;
                if (!idle.isEmpty()) return idle.pop();
            }
            try {
                return new ModernNoiseContext(seed, stones, cache, deep, extended);
            } catch (RuntimeException | Error failure) {
                release(null, false);
                throw failure;
            }
        }

        synchronized void release(ModernNoiseContext context, boolean reusable) {
            inUse--;
            if (closed) {
                if (inUse == 0) cache.clear();
            } else if (reusable) idle.add(context);
        }

        synchronized void close() {
            if (closed) return;
            closed = true;
            idle.clear();
            if (inUse == 0) cache.clear();
        }
    }

    public static final class Terrain implements ModernTerrainStage.Terrain {
        final Input input;
        final ModernProtoChunk proto;
        private final ModernTerrainBuffer buffer;
        final FFDVerticalBiomeData initial;
        private final FFDVerticalBiomeData vertical;
        final BitSet carved;
        final TerrainColumns columns;
        private int next;
        private int applied;
        private boolean sealed;
        private boolean installed;
        private ChangeListener listener;
        private Protection protection;
        private boolean applying;
        private boolean notifying;
        private boolean checkpointing;
        private Int2ObjectLinkedOpenHashMap<IBlockState> stored;
        private boolean failed;
        private int[] updates;

        private Terrain(Input input, ModernProtoChunk proto, BitSet mask, FFDVerticalBiomeData initial) {
            this.input = input;
            this.proto = proto;
            this.initial = initial;
            vertical = proto.decorationTerrain.verticalBiomes;
            carved = mask;
            buffer = proto.terrainBuffer(input.snapshot, input.kernel.sky);
            columns = new TerrainColumns(this);
            buffer.track(this);
        }

        Terrain(Input input, ModernProtoChunk proto, BitSet mask, FFDVerticalBiomeData initial,
                int next, int applied, Int2ObjectLinkedOpenHashMap<IBlockState> stored, DataInput in) throws IOException {
            this.input = input;
            this.proto = proto;
            this.initial = initial;
            this.next = next;
            this.applied = applied;
            this.stored = stored;
            vertical = proto.decorationTerrain.verticalBiomes;
            if ((applied & 1 << Layer.COVER.ordinal()) != 0) proto.completeTerrain(vertical);
            carved = mask;
            buffer = proto.terrainBuffer(input.snapshot, input.kernel.sky);
            columns = new TerrainColumns(this, in);
            buffer.track(this);
        }

        @Override public int chunkX() { return input.chunkX(); }
        @Override public int chunkZ() { return input.chunkZ(); }
        public long attempt() { return input.attempt(); }
        public long seed() { return input.seed(); }
        @Override public boolean deepCaves() { return input.deepCaves(); }
        @Override public int minY() { return FFDModernWorldgenData.MIN_Y; }
        @Override public int maxYExclusive() {
            return deepCaves() ? ModernProtoChunk.DEEP_CAVES_TOP + 1 : minY() + FFDModernWorldgenData.HEIGHT;
        }
        public int yOffset() { return deepCaves() ? DeepCaves.OFFSET : 0; }
        public boolean hasSkyLight() { return input.kernel.sky; }
        @Override public ExtendedBlockStorage[] sections() { return proto.sections(); }
        public int[] biomeIds() { return input.biomeIds.clone(); }
        @Override public Biome biomeAt(int x, int z) { return input.biomeAt(x, z); }
        public FFDVerticalBiomeData verticalBiomes() { return vertical; }
        public long[] carvedMask() {
            if (carved.isEmpty()) return new long[0];
            long[] raw = carved.toLongArray();
            int offset = (WorldGenModernCarvers.blockYAt(0) - minY()) << 2;
            int length = Math.min(raw.length, ((maxYExclusive() - minY()) << 2) - offset);
            while (length > 0 && raw[length - 1] == 0L) length--;
            if (length == 0) return new long[0];
            if (offset == 0 && length == raw.length) return raw;
            long[] result = new long[offset + length];
            System.arraycopy(raw, 0, result, offset, length);
            return result;
        }
        public boolean wasCarved(int x, int y, int z) {
            checkPosition(x, y, z);
            int index = WorldGenModernCarvers.maskIndex(x, y, z);
            return index >= 0 && carved.get(index);
        }
        public int height(Height kind, int x, int z) { return columns.height(kind, x, z); }
        public int waterBaseY(int x, int z) { return columns.waterBaseY(x, z); }
        public int waterTopY(int x, int z) { return columns.waterTopY(x, z); }
        public long[] dirtyColumns() { return columns.dirty.toLongArray(); }
        public int dirtyFaces() { return columns.faces; }
        public boolean isSealed() { return sealed; }
        public int completedLayers() { return next; }

        public NBTTagCompound checkpoint() {
            writable();
            checkpointing = true;
            try {
                NBTTagCompound result = ModernTerrainCheckpoint.writeTerrain(this, applied, stored);
                input.kernel.check();
                return result;
            } finally {
                checkpointing = false;
            }
        }

        private void checkPosition(int x, int y, int z) {
            if ((x | z) >>> 4 != 0 || y < minY() || y >= maxYExclusive()) {
                throw new IndexOutOfBoundsException("Outside " + chunkX() + "," + chunkZ() + " at " + x + "," + y + "," + z);
            }
        }

        private void writable() {
            if (sealed || failed || notifying || applying || checkpointing) {
                throw new IllegalStateException("Terrain is not writable");
            }
            input.kernel.check();
        }

        @Override public IBlockState stateAt(int x, int y, int z) {
            checkPosition(x, y, z);
            return buffer.stateAt(x, y, z);
        }

        @Override public void setState(int x, int y, int z, IBlockState state) {
            writable();
            checkPosition(x, y, z);
            buffer.setState(x, y, z, Objects.requireNonNull(state));
        }

        public void protect(Protection protection) {
            writable();
            this.protection = protection;
        }

        boolean protectedAt(int x, int y, int z) {
            return applying && protection != null && protection.protectedAt(x & 15, y, z & 15);
        }

        public void onChange(ChangeListener listener) {
            writable();
            this.listener = listener;
        }

        public void changed(int x, int y, int z, IBlockState before) {
            writable();
            IBlockState actual = stateAt(x, y, z);
            if (actual != before) written(x, y, z, Objects.requireNonNull(before), actual);
        }

        public void changed(int x, int y, int z) {
            writable();
            IBlockState actual = stateAt(x, y, z);
            if (listener != null) throw new IllegalStateException("The listener requires the previous state");
            written(x, y, z, null, actual);
        }

        void written(int x, int y, int z, IBlockState before, IBlockState state) {
            columns.changed(x, y, z);
            proto.blockEntities().blockChanged((chunkX() << 4) + x, y, (chunkZ() << 4) + z, state);
            int packed = FFDHeightHooks.packLocalBlockChange(x, y, z);
            if (stored != null && (before == null || before.getBlock() != state.getBlock()
                    || WaterloggedBlockApi.isWaterlogged(before) && !WaterloggedBlockApi.isWaterlogged(state))) {
                stored.remove(packed);
            }
            if (before != null && canStore(state, before)) store(packed, before);
            if (listener != null) {
                notifying = true;
                try {
                    listener.changed(x, y, z, before, state);
                } catch (RuntimeException | Error failure) {
                    failed = true;
                    throw failure;
                } finally {
                    notifying = false;
                }
            }
        }

        static boolean canStore(IBlockState host, IBlockState fluid) {
            return FFDConfig.isAdditionalWaterloggingBlock(host.getBlock())
                    && WaterloggedPlantFluid.isSourceFluid(fluid)
                    && FFDConfig.isFluidAllowed(WaterloggedBlockApi.getFluidForBlock(fluid.getBlock()));
        }

        private void store(int packed, IBlockState fluid) {
            if (stored == null) stored = new Int2ObjectLinkedOpenHashMap<>();
            stored.put(packed, fluid);
        }

        public void importFluid(int localX, int logicalY, int localZ, IBlockState expected, IBlockState fluid) {
            writable();
            if (stateAt(localX, logicalY, localZ) != expected) {
                throw new IllegalStateException("Changed fluid host at " + localX + "," + logicalY + "," + localZ);
            }
            if (!canStore(expected, fluid)) throw new IllegalArgumentException("Invalid contained fluid or host");
            int packed = FFDHeightHooks.packLocalBlockChange(localX, logicalY, localZ);
            if (stored != null && stored.get(packed) == fluid) return;
            store(packed, fluid);
            columns.changed(localX, logicalY, localZ);
        }

        public IBlockState storedFluid(int x, int y, int z) {
            checkPosition(x, y, z);
            return stored == null ? null : stored.get(FFDHeightHooks.packLocalBlockChange(x, y, z));
        }

        public NBTTagCompound storedFluids() {
            NBTTagCompound result = new NBTTagCompound();
            NBTTagList entries = new NBTTagList();
            result.setTag("Entries", entries);
            if (stored == null) return result;
            for (ObjectIterator<Int2ObjectMap.Entry<IBlockState>> it = stored.int2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
                Int2ObjectMap.Entry<IBlockState> pair = it.next();
                int key = pair.getIntKey();
                int x = key >> 12 & 15, y = FFDHeightHooks.unpackLocalBlockY(key), z = key >> 8 & 15;
                NBTTagCompound tag = new NBTTagCompound();
                tag.setLong("Pos", new BlockPos((chunkX() << 4) + x, y + yOffset(), (chunkZ() << 4) + z).toLong());
                tag.setString("Host", String.valueOf(stateAt(x, y, z).getBlock().getRegistryName()));
                tag.setTag("State", NBTUtil.writeBlockState(new NBTTagCompound(), pair.getValue()));
                entries.appendTag(tag);
            }
            return result;
        }

        public void blockEntity(int x, int y, int z, NBTTagCompound nbt) {
            writable();
            IBlockState expected = stateAt(x, y, z);
            if (!proto.blockEntities().stage((chunkX() << 4) + x, y, (chunkZ() << 4) + z, expected, nbt)) {
                throw new IllegalArgumentException("Block has no tile entity");
            }
        }

        public void visitBlockEntities(FFDGeneratedBlockEntities.Visitor visitor) {
            proto.blockEntities().visit(visitor);
        }

        public void markFluidUpdate(int x, int y, int z, boolean explicit) {
            writable();
            checkPosition(x, y, z);
            int pos = FFDHeightHooks.packLocalBlockChange(x, y, z);
            proto.fluidUpdates().add(explicit ? pos | FFDGeneratedFluidTicks.EXPLICIT : pos);
        }

        public int[] fluidUpdates() {
            return sealed ? updates : proto.fluidUpdates().toIntArray();
        }

        public void apply(Layer layer) { advance(layer, true); }
        public void skip(Layer layer) { advance(layer, false); }

        private void advance(Layer layer, boolean execute) {
            writable();
            if (layer.ordinal() != next) throw new IllegalStateException("Unexpected FFD layer " + layer);
            if (execute) {
                Kernel kernel = input.kernel;
                ModernNoiseContext context = kernel.acquire();
                boolean complete = false;
                applying = true;
                proto.blockEntities().protect(protection);
                try {
                    context.pipeline().decorate(proto, buffer, layer);
                    if (deepCaves() && layer == Layer.WATER) deepEntrance();
                    kernel.check();
                    complete = true;
                } finally {
                    proto.blockEntities().protect(null);
                    applying = false;
                    failed |= !complete;
                    kernel.release(context, complete);
                }
            }
            if (execute) applied |= 1 << next;
            next++;
        }

        private void deepEntrance() {
            if (chunkX() != DeepCaves.ENTRANCE.getX() >> 4 || chunkZ() != DeepCaves.ENTRANCE.getZ() >> 4) return;
            int feet = DeepCaves.ENTRANCE.getY() - yOffset();
            for (int z = 5; z <= 11; z++) {
                for (int x = 5; x <= 11; x++) {
                    buffer.setState(x, feet - 1, z, Blocks.STONE.getDefaultState());
                    IBlockState state = (x == 5 || x == 11 || z == 5 || z == 11 ? Blocks.STONE : Blocks.AIR).getDefaultState();
                    buffer.setState(x, feet, z, state);
                    buffer.setState(x, feet + 1, z, state);
                }
            }
        }

        public void seal() {
            writable();
            if (next != LAYERS) throw new IllegalStateException("Unfinished FFD terrain layers");
            ExtendedBlockStorage[] storage = sections();
            for (int i = 0; i < storage.length; i++) {
                ExtendedBlockStorage section = storage[i];
                if (section != null && section.getYLocation() != minY() + (i << 4)) {
                    throw new IllegalStateException("Misplaced logical section " + i);
                }
            }
            failed = true;
            if (input.kernel.extended) restoreExtendedBedrock();
            updates = finishFluids();
            columns.finish();
            input.kernel.check();
            proto.decorationTerrain = null;
            sealed = true;
            listener = null;
            protection = null;
            failed = false;
        }

        private void restoreExtendedBedrock() {
            ExtendedBlockStorage base = sections()[-minY() >> 4];
            if (base == null || !ModernSectionContents.mayContain(base, state -> state.getBlock() == Blocks.BEDROCK)) return;
            Kernel kernel = input.kernel;
            ModernNoiseContext context = kernel.acquire();
            boolean complete = false;
            applying = true;
            try {
                context.pipeline().clearLegacyBedrock(buffer, proto.noise, context.aquifer(chunkX(), chunkZ()),
                        chunkX() << 4, chunkZ() << 4, proto.fluidUpdates(), input.confirmed);
                complete = true;
            } finally {
                applying = false;
                kernel.release(context, complete);
            }
        }

        private int[] finishFluids() {
            IntArrayList pending = proto.fluidUpdates();
            IntLinkedOpenHashSet accepted = new IntLinkedOpenHashSet(pending.size());
            int[] data = pending.elements();
            for (int i = 0, count = pending.size(); i < count; i++) {
                int packed = data[i];
                int x = packed >> 12 & 15, y = FFDHeightHooks.unpackLocalBlockY(packed), z = packed >> 8 & 15;
                if (y < minY() || y >= maxYExclusive() || deepCaves() && y >= ModernProtoChunk.DEEP_CAVES_ROOF) continue;
                IBlockState state = buffer.stateAt(x, y, z);
                Block block = state.getBlock();
                if (block == Blocks.WATER || block == Blocks.LAVA) {
                    if (protection != null && protection.protectedAt(x, y, z)) continue;
                    Block flowing = block == Blocks.WATER ? Blocks.FLOWING_WATER : Blocks.FLOWING_LAVA;
                    buffer.setState(x, y, z, flowing.getDefaultState().withProperty(BlockLiquid.LEVEL, state.getValue(BlockLiquid.LEVEL)));
                } else if (block != Blocks.FLOWING_WATER && block != Blocks.FLOWING_LAVA
                        && !WaterloggedBlockApi.isWaterlogged(state)
                        && !((packed & FFDGeneratedFluidTicks.EXPLICIT) != 0 && block instanceof IFluidBlock)) {
                    continue;
                }
                accepted.add(block instanceof IFluidBlock ? packed : packed & ~FFDGeneratedFluidTicks.EXPLICIT);
            }
            if (stored != null) accepted.addAll(stored.keySet());
            pending.clear();
            return accepted.toIntArray();
        }
    }
}
