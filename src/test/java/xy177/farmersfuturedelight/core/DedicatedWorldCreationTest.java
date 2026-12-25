package xy177.farmersfuturedelight.core;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.command.ServerCommandManager;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.util.datafix.DataFixer;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeProvider;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.IChunkGenerator;
import net.minecraft.world.storage.ISaveHandler;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.common.util.CompoundDataFixer;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.IFMLSidedHandler;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.thread.SidedThreadGroups;
import net.minecraftforge.fml.relauncher.Side;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import xy177.farmersfuturedelight.common.world.ChunkGeneratorExtended;
import xy177.farmersfuturedelight.common.world.ChunkGeneratorModern;
import xy177.farmersfuturedelight.common.world.FFDWorldTypes;
import xy177.farmersfuturedelight.common.world.modern.ModernGenerationSettings;

import java.io.File;
import java.io.FileInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

public final class DedicatedWorldCreationTest {
    private static final long SEED = 3527129814L;
    private static final String MODERN = "{\"ffdGenerator\":\"modern_v1\"}";
    private static final String LEGACY = "{ \"ffdGenerator\" : \"legacy\", \"other\": 3 }";

    public static void main(String[] args) throws Exception {
        Object2ObjectOpenHashMap<String, UnaryOperator<byte[]>> transforms = new Object2ObjectOpenHashMap<>(2);
        String server = "net.minecraft.server.MinecraftServer";
        transforms.put(server, bytes -> new FFDHeightTransformer().transform(server, server, bytes));
        transforms.put("net.minecraft.world.WorldServer", DedicatedWorldCreationTest::stopBeforeWorldInit);
        TransformedSections.run(DedicatedWorldCreationTest.class, transforms);
    }

    private static byte[] stopBeforeWorldInit(byte[] bytes) {
        ClassNode node = FFDHeightTransformer.read(bytes);
        MethodNode constructor = FFDHeightTransformer.findMethod(node, "<init>", "<init>",
                "(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/world/storage/ISaveHandler;"
                        + "Lnet/minecraft/world/storage/WorldInfo;ILnet/minecraft/profiler/Profiler;)V");
        InsnList capture = new InsnList();
        capture.add(new VarInsnNode(Opcodes.ALOAD, 2));
        capture.add(new VarInsnNode(Opcodes.ALOAD, 3));
        capture.add(new MethodInsnNode(Opcodes.INVOKESTATIC, Type.getInternalName(DedicatedWorldCreationTest.class),
                "capture", "(Lnet/minecraft/world/storage/ISaveHandler;Lnet/minecraft/world/storage/WorldInfo;)V", false));
        constructor.instructions.insert(capture);
        return FFDHeightTransformer.write(node);
    }

    public static void capture(ISaveHandler save, WorldInfo info) {
        throw new Created(save, info);
    }

    public static void execute() throws Exception {
        FutureTask<Void> task = new FutureTask<>(() -> {
            runServerCases();
            return null;
        });
        SidedThreadGroups.SERVER.newThread(task).start();
        task.get(60, TimeUnit.SECONDS);
    }

