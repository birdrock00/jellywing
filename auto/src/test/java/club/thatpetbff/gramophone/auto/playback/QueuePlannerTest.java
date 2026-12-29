/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * QueuePlanner contract: Fisher-Yates shuffle is a seedable permutation
 * that never mutates its input, queueFromIndex bounds, dedupe keeps
 * first-occurrence order, and cap treats 0 as no cap.
 */
public class QueuePlannerTest {

    private static final List<String> IDS = Arrays.asList(
            "song-0", "song-1", "song-2", "song-3", "song-4");

    @Test
    public void shuffleIsAPermutationAndDoesNotMutateInput() {
        List<String> input = new ArrayList<>(IDS);
        List<String> shuffled = QueuePlanner.shuffle(input, new Random(42));

        assertEquals("shuffle preserves size", IDS.size(), shuffled.size());
        assertEquals("shuffle is a permutation",
                sorted(IDS), sorted(shuffled));
        assertEquals("input is not mutated", IDS, input);
    }

    @Test
    public void shuffleIsDeterministicForSameSeed() {
        List<String> first = QueuePlanner.shuffle(IDS, new Random(42));
        List<String> second = QueuePlanner.shuffle(IDS, new Random(42));
        assertEquals("same seed yields the same order", first, second);

        List<String> otherSeed = QueuePlanner.shuffle(IDS, new Random(7));
        assertEquals("other seed is still a permutation", sorted(IDS), sorted(otherSeed));
    }

    @Test
    public void shuffleHandlesEmptyNullSingletonAndNullRandom() {
        assertTrue(QueuePlanner.shuffle(Collections.emptyList(), new Random(1)).isEmpty());
        assertTrue(QueuePlanner.shuffle(null, new Random(1)).isEmpty());
        assertEquals(Collections.singletonList("only"),
                QueuePlanner.shuffle(Collections.singletonList("only"), new Random(1)));

        List<String> shuffled = QueuePlanner.shuffle(IDS, null);
        assertEquals("null Random still shuffles to a permutation",
                sorted(IDS), sorted(shuffled));
    }

    @Test
    public void queueFromIndexReturnsSublistFromStart() {
        assertEquals(IDS, QueuePlanner.queueFromIndex(IDS, 0));
        assertEquals(Arrays.asList("song-2", "song-3", "song-4"),
                QueuePlanner.queueFromIndex(IDS, 2));
        assertEquals(Collections.singletonList("song-4"),
                QueuePlanner.queueFromIndex(IDS, 4));
    }

    @Test
    public void queueFromIndexIsEmptyWhenStartIsOutOfRange() {
        assertTrue(QueuePlanner.queueFromIndex(IDS, 5).isEmpty());
        assertTrue(QueuePlanner.queueFromIndex(IDS, 99).isEmpty());
        assertTrue(QueuePlanner.queueFromIndex(IDS, -1).isEmpty());
        assertTrue(QueuePlanner.queueFromIndex(null, 0).isEmpty());
        assertTrue(QueuePlanner.queueFromIndex(Collections.emptyList(), 0).isEmpty());
    }

    @Test
    public void queueFromIndexReturnsIndependentCopy() {
        List<String> input = new ArrayList<>(IDS);
        List<String> tail = QueuePlanner.queueFromIndex(input, 1);
        tail.add("extra");
        assertEquals("mutating the result does not touch the input", IDS, input);
    }

    @Test
    public void dedupePreserveOrderRemovesLaterDuplicatesOnly() {
        assertEquals(Arrays.asList("a", "b", "c"),
                QueuePlanner.dedupePreserveOrder(Arrays.asList("a", "b", "a", "c", "b")));
        assertEquals(IDS, QueuePlanner.dedupePreserveOrder(IDS));
        assertTrue(QueuePlanner.dedupePreserveOrder(Collections.emptyList()).isEmpty());
        assertTrue(QueuePlanner.dedupePreserveOrder(null).isEmpty());
    }

    @Test
    public void capTruncatesAndZeroMeansNoCap() {
        assertEquals(Arrays.asList("song-0", "song-1"),
                QueuePlanner.cap(IDS, 2));
        assertEquals(IDS, QueuePlanner.cap(IDS, 0));
        assertEquals(IDS, QueuePlanner.cap(IDS, IDS.size()));
        assertEquals(IDS, QueuePlanner.cap(IDS, IDS.size() + 10));
        assertTrue(QueuePlanner.cap(IDS, 0).size() == IDS.size());
        assertTrue(QueuePlanner.cap(null, 2).isEmpty());
    }

    @Test
    public void capRejectsNegativeMax() {
        assertThrows(IllegalArgumentException.class, () -> QueuePlanner.cap(IDS, -1));
    }

    private static List<String> sorted(List<String> values) {
        List<String> copy = new ArrayList<>(values);
        Collections.sort(copy);
        return copy;
    }
}
