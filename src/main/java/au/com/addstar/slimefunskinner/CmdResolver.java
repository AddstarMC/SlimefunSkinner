package au.com.addstar.slimefunskinner;

import io.github.thebusybiscuit.slimefun4.core.services.CustomTextureService;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Resolves and applies the CustomModelData for a Slimefun id.
 *
 * <p>Value source is chosen by {@link SkinnerConfig.CmdSource}:
 * <ul>
 *   <li>{@code FILE} — an {@code id -> cmd} map loaded from a YAML file (default:
 *       the bundled Skygrid {@code item-models.yml}). Applied via the vanilla
 *       {@link ItemMeta#setCustomModelData(Integer)}.</li>
 *   <li>{@code API} — the running Slimefun's {@link CustomTextureService}, via
 *       {@code getModelData(id)} / {@code setTexture(item, id)}.</li>
 * </ul>
 *
 * <p>Both sources are always loaded so {@link MappingAudit} can compare them. A CMD
 * of {@code 0} means "no texture assigned" (Slimefun's own convention) and is
 * treated as unmapped.
 */
public final class CmdResolver {

    private final SkinnerConfig config;
    private final Logger logger;

    /** Immutable id -> cmd map from the file source (may be empty if unreadable). */
    private final Map<String, Integer> fileMap;

    /** PDC key Slimefun stamps the item id under ({@code slimefun:slimefun_item}). */
    private final NamespacedKey idKey;

    public CmdResolver(SkinnerConfig config, SlimefunSkinnerPlugin plugin) {
        this.config = config;
        this.logger = plugin.getLogger();
        this.fileMap = Collections.unmodifiableMap(loadFileMap(plugin));
        this.idKey = resolveIdKey(plugin);
    }

    /**
     * The Slimefun id key. Built against the Slimefun plugin when present (exactly
     * matches what Slimefun writes); falls back to a literal key otherwise so the
     * value read is identical either way.
     */
    private NamespacedKey resolveIdKey(SlimefunSkinnerPlugin plugin) {
        var slimefun = plugin.getServer().getPluginManager().getPlugin("Slimefun");
        if (slimefun != null) {
            return new NamespacedKey(slimefun, "slimefun_item");
        }
        @SuppressWarnings("deprecation")
        NamespacedKey literal = new NamespacedKey("slimefun", "slimefun_item");
        return literal;
    }

    /**
     * Clone-free Slimefun id read: reads the PDC id straight off the stack's
     * read-only view — <b>no meta clone, no registry lookup</b>. This is the hot
     * fast-fail: every non-Slimefun item (including vanilla items that carry meta,
     * such as renamed/enchanted/damaged items) returns null here without ever
     * cloning meta. Returns null for non-Slimefun items.
     */
    public String readId(ItemStack item) {
        return item.getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    private Map<String, Integer> loadFileMap(SlimefunSkinnerPlugin plugin) {
        Map<String, Integer> map = new LinkedHashMap<>();
        try {
            YamlConfiguration yaml;
            String configured = config.cmdSourceFile();
            if (configured != null && !configured.isBlank()) {
                File f = new File(configured);
                if (!f.isFile()) {
                    logger.warning("cmd-source-file '" + configured + "' not found; "
                            + "falling back to the bundled Skygrid item-models.yml.");
                    yaml = loadBundled(plugin);
                } else {
                    yaml = YamlConfiguration.loadConfiguration(f);
                }
            } else {
                yaml = loadBundled(plugin);
            }
            if (yaml != null) {
                for (String key : yaml.getKeys(false)) {
                    if (yaml.isInt(key)) {
                        map.put(key, yaml.getInt(key));
                    }
                }
            }
        } catch (Exception ex) {
            logger.log(Level.WARNING, "Failed to load file CMD source", ex);
        }
        logger.info("Loaded " + map.size() + " id->cmd entries from the file source.");
        return map;
    }

    private YamlConfiguration loadBundled(SlimefunSkinnerPlugin plugin) {
        // The plugin saves the bundled item-models.yml to its data folder on first run.
        File f = new File(plugin.getDataFolder(), "item-models.yml");
        return f.isFile() ? YamlConfiguration.loadConfiguration(f) : new YamlConfiguration();
    }

    /**
     * @return the CMD for this id under the current source, or {@code null} if none
     *     is assigned (unmapped or 0).
     */
    public Integer resolve(String id) {
        int cmd = (config.cmdSource() == SkinnerConfig.CmdSource.API) ? apiCmd(id) : fileCmd(id);
        return cmd == 0 ? null : cmd;
    }

    /**
     * Applies the resolved CMD to the (live) stack, using the mechanism appropriate
     * to the current source. Caller has already confirmed the CMD differs.
     *
     * @return true if a change was written.
     */
    public boolean apply(ItemStack item, ItemMeta meta, String id, int cmd) {
        if (config.cmdSource() == SkinnerConfig.CmdSource.API) {
            CustomTextureService svc = textureService();
            if (svc != null) {
                svc.setTexture(item, id);
                return true;
            }
            return false;
        }
        if (meta == null) {
            return false;
        }
        meta.setCustomModelData(cmd);
        item.setItemMeta(meta);
        return true;
    }

    private int fileCmd(String id) {
        Integer v = fileMap.get(id);
        return v == null ? 0 : v;
    }

    private int apiCmd(String id) {
        CustomTextureService svc = textureService();
        if (svc == null) {
            return 0;
        }
        try {
            return svc.getModelData(id);
        } catch (Exception ex) {
            return 0;
        }
    }

    private CustomTextureService textureService() {
        try {
            return Slimefun.getItemTextureService();
        } catch (Throwable t) {
            return null;
        }
    }

    /** The file-source map (audit reference). */
    public Map<String, Integer> fileMap() {
        return fileMap;
    }

    /** The API-source CMD for an id, or 0 if unavailable/unmapped (audit only). */
    public int apiCmdForAudit(String id) {
        return apiCmd(id);
    }

    public boolean isApiAvailable() {
        return textureService() != null;
    }
}
