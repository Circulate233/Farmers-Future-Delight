package xy177.farmersfuturedelight.common.worldgen;

import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.biome.BiomeProvider;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.structure.StructureBoundingBox;
import net.minecraft.world.gen.structure.StructureComponent;
import net.minecraft.world.gen.structure.StructureStart;
import net.minecraftforge.fml.common.Loader;
import xy177.farmersfuturedelight.common.FFDConfig;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.common.world.biome.FFDModernBiomeProvider;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationInput;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationScheduler;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationSettings;
import xy177.farmersfuturedelight.common.world.modern.ModernProtoChunk;
import xy177.farmersfuturedelight.common.world.modern.ModernTerrainStage;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;
import xy177.farmersfuturedelight.core.FFDHeightHooks;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

public final class StructureTerrainTest {
    private static final Thread OWNER = Thread.currentThread();
    private static final String SETTINGS = "{\"ffdGenerator\":\"modern_v1\",\"ffdGenerationWorkers\":2}";

    public static void main(String[] args) throws Exception {
        TransformedSections.run(StructureTerrainTest.class);
    }

    public static void execute() throws Exception {
        Bootstrap.register();
        Field mods = Loader.class.getDeclaredField("namedMods");
        mods.setAccessible(true);
        mods.set(Loader.instance(), Collections.emptyMap());
        Fixture world = new Fixture();
        FFDConfig.modernOreVeinSizePercent = 100;
        FFDConfig.deepslateTransitionMaxY = 8;
        boolean enabled = Boolean.parseBoolean(System.getProperty("ffd.worldgen.structureTerrain", "true"));
        AtomicInteger generated = new AtomicInteger();
        AtomicInteger delivered = new AtomicInteger();
        AtomicInteger workers = new AtomicInteger();
        ModernTerrainStage.register((level, input) -> {
            check(Thread.currentThread() == OWNER && level == world);
            return terrain -> {
                if (Thread.currentThread() != OWNER) workers.incrementAndGet();
                int call = generated.incrementAndGet();
                terrain.setState(0, 318, 0, (call == 2 ? Blocks.GOLD_ORE : Blocks.IRON_ORE).getDefaultState());
                return chunk -> {
                    check(Thread.currentThread() == OWNER && chunk.getWorld() == level);
                    delivered.incrementAndGet();
                };
            };
        });
        FFDStructureBeard.Previews previews = new FFDStructureBeard.Previews();
        FFDJigsawStructureStart start = new FFDJigsawStructureStart();
        StructureBoundingBox bounds = new StructureBoundingBox(221, -35, 57, 275, -11, 86);
        Field box = StructureStart.class.getDeclaredField("boundingBox");
        box.setAccessible(true);
        box.set(start, bounds);
        FFDJigsawPlacement.SavedPiece piece = new FFDJigsawPlacement.SavedPiece();
        Field pieceBox = StructureComponent.class.getDeclaredField("boundingBox");
        pieceBox.setAccessible(true);
        pieceBox.set(piece, bounds);
        Field rigid = piece.getClass().getDeclaredField("rigid");
        rigid.setAccessible(true);
        rigid.setBoolean(piece, true);
        start.getComponents().add(piece);
        start.addTerrain(new FFDStructureBeard.Builder(14, 4, -64, 320, previews),
                FFDStructureBeard.Adjustment.ENCAPSULATE);
        ModernGenerationScheduler scheduler = new ModernGenerationScheduler(world.getSeed(), true,
                new FFDModernStoneProvider(), ModernGenerationSettings.read(SETTINGS),
                (x, z) -> ModernGenerationInput.capture(x, z, WorldGenModernOres.originRadius(), world.getBiomeProvider(), true));
        try {
            scheduler.enableStructureDecoration(world);
            scheduler.enableStructurePreviews(previews);
            check(scheduler.offerTerrainHint(14, 4));
            ModernProtoChunk hit = scheduler.take(14, 4);
            check(hit.matchesStructureInputs(world) && hit.structureTerrain().hasTrialChamber());
            check(hit.hasTerrain() == enabled && delivered.get() == 0);
            if (enabled) {
                check(hit.verticalBiomes().trialCaveVinesPending());
                world.setSeaLevel(42);
                check(!hit.matchesStructureInputs(world));
                world.setSeaLevel(FFDModernWorldgenData.SEA_LEVEL);
                Field revision = FFDConfig.class.getDeclaredField("configurationRevision");
                revision.setAccessible(true);
                int original = revision.getInt(null);
                revision.setInt(null, original + 1);
                check(!hit.matchesStructureInputs(world));
                revision.setInt(null, original);
                check(hit.matchesStructureInputs(world));
                hit.commitTo(world.chunk(14, 4));
            }
            ModernProtoChunk missed = scheduler.take(15, 4);
            check(!missed.matchesStructureTerrain(FFDStructureBeard.EMPTY));
            ModernProtoChunk restored = scheduler.restoreUnmodifiedTerrain(missed);
            check(restored.hasTerrain() && !restored.verticalBiomes().trialCaveVinesPending());
            check(restored.matchesStructureTerrain(FFDStructureBeard.EMPTY));
            Chunk chunk = world.chunk(15, 4);
            restored.commitTo(chunk);
            if (ModernTerrainStage.enabled()) {
                check(workers.get() == (enabled ? 2 : 0));
                check(delivered.get() == (enabled ? 2 : 1) && generated.get() == (enabled ? 3 : 1));
                check(chunk.getBlockStorageArray()[FFDHeightHooks.storageIndexForChunk(318, chunk)]
                        .get(0, 14, 0).getBlock() == Blocks.IRON_ORE);
            } else check(generated.get() == 0 && delivered.get() == 0);
        } finally {
            scheduler.close();
            Field field = ModernGenerationScheduler.class.getDeclaredField("executor");
            field.setAccessible(true);
            check(((ThreadPoolExecutor) field.get(scheduler)).awaitTermination(15, TimeUnit.SECONDS));
        }
        System.out.println("Structure terrain OK: enabled=" + enabled + ", worker=" + workers
                + ", generated=" + generated + ", committed=" + delivered + ", wrong prediction discarded");
    }

    private static final class Fixture extends GenerationWorld {
        private final BiomeProvider biomes;

        Fixture() {
            getWorldInfo().populateFromWorldSettings(new WorldSettings(getSeed(), GameType.CREATIVE, true,
                    false, getWorldType()).setGeneratorOptions(SETTINGS));
            setSeaLevel(FFDModernWorldgenData.SEA_LEVEL);
            biomes = new FFDModernBiomeProvider(this);
        }

        @Override public BiomeProvider getBiomeProvider() {
            check(Thread.currentThread() == OWNER);
            return biomes;
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
