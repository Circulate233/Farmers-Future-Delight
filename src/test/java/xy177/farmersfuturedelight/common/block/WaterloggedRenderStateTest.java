package xy177.farmersfuturedelight.common.block;

import net.minecraft.block.properties.IProperty;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.common.property.ExtendedBlockState;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.common.property.IUnlistedProperty;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Run main on the test runtime classpath. Pass --ctm with CTM in the same mappings as Minecraft. */
public final class WaterloggedRenderStateTest {
    private static final IUnlistedProperty<?>[] KEYS = WaterloggedPlantFluid.extendedProperties();
    private static final PropertyBool LISTED = PropertyBool.create("wet");
    private static volatile IExtendedBlockState sink;

    public static void main(String[] args) throws Exception {
        IExtendedBlockState clean = clean(KEYS);
        for (int mask = 0; mask < 64; mask++) {
            Object[] values = sample(mask);
            compare(clean, values);
            compare((IExtendedBlockState) clean.withProperty(LISTED, !clean.getValue(LISTED)), values);
        }
        check(clean.getUnlistedProperties().values().stream().noneMatch(java.util.Optional::isPresent),
                "rendering changed the source");
        IExtendedBlockState populated = render(clean, sample(0), false);
        check(render(populated, sample(0), true) == populated, "unchanged properties lost identity");
        compare(populated, sample(63));
        Object[] noName = sample(35);
        noName[13] = null;
        compare(clean, noName);
        for (int i = 6; i <= 12; i++) {
            for (float invalid : new float[] {Float.NaN, Float.NEGATIVE_INFINITY, 1.01f, -1.01f}) {
                Object[] values = sample(31);
                values[i] = invalid;
                check(rejection(clean, values, false).equals(rejection(clean, values, true)),
                        "changed Forge validation for " + KEYS[i].getName());
            }
        }
        sameDynamic(clean.withProperty(WaterloggedPlantFluid.WATER_ABOVE, true),
                new WaterloggedRenderState(clean).withProperty(WaterloggedPlantFluid.WATER_ABOVE, true).build());
        IUnlistedProperty<?>[] reordered = KEYS.clone();
        reordered[11] = KEYS[12];
        reordered[12] = KEYS[11];
        compare(clean(reordered), sample(24));
        foreignProperty();
        customWrapper();
        concurrentRenders(clean);
        if (Arrays.asList(args).contains("--ctm")) {
            // CTM uses a dummy profiler on mesh workers and the live client on thread 1.
            ExecutorService worker = Executors.newSingleThreadExecutor();
            try {
                worker.submit(() -> {
                    ctm(clean);
                    return null;
                }).get();
            } finally {
                worker.shutdownNow();
            }
        }
        measureAllocation(clean);
        System.out.println("Waterlogged render state differential checks passed");
    }

    private static IExtendedBlockState clean(IUnlistedProperty<?>[] keys) {
        // Forge's property and transition tables do not need a registered Block.
        return (IExtendedBlockState) new ExtendedBlockState(null, new IProperty<?>[] {LISTED}, keys)
                .getBaseState();
    }

    private static Object[] sample(int n) {
        return new Object[] {
                (n & 1) != 0, (n & 2) != 0, (n & 4) != 0, (n & 8) != 0,
                (n & 16) != 0, (n & 32) != 0, (n % 11) / 10f, 0.125f, 8f / 9f, 1f,
                -1f, n % 2 == 0 ? -0.0f : 0.625f, 1f, n % 3 == 0 ? "water" : "test:brine"
        };
    }

    private static void compare(IExtendedBlockState source, Object[] values) {
        IExtendedBlockState expected = render(source, values, false);
        IExtendedBlockState actual = render(source, values, true);
        sameDynamic(expected, actual);
        check(expected.getProperties() == actual.getProperties(), "listed properties changed");
        check(((BlockStateContainer.StateImplementation) expected).getPropertyValueTable()
                == ((BlockStateContainer.StateImplementation) actual).getPropertyValueTable(),
                "transition table changed");
        boolean next = !actual.getValue(LISTED);
        sameDynamic((IExtendedBlockState) expected.withProperty(LISTED, next),
                (IExtendedBlockState) actual.withProperty(LISTED, next));
        sameDynamic(expected.withProperty(WaterloggedPlantFluid.WATER_NORTH_WEST, 0.375f),
                actual.withProperty(WaterloggedPlantFluid.WATER_NORTH_WEST, 0.375f));
    }

    private static String rejection(IExtendedBlockState source, Object[] values, boolean batched) {
        try {
            render(source, values, batched);
            throw new AssertionError("invalid render value accepted");
        } catch (IllegalArgumentException expected) {
            return expected.getMessage();
        }
    }

    private static void sameDynamic(IExtendedBlockState expected, IExtendedBlockState actual) {
        check(expected.getClass() == actual.getClass(), "changed runtime type");
        check(expected.getClean() == actual.getClean(), "changed clean state");
        check(expected.getUnlistedProperties().equals(actual.getUnlistedProperties()), "changed values");
        check(expected.getUnlistedProperties().keySet().asList().equals(
                actual.getUnlistedProperties().keySet().asList()), "changed key order");
        for (IUnlistedProperty<?> key : KEYS) {
            check(java.util.Objects.equals(expected.getValue(key), actual.getValue(key)), key.getName());
        }
    }

