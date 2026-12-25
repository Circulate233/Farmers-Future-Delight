package xy177.farmersfuturedelight.common.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.state.IBlockState;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationBridge.Height;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.structure.StructureBoundingBox;
import net.minecraft.world.gen.structure.template.Template;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.IFMLSidedHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.common.util.CompoundDataFixer;
import net.minecraft.util.datafix.DataFixer;
import xy177.farmersfuturedelight.common.world.FFDWorldTypes;
import xy177.farmersfuturedelight.common.worldgen.FFDStructureBeard.Adjustment;
import xy177.farmersfuturedelight.common.worldgen.FFDStructurePlans.Plan;
import xy177.farmersfuturedelight.common.worldgen.FFDStructurePlans.Rule;
import xy177.farmersfuturedelight.common.worldgen.FFDStructurePlans.Start;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.Random;
import java.util.concurrent.FutureTask;

public final class FFDStructurePlansTest {
    private static final long SEED = 3527129814L;
    private static final String TRIAL = "FFDTrialChambers";
    private static final int X = 245, Z = 153;

    public static void main(String[] args) throws Exception {
        TransformedSections.run(FFDStructurePlansTest.class);
    }

    public static void execute() throws Exception {
        Bootstrap.register();
        set(Loader.class, Loader.instance(), "namedMods", Collections.emptyMap());
        CompoundDataFixer fixer = new CompoundDataFixer(new DataFixer(1343));
        set(FMLCommonHandler.class, FMLCommonHandler.instance(), "sidedDelegate", Proxy.newProxyInstance(
                IFMLSidedHandler.class.getClassLoader(), new Class<?>[]{IFMLSidedHandler.class}, (proxy, method, args) -> {
                    if ("getDataFixer".equals(method.getName())) return fixer;
                    if ("getSide".equals(method.getName())) return Side.SERVER;
                    throw new AssertionError(method);
                }));
        FFDWorldTypes.register();
        candidates();
        File dir = Files.createTempDirectory(new File(".").toPath(), "private-pool-").toFile();
        WorldServer world = fixture(dir);
        prepare(dir.toPath());
        MapGenFFDTrialChambers trial = new MapGenFFDTrialChambers();
        Rule rule = trial.layout(world, Adjustment.ENCAPSULATE, true);
        Thread owner = Thread.currentThread();
        boolean[] active = {true};
        FFDStructurePlans plans = new FFDStructurePlans(world, SEED, 0, false, () -> {
            if (Thread.currentThread() != owner || !active[0]) throw new IllegalStateException();
        }, rule);
        check(rule.matches(SEED, X, Z));
        reject(() -> plans.start(TRIAL, X + 1, Z));
        reject(() -> plans.plan(X, Z, (type, x, z) -> null));
        Start start = plans.start(TRIAL, X, Z);
        check(start.size() == 1 && start == plans.start(TRIAL, X, Z));
        check(start.intersects(X, Z) && !start.intersects(X + 20, Z));
        StructureBoundingBox box = start.bounds();
        box.offset(1000, 0, 0);
        check(start.bounds().minX != box.minX);
        Plan plan = plans.plan(X, Z, plans::start);
        check(plan.size() == 1 && plan.reference(0) == start);
        FFDJigsawStructureStart direct = (FFDJigsawStructureStart) trial.getStructureStart(X, Z);
        FFDStructureBeard.Builder builder = new FFDStructureBeard.Builder(X, Z, -64, 320);
        direct.addTerrain(builder, Adjustment.ENCAPSULATE);
        FFDStructureBeard expected = builder.build();
        check(expected.hasTrialChamber());
        FutureTask<FFDStructureBeard> worker = new FutureTask<>(() -> {
            reject(() -> plans.start(TRIAL, X, Z));
            return plan.beard();
        });
        new Thread(worker).start();
        check(worker.get().matches(expected));
        NBTTagCompound saved = start.save();
        Start restored = plans.restore(saved);
        check(saved.equals(restored.save()));
        FutureTask<Page> place = new FutureTask<>(() -> {
            Page page = new Page();
            start.place(page, page, 0, null);
            check(page.writes.size() == 3 && page.tiles == 1 && page.objects == 1 && page.outside);
            check(page.notified.size() == 3);
            return page;
        });
        new Thread(place).start();
        Page copy = new Page();
        restored.place(copy, copy, 0, null);
        Page original = place.get();
        check(copy.writes.equals(original.writes) && copy.tiles == 1 && copy.outside);
        check(copy.notified.equals(original.notified) && copy.effects == original.effects);
        FFDFeatureBuffer area = new FFDFeatureBuffer(copy);
        BlockPos at = new BlockPos(X << 4, 17, Z << 4);
        area.set(at, Blocks.CHEST.getDefaultState());
        area.effect(FFDFeature.TILE, at, new NBTTagCompound());
        area.set(at, Blocks.AIR.getDefaultState());
        area.set(at, Blocks.CHEST.getDefaultState());
        area.emit(copy, copy.atomic(1));
        check(copy.tiles == 1 && copy.nextEffect() == original.effects);
        check(plans.plan(X, Z, (type, x, z) -> restored).beard().matches(expected));
        saved.setInteger("Count", 2);
        reject(() -> plans.restore(saved));
        saved.setInteger("Count", 1);
        saved.setLong("Seed", SEED + 1);
        reject(() -> plans.restore(saved));
        Rule absent = new Rule(TRIAL, rule.radius, rule.spacing, rule.spread, rule.salt, true,
                Adjustment.ENCAPSULATE, rule.eligibility, (x, z, seed) -> null);
        FFDStructurePlans empty = new FFDStructurePlans(world, SEED, 0, false, () -> {}, absent);
        Start no = empty.start(TRIAL, X, Z);
        check(no.isEmpty() && empty.restore(no.save()).isEmpty());
        check(empty.plan(X, Z, empty::start).beard().isEmpty());
        reject(() -> empty.plan(X, Z, plans::start));
        reject(() -> plans.plan(X, Z, empty::start));
        active[0] = false;
        reject(() -> plans.start(TRIAL, X, Z));
        check(world.rand.nextLong() == new Random(SEED).nextLong());
        System.out.println("Structure plans OK, ordered candidates, independent RNG, trial source " + X + "," + Z
                + ", direct and restored beard, worker access and missing, stale, empty inputs");
    }

