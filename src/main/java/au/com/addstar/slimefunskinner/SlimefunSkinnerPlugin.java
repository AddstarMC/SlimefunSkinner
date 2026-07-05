package au.com.addstar.slimefunskinner;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * SlimefunSkinner — retrofits Slimefun CustomModelData onto existing (pre-CMD) items
 * so they render with the shared resource pack and stack with newly-created items.
 *
 * <p>See README.md for commands, permissions, config, and the go-live procedure.
 */
public final class SlimefunSkinnerPlugin extends JavaPlugin {

    private SkinnerConfig config;
    private MigrationStats stats;
    private LoadedChunkSweeper sweeper;
    private QuickShopMigrator qsMigrator;
    private ClaimSweeper claimSweeper;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // Save the bundled Skygrid item-models.yml so the file source can read it.
        saveResource("item-models.yml", false);

        if (getServer().getPluginManager().getPlugin("Slimefun") == null) {
            getLogger().warning("Slimefun is not present — SlimefunSkinner will no-op "
                    + "(it can still load safely, but nothing will migrate).");
        }

        this.config = new SkinnerConfig(getConfig());
        this.stats = new MigrationStats();
        CmdResolver resolver = new CmdResolver(config, this);
        ItemUpgrader upgrader = new ItemUpgrader(config, resolver, stats);
        WorldFilter worldFilter = new WorldFilter(config);
        QuickShopGuard quickShopGuard = new QuickShopGuard(config, this);
        GriefPreventionAccess gp = new GriefPreventionAccess(this);
        MappingAudit audit = new MappingAudit(resolver);

        this.sweeper = new LoadedChunkSweeper(this, config, upgrader, worldFilter, quickShopGuard, stats);
        this.qsMigrator = new QuickShopMigrator(this, config, upgrader, stats);
        this.claimSweeper = new ClaimSweeper(this, config, upgrader, worldFilter, quickShopGuard, gp, stats);

        getServer().getPluginManager().registerEvents(
                new MigrationListener(config, upgrader, worldFilter, quickShopGuard, stats), this);

        SkinnerCommand cmd = new SkinnerCommand(this, config, stats, audit, sweeper, qsMigrator, claimSweeper);
        var pluginCommand = getCommand("slimefunskinner");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(cmd);
            pluginCommand.setTabCompleter(cmd);
        }

        if (config.sweeperEnabled()) {
            sweeper.start();
        }

        if (config.summaryIntervalSeconds() > 0) {
            long ticks = config.summaryIntervalSeconds() * 20L;
            getServer().getScheduler().runTaskTimer(this, this::logSummary, ticks, ticks);
        }

        getLogger().info("Enabled — mode=" + config.mode() + ", cmd-source=" + config.cmdSource()
                + ", quickshop=" + (quickShopGuard.isQuickShopPresent() ? "present" : "absent")
                + ", api=" + (resolver.isApiAvailable() ? "ready" : "not-ready")
                + ". Blacklisted worlds: " + config.worldBlacklist());
    }

    @Override
    public void onDisable() {
        if (sweeper != null) {
            sweeper.stop();
        }
        if (qsMigrator != null) {
            qsMigrator.stop();
        }
        if (claimSweeper != null) {
            claimSweeper.stop();
        }
    }

    /**
     * Re-read config.yml from disk into the live {@link SkinnerConfig} (used by
     * {@code /sfskin reload}). All components read that single instance, so tuned
     * values (throttles, blacklist, mode, source) take effect immediately. The
     * background sweeper is started/stopped to match {@code chunk-sweep.enabled}; the
     * periodic-summary task's interval is fixed at enable time and is not rescheduled.
     */
    public void reload() {
        reloadConfig();
        config.load(getConfig());
        if (config.sweeperEnabled()) {
            sweeper.start(); // no-op if already running
        } else {
            sweeper.stop();
        }
    }

    private void logSummary() {
        getLogger().info(String.format(
                "[summary] mode=%s source=%s scanned=%d %s=%d skipped{nonSF=%d,correct=%d,noCMD=%d,shop=%d,blacklist=%d} frames{scanned=%d,%s=%d} shopsMigrated=%d unmappedIds=%d",
                config.mode(), config.cmdSource(), stats.scanned(),
                config.isDryRun() ? "wouldChange" : "changed", stats.changed(),
                stats.skippedNonSf(), stats.skippedCorrect(), stats.skippedNoCmd(),
                stats.skippedQuickShop(), stats.skippedBlacklisted(),
                stats.framesScanned(), config.isDryRun() ? "wouldChange" : "changed", stats.framesChanged(),
                stats.shopsChanged(), stats.unmappedIds().size()));

        // Only log the claim-sweep line while a run is in progress, so idle summaries
        // stay compact but an active sweep's progress is visible in the console.
        ClaimSweeper.Progress p = claimSweeper != null ? claimSweeper.lastRun() : null;
        if (p != null && claimSweeper.isRunning()) {
            getLogger().info(String.format(
                    "[summary] claimSweep RUNNING: claims=%d/%d recent, chunks=%d/%d swept (forceLoaded=%d) containers=%d frames=%d changed=%d errors=%d",
                    p.claimsRecent, p.claimsTotal, p.chunksSwept, p.chunksTotal,
                    p.chunksForceLoaded, p.containers, p.frames, p.changed, p.errors));
        }
    }
}