    private static IExtendedBlockState render(IExtendedBlockState state, Object[] values, boolean batched) {
        if (batched) {
            WaterloggedRenderState builder = new WaterloggedRenderState(state);
            for (int i = 0; i < KEYS.length; i++) {
                put(builder, KEYS[i], values[i]);
            }
            return builder.build();
        }
        for (int i = 0; i < KEYS.length; i++) {
            state = original(state, KEYS[i], values[i]);
        }
        return state;
    }

    private static <T> void put(WaterloggedRenderState builder, IUnlistedProperty<T> key, Object value) {
        builder.withProperty(key, key.getType().cast(value));
    }

    private static <T> IExtendedBlockState original(IExtendedBlockState state, IUnlistedProperty<T> key,
                                                   Object value) {
        return state.withProperty(key, key.getType().cast(value));
    }

    private static void foreignProperty() {
        IUnlistedProperty<String> extra = new IUnlistedProperty<String>() {
            public String getName() { return "other_mod"; }
            public boolean isValid(String value) { return value != null; }
            public Class<String> getType() { return String.class; }
            public String valueToString(String value) { return value; }
        };
        IUnlistedProperty<?>[] keys = Arrays.copyOf(KEYS, KEYS.length + 1);
        keys[KEYS.length] = extra;
        IExtendedBlockState state = clean(keys).withProperty(extra, "retained");
        compare(state, sample(14));
        check("retained".equals(render(state, sample(14), true).getValue(extra)), "lost foreign value");
    }

    private static void customWrapper() {
        List<Object> writes = new ArrayList<>();
        IExtendedBlockState wrapper = (IExtendedBlockState) Proxy.newProxyInstance(
                WaterloggedRenderStateTest.class.getClassLoader(), new Class<?>[] {IExtendedBlockState.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("withProperty")) {
                        throw new AssertionError("inspected custom wrapper via " + method);
                    }
                    writes.add(args[0]);
                    return proxy;
                });
        WaterloggedRenderState builder = new WaterloggedRenderState(wrapper);
        Object[] sample = sample(21);
        for (int i = 0; i < KEYS.length; i++) {
            put(builder, KEYS[i], sample[i]);
            check(writes.size() == i + 1 && writes.get(i) == KEYS[i], "delayed custom callback");
        }
        check(builder.build() == wrapper, "replaced custom wrapper");
    }

    private static void concurrentRenders(IExtendedBlockState state) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> checks = new ArrayList<>();
            for (int i = 0; i < 128; i++) {
                final int sample = i;
                checks.add(workers.submit(() -> compare(state, sample(sample))));
            }
            for (Future<?> check : checks) {
                check.get();
            }
        } finally {
            workers.shutdownNow();
        }
    }

    private static void ctm(IExtendedBlockState clean) throws Exception {
        Class<?> type = Class.forName("team.chisel.ctm.client.state.CTMExtendedState");
        IBlockAccess world = (IBlockAccess) Proxy.newProxyInstance(type.getClassLoader(),
                new Class<?>[] {IBlockAccess.class}, (proxy, method, args) -> {
                    throw new AssertionError("unexpected world access");
                });
        for (int y : new int[] {-72, 351}) {
            BlockPos pos = new BlockPos(-23, y, 42);
            IExtendedBlockState wrapper = (IExtendedBlockState) type
                    .getConstructor(IBlockState.class, IBlockAccess.class, BlockPos.class)
                    .newInstance(clean, world, pos);
            IExtendedBlockState result = render(wrapper, sample(17), true);
            sameDynamic(render(wrapper, sample(17), false), result);
            check(type.getMethod("getWorld").invoke(result) == world, "CTM world changed");
            check(type.getMethod("getPos").invoke(result) == pos, "CTM position changed");
        }
        System.out.println("CTM world and position checks passed");
    }

    private static void measureAllocation(IExtendedBlockState clean) {
        java.lang.management.ThreadMXBean raw = ManagementFactory.getThreadMXBean();
        if (!(raw instanceof com.sun.management.ThreadMXBean)) return;
        com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) raw;
        if (!bean.isThreadAllocatedMemorySupported() || !bean.isThreadAllocatedMemoryEnabled()) return;
        Object[] values = sample(27);
        for (int i = 0; i < 2000; i++) sink = render(clean, values, (i & 1) == 0);
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 4000; i++) sink = render(clean, values, false);
        long middle = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 4000; i++) sink = render(clean, values, true);
        long after = bean.getThreadAllocatedBytes(id);
        System.out.println("Allocated bytes/render: Forge=" + (middle - before) / 4000
                + ", batched=" + (after - middle) / 4000);
        check(after - middle < (middle - before) / 2, "batch constructor did not reduce allocation");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
