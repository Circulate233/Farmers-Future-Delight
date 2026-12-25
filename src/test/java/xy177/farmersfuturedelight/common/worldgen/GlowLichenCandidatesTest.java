package xy177.farmersfuturedelight.common.worldgen;

import net.minecraft.util.BitArray;

import java.util.Arrays;
import java.util.Random;

/** Standalone differential check against Minecraft's packed section storage. */
public final class GlowLichenCandidatesTest {
    public static void main(String[] args) {
        Random random = new Random(3527129814L);
        int cases = 0;
        for (int bits = 4; bits <= 8; bits++) {
            for (int kinds = 0; kinds <= 5; kinds++) {
                for (int repeat = 0; repeat < 40; repeat++) {
                    int range = 1 << bits;
                    boolean[] matching = new boolean[range];
                    int[] ids = new int[kinds];
                    for (int j = 0; j < kinds; j++) {
                        int id = j == 0 ? (repeat % 2 == 0 ? 0 : range - 1) : random.nextInt(range);
                        while (matching[id]) id = random.nextInt(range);
                        matching[id] = true;
                        ids[j] = id;
                    }
                    BitArray data = new BitArray(bits, 4096);
                    for (int i = 0; i < 4096; i++) {
                        int id;
                        do id = random.nextInt(range); while (matching[id]);
                        data.setAt(i, id);
                    }
                    if (kinds != 0) {
                        int hits = repeat < 34 ? repeat : 90;
                        for (int j = 0; j < hits; j++) {
                            int pos = j == 0 ? 4095 : j == 1 ? 0 : j == 2 ? 64 / bits : random.nextInt(4096);
                            data.setAt(pos, ids[j % kinds]);
                        }
                    }
                    short[] expected = new short[32];
                    int count = 0;
                    for (int i = 0; i < 4096; i++) {
                        if (matching[data.getAt(i)]) {
                            if (count == expected.length) {
                                count = -1;
                                break;
                            }
                            int x = i & 15, z = (i >>> 4) & 15, y = i >>> 8;
                            expected[count++] = (short) (x * 256 + z * 16 + y);
                        }
                    }
                    short[] actual = new short[32];
                    int found = GlowLichenCandidates.collect(data, bits, matching, actual);
                    if (found != count || count >= 0 && !Arrays.equals(actual, expected)) {
                        throw new AssertionError(bits + " bits, " + kinds + " kinds, case " + repeat);
                    }
                    cases++;
                }
            }
        }
        System.out.println("GlowLichenCandidates OK, packed sections=" + cases);
    }
}
