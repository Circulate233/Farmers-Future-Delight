package xy177.farmersfuturedelight.common.worldgen;

import net.minecraft.init.Biomes;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.Biome;
import org.objectweb.asm.tree.ClassNode;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.core.FFDHeightTransformer;
import xy177.farmersfuturedelight.core.TransformedSections;

import java.lang.reflect.Proxy;
import java.util.Collections;

public final class DedicatedBiomeAccessTest {
    public static void main(String[] args) throws Exception {
        // Match the dedicated server's interface even on the merged development classpath.
        TransformedSections.run(DedicatedBiomeAccessTest.class, Collections.singletonMap(
                IBlockAccess.class.getName(), bytes -> {
                    ClassNode type = FFDHeightTransformer.read(bytes);
                    type.methods.removeIf(method -> method.name.equals("getBiome"));
                    return FFDHeightTransformer.write(type);
                }));
    }

    public static void execute() {
        Bootstrap.register();
        BlockPos at = new BlockPos(-17, 70, 42);
        GenerationWorld world = new GenerationWorld() {
            @Override public Biome getBiome(BlockPos pos) {
                if (!at.equals(pos)) throw new AssertionError(pos);
                return Biomes.FOREST;
            }
        };
        FFDFeature.View view = (FFDFeature.View) Proxy.newProxyInstance(FFDFeature.View.class.getClassLoader(),
                new Class<?>[]{FFDFeature.View.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("surfaceBiomeId") || !args[0].equals(at.getX())
                            || !args[1].equals(at.getZ())) throw new AssertionError(method);
                    return Biome.getIdForBiome(Biomes.DESERT);
                });
        if (new SurfacePlantAccess(world).biome(at) != Biomes.FOREST) throw new AssertionError("World biome");
        if (new SurfacePlantAccess(new FFDFeatureBuffer(view), null).biome(at) != Biomes.DESERT) {
            throw new AssertionError("Buffered biome");
        }
    }
}
