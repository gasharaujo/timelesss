package net.gasharaujo.timelesss.item;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Advances Bibliomania's per-book deadlines without modifying the world's clock. */
final class BibliomaniaAcceleration {
    private static final String BOOKS = "com.mowmaster.bibliomania.Blocks.";
    private static final Set<String> TIMED_BOOKS = Set.of("MobBook", "BarterBook", "EssenceBook", "VillagerBook");
    private static final Set<String> DEADLINES = Set.of(
        "breedingEnds", "nextDrop", "regrowEnds", "milkReadyAt", "nextSpawn", "restockAt", "nextTick"
    );

    private BibliomaniaAcceleration() {}

    static boolean accelerate(BlockEntity target, ServerLevel level, int ticks) {
        if (target == null || ticks <= 0) return false;
        String name = target.getClass().getName();
        if (!name.startsWith(BOOKS)) return false;
        try {
            if (name.equals(BOOKS + "Bookcase.BookcaseBlockEntity")) {
                accelerateShelf(target, level, ticks);
                return true;
            }
            String kind = name.substring(BOOKS.length()).split("\\.")[0];
            if (!TIMED_BOOKS.contains(kind)) return false;

            Method get = target.getClass().getMethod("getContents");
            Method set = target.getClass().getMethod("setContents", get.getReturnType());
            Method serverTick = target.getClass().getMethod("serverTick", ServerLevel.class);
            Clock clock = new Clock(get.getReturnType());
            for (int tick = 0; tick < ticks && !target.isRemoved(); tick++) {
                Object contents = get.invoke(target);
                Object advanced = clock.advance(contents, level.getGameTime());
                if (advanced != contents) set.invoke(target, advanced);
                serverTick.invoke(target, level);
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError error) {
            // The integration is optional and may differ in another Bibliomania version.
            return false;
        }
    }

    private static void accelerateShelf(BlockEntity shelf, ServerLevel level, int ticks)
        throws ReflectiveOperationException {
        Class<?> type = shelf.getClass();
        Method getBook = type.getMethod("getBook", int.class);
        Method serverTick = type.getMethod("serverTick", ServerLevel.class);
        int slots = type.getField("SLOTS").getInt(null);
        var paused = type.getDeclaredField("pausedUntil");
        paused.setAccessible(true);
        long[] pausedUntil = (long[]) paused.get(shelf);
        boolean changed = false;
        for (int tick = 0; tick < ticks && !shelf.isRemoved(); tick++) {
            long now = level.getGameTime();
            for (int slot = 0; slot < slots; slot++) {
                if (now < pausedUntil[slot]) continue;
                ItemStack stack = (ItemStack) getBook.invoke(shelf, slot);
                if (stack.isEmpty()) continue;
                Class<?> item = stack.getItem().getClass();
                if (!item.getName().startsWith(BOOKS)) continue;
                try {
                    Method get = item.getMethod("contents", ItemStack.class);
                    Clock clock = new Clock(get.getReturnType());
                    if (!clock.hasDeadlines()) continue;
                    Method set = item.getDeclaredMethod("setContents", ItemStack.class, get.getReturnType());
                    set.setAccessible(true);
                    Object contents = get.invoke(null, stack);
                    Object advanced = clock.advance(contents, now);
                    if (advanced != contents) {
                        set.invoke(null, stack, advanced);
                        changed = true;
                    }
                } catch (NoSuchMethodException ignored) {
                    // Storage and other books can still perform work through the shelf ticker.
                }
            }
            serverTick.invoke(shelf, level);
        }
        if (changed && !shelf.isRemoved()) {
            shelf.setChanged();
            level.sendBlockUpdated(shelf.getBlockPos(), shelf.getBlockState(), shelf.getBlockState(), 2);
        }
    }

    private static final class Clock {
        private final RecordComponent[] components;
        private final Constructor<?> constructor;
        private final boolean[] deadlines;

        Clock(Class<?> type) throws NoSuchMethodException {
            if (!type.isRecord()) throw new NoSuchMethodException(type.getName());
            components = type.getRecordComponents();
            Class<?>[] types = new Class<?>[components.length];
            deadlines = new boolean[components.length];
            for (int index = 0; index < components.length; index++) {
                types[index] = components[index].getType();
                deadlines[index] = types[index] == long.class && DEADLINES.contains(components[index].getName());
            }
            constructor = type.getConstructor(types);
        }

        boolean hasDeadlines() {
            for (boolean deadline : deadlines) if (deadline) return true;
            return false;
        }

        Object advance(Object contents, long now) throws ReflectiveOperationException {
            if (contents == null) return null;
            Object[] values = new Object[components.length];
            boolean changed = false;
            for (int index = 0; index < components.length; index++) {
                Object value = components[index].getAccessor().invoke(contents);
                // Zero is Bibliomania's sentinel for an unscheduled operation.
                if (deadlines[index] && (long) value > now && (long) value > 0) {
                    value = Math.max(1L, (long) value - 1);
                    changed = true;
                }
                values[index] = value;
            }
            return changed ? constructor.newInstance(values) : contents;
        }
    }
}
