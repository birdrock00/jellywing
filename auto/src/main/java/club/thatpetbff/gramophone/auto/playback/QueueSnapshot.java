/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot of the live playback queue, read from the player
 * timeline by {@code JellywingMediaLibraryService.queueSnapshot()}.
 * Pure JVM: no Android or media3 types, so queue screens (and tests)
 * can consume it without a player.
 *
 * <p>Invariant: an empty snapshot has {@link #getCurrentIndex()} {@code -1}
 * and no entries; a non-empty snapshot's current index is either a valid
 * entry index or {@code -1} (idle / no current item). Out-of-range indexes
 * passed to the constructor are normalized to {@code -1}.
 */
public final class QueueSnapshot {

    /** One queue entry: the Jellyfin/media id and its display title. */
    public static final class Entry {

        private final String id;
        private final String title;

        public Entry(String id, String title) {
            this.id = id;
            this.title = title;
        }

        /** Jellyfin item id (the player's mediaId). */
        public String getId() {
            return id;
        }

        /** Display title: media metadata title, else the media id. */
        public String getTitle() {
            return title;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Entry)) {
                return false;
            }
            Entry that = (Entry) other;
            return Objects.equals(id, that.id) && Objects.equals(title, that.title);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, title);
        }

        @Override
        public String toString() {
            return "Entry{id='" + id + "', title='" + title + "'}";
        }
    }

    private static final QueueSnapshot EMPTY = new QueueSnapshot(
            Collections.emptyList(), -1, false);

    private final List<Entry> entries;
    private final int currentIndex;
    private final boolean shuffleEnabled;

    public QueueSnapshot(List<Entry> entries, int currentIndex, boolean shuffleEnabled) {
        List<Entry> copy = entries == null
                ? new ArrayList<>()
                : new ArrayList<>(entries);
        this.entries = Collections.unmodifiableList(copy);
        this.currentIndex = copy.isEmpty() || currentIndex < 0 || currentIndex >= copy.size()
                ? -1
                : currentIndex;
        this.shuffleEnabled = shuffleEnabled;
    }

    /** The shared empty snapshot: no entries, current index {@code -1}, shuffle off. */
    public static QueueSnapshot empty() {
        return EMPTY;
    }

    /** Queue entries in playback order; unmodifiable, never null. */
    public List<Entry> getEntries() {
        return entries;
    }

    /** Index of the current entry, or {@code -1} when empty/idle. */
    public int getCurrentIndex() {
        return currentIndex;
    }

    /** Whether shuffle mode was enabled on the player when the snapshot was taken. */
    public boolean isShuffleEnabled() {
        return shuffleEnabled;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof QueueSnapshot)) {
            return false;
        }
        QueueSnapshot that = (QueueSnapshot) other;
        return currentIndex == that.currentIndex
                && shuffleEnabled == that.shuffleEnabled
                && entries.equals(that.entries);
    }

    @Override
    public int hashCode() {
        return Objects.hash(entries, currentIndex, shuffleEnabled);
    }

    @Override
    public String toString() {
        return "QueueSnapshot{entries=" + entries
                + ", currentIndex=" + currentIndex
                + ", shuffleEnabled=" + shuffleEnabled + "}";
    }
}
