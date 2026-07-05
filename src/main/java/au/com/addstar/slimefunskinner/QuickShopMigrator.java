package au.com.addstar.slimefunskinner;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.inventory.InventoryWrapper;
import com.ghostchu.quickshop.api.shop.Shop;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

/**
 * Phase 2 — one-time bulk migration of QuickShop-Hikari shops.
 *
 * <p>Migrating a shop's physical stock without also updating QuickShop's recorded
 * item desyncs the shop (chest no longer matches the DB signature → "out of stock"),
 * and vice-versa. This migrates <b>both together, atomically per shop</b>: the
 * recorded item ({@link Shop#getItem()} / {@link Shop#setItem}) and the container's
 * existing stock, then persists via {@link Shop#update()}.
 *
 * <p>Shops come from {@link com.ghostchu.quickshop.api.shop.ShopManager#getAllShops()}
 * (cheap, DB-backed), but reaching a shop's <b>container</b> loads its chunk. To
 * avoid a market-world I/O storm this runs as a <b>throttled, time-capped job</b>
 * across ticks (like the sweeper), processing a bounded number of shops per tick.
 *
 * <p>This is the sanctioned path allowed to touch shop containers; the passive
 * hooks/sweeper still skip them. It is one-shot: once a shop is migrated it can
 * never regress, because any item a player later inserts is already CMD-stamped.
 * QuickShop requires shop mutation on the main thread — the job runs there.
 */
public final class QuickShopMigrator {

    private final SlimefunSkinnerPlugin plugin;
    private final SkinnerConfig config;
    private final ItemUpgrader upgrader;
    private final MigrationStats stats;

    private BukkitTask task;

    public QuickShopMigrator(SlimefunSkinnerPlugin plugin, SkinnerConfig config,
                             ItemUpgrader upgrader, MigrationStats stats) {
        this.plugin = plugin;
        this.config = config;
        this.upgrader = upgrader;
        this.stats = stats;
    }

    public boolean isAvailable() {
        if (plugin.getServer().getPluginManager().getPlugin("QuickShop-Hikari") == null) {
            return false;
        }
        try {
            return QuickShopAPI.getInstance() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean isRunning() {
        return task != null;
    }

    /** Live progress of a bulk run, reported back to the command sender on finish. */
    public static final class Progress {
        int total;
        int scanned;
        int changed;
        int nonSlimefun;
        int alreadyCorrect;
        int errors;
        boolean dryRun;
    }

    /**
     * Start the throttled bulk migration. Processes {@code shopsPerTick} shops each
     * tick with a wall-clock cap, force-loading chunks as needed but bounded so it
     * doesn't storm the market world. Calls {@code onComplete} on the main thread
     * when finished. Returns false if a run is already in progress or QS is absent.
     */
    public boolean start(Consumer<Progress> onComplete) {
        if (task != null || !isAvailable()) {
            return false;
        }

        List<Shop> allShops;
        try {
            allShops = QuickShopAPI.getInstance().getShopManager().getAllShops();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "Failed to enumerate QuickShop shops", t);
            return false;
        }

        Deque<Shop> pending = new ArrayDeque<>(allShops);
        Progress progress = new Progress();
        progress.total = pending.size();
        progress.dryRun = config.isDryRun();

        int shopsPerTick = Math.max(1, config.qsShopsPerTick());
        long timeCapMs = Math.max(1, config.qsTimeCapMs());
        long interval = Math.max(1, config.qsIntervalTicks());

        task = new BukkitRunnable() {
            @Override
            public void run() {
                long deadline = System.currentTimeMillis() + timeCapMs;
                int budget = shopsPerTick;
                while (budget-- > 0 && System.currentTimeMillis() < deadline) {
                    Shop shop = pending.poll();
                    if (shop == null) {
                        finish(progress, onComplete);
                        return;
                    }
                    migrateOne(shop, progress);
                }
                if (pending.isEmpty()) {
                    finish(progress, onComplete);
                }
            }
        }.runTaskTimer(plugin, 1L, interval);
        return true;
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void finish(Progress progress, Consumer<Progress> onComplete) {
        stop();
        if (onComplete != null) {
            onComplete.accept(progress);
        }
    }

    private void migrateOne(Shop shop, Progress progress) {
        progress.scanned++;
        try {
            ItemStack recorded = shop.getItem();
            if (!upgrader.isSlimefun(recorded)) {
                progress.nonSlimefun++;
                return;
            }

            // Work on a copy so a dry-run never mutates the shop's live record.
            ItemStack candidate = recorded.clone();
            boolean recordNeeds = upgrader.upgrade(candidate);

            if (!recordNeeds) {
                progress.alreadyCorrect++;
                return; // record already correct → shop already consistent
            }

            progress.changed++;
            stats.addShopChanged();
            if (progress.dryRun) {
                return; // would-change: touch nothing
            }

            // Atomic per shop: record + physical stock, then persist.
            shop.setItem(candidate);   // updates record, display, sign; marks dirty
            migrateStock(shop);        // bring existing chest stock to match
            shop.update();             // persist to DB now
        } catch (Throwable t) {
            progress.errors++;
            plugin.getLogger().log(Level.WARNING, "Error migrating shop at " + safeLoc(shop), t);
        }
    }

    /** Migrate the shop container's existing stock via QuickShop's inventory wrapper. */
    private void migrateStock(Shop shop) {
        InventoryWrapper inv;
        try {
            inv = shop.getInventory();
        } catch (Throwable t) {
            inv = null;
        }
        if (inv == null) {
            return; // container unreachable; record is migrated and will match new stock
        }
        ItemStack[] contents = inv.createSnapshot();
        boolean any = false;
        for (ItemStack item : contents) {
            if (upgrader.upgrade(item)) {
                any = true;
            }
        }
        if (any) {
            inv.setContents(contents);
        }
    }

    private static String safeLoc(Shop shop) {
        try {
            return String.valueOf(shop.getLocation());
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
