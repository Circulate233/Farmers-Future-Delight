package xy177.farmersfuturedelight.common.world.modern;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.minecraft.block.state.IBlockState;
import xy177.farmersfuturedelight.common.world.terrain.FFDModernWorldgenData;

final class ModernNeighborStates {
    private final AtomicReferenceArray<AtomicReferenceArray<IBlockState>> pages =
            new AtomicReferenceArray<>(FFDModernWorldgenData.HEIGHT);
    private final AtomicInteger populated = new AtomicInteger();
    private final AtomicInteger sectionMask = new AtomicInteger();

    IBlockState get(int localX, int blockY, int localZ) {
        int height = blockY - FFDModernWorldgenData.MIN_Y;
        AtomicReferenceArray<IBlockState> page = pages.get(pageIndex(localX, height, localZ));
        return page == null ? null : page.get(offset(localX, height, localZ));
    }

    void remember(int localX, int blockY, int localZ, IBlockState state) {
        int height = blockY - FFDModernWorldgenData.MIN_Y;
        int pageIndex = pageIndex(localX, height, localZ);
        AtomicReferenceArray<IBlockState> page = pages.get(pageIndex);
        if (page == null) {
            AtomicReferenceArray<IBlockState> created = new AtomicReferenceArray<>(4 * 4 * 16);
            if (pages.compareAndSet(pageIndex, null, created)) {
                page = created;
                int bit = 1 << (height >> 4);
                for (int mask = sectionMask.get(); (mask & bit) == 0; mask = sectionMask.get()) {
                    if (sectionMask.compareAndSet(mask, mask | bit)) break;
                }
            } else {
                page = pages.get(pageIndex);
            }
        }
        if (page.compareAndSet(offset(localX, height, localZ), null, state)) populated.incrementAndGet();
    }

    int populatedStates() {
        return populated.get();
    }

    int allocatedSections() {
        return Integer.bitCount(sectionMask.get());
    }

    private static int pageIndex(int localX, int height, int localZ) {
        return (height & ~15) | (localZ & 12) | (localX & 15) >> 2;
    }

    private static int offset(int localX, int height, int localZ) {
        return (height & 15) << 4 | (localZ & 3) << 2 | localX & 3;
    }
}
