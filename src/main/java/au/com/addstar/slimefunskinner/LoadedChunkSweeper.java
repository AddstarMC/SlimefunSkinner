package au.com.addstar.slimefunskinner;

import java.util.ArrayDeque;
import java.util.Deque;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

/**
 * Throttled, self-yielding sweep over <b>already-loaded</b> chunks only — it never
 * force-loads cold chunks, so there is no I/O storm on a large world. Each run
 * processes at most {@code per-tick-budget} block inventories with a hard
 * wall-clock cap, persisting a cursor (a queue of pending chunks) across runs.
 * Blacklisted worlds and QuickShop containers are skipped.
 */
public final class LoadedChunkSweeper {

    private final SlimefunSkinnerPlugin plugin;
    private final SkinnerConfig config;
    private final ItemUpgrader upgrader;
    private final WorldFilter worldFilter;
    private final QuickShopGuard quickShopGuard;
    private final MigrationStats stats;

    private final Deque<Chunk> pending = new ArrayDeque<>();
    private BukkitTask task;

    public LoadedChunkSweeper(SlimefunSkinnerPlugin plugin, SkinnerConfig config,
                              ItemUpgrader upgrader, WorldFilter worldFilter,
                              QuickShopGuard quickShopGuard, MigrationStats stats) {
        this.plugin = plugin;
        this.config = config;
        this.upgrader = upgrader;
        this.worldFilter = worldFilter;
        this.quickShopGuard = quickShopGuard;
        this.stats = stats;
    }

    public void start() {
        if (task != null) {
            return;
        }
        task = new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        }.runTaskTimer(plugin, config.sweeperIntervalTicks(), config.sweeperIntervalTicks());
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        pending.clear();
    }

    public boolean isRunning() {
        return task != null;
    }

    private void tick() {
        if (pending.isEmpty()) {
            refillFromLoadedChunks();
            if (pending.isEmpty()) {
                return;
            }
        }

        long deadline = System.currentTimeMillis() + config.sweeperTimeCapMs();
        int budget = config.sweeperBudget();

        while (budget > 0 && System.currentTimeMillis() < deadline) {
            Chunk chunk = pending.poll();
            if (chunk == null) {
                break;
            }
            if (!chunk.isLoaded()) {
                continue; // unloaded since we queued it — never force-load
            }
            budget -= processChunk(chunk);
        }
    }

    /** @return number of units processed (to decrement the budget). */
    private int processChunk(Chunk chunk) {
        int processed = 0;
        for (BlockState state : chunk.getTileEntities(false)) {
            if (!(state instanceof Container container)) {
                continue;
            }
            if (quickShopGuard.isShop(container.getLocation())) {
                stats.addSkippedQuickShop();
                continue;
            }
            for (var item : container.getInventory().getContents()) {
                upgrader.upgrade(item);
            }
            processed++;
        }
        // Item frames are entities, not tile entities. Sweeping them here is what
        // migrates frames that were ALREADY loaded when the plugin started (the
        // EntitiesLoadEvent hook only fires on a fresh chunk/entity load).
        if (config.itemFrames()) {
            for (Entity entity : chunk.getEntities()) {
                if (entity instanceof ItemFrame frame) {
                    upgrader.upgradeFrame(frame);
                    processed++;
                }
            }
        }
        return Math.max(processed, 1); // always cost at least 1 so we make progress
    }

    private void refillFromLoadedChunks() {
        for (World world : plugin.getServer().getWorlds()) {
            if (worldFilter.isBlacklisted(world)) {
                continue;
            }
            for (Chunk chunk : world.getLoadedChunks()) {
                pending.add(chunk);
            }
        }
    }
}
