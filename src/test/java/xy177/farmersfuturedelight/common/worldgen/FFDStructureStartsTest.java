package xy177.farmersfuturedelight.common.worldgen;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapStorage;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import net.minecraft.world.gen.structure.StructureBoundingBox;
import net.minecraft.world.gen.structure.StructureStart;
import net.minecraft.world.gen.structure.StructureComponent;
import xy177.farmersfuturedelight.common.worldgen.FFDStructureBeard.Adjustment;
import xy177.farmersfuturedelight.common.worldgen.FFDStructureBeard.Builder;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

public final class FFDStructureStartsTest {
    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        compareDiscovery();
        comparePreviews();
        Field box = StructureStart.class.getDeclaredField("boundingBox");
        box.setAccessible(true);
        int hits = 0;
        for (boolean zFirst : new boolean[]{true, false}) {
            Long2ObjectMap<StructureStart> reference = new Long2ObjectOpenHashMap<>(1024);
            Long2ObjectMap<StructureStart> starts = FFDStructureStarts.index(new Long2ObjectOpenHashMap<>(1024), zFirst);
            check(starts instanceof FFDStructureStarts);
            Random random = new Random(3527129814L);
            for (int i = 0; i < 2500; i++) {
                int x = i == 0 ? 0 : random.nextInt(601) - 300;
                int z = i == 0 ? 0 : random.nextInt(601) - 300;
                long key = ChunkPos.asLong(x, z);
                int minX = x * 16 + random.nextInt(401) - 200;
                int minZ = z * 16 + random.nextInt(401) - 200;
                StructureBoundingBox bounds = new StructureBoundingBox(minX, -44, minZ,
                        minX + random.nextInt(161), 66, minZ + random.nextInt(161));
                FFDJigsawStructureStart start = new FFDJigsawStructureStart();
                box.set(start, bounds);
                starts.put(key, start);
                reference.put(key, start);
                if (i % 5 == 0) {
                    check(starts.remove(key) == reference.remove(key));
                    starts.put(key, start);
                    reference.put(key, start);
                }
                for (int cx = minX - 40 >> 4; cx <= bounds.maxX + 40 >> 4; cx++) {
                    for (int cz = minZ - 40 >> 4; cz <= bounds.maxZ + 40 >> 4; cz++) {
                        if (bounds.intersectsWith(cx * 16 + 8, cz * 16 + 8, cx * 16 + 23, cz * 16 + 23)) {
                            check(FFDStructureStarts.mayPopulate(starts, cx, cz));
                        }
                    }
                }
            }
            check(Arrays.equals(starts.values().toArray(), reference.values().toArray()));
            check(!FFDStructureStarts.mayPopulate(starts, 100000, 100000));
            for (int i = 0; i < 4000; i++) {
                int x = random.nextInt(601) - 300;
                int z = random.nextInt(601) - 300;
                int radius = random.nextInt(17);
                ObjectArrayList<StructureStart> expected = new ObjectArrayList<>();
                ObjectArrayList<StructureStart> actual = new ObjectArrayList<>();
                for (int row = -radius; row <= radius; row++) {
                    for (int col = -radius; col <= radius; col++) {
                        StructureStart start = reference.get(ChunkPos.asLong(
                                x + (zFirst ? col : row), z + (zFirst ? row : col)));
                        if (start != null) expected.add(start);
                    }
                }
                FFDStructureStarts.visit(starts, x, z, radius, zFirst, s -> { actual.add(s); return false; });
                check(expected.equals(actual));
                hits += actual.size();
                if (i < 25) {
                    actual.clear();
                    FFDStructureStarts.visit(reference, x, z, radius, zFirst, s -> { actual.add(s); return false; });
                    check(expected.equals(actual));
                }
            }
            starts.clear();
            check(!FFDStructureStarts.visit(starts, 0, 0, 16, zFirst, s -> true));
            starts.put(0, new StructureStart() {});
            check(FFDStructureStarts.mayPopulate(starts, 100000, 100000));
        }
        System.out.println("Structure index OK: 8000 ordered windows, off-grid starts, replacements, bounds, hits=" + hits);
    }

    private static void comparePreviews() throws Exception {
        Field box = StructureStart.class.getDeclaredField("boundingBox");
        Field part = StructureComponent.class.getDeclaredField("boundingBox");
        Field rigid = FFDJigsawPlacement.SavedPiece.class.getDeclaredField("rigid");
        Field junctions = FFDJigsawPlacement.SavedPiece.class.getDeclaredField("junctions");
        for (Field field : new Field[]{box, part, rigid, junctions}) field.setAccessible(true);
        FFDStructureBeard.Previews previews = new FFDStructureBeard.Previews();
        check(previews.capture(-17, 7, -64, 320) == null);
        FFDJigsawStructureStart start = new FFDJigsawStructureStart();
        StructureBoundingBox bounds = new StructureBoundingBox(-271, -26, 115, -259, 8, 120);
        box.set(start, bounds);
        FFDJigsawPlacement.SavedPiece saved = new FFDJigsawPlacement.SavedPiece();
        rigid.setBoolean(saved, true);
        part.set(saved, bounds);
        start.getComponents().add(saved);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(-265, -17, 121);
        @SuppressWarnings("unchecked")
        ObjectArrayList<BlockPos> links = (ObjectArrayList<BlockPos>) junctions.get(saved);
        links.add(pos);
        links.add(new BlockPos(-270, -2, 118));
        for (Adjustment type : Adjustment.values()) {
            Builder owner = new Builder(-17, 7, -64, 320, previews);
            start.addTerrain(owner, type);
            FFDStructureBeard expected = owner.build();
            Supplier<FFDStructureBeard> task = previews.capture(-17, 7, -64, 320);
            check(task != null && previews.capture(-99, 7, -64, 320) == null);
            bounds.offset(1, 0, 0);
            pos.setY(-8);
            FutureTask<FFDStructureBeard> future = new FutureTask<>(task::get);
            new Thread(future).start();
            FFDStructureBeard prediction = future.get();
            check(expected.matches(prediction) && owner.confirm(prediction) == prediction);
            check(prediction.hasTrialChamber() == (type == Adjustment.ENCAPSULATE));
            Builder changed = new Builder(-17, 7, -64, 320);
            start.addTerrain(changed, type);
            check(!changed.confirm(prediction).matches(prediction));
            bounds.offset(-1, 0, 0);
            pos.setY(-17);
            java.util.Collections.swap(links, 0, 1);
            Builder reordered = new Builder(-17, 7, -64, 320);
            start.addTerrain(reordered, type);
            check(reordered.confirm(prediction) != prediction);
            java.util.Collections.swap(links, 0, 1);
            Builder confirmed = new Builder(-17, 7, -64, 320);
            start.addTerrain(confirmed, type);
            check(confirmed.confirm(prediction) == prediction);
        }
        System.out.println("Beard OK: detached mutable bounds and junctions, all four adjustments, exact ordered reuse");
    }

    private static void compareDiscovery() {
        World world = new GenerationWorld() {
            private final MapStorage storage = new MapStorage(null);
            @Override public MapStorage getPerWorldStorage() { return storage; }
        };
        Probe vanilla = new Probe(false);
        Probe indexed = new Probe(true);
        Random random = new Random(3527129814L);
        for (int i = 0; i < 3000; i++) {
            int x = random.nextInt(257) - 128;
            int z = random.nextInt(257) - 128;
            for (int pass = 0; pass < 2; pass++) {
                vanilla.enabled = indexed.enabled = pass == 1;
                vanilla.generate(world, x, z, null);
                indexed.generate(world, x, z, null);
                check(vanilla.next() == indexed.next());
                check(vanilla.order == indexed.order && vanilla.count == indexed.count);
            }
        }
        check(indexed.count > 30 && indexed.lookups < vanilla.lookups);
        System.out.println("Discovery OK: visits=" + vanilla.lookups + " -> " + indexed.lookups
                + ", starts=" + indexed.count + ", 6000 identical RNG tails");
    }

    private static final class Probe extends FFDSpacedStructure {
        final boolean indexed;
        boolean enabled;
        int lookups;
        int count;
        long order;
        Probe(boolean indexed) {
            super(24, 8, 20083232);
            range = 9;
            this.indexed = indexed;
            if (indexed) structureMap = FFDStructureStarts.index(structureMap, false);
        }
        @Override public String getStructureName() { return indexed ? "indexed" : "original"; }
        @Override public boolean canSpawnStructureAtCoords(int x, int z) {
            lookups++;
            return isRegionCandidate(x, z) && enabled;
        }
        @Override protected StructureStart getStructureStart(int x, int z) {
            count++;
            order = 31 * order + ChunkPos.asLong(x, z) + rand.nextLong();
            return new FFDJigsawStructureStart();
        }
        @Override public BlockPos getNearestStructurePos(World world, BlockPos pos, boolean unexplored) { return null; }
        long next() { return rand.nextLong(); }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
