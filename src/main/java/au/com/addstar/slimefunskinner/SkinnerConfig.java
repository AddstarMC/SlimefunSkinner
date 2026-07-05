package au.com.addstar.slimefunskinner;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.bukkit.configuration.file.FileConfiguration;

/**
 * Typed, mutable view of config.yml. {@code mode} and {@code cmdSource} can be
 * toggled at runtime via the command; the rest are load-time settings that can be
 * re-read from disk via {@link #load} (used by {@code /sfskin reload}). Callers hold
 * this single instance and always read current values, so a reload is picked up
 * everywhere without re-wiring components.
 */
public final class SkinnerConfig {

    public enum Mode { DRY_RUN, ACTIVE }

    public enum CmdSource { FILE, API }

    private volatile Mode mode;
    private volatile CmdSource cmdSource;
    private volatile String cmdSourceFile;
    private final Set<String> worldBlacklist = new LinkedHashSet<>();
    private volatile boolean skipQuickShop;
    private volatile boolean itemFrames;
    private volatile boolean sweeperEnabled;
    private volatile int sweeperBudget;
    private volatile long sweeperTimeCapMs;
    private volatile long sweeperIntervalTicks;
    private volatile int summaryIntervalSeconds;
    private volatile int qsShopsPerTick;
    private volatile long qsTimeCapMs;
    private volatile long qsIntervalTicks;
    private volatile boolean claimSweepEnabled;
    private volatile int claimRecentDays;
    private volatile int claimChunksPerTick;
    private volatile long claimTimeCapMs;
    private volatile long claimIntervalTicks;
    private volatile long claimBatchRestTicks;

    public SkinnerConfig(FileConfiguration c) {
        load(c);
    }

    /**
     * (Re-)read all settings from the given configuration. {@code mode} and
     * {@code cmdSource} are re-read too, so a reload resets any runtime override of
     * those back to what the file says.
     */
    public void load(FileConfiguration c) {
        this.mode = parseMode(c.getString("mode", "dry-run"));
        this.cmdSource = parseSource(c.getString("cmd-source", "file"));
        this.cmdSourceFile = c.getString("cmd-source-file", "");
        synchronized (worldBlacklist) {
            worldBlacklist.clear();
            for (String w : c.getStringList("world-blacklist")) {
                if (w != null && !w.isBlank()) {
                    worldBlacklist.add(w.toLowerCase(Locale.ROOT));
                }
            }
        }
        this.skipQuickShop = c.getBoolean("skip-quickshop", true);
        this.itemFrames = c.getBoolean("item-frames", true);
        this.sweeperEnabled = c.getBoolean("chunk-sweep.enabled", true);
        this.sweeperBudget = Math.max(1, c.getInt("chunk-sweep.per-tick-budget", 50));
        this.sweeperTimeCapMs = Math.max(1, c.getLong("chunk-sweep.per-tick-time-cap-ms", 5));
        this.sweeperIntervalTicks = Math.max(1, c.getLong("chunk-sweep.interval-ticks", 20));
        this.summaryIntervalSeconds = Math.max(0, c.getInt("logging.summary-interval-seconds", 60));
        this.qsShopsPerTick = Math.max(1, c.getInt("quickshop-migration.shops-per-tick", 5));
        this.qsTimeCapMs = Math.max(1, c.getLong("quickshop-migration.per-tick-time-cap-ms", 10));
        this.qsIntervalTicks = Math.max(1, c.getLong("quickshop-migration.interval-ticks", 2));
        this.claimSweepEnabled = c.getBoolean("claim-sweep.enabled", true);
        this.claimRecentDays = Math.max(0, c.getInt("claim-sweep.recent-days", 30));
        this.claimChunksPerTick = Math.max(1, c.getInt("claim-sweep.chunks-per-tick", 4));
        this.claimTimeCapMs = Math.max(1, c.getLong("claim-sweep.per-tick-time-cap-ms", 10));
        this.claimIntervalTicks = Math.max(1, c.getLong("claim-sweep.interval-ticks", 20));
        this.claimBatchRestTicks = Math.max(0, c.getLong("claim-sweep.batch-rest-ticks", 60));
    }

    private static Mode parseMode(String s) {
        return "active".equalsIgnoreCase(s) ? Mode.ACTIVE : Mode.DRY_RUN;
    }

    private static CmdSource parseSource(String s) {
        return "api".equalsIgnoreCase(s) ? CmdSource.API : CmdSource.FILE;
    }

    public Mode mode() { return mode; }

    public void setMode(Mode mode) { this.mode = mode; }

    public boolean isDryRun() { return mode == Mode.DRY_RUN; }

    public CmdSource cmdSource() { return cmdSource; }

    public void setCmdSource(CmdSource cmdSource) { this.cmdSource = cmdSource; }

    public String cmdSourceFile() { return cmdSourceFile; }

    public boolean isWorldBlacklisted(String worldName) {
        if (worldName == null) {
            return false;
        }
        String lower = worldName.toLowerCase(Locale.ROOT);
        synchronized (worldBlacklist) {
            return worldBlacklist.contains(lower);
        }
    }

    public List<String> worldBlacklist() {
        synchronized (worldBlacklist) {
            return List.copyOf(worldBlacklist);
        }
    }

    public boolean skipQuickShop() { return skipQuickShop; }

    public boolean itemFrames() { return itemFrames; }

    public boolean sweeperEnabled() { return sweeperEnabled; }

    public int sweeperBudget() { return sweeperBudget; }

    public long sweeperTimeCapMs() { return sweeperTimeCapMs; }

    public long sweeperIntervalTicks() { return sweeperIntervalTicks; }

    public int summaryIntervalSeconds() { return summaryIntervalSeconds; }

    public int qsShopsPerTick() { return qsShopsPerTick; }

    public long qsTimeCapMs() { return qsTimeCapMs; }

    public long qsIntervalTicks() { return qsIntervalTicks; }

    public boolean claimSweepEnabled() { return claimSweepEnabled; }

    public int claimRecentDays() { return claimRecentDays; }

    public int claimChunksPerTick() { return claimChunksPerTick; }

    public long claimTimeCapMs() { return claimTimeCapMs; }

    public long claimIntervalTicks() { return claimIntervalTicks; }

    /**
     * Extra ticks to idle after a batch that actually force-loaded chunks, letting
     * the server settle before the next load/unload wave (0 = no extra rest).
     */
    public long claimBatchRestTicks() { return claimBatchRestTicks; }
}
