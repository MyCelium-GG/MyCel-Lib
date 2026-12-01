package my.celium.org.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

class InventoryUtilTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (Item item : new Item[] {Items.AIR, Items.DIRT, Items.STONE}) {
            // The game does this when it loads its data.
            item.builtInRegistryHolder().bindComponents(
                    DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
        }
    }

    private static Inventory inventory() {
        return new Inventory(null, new EntityEquipment());
    }

    @Test
    void fullInventoriesNeverSpillIntoArmorSlots() {
        Inventory inventory = inventory();
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            inventory.setItem(slot, new ItemStack(Items.DIRT, 64));
        }
        assertEquals(10, InventoryUtil.insert(inventory, new ItemStack(Items.STONE, 10)).getCount());
        for (int slot = Inventory.INVENTORY_SIZE; slot < inventory.getContainerSize(); slot++) {
            assertTrue(inventory.getItem(slot).isEmpty(), "slot " + slot);
        }
    }

    @Test
    void mergesBeforeUsingEmptySlotsAndIntoTheOffhand() {
        Inventory inventory = inventory();
        inventory.setItem(5, new ItemStack(Items.STONE, 60));
        assertTrue(InventoryUtil.insert(inventory, new ItemStack(Items.STONE, 10)).isEmpty());
        assertEquals(64, inventory.getItem(5).getCount());
        assertEquals(6, inventory.getItem(0).getCount());
        assertEquals(70, InventoryUtil.countItem(inventory, Items.STONE));
    }

    @Test
    void containersDecideWhatTheyAccept() {
        SimpleContainer picky = new SimpleContainer(2) {
            @Override
            public boolean canPlaceItem(int slot, ItemStack stack) {
                return slot == 1;
            }
        };
        assertTrue(InventoryUtil.insert(picky, new ItemStack(Items.STONE, 5)).isEmpty());
        assertTrue(picky.getItem(0).isEmpty());
        assertEquals(5, picky.getItem(1).getCount());
        assertEquals(3, InventoryUtil.insert(picky, new ItemStack(Items.DIRT, 3)).getCount());
    }

    @Test
    void removingTakesExactlyWhatWasAsked() {
        SimpleContainer container = new SimpleContainer(new ItemStack(Items.STONE, 5), new ItemStack(Items.DIRT, 9),
                new ItemStack(Items.STONE, 5));
        assertEquals(7, InventoryUtil.removeItem(container, Items.STONE, 7));
        assertTrue(container.getItem(0).isEmpty());
        assertEquals(3, container.getItem(2).getCount());
        assertEquals(3, InventoryUtil.removeItem(container, Items.STONE, 100));
        assertEquals(0, InventoryUtil.removeItem(container, Items.STONE, -4));
        assertEquals(9, InventoryUtil.countItem(container, Items.DIRT));
    }
}
