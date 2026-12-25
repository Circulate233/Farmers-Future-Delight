package xy177.farmersfuturedelight.common.worldgen;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapDecoration;
import net.minecraft.world.storage.MapData;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.function.IntUnaryOperator;

public final class FFDOceanLoot {
    private static final int SLOT_COUNT = 27;
    private static final String MAP_TOKEN = "FFDPrivateOceanMap";

    private FFDOceanLoot() {}

    @FunctionalInterface
    public interface MapLocator {
        @Nullable BlockPos locate(BlockPos origin, int radius);
    }

    public static boolean eager(NBTTagCompound payload) {
        return payload.getBoolean("Eager");
    }

    public static ChestLoot prepare(WorldServer world, BlockPos pos, NBTTagCompound payload, MapLocator locator) {
        if (!world.isCallingFromMinecraftThread() || !eager(payload)) {
            throw new IllegalStateException("Eager ocean loot requires the world thread");
        }
        ResourceLocation table = table(payload);
        TileEntityChest chest = new TileEntityChest() {
            @Override public void markDirty() {}
        };
        chest.setWorld(world);
        if (payload.hasKey("Template", 10)) chest.readFromNBT(payload.getCompoundTag("Template").copy());
        chest.setPos(pos.toImmutable());
        chest.setLootTable(table, payload.getLong("Seed"));
        ObjectArrayList<BlockPos> targets = new ObjectArrayList<>();
        FFDBuriedTreasureMapFunction.prepare(pos, origin -> {
            BlockPos target = locator.locate(origin, 100);
            if (target == null) return ItemStack.EMPTY;
            ItemStack map = new ItemStack(Items.FILLED_MAP);
            MapData.addTargetDecoration(map, target, "+", MapDecoration.Type.TARGET_X);
            map.setTranslatableName("filled_map.buried_treasure");
            map.getTagCompound().setInteger(MAP_TOKEN, targets.size());
            targets.add(target.toImmutable());
            return map;
        }, () -> chest.fillWithLoot(null));
        return freeze(chest, targets);
    }

    public static void installLazy(TileEntityChest chest, NBTTagCompound payload) {
        if (eager(payload)) throw new IllegalArgumentException("Expected a deferred loot table");
        requireOwner(chest);
        chest.setLootTable(table(payload), payload.getLong("Seed"));
        chest.markDirty();
    }

    private static ResourceLocation table(NBTTagCompound payload) {
        if (!payload.hasKey("Table", 8) || !payload.hasKey("Seed", 4) || !payload.hasKey("Eager", 1)) {
            throw new IllegalArgumentException("Invalid ocean chest loot");
        }
        ResourceLocation table = new ResourceLocation(payload.getString("Table"));
        if (!FFDOceanStructures.isOceanLootTable(table)) throw new IllegalArgumentException("Unknown ocean loot table");
        return table;
    }

    private static void requireOwner(TileEntityChest chest) {
        if (!(chest.getWorld() instanceof WorldServer)
                || !((WorldServer) chest.getWorld()).isCallingFromMinecraftThread()) {
            throw new IllegalStateException("Ocean chest installation requires the world thread");
        }
    }

