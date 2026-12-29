/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;

/**
 * Pure-JVM ordering helpers for multi-item playback queues. Operates on
 * Jellyfin item ids (Strings), not DTOs, so it stays testable without
 * Android or media3 types.
 *
 * <p>Every method returns a new list and never mutates its input. A null
 * input is treated as an empty list.
 */
public final class QueuePlanner {

    private QueuePlanner() {
        // Static helper; not constructible.
    }

    /**
     * Returns a Fisher-Yates shuffle of {@code ids} using {@code random}.
     * The same seed produces the same order, so tests can pass a seeded
     * {@link Random}. A null {@code random} shuffles with a fresh
     * {@link Random}.
     */
    public static List<String> shuffle(List<String> ids, Random random) {
        List<String> result = new ArrayList<>();
        if (ids == null || ids.isEmpty()) {
            return result;
        }
        result.addAll(ids);
        Random rng = random != null ? random : new Random();
        for (int i = result.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            String tmp = result.get(i);
            result.set(i, result.get(j));
            result.set(j, tmp);
        }
        return result;
    }

    /**
     * The sublist of {@code ids} from {@code start} to the end, as a new
     * list. Empty when {@code start} is negative or at/past the end.
     * The input is never mutated.
     */
    public static List<String> queueFromIndex(List<String> ids, int start) {
        if (ids == null || ids.isEmpty() || start < 0 || start >= ids.size()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(ids.subList(start, ids.size()));
    }

    /** {@code ids} with later duplicates removed, first-occurrence order kept. */
    public static List<String> dedupePreserveOrder(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(new LinkedHashSet<>(ids));
    }

    /**
     * The first {@code max} entries of {@code ids}, as a new list.
     * {@code max == 0} means no cap (a copy of the whole input);
     * {@code max} at or past the end likewise returns a full copy.
     *
     * @throws IllegalArgumentException if {@code max} is negative.
     */
    public static List<String> cap(List<String> ids, int max) {
        if (max < 0) {
            throw new IllegalArgumentException("max must be >= 0");
        }
        if (ids == null || ids.isEmpty() || max == 0 || max >= ids.size()) {
            return ids == null ? new ArrayList<>() : new ArrayList<>(ids);
        }
        return new ArrayList<>(ids.subList(0, max));
    }
}
