package net.gasharaujo.timelesss.testing;

import java.util.Map;
import java.util.Optional;
import net.gasharaujo.timelesss.TimelesssMod;
import net.gasharaujo.timelesss.item.TimelesssItem;
import net.gasharaujo.timelesss.item.TimelesssLocator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

final class CuriosChecks {
    static void run(ServerLevel level) throws Exception {
        Class<?> types = Class.forName("top.theillusivec4.curios.api.CuriosSlotTypes");
        Map<?, ?> slots = (Map<?, ?>) types.getMethod("getDefaultPlayerSlotTypes", boolean.class).invoke(null, false);
        require(slots.containsKey("timelesss"), "custom Curios slot registered for players");
        ItemStack stack = new ItemStack(TimelesssMod.TIMELESSS.get());
        Map<?, ?> valid = (Map<?, ?>) types.getMethod("getItemSlotTypes", ItemStack.class, boolean.class)
            .invoke(null, stack, false);
        require(valid.containsKey("timelesss"), "Timelesss is eligible for its Curios slot");
        var player = PlatformChecks.advancementPlayer(level, "CuriosTest");
        Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
        Object handler = ((Optional<?>) api.getMethod("getCuriosInventory", LivingEntity.class).invoke(null, player)).orElseThrow();
        Class<?> handlerType = Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
        handlerType.getMethod("loadDatapacks").invoke(handler);
        Map<?, ?> inventorySlots = (Map<?, ?>) handlerType.getMethod("getCurios").invoke(handler);
        require(inventorySlots.containsKey("timelesss"), "Curios inventory was initialized from slot data");
        handlerType.getMethod("setEquippedCurio", String.class, int.class, ItemStack.class).invoke(handler, "timelesss", 0, stack);
        ItemStack equipped = TimelesssLocator.resolve(player, TimelesssLocator.CURIO, 0);
        require(equipped.is(TimelesssMod.TIMELESSS.get()), "equipped Curio located");
        TimelesssItem.setMultiplier(equipped, 4);
        require(TimelesssItem.getMultiplier(TimelesssLocator.resolve(player, TimelesssLocator.CURIO, 0)) == 4,
            "equipped Curio multiplier persists");
        System.out.println("TIMELESSS_CURIOS_SELFTEST_PASSED");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
