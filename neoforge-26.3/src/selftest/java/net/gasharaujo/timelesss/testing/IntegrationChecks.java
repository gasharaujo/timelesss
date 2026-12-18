package net.gasharaujo.timelesss.testing;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import java.util.function.Supplier;
import net.gasharaujo.timelesss.TimelesssMod;
import net.gasharaujo.timelesss.item.TimelesssAccelerator;
import net.gasharaujo.timelesss.item.TimelesssItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;

final class IntegrationChecks {
    private static final String BIB = "com.mowmaster.bibliomania.Blocks.";

    static void run(ServerLevel level) throws Exception {
        if (!ModList.get().isLoaded("bibliomania")) {
            if (ModList.get().isLoaded("curios")) CuriosChecks.run(level);
            return;
        }

        long now = level.getGameTime();
        BlockPos pos = new BlockPos(0, 100, 3);
        level.getChunkAt(pos);
        BlockEntity barter = place(level, pos, "BARTER_BOOK");
        Object contents = barter.getClass().getMethod("getContents").invoke(barter);
        contents = invoke(contents, "withPiglin", new Class<?>[0]);
        contents = invoke(contents, "withGold", new Class<?>[]{int.class}, 16);
        contents = invoke(contents, "withNextDrop", new Class<?>[]{long.class}, now + 80);
        barter.getClass().getMethod("setContents", contents.getClass()).invoke(barter, contents);
        ItemStack accelerator = new ItemStack(TimelesssMod.TIMELESSS.get());
        TimelesssItem.setMultiplier(accelerator, 1);
        require(TimelesssAccelerator.accelerateBlock(PlatformChecks.player(level), level, pos, Direction.UP, accelerator),
            "personal book acceleration");
        Object after = barter.getClass().getMethod("getContents").invoke(barter);
        require(deadline(after, "nextDrop") == now + 60, "placed barter deadline advanced by 20 ticks");

        String[] timedBooks = {"MOB_BOOK", "ESSENCE_BOOK", "VILLAGER_BOOK"};
        String[] timers = {"nextDrop", "nextSpawn", "restockAt"};
        Object[] timedContents = new Object[timedBooks.length];
        for (int index = 0; index < timedBooks.length; index++) {
            BlockEntity placed = place(level, pos, timedBooks[index]);
            Method get = placed.getClass().getMethod("getContents");
            Object value = get.invoke(placed);
            if (index == 0) {
                value = invoke(value, "withCaptured", new Class<?>[]{EntityType.class, DataComponentMap.class},
                    EntityTypes.CHICKEN, DataComponentMap.EMPTY);
            } else if (index == 1) {
                value = invoke(value, "withType", new Class<?>[]{EntityType.class, DataComponentMap.class},
                    EntityTypes.ZOMBIE, DataComponentMap.EMPTY);
                value = invoke(value, "withEssence", new Class<?>[]{float.class}, 100f);
            }
            value = withDeadline(value, timers[index], now + 80);
            timedContents[index] = value;
            placed.getClass().getMethod("setContents", value.getClass()).invoke(placed, value);
            require(TimelesssAccelerator.accelerateBoundBlock(level, pos, 20), "placed " + timedBooks[index]);
            require(deadline(get.invoke(placed), timers[index]) == now + 60, timedBooks[index] + " deadline advanced");
        }

        BlockEntity shelf = place(level, pos, "BOOKCASE");
        ItemStack book = new ItemStack(block("BARTER_BOOK").asItem());
        Method itemSetter = book.getItem().getClass().getMethod("setContents", ItemStack.class, contents.getClass());
        itemSetter.invoke(null, book, contents);
        shelf.getClass().getMethod("setBook", int.class, ItemStack.class).invoke(shelf, 0, book);

        ItemStack crop = new ItemStack(block("CROP_BOOK").asItem());
        Object cropContents = crop.getItem().getClass().getMethod("contents", ItemStack.class).invoke(null, crop);
        cropContents = invoke(cropContents, "withSoil", new Class<?>[]{Block.class}, Blocks.DIRT);
        cropContents = invoke(cropContents, "withSeed", new Class<?>[]{net.minecraft.world.item.Item.class}, Items.WHEAT_SEEDS);
        cropContents = invoke(cropContents, "withNextTick", new Class<?>[]{long.class}, now + 80);
        crop.getItem().getClass().getMethod("setContents", ItemStack.class, cropContents.getClass()).invoke(null, crop, cropContents);
        shelf.getClass().getMethod("setBook", int.class, ItemStack.class).invoke(shelf, 1, crop);

        for (int index = 0; index < timedBooks.length; index++) {
            ItemStack timed = new ItemStack(block(timedBooks[index]).asItem());
            Method setter = timed.getItem().getClass().getDeclaredMethod("setContents", ItemStack.class, timedContents[index].getClass());
            setter.setAccessible(true);
            setter.invoke(null, timed, timedContents[index]);
            shelf.getClass().getMethod("setBook", int.class, ItemStack.class).invoke(shelf, index + 2, timed);
        }
        require(TimelesssAccelerator.accelerateBoundBlock(level, pos, 20), "shelf network acceleration");
        Method getBook = shelf.getClass().getMethod("getBook", int.class);
        ItemStack stored = (ItemStack) getBook.invoke(shelf, 0);
        after = stored.getItem().getClass().getMethod("contents", ItemStack.class).invoke(null, stored);
        require(deadline(after, "nextDrop") == now + 60, "shelved barter deadline advanced");
        stored = (ItemStack) getBook.invoke(shelf, 1);
        after = stored.getItem().getClass().getMethod("contents", ItemStack.class).invoke(null, stored);
        require(deadline(after, "nextTick") == now + 60, "shelved crop deadline advanced");
        for (int index = 0; index < timedBooks.length; index++) {
            stored = (ItemStack) getBook.invoke(shelf, index + 2);
            after = stored.getItem().getClass().getMethod("contents", ItemStack.class).invoke(null, stored);
            require(deadline(after, timers[index]) == now + 60, "shelved " + timedBooks[index] + " deadline advanced");
        }
        require(level.getGameTime() == now, "world clock remains stable");
        System.out.println("TIMELESSS_BIBLIOMANIA_SELFTEST_PASSED");
        if (ModList.get().isLoaded("curios")) CuriosChecks.run(level);
    }

    private static Block block(String field) throws Exception {
        return (Block) ((Supplier<?>) Class.forName(BIB + "BlockRegistry").getField(field).get(null)).get();
    }

    private static BlockEntity place(ServerLevel level, BlockPos pos, String field) throws Exception {
        level.setBlockAndUpdate(pos, block(field).defaultBlockState());
        BlockEntity entity = level.getBlockEntity(pos);
        require(entity != null, field + " was placed");
        return entity;
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        return target.getClass().getMethod(name, types).invoke(target, args);
    }

    private static Object withDeadline(Object contents, String timer, long deadline) throws Exception {
        RecordComponent[] fields = contents.getClass().getRecordComponents();
        Class<?>[] types = new Class<?>[fields.length];
        Object[] values = new Object[fields.length];
        for (int index = 0; index < fields.length; index++) {
            types[index] = fields[index].getType();
            values[index] = fields[index].getName().equals(timer) ? deadline : fields[index].getAccessor().invoke(contents);
        }
        return contents.getClass().getConstructor(types).newInstance(values);
    }

    private static long deadline(Object contents, String name) throws Exception {
        return (long) contents.getClass().getMethod(name).invoke(contents);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
