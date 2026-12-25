package xy177.farmersfuturedelight.common.world;

import net.minecraft.profiler.Profiler;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.storage.WorldInfo;
import xy177.farmersfuturedelight.core.FFDHeightHooks;

import java.lang.reflect.Field;

public class GenerationWorld extends World {
    private static final WorldType TYPE = new WorldType(FFDHeightHooks.WORLD_TYPE_NAME);

    public GenerationWorld() {
        super(null, new WorldInfo(new WorldSettings(3527129814L, GameType.CREATIVE, true, false, TYPE),
                "generation"), new WorldProviderSurface(), new Profiler(), false);
    }

    @Override public long getSeed() { return 3527129814L; }
    @Override protected IChunkProvider createChunkProvider() { return null; }
    @Override protected boolean isChunkLoaded(int x, int z, boolean empty) { return false; }

    public Chunk chunk(int x, int z) {
        try {
            Chunk chunk = new Chunk(this, x, z);
            Field field = Chunk.class.getDeclaredField("storageArrays");
            field.setAccessible(true);
            field.set(chunk, new ExtendedBlockStorage[FFDHeightHooks.sectionCount(this)]);
            return chunk;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