    private static ChestLoot freeze(TileEntityChest chest, ObjectArrayList<BlockPos> rawTargets) {
        NBTTagCompound[] stacks = new NBTTagCompound[SLOT_COUNT];
        int[] maps = new int[SLOT_COUNT];
        Arrays.fill(maps, -1);
        int[] mapped = new int[rawTargets.size()];
        Arrays.fill(mapped, -1);
        ObjectArrayList<BlockPos> targets = new ObjectArrayList<>(mapped.length);
        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            ItemStack stack = chest.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            NBTTagCompound data = stack.writeToNBT(new NBTTagCompound());
            NBTTagCompound tag = data.getCompoundTag("tag");
            if (stack.getItem() == Items.FILLED_MAP && tag.hasKey(MAP_TOKEN, 3)) {
                int token = tag.getInteger(MAP_TOKEN);
                if (token < 0 || token >= mapped.length) throw new IllegalStateException("Unknown private map");
                if (mapped[token] < 0) {
                    mapped[token] = targets.size();
                    targets.add(rawTargets.get(token));
                }
                maps[slot] = mapped[token];
                tag.removeTag(MAP_TOKEN);
            }
            stacks[slot] = data;
        }
        return new ChestLoot(stacks, maps, targets.toArray(new BlockPos[targets.size()]));
    }

    public static final class ChestLoot {
        private final NBTTagCompound[] stacks;
        private final int[] maps;
        private final BlockPos[] targets;

        private ChestLoot(NBTTagCompound[] stacks, int[] maps, BlockPos[] targets) {
            this.stacks = stacks;
            this.maps = maps;
            this.targets = targets;
        }

        public int mapCount() { return targets.length; }
        public BlockPos mapTarget(int index) { return targets[index]; }
        public int mapAtSlot(int slot) { return maps[slot]; }

        public NBTTagCompound save() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("Version", 1);
            NBTTagList items = new NBTTagList();
            NBTTagList targetsList = new NBTTagList();
            for (int i = 0, count = targets.length; i < count; i++) {
                NBTTagCompound target = new NBTTagCompound();
                target.setLong("Position", targets[i].toLong());
                targetsList.appendTag(target);
            }
            for (int slot = 0; slot < SLOT_COUNT; slot++) {
                if (stacks[slot] == null) continue;
                NBTTagCompound entry = new NBTTagCompound();
                entry.setInteger("Slot", slot);
                entry.setTag("Stack", stacks[slot].copy());
                if (maps[slot] >= 0) entry.setInteger("Map", maps[slot]);
                items.appendTag(entry);
            }
            tag.setTag("Items", items);
            tag.setTag("Targets", targetsList);
            return tag;
        }

        public static ChestLoot restore(NBTTagCompound tag) {
            if (tag.getInteger("Version") != 1 || !tag.hasKey("Items", 9) || !tag.hasKey("Targets", 9)) {
                throw new IllegalArgumentException("Invalid ocean inventory");
            }
            NBTTagList targetList = tag.getTagList("Targets", 10);
            BlockPos[] targets = new BlockPos[targetList.tagCount()];
            if (targets.length > SLOT_COUNT) throw new IllegalArgumentException("Too many ocean maps");
            for (int i = 0, count = targets.length; i < count; i++) {
                NBTTagCompound target = targetList.getCompoundTagAt(i);
                if (!target.hasKey("Position", 4)) throw new IllegalArgumentException("Invalid ocean map target");
                targets[i] = BlockPos.fromLong(target.getLong("Position"));
            }
            NBTTagCompound[] stacks = new NBTTagCompound[SLOT_COUNT];
            int[] maps = new int[SLOT_COUNT];
            Arrays.fill(maps, -1);
            NBTTagList items = tag.getTagList("Items", 10);
            for (int i = 0, count = items.tagCount(); i < count; i++) {
                NBTTagCompound entry = items.getCompoundTagAt(i);
                int slot = entry.getInteger("Slot");
                if (!entry.hasKey("Slot", 3) || slot < 0 || slot >= SLOT_COUNT || stacks[slot] != null
                        || !entry.hasKey("Stack", 10)) throw new IllegalArgumentException("Invalid ocean inventory slot");
                if (entry.hasKey("Map", 3)) {
                    int map = entry.getInteger("Map");
                    if (map < 0 || map >= targets.length) throw new IllegalArgumentException("Invalid ocean inventory map");
                    maps[slot] = map;
                }
                stacks[slot] = entry.getCompoundTag("Stack").copy();
            }
            return new ChestLoot(stacks, maps, targets);
        }

        public void install(TileEntityChest chest, IntUnaryOperator mapIdAt) {
            requireOwner(chest);
            int[] ids = new int[targets.length];
            for (int i = 0, count = ids.length; i < count; i++) {
                ids[i] = mapIdAt.applyAsInt(i);
                if (ids[i] < 0) throw new IllegalArgumentException("Invalid ocean map ID");
            }
            ItemStack[] inventory = new ItemStack[SLOT_COUNT];
            for (int slot = 0; slot < SLOT_COUNT; slot++) {
                ItemStack stack = stacks[slot] == null ? ItemStack.EMPTY : new ItemStack(stacks[slot].copy());
                if (maps[slot] >= 0) {
                    if (stack.getItem() != Items.FILLED_MAP) throw new IllegalStateException("Invalid ocean map item");
                    stack.setItemDamage(ids[maps[slot]]);
                }
                inventory[slot] = stack;
            }
            chest.setLootTable(null, 0);
            for (int slot = 0; slot < SLOT_COUNT; slot++) chest.setInventorySlotContents(slot, inventory[slot]);
            chest.markDirty();
        }
    }
}
