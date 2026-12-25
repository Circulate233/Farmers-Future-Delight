package xy177.farmersfuturedelight.common.worldgen;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Random;

/** Fixed-seed output from the pre-optimization implementation, including every chunk edge. */
public final class WorldGenModernCarversTest {
    public static void main(String[] args) {
        long[] seeds = {3527129814L, -1L, Long.MIN_VALUE};
        long[] expected = {-213934122038252931L, 7001212755934666908L, -6921420219851163945L};
        for (int i = 0; i < seeds.length; i++) {
            long hash = sample(seeds[i]);
            System.out.println("WorldGenModernCarvers seed=" + seeds[i] + " hash=" + hash);
            if (hash != expected[i]) throw new AssertionError("Changed carver output");
        }
    }

    private static long sample(long seed) {
        WorldGenModernCarvers gen = new WorldGenModernCarvers(seed);
        Random random = new Random(seed);
        long hash = 1;
        WorldGenModernCarvers.CarvingMask origin = gen.maskForChunk(0, 0);
        for (int i = 0; i < 160; i++) {
            int x = i < 144 ? i % 16 - 8 : random.nextInt(3000000) - 1500000;
            int z = i < 144 ? i / 16 - 4 : random.nextInt(3000000) - 1500000;
            WorldGenModernCarvers.CarvingMask mask = gen.maskForChunk(x, z);
            if (mask != gen.maskForChunk(x, z)) throw new AssertionError("Missed hot mask");
            BitSet seen = new BitSet();
            for (int y = -63; y <= 312; y++) {
                for (int localZ = 0; localZ < 16; localZ++) {
                    for (int localX = 0; localX < 16; localX++) {
                        if (mask.contains(localX, y, localZ)) seen.set((y + 63) * 256 + localZ * 16 + localX);
                    }
                }
            }
            hash = hash * 31 + Arrays.hashCode(seen.toLongArray());
            for (int face = 0; face < 4; face++) {
                boolean xAxis = face < 2;
                int edge = (face & 1) * 15;
                int[] actual = mask.edgeEntries(edge, xAxis);
                int n = 0;
                for (int offset = 0; offset < 16; offset++) {
                    for (int y = -63; y <= 312; y++) {
                        if (!mask.contains(xAxis ? edge : offset, y, xAxis ? offset : edge)) continue;
                        if (n >= actual.length || actual[n++] != (offset << 9) + y + 63) {
                            throw new AssertionError("Incorrect edge entry at " + x + "," + z);
                        }
                    }
                }
                if (n != actual.length) throw new AssertionError("Extra edge entry");
                hash = hash * 31 + Arrays.hashCode(actual);
            }
        }
        // Force eviction independently of when the center was last visited above.
        for (int i = 1; i <= 130; i++) gen.maskForChunk(600 + i, -3);
        WorldGenModernCarvers.CarvingMask replay = gen.maskForChunk(0, 0);
        if (origin == replay) throw new AssertionError("Mask cache exceeded its bound");
        for (int y = -64; y < 320; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    if (origin.contains(x, y, z) != replay.contains(x, y, z)) throw new AssertionError("Replay");
                }
            }
        }
        return hash;
    }
}
