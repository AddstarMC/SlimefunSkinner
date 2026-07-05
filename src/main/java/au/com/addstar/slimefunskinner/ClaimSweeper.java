package au.com.addstar.slimefunskinner;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import me.ryanhamshire.GriefPrevention.Claim;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.scheduler.BukkitTask;

/**
 * Phase 3 — admin-triggered sweep over GriefPrevention player claims.
 *
 * <p>Enumerates player claims whose owner has joined within {@code recent-days},
 * expands each claim's footprint into chunk coordinates (deduped across overlapping
 * claims), then walks the resulting work-list in <b>throttled, time-capped batches</b>
 * — force-loading only the chunks it needs.
 *
 * <p>Mass chunk loading is heavy and loaded chunks linger, so the sweeper is bounded
 * on three axes: {@code chunks-per-tick}, a {@code per-tick-time-cap-ms} wall-clock
 * cap, and {@code interval-ticks} between batches, plus an extra
 * {@code batch-rest-ticks} pause after any batch that force-loaded chunks — giving the
 * server time to settle between load/unload waves. Chunks it force-loads (that were
 * cold) are released afterward so they age out normally; chunks already loaded (a
 * player is there) are processed in place and left alone.
 *
 * <p>Reuses {@link ItemUpgrader} and skips QuickShop containers via
 * {@link QuickShopGuard}, exactly like {@link LoadedChunkSweeper}. Honours dry-run.
 */
public final class ClaimSweeper {

    private final SlimefunSkinnerPlugin plugin;
    private final SkinnerConfig config;
    private final ItemUpgrader upgrader;
    private final WorldFilter worldFilter;
    private final QuickShopGuard quickShopGuard;
    private final GriefPreventionAccess gp;
    private final MigrationStats stats;

    private BukkitTask task;

    /**
     * The current run's progress while running, or the most recent run's after it
     * finishes (null until the first run). Read live by {@code /sfskin stats} so an
     * admin can confirm the sweep is making progress mid-run.
     */
    private volatile Progress lastRun;

    public ClaimSweeper(SlimefunSkinnerPlugin plugin, SkinnerConfig config, ItemUpgrader upgrader,
                        WorldFilter worldFilter, QuickShopGuard quickShopGuard,
                        GriefPreventionAccess gp, MigrationStats stats) {
        this.plugin = plugin;
        this.config = config;
        this.upgrader = upgrader;
        this.worldFilter = worldFilter;
        this.quickShopGuard = quickShopGuard;
        this.gp = gp;
        this.stats = stats;
    }

    public boolean isAvailable() {
        return gp.isAvailable();
    }

    public boolean isRunning() {
        return task != null;
    }

    /** A chunk to sweep, identified by world + chunk coords (dedup key). */
    private record ChunkKey(World world, int cx, int cz) { }

    /** Live progress of a claim sweep, reported back to the sender on finish. */
    public static final class Progress {
        public volatile int claimsTotal;
        public volatile int claimsRecent;
        public volatile int chunksTotal;
        public volatile int chunksSwept;
        public volatile int chunksForceLoaded;
        public volatile int chunksSkippedUnloaded;
        public volatile int containers;
        public volatile int frames;
        /** Items changed by THIS sweep (accurate in active mode; 0 in dry-run — see stats). */
        public volatile int changed;
        public volatile int errors;
        public volatile boolean dryRun;
        public final long startedAtMs = System.currentTimeMillis();
        public volatile boolean finished;
    }

    /** Progress of the in-flight run, or the last completed run (null if never run). */
    public Progress lastRun() {
        return lastRun;
    }

    /**
     * Start the throttled claim sweep for owners seen within {@code recentDays}
     * (a value {@code <= 0} means no recency filter — sweep all player claims).
     * Calls {@code onComplete} on the main thread when finished. Returns false if a
     * run is already in progress or GriefPrevention is unavailable.
     */
    public boolean start(int recentDays, Consumer<Progress> onComplete) {
        if (task != null || !isAvailable()) {
            return false;
        }

        Progress progress = new Progress();
        progress.dryRun = config.isDryRun();
        this.lastRun = progress;

        Deque<ChunkKey> pending;
        try {
            pending = buildWorkList(recentDays, progress);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "Failed to enumerate GriefPrevention claims", t);
            progress.finished = true;
            return false;
        }
        progress.chunksTotal = pending.size();

        if (pending.isEmpty()) {
            progress.finished = true;
            if (onComplete != null) {
                onComplete.accept(progress);
            }
            return true;
        }

