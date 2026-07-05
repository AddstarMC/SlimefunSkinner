package au.com.addstar.slimefunskinner;

import com.ghostchu.quickshop.api.QuickShopAPI;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

/**
 * Thin wrapper over the QuickShop-Hikari API answering "is this a shop container?".
 *
 * <p>Phase 1 never mutates shop stock (that would desync QuickShop's stored item
 * signature). This guard is <b>fail-safe</b>: if QuickShop is absent it reports
 * "not a shop" (nothing to protect), and if the API throws it reports "is a shop"
 * so the caller skips rather than risking a desync.
 */
public final class QuickShopGuard {

    private final boolean enabled;
    private final boolean quickShopPresent;

    public QuickShopGuard(SkinnerConfig config, Plugin plugin) {
        this.enabled = config.skipQuickShop();
        this.quickShopPresent = plugin.getServer().getPluginManager().getPlugin("QuickShop-Hikari") != null;
    }

    /**
     * @return true if the location is (or is attached to) a QuickShop shop and must
     *     be skipped.
     */
    public boolean isShop(Location location) {
        if (!enabled || !quickShopPresent || location == null) {
            return false;
        }
        try {
            QuickShopAPI api = QuickShopAPI.getInstance();
            if (api == null) {
                return true; // present but API not ready — fail safe
            }
            // "IncludeAttached" catches double-chest halves and the sign block;
            // "ViaCache" avoids a DB hit.
            return api.getShopManager().getShopIncludeAttachedViaCache(location) != null;
        } catch (Throwable t) {
            return true; // any error -> treat as a shop and skip
        }
    }

    public boolean isQuickShopPresent() {
        return quickShopPresent;
    }
}
