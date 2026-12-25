package xy177.farmersfuturedelight.common;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import xy177.farmersfuturedelight.common.world.GenerationWorld;
import xy177.farmersfuturedelight.common.worldgen.BeeNestLeaves;
import xy177.farmersfuturedelight.common.worldgen.BeeNestTreeGeneration;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class BeeNestCandidatesTest {
    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        FFDConfig.beeNestAllowedLeaves = new String[]{"minecraft:leaves"};
        IBlockState log = Blocks.LOG.getDefaultState();
        IBlockState leaf = Blocks.LEAVES.getDefaultState();
        check(BeeNestLeaves.matches(leaf));
        Fixture world = new Fixture();
        Field field = BeeNestTreeGeneration.class.getDeclaredField("CURRENT");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        ThreadLocal<Object> current = (ThreadLocal<Object>) field.get(null);
        Class<?> context = Class.forName(BeeNestTreeGeneration.class.getName() + "$Context");
        Class<?> settings = Class.forName(BeeNestTreeGeneration.class.getName() + "$Settings");
        Constructor<?> create = context.getDeclaredConstructor(net.minecraft.world.IBlockAccess.class, settings);
        create.setAccessible(true);
        Method decorate = context.getDeclaredMethod("decorate", Random.class, float.class);
        decorate.setAccessible(true);
        Random random = new Random(3527129814L);
        int reads = 0, oldReads = 0;
        for (int i = 0; i < 512; i++) {
            world.states.clear();
            world.checked.clear();
            BlockPos base = new BlockPos(-512 + i, -64 + i % 330, -16 + i);
            int height = 1 + random.nextInt(14);
            BlockPos top = base.up(height - 1);
            for (int n = 0; n < height; n++) world.states.put(base.up(n).toLong(), log);
            int leafY = base.getY() + random.nextInt(height + 3);
            int dx = random.nextBoolean() ? 1 : -2;
            BlockPos leaves = new BlockPos(base.getX() + dx, leafY, base.getZ());
            world.states.put(leaves.toLong(), leaf);
            world.reads = 0;
            int expected = reference(world, base, top, log);
            oldReads += world.reads;
            world.reads = 0;
            check(FFDWorldGenerator.saplingNestY(world, base, top, log) == expected);
            reads += world.reads;
            Object work = create.newInstance(world, null);
            current.set(work);
            Set<BlockPos> logs = new LinkedHashSet<>();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            try {
                for (int n = 0; n < height * 3; n++) {
                    BlockPos trunk = base.up(random.nextInt(height)).east(n % 3);
                    logs.add(trunk);
                    world.states.put(trunk.toLong(), log);
                    BeeNestTreeGeneration.recordPlacement(world, pos.setPos(trunk), log);
                }
                world.states.put(leaves.toLong(), leaf);
                BeeNestTreeGeneration.recordPlacement(world, pos.setPos(leaves), leaf);
                BeeNestTreeGeneration.recordPlacement(world, pos.setPos(base.down(3)), log);
            } finally {
                current.remove();
            }
            boolean removed = (i & 7) == 0;
            if (removed) world.states.remove(leaves.toLong());
            Random a = new Random(i), b = new Random(i);
            List<BlockPos> candidates = new ArrayList<>();
            int min = logs.stream().mapToInt(BlockPos::getY).min().getAsInt();
            if (!removed && a.nextFloat() < 0.75F) {
                for (BlockPos trunk : logs) {
                    if (trunk.getY() != Math.max(leafY - 1, min + 1)) continue;
                    candidates.add(trunk.south());
                    candidates.add(trunk.west());
                    candidates.add(trunk.east());
                }
                Collections.shuffle(candidates, a);
            }
            decorate.invoke(work, b, 0.75F);
            check(candidates.equals(world.checked));
            check(a.nextLong() == b.nextLong());
        }
        check(reads < oldReads);
        System.out.println("Bee nests OK: 512 candidate orders, mutable positions, leaf replacements, RNG; sapling reads="
                + oldReads + " -> " + reads);
    }

    private static int reference(Fixture world, BlockPos base, BlockPos top, IBlockState trunk) {
        int lowest = top.getY() + 1;
        for (BlockPos log = base; log.getY() <= top.getY(); log = log.up()) {
            if (!FFDWorldGenerator.isVerticalLog(world, log)) continue;
            for (BlockPos pos : BlockPos.getAllInBox(log.add(-2, 0, -2), log.add(2, 1, 2))) {
                IBlockState state = world.getBlockState(pos);
                if (state.getBlock().isLeaves(state, world, pos) && BeeNestLeaves.matches(state)
                        && FFDWorldGenerator.sameVanillaTree(trunk, state)) lowest = Math.min(lowest, pos.getY());
            }
        }
        return Math.max(lowest - 1, base.getY() + 1);
    }

    private static final class Fixture extends GenerationWorld {
        final Long2ObjectOpenHashMap<IBlockState> states = new Long2ObjectOpenHashMap<>();
        final ObjectArrayList<BlockPos> checked = new ObjectArrayList<>();
        int reads;
        @Override public IBlockState getBlockState(BlockPos pos) {
            reads++;
            IBlockState state = states.get(pos.toLong());
            return state == null ? Blocks.AIR.getDefaultState() : state;
        }
        @Override public boolean isAirBlock(BlockPos pos) {
            checked.add(pos.toImmutable());
            return false;
        }
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
