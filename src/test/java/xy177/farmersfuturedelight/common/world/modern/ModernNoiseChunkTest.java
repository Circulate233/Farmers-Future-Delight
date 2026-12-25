package xy177.farmersfuturedelight.common.world.modern;

import xy177.farmersfuturedelight.common.world.terrain.FFDDensityFunction;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;

import java.util.Random;
import java.util.concurrent.CancellationException;

/** Compares the sparse neighbor path against a fully evaluated chunk, including cache collisions. */
public final class ModernNoiseChunkTest {
    public static void main(String[] args) {
        FFDModernWorldgenData data = new FFDModernWorldgenData(3527129814L, 32768);
        FFDModernWorldgenData.FinalDensityComponents fields = data.finalDensityComponents();
        FFDDensityFunction[] functions = {fields.main(), fields.noodleToggle(), fields.noodleThickness(),
                fields.noodleRidgeA(), fields.noodleRidgeB()};
        int[] reads = {0};
        ModernNoiseChunk.NodeSource source = (x, y, z) -> {
            reads[0]++;
            double[] values = new double[functions.length];
            for (int i = 0; i < functions.length; i++) values[i] = functions[i].sample(x, y, z);
            return values;
        };
        ModernNoiseChunk full = new ModernNoiseChunk(source, -17, 3, false);
        ModernNoiseChunk neighbor = new ModernNoiseChunk(source, -17, 3, true);
        reads[0] = 0;
        ModernNoiseChunk.Column column = neighbor.column(15, 0);
        for (int y = -64; y < 320; y++) same(full.sample(15, y, 0), column.sample(y));
        int sequential = reads[0];
        if (sequential != 4 * 49) throw new AssertionError("Unexpected corner reads " + sequential);
        Random random = new Random(7262385L);
        ModernNoiseChunk.Column[] columns = new ModernNoiseChunk.Column[256];
        for (int i = 0; i < 256; i++) columns[i] = neighbor.column(i & 15, i >>> 4);
        for (int i = 0; i < 4096; i++) {
            int x = random.nextInt(16), z = random.nextInt(16), y = random.nextInt(400) - 72;
            double expected = full.sample(x, y, z);
            same(expected, neighbor.sample(x, y, z));
            same(expected, columns[x + z * 16].sample(y));
        }
        neighbor.sample(0, -64, 0);
        Thread.currentThread().interrupt();
        try {
            neighbor.sample(15, 319, 15);
            throw new AssertionError("Missing cancellation");
        } catch (CancellationException expected) {
            if (!Thread.interrupted()) throw new AssertionError("Interrupt flag was consumed");
        }
        same(full.sample(15, 319, 15), neighbor.sample(15, 319, 15));
        System.out.println("ModernNoiseChunk OK, column node reads 384 -> " + sequential);
    }

    private static void same(double expected, double actual) {
        if (Double.doubleToRawLongBits(expected) != Double.doubleToRawLongBits(actual)) {
            throw new AssertionError(expected + " != " + actual);
        }
    }
}
