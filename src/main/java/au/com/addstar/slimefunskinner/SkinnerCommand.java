package au.com.addstar.slimefunskinner;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

/**
 * {@code /sfskin <stats|audit|mode|source|sweep>} — MiniMessage output; success
 * green, errors red, echoed values highlighted.
 */
public final class SkinnerCommand implements CommandExecutor, TabCompleter {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final SlimefunSkinnerPlugin plugin;
    private final SkinnerConfig config;
    private final MigrationStats stats;
    private final MappingAudit audit;
    private final LoadedChunkSweeper sweeper;
    private final QuickShopMigrator qsMigrator;
    private final ClaimSweeper claimSweeper;

    public SkinnerCommand(SlimefunSkinnerPlugin plugin, SkinnerConfig config, MigrationStats stats,
                          MappingAudit audit, LoadedChunkSweeper sweeper, QuickShopMigrator qsMigrator,
                          ClaimSweeper claimSweeper) {
        this.plugin = plugin;
        this.config = config;
        this.stats = stats;
        this.audit = audit;
        this.sweeper = sweeper;
        this.qsMigrator = qsMigrator;
        this.claimSweeper = claimSweeper;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            send(sender, "<yellow>SlimefunSkinner</yellow> — mode <aqua>" + config.mode()
                    + "</aqua>, source <aqua>" + config.cmdSource()
                    + "</aqua>. Use <aqua>/" + label + " <stats|audit|mode|source|sweep|shops|claims|reload></aqua>.");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "stats" -> stats(sender);
            case "audit" -> audit(sender);
            case "mode" -> mode(sender, args);
            case "source" -> source(sender, args);
            case "sweep" -> sweep(sender, args);
            case "shops" -> shops(sender);
            case "claims" -> claims(sender, args);
            case "reload" -> reload(sender);
            default -> send(sender, "<red>Unknown subcommand. Use stats|audit|mode|source|sweep|shops|claims|reload.</red>");
        }
        return true;
    }

    private void reload(CommandSender sender) {
        try {
            plugin.reload();
            send(sender, "<green>Config reloaded</green> — mode <aqua>" + config.mode()
                    + "</aqua>, source <aqua>" + config.cmdSource()
                    + "</aqua>, sweeper <aqua>" + (sweeper.isRunning() ? "on" : "off") + "</aqua>.");
        } catch (Exception e) {
            send(sender, "<red>Reload failed: " + e.getMessage() + "</red>");
        }
    }

    private void claims(CommandSender sender, String[] args) {
        if (!config.claimSweepEnabled()) {
            send(sender, "<red>Claim sweep is disabled</red> (set <aqua>claim-sweep.enabled: true</aqua> and <aqua>/sfskin reload</aqua>).");
            return;
        }
        if (!claimSweeper.isAvailable()) {
            send(sender, "<red>GriefPrevention is not available — cannot sweep claims.</red>");
            return;
        }
        if (claimSweeper.isRunning()) {
            send(sender, "<red>A claim sweep is already running.</red>");
            return;
        }
        int days = config.claimRecentDays();
        if (args.length >= 2) {
            try {
                days = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                send(sender, "<red>Usage: /sfskin claims [days] — 'days' must be a number (0 = all claims).</red>");
                return;
            }
        }
        final int recentDays = Math.max(0, days);
        boolean started = claimSweeper.start(recentDays, progress -> send(sender,
                "<green>Claim sweep " + (progress.dryRun ? "(dry-run) " : "")
                        + "complete:</green> claims <white>" + progress.claimsRecent + "</white>/"
                        + progress.claimsTotal + " recent, chunks swept <green>" + progress.chunksSwept
                        + "</green>/" + progress.chunksTotal + " (force-loaded <white>"
                        + progress.chunksForceLoaded + "</white>), containers <white>"
                        + progress.containers + "</white>, frames <white>" + progress.frames
                        + "</white>, " + (progress.dryRun ? "would-change (see /sfskin stats)" : "changed <green>"
                        + progress.changed + "</green>") + ", errors <red>" + progress.errors + "</red>"));
        if (started) {
            send(sender, "<yellow>Claim sweep started" + (config.isDryRun() ? " <aqua>(dry-run)</aqua>" : "")
                    + " — owners seen in the last <aqua>" + (recentDays == 0 ? "∞" : recentDays)
                    + "</aqua> day(s), throttled at <aqua>" + config.claimChunksPerTick()
                    + "</aqua> chunks / <aqua>" + config.claimIntervalTicks()
                    + "</aqua> ticks. You'll be notified on completion.</yellow>");
        } else {
            send(sender, "<red>Could not start claim sweep (no matching claims, or GriefPrevention unavailable).</red>");
        }
    }

    private void shops(CommandSender sender) {
        if (!qsMigrator.isAvailable()) {
            send(sender, "<red>QuickShop-Hikari is not available — cannot migrate shops.</red>");
            return;
        }
        if (qsMigrator.isRunning()) {
            send(sender, "<red>A shop migration is already running.</red>");
            return;
        }
        boolean started = qsMigrator.start(progress -> send(sender,
                "<green>Shop migration " + (progress.dryRun ? "(dry-run) " : "")
                        + "complete:</green> scanned <white>" + progress.scanned
                        + "</white>/" + progress.total + ", " + (progress.dryRun ? "would-change" : "changed")
                        + " <green>" + progress.changed + "</green>, non-SF <white>" + progress.nonSlimefun
                        + "</white>, already-correct <white>" + progress.alreadyCorrect
                        + "</white>, errors <red>" + progress.errors + "</red>"));
        if (started) {
            send(sender, "<yellow>Shop migration started" + (config.isDryRun() ? " <aqua>(dry-run)</aqua>" : "")
                    + " — throttled over the market world. You'll be notified on completion.</yellow>");
        } else {
            send(sender, "<red>Could not start shop migration.</red>");
        }
    }

    private void claimStats(CommandSender sender) {
        ClaimSweeper.Progress p = claimSweeper.lastRun();
        if (p == null) {
            send(sender, " <gray>claim sweep</gray> — <white>never run</white>"
                    + (claimSweeper.isAvailable() ? "" : " <gray>(GriefPrevention unavailable)</gray>"));
            return;
        }
        boolean running = claimSweeper.isRunning();
        String state = running ? "<aqua>RUNNING</aqua>" : (p.finished ? "<green>done</green>" : "<gray>idle</gray>");
        long secs = (System.currentTimeMillis() - p.startedAtMs) / 1000L;
        send(sender, " <gray>claim sweep</gray> — " + state + (p.dryRun ? " <aqua>(dry-run)</aqua>" : "")
                + " <gray>[" + (running ? "elapsed " : "last run ") + secs + "s ago]</gray>");
        send(sender, "   <gray>claims:</gray> <white>" + p.claimsRecent + "</white>/" + p.claimsTotal
                + " recent, <gray>chunks:</gray> <green>" + p.chunksSwept + "</green>/" + p.chunksTotal
                + " swept <gray>(force-loaded <white>" + p.chunksForceLoaded + "</white>)</gray>");
        send(sender, "   <gray>containers:</gray> <white>" + p.containers
                + "</white>, <gray>frames:</gray> <white>" + p.frames
                + "</white>, <gray>" + (p.dryRun ? "would-change*" : "changed") + ":</gray> <green>"
                + p.changed + "</green>, <gray>errors:</gray> <red>" + p.errors + "</red>");
        if (p.dryRun) {
            send(sender, "   <gray>*dry-run: per-run changed isn't counted; see cumulative "
                    + "would-change above.</gray>");
        }
    }

    private void stats(CommandSender sender) {
        send(sender, "<yellow>SlimefunSkinner stats</yellow> (mode <aqua>" + config.mode()
                + "</aqua>, source <aqua>" + config.cmdSource() + "</aqua>):");
        send(sender, " <gray>scanned:</gray> <white>" + stats.scanned() + "</white>");
        send(sender, " <gray>" + (config.isDryRun() ? "would-change" : "changed")
                + ":</gray> <green>" + stats.changed() + "</green>");
        send(sender, " <gray>skipped</gray> — non-SF <white>" + stats.skippedNonSf()
                + "</white>, correct <white>" + stats.skippedCorrect()
                + "</white>, no-cmd <white>" + stats.skippedNoCmd()
                + "</white>, quickshop <white>" + stats.skippedQuickShop()
                + "</white>, blacklisted <white>" + stats.skippedBlacklisted() + "</white>");
        send(sender, " <gray>shops migrated</gray> — <green>" + stats.shopsChanged() + "</green>");
        send(sender, " <gray>item frames</gray> — scanned <white>" + stats.framesScanned()
                + "</white>, " + (config.isDryRun() ? "would-change" : "changed")
                + " <green>" + stats.framesChanged() + "</green>");
        claimStats(sender);
        int unmapped = stats.unmappedIds().size();
        if (unmapped > 0) {
            send(sender, " <red>" + unmapped + " id(s) seen with no CMD in the "
                    + config.cmdSource() + " source</red> — run <aqua>/sfskin audit</aqua>.");
        }
    }

    private void audit(CommandSender sender) {
        MappingAudit.Result r = audit.run();
        send(sender, "<yellow>Mapping audit</yellow>:");
        send(sender, " <gray>file entries:</gray> <white>" + r.fileCount() + "</white>");
        if (!r.apiAvailable()) {
            send(sender, " <red>API source unavailable</red> (Slimefun texture service not ready / not populated).");
        } else {
            send(sender, " <gray>ids compared file vs api:</gray> <white>" + r.comparedAgainstApi() + "</white>");
        }
        if (r.mismatches().isEmpty()) {
            send(sender, " <green>no file/api CMD mismatches</green>");
        } else {
            send(sender, " <red>" + r.mismatches().size() + " mismatch(es):</red>");
            r.mismatches().stream().limit(20).forEach(m -> send(sender, "  <red>" + m + "</red>"));
            if (r.mismatches().size() > 20) {
                send(sender, "  <gray>… and " + (r.mismatches().size() - 20) + " more (see console).</gray>");
            }
        }
        var unmapped = stats.unmappedIds().keySet();
        if (unmapped.isEmpty()) {
            send(sender, " <green>no items seen with an unmapped id</green>");
        } else {
            send(sender, " <red>" + unmapped.size() + " id(s) seen on items with no CMD:</red> <white>"
                    + String.join(", ", unmapped.stream().limit(30).toList()) + "</white>");
        }
    }

    private void mode(CommandSender sender, String[] args) {
        if (args.length < 2) {
            send(sender, "<red>Usage: /sfskin mode <dry-run|active></red>");
            return;
        }
        String v = args[1].toLowerCase(Locale.ROOT);
        if (v.equals("active")) {
            config.setMode(SkinnerConfig.Mode.ACTIVE);
        } else if (v.equals("dry-run") || v.equals("dryrun")) {
            config.setMode(SkinnerConfig.Mode.DRY_RUN);
        } else {
            send(sender, "<red>Unknown mode. Use dry-run or active.</red>");
            return;
        }
        send(sender, "<green>Mode set to <aqua>" + config.mode() + "</aqua>.</green>");
    }

    private void source(CommandSender sender, String[] args) {
        if (args.length < 2) {
            send(sender, "<red>Usage: /sfskin source <file|api></red>");
            return;
        }
        String v = args[1].toLowerCase(Locale.ROOT);
        if (v.equals("api")) {
            config.setCmdSource(SkinnerConfig.CmdSource.API);
        } else if (v.equals("file")) {
            config.setCmdSource(SkinnerConfig.CmdSource.FILE);
        } else {
            send(sender, "<red>Unknown source. Use file or api.</red>");
            return;
        }
        send(sender, "<green>CMD source set to <aqua>" + config.cmdSource() + "</aqua>.</green>");
    }

    private void sweep(CommandSender sender, String[] args) {
        if (args.length < 2) {
            send(sender, "<yellow>Sweeper is <aqua>" + (sweeper.isRunning() ? "on" : "off") + "</aqua>.</yellow>");
            return;
        }
        String v = args[1].toLowerCase(Locale.ROOT);
        if (v.equals("on")) {
            sweeper.start();
            send(sender, "<green>Sweeper started.</green>");
        } else if (v.equals("off")) {
            sweeper.stop();
            send(sender, "<green>Sweeper stopped.</green>");
        } else {
            send(sender, "<red>Usage: /sfskin sweep <on|off></red>");
        }
    }

    private void send(CommandSender sender, String mini) {
        sender.sendMessage(MM.deserialize("<gray>[</gray><yellow>SFSkin</yellow><gray>]</gray> ")
                .append(MM.deserialize(mini)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : List.of("stats", "audit", "mode", "source", "sweep", "shops", "claims", "reload")) {
                if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    out.add(s);
                }
            }
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "mode" -> out.addAll(List.of("dry-run", "active"));
                case "source" -> out.addAll(List.of("file", "api"));
                case "sweep" -> out.addAll(List.of("on", "off"));
                case "claims" -> out.addAll(List.of("7", "30", "90", "0"));
                default -> { }
            }
        }
        return out;
    }
}