    private static void runServerCases() throws Exception {
        Bootstrap.register();
        check(FMLCommonHandler.instance().getEffectiveSide() == Side.SERVER);
        Field mods = Loader.class.getDeclaredField("namedMods");
        mods.setAccessible(true);
        mods.set(Loader.instance(), Collections.emptyMap());
        FFDWorldTypes.register();
        WorldType type = WorldType.parseWorldType("ffd_cac");
        check(type == FFDWorldTypes.EXTENDED);
        File saves = Files.createTempDirectory(Paths.get("."), "dedicated-saves-").toFile();
        Fixture server = new Fixture(saves);
        check(server.isDedicatedServer());
        Field delegate = FMLCommonHandler.class.getDeclaredField("sidedDelegate");
        delegate.setAccessible(true);
        delegate.set(FMLCommonHandler.instance(), Proxy.newProxyInstance(IFMLSidedHandler.class.getClassLoader(),
                new Class<?>[]{IFMLSidedHandler.class}, (proxy, method, args) -> {
                    if ("getDataFixer".equals(method.getName())) return server.getDataFixer();
                    if ("getServer".equals(method.getName())) return server;
                    if ("getSide".equals(method.getName())) return Side.SERVER;
                    throw new AssertionError(method);
                }));
        Created fresh = load(server, "new", type, "");
        check(MODERN.equals(fresh.info.getGeneratorOptions()));
        save(fresh, MODERN);
        verifyGenerator(fresh.info, true);
        Created reload = load(server, "new", WorldType.DEFAULT, LEGACY);
        check(reload.info.getTerrainType() == type && MODERN.equals(reload.info.getGeneratorOptions()));
        check(reload.info.getSeed() == SEED);
        Created legacy = load(server, "legacy", type, LEGACY);
        save(legacy, LEGACY);
        verifyGenerator(legacy.info, false);
        check(LEGACY.equals(load(server, "legacy", type, MODERN).info.getGeneratorOptions()));
        String explicit = "{ \"ffdGenerator\": \"modern_v1\", \"ffdGenerationWorkers\": 0 }";
        save(load(server, "specified", type, explicit), explicit);
        save(load(server, "plain-legacy", type, "legacy"), "legacy");
        save(load(server, "spaces", type, "  "), MODERN);
        save(load(server, "empty-object", type, "{}"), MODERN);
        Created options = load(server, "custom", type, "{\"ffdGenerationWorkers\":0,\"custom\":[1,2]}");
        String text = options.info.getGeneratorOptions();
        check(ModernGenerationSettings.read(text).workers == 0);
        check(ModernGenerationSettings.parseOptions(text).getAsJsonArray("custom").size() == 2);
        save(options, text);
        save(load(server, "default", WorldType.DEFAULT, ""), "");
        save(load(server, "flat", WorldType.FLAT, "3;minecraft:stone;1"), "3;minecraft:stone;1");
        Fixture integrated = new Fixture(saves) {
            @Override public boolean isDedicatedServer() { return false; }
        };
        Created blank = load(integrated, "old", type, "");
        save(blank, "");
        Created existing = load(server, "old", type, MODERN);
        check(existing.info.getTerrainType() == type && existing.info.getGeneratorOptions().isEmpty()
                && existing.info.getSeed() == SEED);
        verifyGenerator(existing.info, false);
        server.setDemo(true);
        check(load(server, "demo", type, "").info.getTerrainType() != type);
        check(!new File(saves, "server.properties").exists());
        System.out.println("Dedicated world creation OK: actual loadAllWorlds, saved and reloaded level.dat, "
                + "new ffd_cac modern, legacy and old blank unchanged, custom keys, other types and integrated unchanged");
    }

    private static Created load(Fixture server, String name, WorldType type, String options) {
        server.setFolderName(name);
        try {
            long seed = new File(server.saves, name + "/level.dat").isFile() ? SEED + 1 : SEED;
            server.loadAllWorlds(name, name, seed, type, options);
        } catch (Created reached) {
            return reached;
        }
        throw new AssertionError("WorldServer constructor not reached");
    }

    private static void save(Created result, String expected) throws Exception {
        result.save.saveWorldInfo(result.info);
        try (FileInputStream in = new FileInputStream(new File(result.save.getWorldDirectory(), "level.dat"))) {
            NBTTagCompound data = CompressedStreamTools.readCompressed(in).getCompoundTag("Data");
            check(data.getString("generatorName").equals(result.info.getTerrainType().getName()));
            check(data.hasKey("generatorOptions", 8) && expected.equals(data.getString("generatorOptions")));
        }
    }

    private static void verifyGenerator(WorldInfo info, boolean modern) {
        World world = new World(null, info, new WorldProviderSurface(), new Profiler(), false) {
            private final BiomeProvider biomes = info.getTerrainType().getBiomeProvider(this);
            @Override public BiomeProvider getBiomeProvider() { return biomes; }
            @Override public long getSeed() { return info.getSeed(); }
            @Override protected IChunkProvider createChunkProvider() { return null; }
            @Override protected boolean isChunkLoaded(int x, int z, boolean empty) { return false; }
        };
        IChunkGenerator generator = info.getTerrainType().getChunkGenerator(world, info.getGeneratorOptions());
        if (generator instanceof ChunkGeneratorModern) {
            ((ChunkGeneratorModern) generator).generationScheduler().close();
        }
        check(modern ? generator instanceof ChunkGeneratorModern : generator instanceof ChunkGeneratorExtended);
    }

    private static class Fixture extends DedicatedServer {
        private final File saves;

        Fixture(File saves) {
            super(saves, new CompoundDataFixer(new DataFixer(1343)), null, null, null, null);
            this.saves = saves;
        }

        @Override public ServerCommandManager createCommandManager() { return null; }
        @Override public GameType getGameType() { return GameType.SURVIVAL; }
        @Override public boolean canStructuresSpawn() { return true; }
        @Override public boolean isHardcore() { return false; }
    }

    private static final class Created extends RuntimeException {
        private final ISaveHandler save;
        private final WorldInfo info;

        Created(ISaveHandler save, WorldInfo info) {
            this.save = save;
            this.info = info;
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