        scheduleBatch(pending, progress, onComplete, config.claimIntervalTicks());
        return true;
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /**
     * Build the deduped chunk work-list: player claims whose owner is recent and whose
     * world isn't blacklisted, expanded to chunk coordinates. Admin claims (no owner)
     * are skipped — this targets <em>player</em> claims.
     */
    private Deque<ChunkKey> buildWorkList(int recentDays, Progress progress) {
        long cutoff = recentDays > 0
                ? System.currentTimeMillis() - recentDays * 86_400_000L
                : Long.MIN_VALUE;

        Set<ChunkKey> seen = new HashSet<>();
        Deque<ChunkKey> work = new ArrayDeque<>();

        for (Claim claim : gp.getAllClaims()) {
            progress.claimsTotal++;
            if (claim == null || claim.isAdminClaim()) {
                continue;
            }
            if (!ownerRecent(claim.getOwnerID(), cutoff)) {
                continue;
            }
            Location lesser = claim.getLesserBoundaryCorner();
            Location greater = claim.getGreaterBoundaryCorner();
            if (lesser == null || greater == null) {
                continue;
            }
            World world = lesser.getWorld();
            if (world == null || worldFilter.isBlacklisted(world)) {
                continue;
            }
            progress.claimsRecent++;

            int minCx = lesser.getBlockX() >> 4;
            int maxCx = greater.getBlockX() >> 4;
            int minCz = lesser.getBlockZ() >> 4;
            int maxCz = greater.getBlockZ() >> 4;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    ChunkKey key = new ChunkKey(world, cx, cz);
                    if (seen.add(key)) {
                        work.add(key);
                    }
                }
            }
        }
        return work;
    }

    /** @return true if the owner has joined at/after the cutoff (or cutoff is disabled). */
    private boolean ownerRecent(java.util.UUID ownerId, long cutoff) {
        if (cutoff == Long.MIN_VALUE) {
            return ownerId != null; // no recency filter, but still require a real owner
        }
        if (ownerId == null) {
            return false;
        }
        try {
            OfflinePlayer op = Bukkit.getOfflinePlayer(ownerId);
            long lastSeen = op.getLastSeen(); // 0 if never seen on this server
            return lastSeen > 0 && lastSeen >= cutoff;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Process one batch, then re-arm. Chunks already loaded are swept in place; cold
     * chunks are async-loaded, swept, and released. The next batch is delayed by the
     * base interval, plus an extra rest if this batch force-loaded anything.
     */
    private void scheduleBatch(Deque<ChunkKey> pending, Progress progress,
                               Consumer<Progress> onComplete, long delayTicks) {
        task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            task = null;
            long deadline = System.currentTimeMillis() + config.claimTimeCapMs();
            int budget = config.claimChunksPerTick();
            boolean loadedAny = false;
            // In-flight async loads for THIS batch; we only finish once they drain.
            AtomicInteger inFlight = new AtomicInteger(0);

            while (budget-- > 0 && System.currentTimeMillis() < deadline) {
                ChunkKey key = pending.poll();
                if (key == null) {
                    break;
                }
                if (key.world().isChunkLoaded(key.cx(), key.cz())) {
                    // Already resident (likely a player nearby) — sweep, don't release.
                    sweepChunk(key.world().getChunkAt(key.cx(), key.cz()), progress, false);
                } else {
                    loadedAny = true;
                    progress.chunksForceLoaded++;
                    inFlight.incrementAndGet();
                    key.world().getChunkAtAsync(key.cx(), key.cz(), true).thenAccept(chunk -> {
                        try {
                            sweepChunk(chunk, progress, true);
                        } catch (Throwable t) {
                            progress.errors++;
                            plugin.getLogger().log(Level.WARNING,
                                    "Error sweeping claim chunk " + key.cx() + "," + key.cz(), t);
                        } finally {
                            inFlight.decrementAndGet();
                        }
                    });
                }
            }

            if (pending.isEmpty()) {
                // Wait for any in-flight async loads to finish before reporting done.
                finishWhenDrained(inFlight, progress, onComplete);
                return;
            }
            long next = config.claimIntervalTicks()
                    + (loadedAny ? config.claimBatchRestTicks() : 0L);
            scheduleBatch(pending, progress, onComplete, next);
        }, Math.max(1L, delayTicks));
    }

    /** Poll until this batch's async loads have all completed, then report. */
    private void finishWhenDrained(AtomicInteger inFlight, Progress progress,
                                   Consumer<Progress> onComplete) {
        if (inFlight.get() <= 0) {
            stop();
            progress.finished = true;
            if (onComplete != null) {
                onComplete.accept(progress);
            }
            return;
        }
        task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            task = null;
            finishWhenDrained(inFlight, progress, onComplete);
        }, 5L);
    }

    /**
     * Sweep one chunk's containers and (optionally) item frames, then release it if we
     * force-loaded it so it can unload normally.
     */
    private void sweepChunk(Chunk chunk, Progress progress, boolean release) {
        try {
            if (worldFilter.isBlacklisted(chunk.getWorld())) {
                return;
            }
            for (BlockState state : chunk.getTileEntities(false)) {
                if (!(state instanceof Container container)) {
                    continue;
                }
                if (quickShopGuard.isShop(container.getLocation())) {
                    stats.addSkippedQuickShop();
                    continue;
                }
                for (var item : container.getInventory().getContents()) {
                    if (upgrader.upgrade(item)) {
                        progress.changed++;
                    }
                }
                progress.containers++;
            }
            if (config.itemFrames()) {
                for (Entity entity : chunk.getEntities()) {
                    if (entity instanceof ItemFrame frame) {
                        if (upgrader.upgradeFrame(frame)) {
                            progress.changed++;
                        }
                        progress.frames++;
                    }
                }
            }
            progress.chunksSwept++;
        } finally {
            if (release) {
                // We loaded it; let it age out. unloadChunk(save) is a request — the
                // server keeps it if a player is now nearby, which is fine.
                chunk.getWorld().unloadChunkRequest(chunk.getX(), chunk.getZ());
            }
        }
    }
}