    private static final class Page extends FFDFeature.Plan implements FFDFeature.View, FFDFeature.ObjectPlan {
        final Long2ObjectOpenHashMap<IBlockState> writes = new Long2ObjectOpenHashMap<>();
        final LongArrayList notified = new LongArrayList();
        boolean outside;
        int tiles, objects, effects;
        @Override public int chunkX() { return X; }
        @Override public int chunkZ() { return Z; }
        @Override public int minY() { return -64; }
        @Override public int maxYExclusive() { return 320; }
        @Override public long seed() { return SEED; }
        @Override public int surfaceBiomeId(int x, int z) { throw new AssertionError(); }
        @Override public int height(Height kind, int x, int z) { throw new AssertionError(); }
        @Override public int waterBaseY(int x, int z) { throw new AssertionError(); }
        @Override public int waterTopY(int x, int z) { throw new AssertionError(); }
        @Override public IBlockState get(int x, int y, int z) { return Blocks.AIR.getDefaultState(); }
        @Override public FFDFeature.ObjectPlan atomic(int ordinal) { check(ordinal == objects++); return this; }
        @Override public FFDFeature.ObjectPlan compose(int ordinal) { throw new AssertionError(); }
        @Override public void set(int x, int y, int z, IBlockState expected, IBlockState next) {
            check(expected.getBlock() == Blocks.AIR);
            outside |= (x >> 4) != X || (z >> 4) != Z;
            check(writes.put(new BlockPos(x, y, z).toLong(), next) == null);
        }
        @Override public void reserve(int x, int y, int z) { throw new AssertionError(); }
        @Override public void effect(int id, String type, int x, int y, int z, IBlockState state, NBTTagCompound payload) {
            check(id == effects++);
            long pos = new BlockPos(x, y, z).toLong();
            check(writes.get(pos) == state);
            if (type.equals(FFDFeature.NOTIFY)) {
                check(payload.getString("Block").equals(state.getBlock().getRegistryName().toString()));
                if (!payload.getBoolean("Added") && !payload.getBoolean("ObserversOnly")) {
                    check(payload.getBoolean("MarkTileDirty") == (state.getBlock() == Blocks.CHEST));
                    check(!notified.contains(pos));
                    notified.add(pos);
                }
                return;
            }
            check(type.equals(FFDFeature.TILE) && tiles++ == 0 && state.getBlock() == Blocks.CHEST);
            check(payload.getCompoundTag("Data").getLong("LootTableSeed") == SEED);
            payload.getCompoundTag("Data").removeTag("LootTableSeed");
        }
    }

