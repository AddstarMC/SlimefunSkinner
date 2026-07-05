package au.com.addstar.slimefunskinner;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Container;
import org.bukkit.entity.ItemFrame;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * The single idempotent upgrade operation, used by every hook and the sweeper.
 *
 * <p>Reads the Slimefun id from the stack (PDC via {@link SlimefunItem#getByItem}),
 * resolves the target CMD, and applies it if missing/wrong. Pure and idempotent:
 * running it twice is a no-op. Recurses into shulker-box contents. Honours dry-run
 * (records, never mutates). Non-Slimefun stacks and stacks with no assigned CMD are
 * left untouched.
 */
public final class ItemUpgrader {

    private final SkinnerConfig config;
    private final CmdResolver resolver;
    private final MigrationStats stats;

    public ItemUpgrader(SkinnerConfig config, CmdResolver resolver, MigrationStats stats) {
        this.config = config;
        this.resolver = resolver;
        this.stats = stats;
    }

    /**
     * Upgrade a single stack (and any nested shulker contents).
     *
     * @return true if this stack (or a nested one) was mutated.
     */
    public boolean upgrade(ItemStack item) {
        // Cheapest rejects first: no allocation, no meta clone.
        // Slimefun items always carry item meta (the PDC id lives there), so an
        // item with no meta can never be one — skip without cloning anything.
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }

        boolean changed = false;

        // Shulker boxes are vanilla containers whose *contents* may be Slimefun. Gate
        // the (expensive) BlockStateMeta path on the material tag so it isn't cloned
        // per item; a shulker's own stack has no Slimefun id so it falls through.
        if (isShulkerBox(item.getType())) {
            changed = upgradeShulkerContents(item);
        }

        // Clone-free Slimefun id check: read the PDC id straight off the stack's
        // read-only view. Every non-Slimefun item (incl. renamed/enchanted vanilla
        // items that carry meta) exits HERE without ever cloning meta.
        String id = resolver.readId(item);
        if (id == null) {
            stats.addSkippedNonSf();
            return changed;
        }

        stats.addScanned();
        Integer want = resolver.resolve(id);
        if (want == null) {
            stats.addSkippedNoCmd(id);
            return changed;
        }

        // Confirmed Slimefun with a target CMD — now (and only now) clone the meta.
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasCustomModelData() && meta.getCustomModelData() == want) {
            stats.addSkippedCorrect();
            return changed; // idempotent no-op — the common case once converged
        }

        if (config.isDryRun()) {
            stats.addChanged(); // would-change
            return changed;
        }

        if (resolver.apply(item, meta, id, want)) {
            stats.addChanged();
            return true;
        }
        return changed;
    }

    /** Migrate the contents of a shulker-box item stack. @return true if any changed. */
    private boolean upgradeShulkerContents(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (!(meta instanceof BlockStateMeta bsm) || !bsm.hasBlockState()
                || !(bsm.getBlockState() instanceof Container container)) {
            return false;
        }
        boolean nestedChanged = false;
        for (ItemStack nested : container.getInventory().getContents()) {
            if (upgrade(nested)) {
                nestedChanged = true;
            }
        }
        if (nestedChanged && !config.isDryRun()) {
            bsm.setBlockState(container);
            item.setItemMeta(bsm);
        }
        return nestedChanged;
    }

    private static boolean isShulkerBox(Material type) {
        return Tag.SHULKER_BOXES.isTagged(type);
    }

    /** Clone-free check: is this a Slimefun item? (used by the QuickShop migrator). */
    public boolean isSlimefun(ItemStack item) {
        return item != null && !item.getType().isAir() && item.hasItemMeta()
                && resolver.readId(item) != null;
    }

    /**
     * Upgrade the item held in an item frame. {@link ItemFrame#getItem()} returns a
     * copy, so a change must be written back with {@link ItemFrame#setItem} (only in
     * active mode). Used by both the entity-load hook (cold-loaded frames) and the
     * sweeper (already-loaded frames).
     *
     * @return true if the frame's item was (or would be) changed.
     */
    public boolean upgradeFrame(ItemFrame frame) {
        ItemStack item = frame.getItem();
        if (item == null || item.getType().isAir()) {
            return false;
        }
        stats.addFrameScanned();
        boolean changed = upgrade(item);
        if (changed) {
            stats.addFrameChanged();
            if (!config.isDryRun()) {
                frame.setItem(item, false);
            }
        }
        return changed;
    }
}
