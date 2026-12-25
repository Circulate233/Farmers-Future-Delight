package xy177.farmersfuturedelight.common.entity;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.ai.EntityAIBase;
import net.minecraft.entity.monster.EntitySlime;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import xy177.farmersfuturedelight.common.world.GenerationWorld;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

public final class FrogMovementTest {
    public static void main(String[] args) throws Exception {
        Bootstrap.register();
        GenerationWorld world = new GenerationWorld() {
            @Override public IBlockState getBlockState(BlockPos pos) { return Blocks.AIR.getDefaultState(); }
        };
        EntityFrog frog = new EntityFrog(world);
        frog.setSilent(true);
        frog.setPosition(0, 64, 0);
        Vec3d launch = new Vec3d(-0.25D, 0.625D, 0.375D);
        frog.motionX = frog.motionY = frog.motionZ = 10.0D;
        goal(frog, "LongJumpGoal", "launch", launch).startExecuting();
        check(frog.motionX == launch.x && frog.motionY == launch.y && frog.motionZ == launch.z);
        check(frog.isAirBorne && frog.getFrogAction() == EntityFrog.JUMP);
        EntitySlime prey = new EntitySlime(world);
        prey.setPosition(1, 63.75D, -0.5D);
        prey.motionX = prey.motionY = prey.motionZ = -10.0D;
        Vec3d pull = new Vec3d(-1, 0.25D, 0.5D).normalize().scale(0.75D);
        goal(frog, "HuntGoal", "prey", prey).updateTask();
        check(prey.motionX == pull.x && prey.motionY == pull.y && prey.motionZ == pull.z);
        check(frog.getFrogAction() == EntityFrog.TONGUE);
        System.out.println("Frog server AI OK: long jump and prey pull replace all three velocity components");
    }

    private static EntityAIBase goal(EntityFrog frog, String name, String input, Object value) throws Exception {
        Class<?> type = Class.forName(EntityFrog.class.getName() + "$" + name);
        Constructor<?> constructor = type.getDeclaredConstructor(EntityFrog.class);
        constructor.setAccessible(true);
        EntityAIBase goal = (EntityAIBase) constructor.newInstance(frog);
        Field field = type.getDeclaredField(input);
        field.setAccessible(true);
        field.set(goal, value);
        return goal;
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }
}
