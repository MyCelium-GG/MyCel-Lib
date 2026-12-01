package my.celium.org.util;

import java.util.function.Predicate;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Small cohesive inventory helpers over vanilla {@link Container}.
 * Slot counts are small; all scans are linear and allocation-free in spirit.
 */
public final class InventoryUtil {
    private InventoryUtil() {
    }

    /**
     * Counts the items in {@code container} matching {@code filter}.
     *
     * @param container the inventory
     * @param filter    which stacks count
     * @return the total item count, summed over stacks
     */
    public static int count(Container container, Predicate<ItemStack> filter) {
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /**
     * Counts the items in {@code player}'s inventory matching {@code filter}.
     *
     * @param player the player
     * @param filter which stacks count
     * @return the total item count, summed over stacks
     */
    public static int count(Player player, Predicate<ItemStack> filter) {
        return count(player.getInventory(), filter);
    }

    /**
     * Counts the items of one kind in {@code container}.
     *
     * @param container the inventory
     * @param item      the item
     * @return the total item count
     */
    public static int countItem(Container container, Item item) {
        return count(container, stack -> stack.is(item));
    }

    /**
     * Whether {@code container} holds at least {@code amount} of {@code item}.
     *
     * @param container the inventory
     * @param item      the item
     * @param amount    how many are needed
     * @return {@code true} when there are enough
     */
    public static boolean contains(Container container, Item item, int amount) {
        return countItem(container, item) >= amount;
    }

    /**
     * Removes up to {@code amount} matching items. Returns how many were
     * actually removed.
     *
     * @param container the inventory
     * @param filter    which stacks to take from
     * @param amount    the most to remove
     * @return how many were removed
     */
    public static int remove(Container container, Predicate<ItemStack> filter, int amount) {
        int remaining = amount;
        for (int slot = 0; slot < container.getContainerSize() && remaining > 0; slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty() || !filter.test(stack)) {
                continue;
            }
            // Through the container, which may hand out copies or react to a removal.
            remaining -= container.removeItem(slot, Math.min(remaining, stack.getCount())).getCount();
        }
        if (remaining < amount) {
            container.setChanged();
        }
        return amount - remaining;
    }

    /**
     * Removes up to {@code amount} of {@code item}.
     *
     * @param container the inventory
     * @param item      the item
     * @param amount    the most to remove
     * @return how many were removed
     */
    public static int removeItem(Container container, Item item, int amount) {
        return remove(container, stack -> stack.is(item), amount);
    }

    /**
     * Inserts {@code stack}, merging with existing stacks first, only into slots
     * that accept it (never into a player's armor slots). Returns the leftover
     * (possibly empty). The passed stack is consumed.
     *
     * @param container the inventory
     * @param stack     what to insert; shrunk by what fits
     * @return what did not fit
     */
    public static ItemStack insert(Container container, ItemStack stack) {
        if (stack.isEmpty()) {
            return stack;
        }
        int size = container.getContainerSize();
        // Merge first.
        for (int slot = 0; slot < size && !stack.isEmpty(); slot++) {
            ItemStack existing = container.getItem(slot);
            if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(existing, stack)
                    || !accepts(container, slot, stack, true)) {
                continue;
            }
            int space = container.getMaxStackSize(existing) - existing.getCount();
            if (space <= 0) {
                continue;
            }
            int move = Math.min(space, stack.getCount());
            existing.grow(move);
            container.setItem(slot, existing);
            stack.shrink(move);
        }
        // Then empty slots.
        for (int slot = 0; slot < size && !stack.isEmpty(); slot++) {
            if (container.getItem(slot).isEmpty() && accepts(container, slot, stack, false)) {
                int move = Math.min(container.getMaxStackSize(stack), stack.getCount());
                container.setItem(slot, stack.copyWithCount(move));
                stack.shrink(move);
            }
        }
        container.setChanged();
        return stack;
    }

    /** A player's inventory also lists the armor and saddle slots; items never go there by themselves. */
    private static boolean accepts(Container container, int slot, ItemStack stack, boolean merging) {
        if (container instanceof Inventory) {
            return slot < Inventory.INVENTORY_SIZE || merging && slot == Inventory.SLOT_OFFHAND;
        }
        return container.canPlaceItem(slot, stack);
    }

    /**
     * First slot matching the filter, or {@code -1}.
     *
     * @param container the inventory
     * @param filter    which stacks match
     * @return the slot index, or {@code -1}
     */
    public static int findSlot(Container container, Predicate<ItemStack> filter) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && filter.test(stack)) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * Whether the player's inventory holds an item matching {@code filter}.
     *
     * @param player the player
     * @param filter which stacks match
     * @return {@code true} when a match exists
     * @deprecated despite its name this never moved anything into the hand;
     *     it only reports whether a match exists. Use {@link #findSlot} instead.
     *     Removed in Mycel 2.0.
     */
    @Deprecated(since = "1.4.0", forRemoval = true)
    public static boolean holdOne(Player player, Predicate<ItemStack> filter) {
        Inventory inventory = player.getInventory();
        int slot = findSlot(inventory, filter);
        return slot >= 0;
    }
}
