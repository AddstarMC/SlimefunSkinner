package au.com.addstar.slimefunskinner;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Cumulative, thread-safe counters surfaced via {@code /sfskin stats} and periodic
 * log summaries. Also records ids seen on real items that have no assigned CMD, so
 * the owner can spot addon items / unpopulated mappings before go-live.
 */
public final class MigrationStats {

    private final AtomicLong scanned = new AtomicLong();
    private final AtomicLong changed = new AtomicLong();      // would-change in dry-run
    private final AtomicLong skippedNonSf = new AtomicLong();
    private final AtomicLong skippedCorrect = new AtomicLong();
    private final AtomicLong skippedQuickShop = new AtomicLong();
    private final AtomicLong skippedBlacklisted = new AtomicLong();
    private final AtomicLong skippedNoCmd = new AtomicLong();
    private final AtomicLong framesScanned = new AtomicLong();
    private final AtomicLong framesChanged = new AtomicLong();
    private final AtomicLong shopsChanged = new AtomicLong();

    /** Slimefun ids seen on items but with no CMD in the active source. */
    private final Map<String, Boolean> unmappedIds = new ConcurrentHashMap<>();

    public void addScanned() { scanned.incrementAndGet(); }
    public void addChanged() { changed.incrementAndGet(); }
    public void addSkippedNonSf() { skippedNonSf.incrementAndGet(); }
    public void addSkippedCorrect() { skippedCorrect.incrementAndGet(); }
    public void addSkippedQuickShop() { skippedQuickShop.incrementAndGet(); }
    public void addSkippedBlacklisted() { skippedBlacklisted.incrementAndGet(); }
    public void addFrameScanned() { framesScanned.incrementAndGet(); }
    public void addFrameChanged() { framesChanged.incrementAndGet(); }
    public void addShopChanged() { shopsChanged.incrementAndGet(); }

    public void addSkippedNoCmd(String id) {
        skippedNoCmd.incrementAndGet();
        if (id != null) {
            unmappedIds.put(id, Boolean.TRUE);
        }
    }

    public long scanned() { return scanned.get(); }
    public long changed() { return changed.get(); }
    public long skippedNonSf() { return skippedNonSf.get(); }
    public long skippedCorrect() { return skippedCorrect.get(); }
    public long skippedQuickShop() { return skippedQuickShop.get(); }
    public long skippedBlacklisted() { return skippedBlacklisted.get(); }
    public long skippedNoCmd() { return skippedNoCmd.get(); }
    public long framesScanned() { return framesScanned.get(); }
    public long framesChanged() { return framesChanged.get(); }
    public long shopsChanged() { return shopsChanged.get(); }

    public Map<String, Boolean> unmappedIds() { return unmappedIds; }
}
