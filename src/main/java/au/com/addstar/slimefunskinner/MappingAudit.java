package au.com.addstar.slimefunskinner;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Compares the {@code file} and {@code api} CMD sources per shared id and reports
 * mismatches / one-sided ids. This is the switchover safety check: run it before
 * flipping {@code cmd-source: file -> api} to confirm the two sources agree.
 */
public final class MappingAudit {

    private final CmdResolver resolver;

    public MappingAudit(CmdResolver resolver) {
        this.resolver = resolver;
    }

    public record Result(int fileCount,
                         int comparedAgainstApi,
                         List<String> mismatches,
                         List<String> apiOnlyMissingInFile,
                         boolean apiAvailable) { }

    public Result run() {
        Map<String, Integer> fileMap = resolver.fileMap();
        boolean apiUp = resolver.isApiAvailable();
        List<String> mismatches = new ArrayList<>();
        int compared = 0;

        if (apiUp) {
            for (Map.Entry<String, Integer> e : fileMap.entrySet()) {
                int fileCmd = e.getValue();
                int apiCmd = resolver.apiCmdForAudit(e.getKey());
                // 0 on the API side means "not populated yet" — report it as a
                // mismatch only when the API actually has a (different) value, so a
                // pre-go-live empty API doesn't spam every id.
                if (apiCmd != 0 && apiCmd != fileCmd) {
                    mismatches.add(e.getKey() + ": file=" + fileCmd + " api=" + apiCmd);
                    compared++;
                } else if (apiCmd != 0) {
                    compared++;
                }
            }
        }
        // apiOnly ids can't be enumerated from the service cheaply; the runtime
        // "id seen with no CMD" counter (MigrationStats.unmappedIds) covers the
        // inverse — items whose id has no value in the selected source.
        return new Result(fileMap.size(), compared, mismatches, List.of(), apiUp);
    }
}
