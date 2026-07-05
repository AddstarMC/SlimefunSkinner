package au.com.addstar.slimefunskinner;

import org.bukkit.World;

/**
 * Shared world-blacklist check, applied first in every hook and by the sweeper so
 * that curated worlds (e.g. survivalspawn) are never read or mutated.
 */
public final class WorldFilter {

    private final SkinnerConfig config;

    public WorldFilter(SkinnerConfig config) {
        this.config = config;
    }

    public boolean isBlacklisted(World world) {
        return world != null && config.isWorldBlacklisted(world.getName());
    }
}
