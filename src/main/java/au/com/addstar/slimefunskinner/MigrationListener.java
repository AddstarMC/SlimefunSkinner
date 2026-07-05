package au.com.addstar.slimefunskinner;

import org.bukkit.Location;
import org.bukkit.entity.ItemFrame;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Lazy-migration hooks. Each path checks the world blacklist first, then (for
 * containers) the QuickShop guard, before running {@link ItemUpgrader#upgrade}.
 * Bought items self-heal here once they land in a player's inventory, which is why
 * shop containers themselves are always skipped.
 */
public final class MigrationListener implements Listener {

    private final SkinnerConfig config;
    private final ItemUpgrader upgrader;
    private final WorldFilter worldFilter;
    private final QuickShopGuard quickShopGuard;
    private final MigrationStats stats;

    public MigrationListener(SkinnerConfig config, ItemUpgrader upgrader,
                             WorldFilter worldFilter, QuickShopGuard quickShopGuard,
                             MigrationStats stats) {
        this.config = config;
        this.upgrader = upgrader;
        this.worldFilter = worldFilter;
        this.quickShopGuard = quickShopGuard;
        this.stats = stats;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJoin(PlayerJoinEvent event) {
        if (worldFilter.isBlacklisted(event.getPlayer().getWorld())) {
            stats.addSkippedBlacklisted();
            return;
        }
        upgradeContents(event.getPlayer().getInventory().getContents());
        upgradeContents(event.getPlayer().getEnderChest().getContents());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        Inventory inv = event.getInventory();
        Location loc = inv.getLocation();

        // Player-held inventories (crafting/anvil views etc.) have no block location;
        // gate those on the player's world instead.
        if (loc != null) {
            if (worldFilter.isBlacklisted(loc.getWorld())) {
                stats.addSkippedBlacklisted();
                return;
            }
            if (quickShopGuard.isShop(loc)) {
                stats.addSkippedQuickShop();
                return;
            }
        } else if (worldFilter.isBlacklisted(event.getPlayer().getWorld())) {
            stats.addSkippedBlacklisted();
            return;
        }
        upgradeContents(inv.getContents());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (worldFilter.isBlacklisted(event.getWhoClicked().getWorld())) {
            stats.addSkippedBlacklisted();
            return;
        }
        upgrader.upgrade(event.getCurrentItem());
        upgrader.upgrade(event.getCursor());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        if (worldFilter.isBlacklisted(event.getPlayer().getWorld())) {
            stats.addSkippedBlacklisted();
            return;
        }
        ItemStack item = event.getPlayer().getInventory().getItem(event.getNewSlot());
        upgrader.upgrade(item);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        if (!config.itemFrames()) {
            return;
        }
        if (worldFilter.isBlacklisted(event.getWorld())) {
            return;
        }
        event.getEntities().forEach(entity -> {
            if (entity instanceof ItemFrame frame) {
                upgrader.upgradeFrame(frame);
            }
        });
    }

    private void upgradeContents(ItemStack[] contents) {
        if (contents == null) {
            return;
        }
        for (ItemStack item : contents) {
            upgrader.upgrade(item);
        }
    }
}
