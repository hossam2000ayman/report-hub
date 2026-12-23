package dev.hossam.reporthub.ingestion.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * Spec F4 D-1: a 50,000-row file could hold 500,000 errors. The first {@link #MAX_KEPT} are kept
 * for the answer; all of them are counted, so the user still learns how big the problem is. Memory
 * stays small whatever the file holds.
 */
public final class ErrorCollector {

    public static final int MAX_KEPT = 1_000;

    private final List<UploadProblem> kept = new ArrayList<>();
    private int total;

    public void add(UploadProblem problem) {
        total++;
        if (kept.size() < MAX_KEPT) {
            kept.add(problem);
        }
    }

    public boolean isEmpty() {
        return total == 0;
    }

    public int total() {
        return total;
    }

    public List<UploadProblem> kept() {
        return List.copyOf(kept);
    }

    public boolean truncated() {
        return total > kept.size();
    }
}