    private static void candidates() {
        Random random = new Random(SEED);
        for (boolean zFirst : new boolean[]{true, false}) {
            for (int i = 0; i < 1200; i++) {
                int radius = 4 + random.nextInt(9);
                int distance = 9 + random.nextInt(31);
                int x = random.nextInt(301) - 150, z = random.nextInt(301) - 150;
                Rule rule = new Rule("check", radius, distance, distance - 8, 10387312, zFirst,
                        Adjustment.THIN, null, null);
                LongArrayList actual = new LongArrayList();
                rule.candidates(SEED, x, z, (type, sx, sz) -> actual.add(ChunkPos.asLong(sx, sz)));
                int index = 0;
                long[] positions = actual.elements();
                // Include the extra chunk that structure writes can reach beyond the source radius.
                int reach = radius + 1;
                check(rule.writeRadius() == reach && rule.readRadius() == reach + 1);
                for (int row = -reach; row <= reach; row++) for (int col = -reach; col <= reach; col++) {
                    int sx = x + (zFirst ? col : row), sz = z + (zFirst ? row : col);
                    if (rule.matches(SEED, sx, sz)) check(positions[index++] == ChunkPos.asLong(sx, sz));
                }
                check(index == actual.size());
            }
        }
    }

    private static void prepare(Path dir) throws Exception {
        Path pools = dir.resolve("data/ffd_template_pools/minecraft/trial_chambers/chamber");
        Files.createDirectories(pools);
        String pool = "{\"elements\":[{\"weight\":1,\"element\":{\"element_type\":\"minecraft:single_pool_element\","
                + "\"location\":\"minecraft:fixture\",\"projection\":\"rigid\"}}]}";
        Files.write(pools.resolve("end.json"), pool.getBytes(StandardCharsets.UTF_8));
        Template template = new Template();
        set(Template.class, template, "size", new BlockPos(18, 3, 5));
        NBTTagCompound chest = new NBTTagCompound();
        chest.setString("id", "minecraft:chest");
        chest.setLong("LootTableSeed", SEED);
        FFDJigsawPlacement.blocks(template).addAll(Arrays.asList(
                new Template.BlockInfo(BlockPos.ORIGIN, Blocks.STONE.getDefaultState(), null),
                new Template.BlockInfo(new BlockPos(17, 1, 4), Blocks.CHEST.getDefaultState(), chest),
                new Template.BlockInfo(new BlockPos(2, 0, 1), Blocks.OAK_STAIRS.getDefaultState(), null)));
        Path root = dir.resolve("structures/minecraft");
        Files.createDirectories(root);
        try (OutputStream out = Files.newOutputStream(root.resolve("fixture.nbt"))) {
            CompressedStreamTools.writeCompressed(template.writeToNBT(new NBTTagCompound()), out);
        }
    }

    private static WorldServer fixture(File dir) throws Exception {
        Class<?> factory = Class.forName("sun.reflect.ReflectionFactory");
        Object reflection = factory.getMethod("getReflectionFactory").invoke(null);
        Constructor<?> create = (Constructor<?>) factory.getMethod("newConstructorForSerialization",
                Class.class, Constructor.class).invoke(reflection, WorldServer.class, Object.class.getConstructor());
        WorldServer world = (WorldServer) create.newInstance();
        set(World.class, world, "worldInfo", new WorldInfo(new WorldSettings(SEED, GameType.CREATIVE,
                true, false, FFDWorldTypes.EXTENDED), "trial-test"));
        set(World.class, world, "provider", new WorldProviderSurface() {
            @Override public long getSeed() { return SEED; }
        });
        set(World.class, world, "rand", new Random(SEED));
        set(World.class, world, "saveHandler", Proxy.newProxyInstance(FFDStructurePlansTest.class.getClassLoader(),
                new Class<?>[]{ISaveHandler.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getWorldDirectory")) return dir;
                    throw new AssertionError(method);
                }));
        return world;
    }

    private static void set(Class<?> type, Object target, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void reject(Runnable runnable) {
        try {
            runnable.run();
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalStateException | IllegalArgumentException expected) { }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
