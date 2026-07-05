package au.com.addstar.slimefunskinner;

import java.util.Collection;
import java.util.List;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.plugin.Plugin;

/**
 * Thin, fail-safe wrapper over GriefPrevention answering "what player claims exist?".
 *
 * <p>GriefPrevention exposes no stable getter for its claim set — the data lives on
 * the public {@code GriefPrevention.instance.dataStore} singleton — so this reads it
 * directly and guards every access. If GP is absent or its internals aren't ready
 * yet it reports "no claims" rather than throwing, matching {@link QuickShopGuard}'s
 * fail-safe stance.
 */
public final class GriefPreventionAccess {

    private final boolean present;

    public GriefPreventionAccess(Plugin plugin) {
        this.present = plugin.getServer().getPluginManager().getPlugin("GriefPrevention") != null;
    }

    public boolean isPresent() {
        return present;
    }

    /**
     * @return true if GriefPrevention is present and its claim store is reachable.
     *     (Distinct from {@link #isPresent()}, which only checks the plugin loaded.)
     */
    public boolean isAvailable() {
        return present && claimStore() != null;
    }

    /**
     * All claims currently known to GriefPrevention (top-level; subclaims are reached
     * via each claim's children if needed). Returns an empty list rather than null on
     * any failure.
     */
    public Collection<Claim> getAllClaims() {
        try {
            var ds = claimStore();
            if (ds == null) {
                return List.of();
            }
            Collection<Claim> claims = ds.getClaims();
            return claims != null ? claims : List.of();
        } catch (Throwable t) {
            return List.of();
        }
    }

    private me.ryanhamshire.GriefPrevention.DataStore claimStore() {
        try {
            GriefPrevention gp = GriefPrevention.instance;
            return gp != null ? gp.dataStore : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
