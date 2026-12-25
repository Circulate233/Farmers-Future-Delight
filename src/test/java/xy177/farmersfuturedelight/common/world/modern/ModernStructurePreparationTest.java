package xy177.farmersfuturedelight.common.world.modern;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.gen.structure.StructureStart;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ModernStructurePreparationTest {
    public static void main(String[] args) throws Exception {
        Long2ObjectLinkedOpenHashMap<StructureStart> saved = new Long2ObjectLinkedOpenHashMap<>();
        saved.put(2L, new StructureStart(33, -9) {});
        saved.put(1L, new StructureStart(10, 52) {});
        ChunkPos[] target = new ChunkPos[4];
        AtomicInteger runs = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch awaited = new CountDownLatch(1);
        FutureTask<ChunkPos[]> inFlight = new FutureTask<ChunkPos[]>(() -> {
            runs.incrementAndGet();
            started.countDown();
            if (!awaited.await(5, TimeUnit.SECONDS)) throw new AssertionError("not awaited");
            return new ChunkPos[]{null, null, new ChunkPos(5, 6), new ChunkPos(7, 8)};
        }) {
            @Override
            public ChunkPos[] get() throws java.util.concurrent.ExecutionException, InterruptedException {
                awaited.countDown();
                return super.get();
            }
        };
        Thread thread = new Thread(inFlight);
        thread.start();
        check(started.await(5, TimeUnit.SECONDS));
        check(ModernStructurePreparation.applyPrepared(inFlight, target, saved));
        thread.join();
        check(target[0].equals(new ChunkPos(33, -9)) && target[1].equals(new ChunkPos(10, 52)));
        check(target[2].equals(new ChunkPos(5, 6)) && target[3].equals(new ChunkPos(7, 8)));
        check(runs.get() == 1 && !inFlight.isCancelled());
        FutureTask<ChunkPos[]> failed = new FutureTask<>(() -> { throw new IllegalStateException(); });
        failed.run();
        ChunkPos[] empty = new ChunkPos[4];
        check(!ModernStructurePreparation.applyPrepared(failed, empty, saved));
        check(empty[0] == null);
        FutureTask<ChunkPos[]> cancelled = new FutureTask<>(() -> null);
        cancelled.cancel(true);
        check(!ModernStructurePreparation.applyPrepared(cancelled, empty, saved));
        FutureTask<ChunkPos[]> redundant = new FutureTask<>(() -> null);
        check(ModernStructurePreparation.applyPrepared(redundant, new ChunkPos[2], saved));
        check(redundant.isCancelled());
        FutureTask<ChunkPos[]> interrupt = new FutureTask<>(() -> null);
        Thread.currentThread().interrupt();
        try {
            ModernStructurePreparation.applyPrepared(interrupt, empty, saved);
            throw new AssertionError("ignored interrupt");
        } catch (IllegalStateException expected) {
            check(Thread.interrupted() && interrupt.isCancelled());
        }
        System.out.println("Stronghold OK: joined once, saved prefix, cancellation, failure, full save, interrupt");
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
