/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.jellyfin.apiclient.model.session.PlaybackProgressInfo;
import org.jellyfin.apiclient.model.session.PlaybackStartInfo;
import org.jellyfin.apiclient.model.session.PlaybackStopInfo;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * A5 unit gate: player events → PlaybackStartInfo/ProgressInfo/StoppedInfo
 * fields (itemId, positionTicks), the 10s progress throttle, and the
 * favorite-toggle suppress discipline mirrored from :app MusicService.
 */
public class PlaybackReporterTest {

    private static final class FakeReporter implements PlaybackReporter.ServerReporter {
        final List<PlaybackStartInfo> starts = new ArrayList<>();
        final List<PlaybackProgressInfo> progresses = new ArrayList<>();
        final List<PlaybackStopInfo> stops = new ArrayList<>();

        @Override
        public void reportStart(PlaybackStartInfo info) {
            starts.add(info);
        }

        @Override
        public void reportProgress(PlaybackProgressInfo info) {
            progresses.add(info);
        }

        @Override
        public void reportStop(PlaybackStopInfo info) {
            stops.add(info);
        }
    }

    private static final class FakeClock implements java.util.function.LongSupplier {
        long now = 1_000_000L;

        @Override
        public long getAsLong() {
            return now;
        }
    }

    private FakeReporter reporter;
    private FakeClock clock;
    private PlaybackReporter playbackReporter;

    @Before
    public void setUp() {
        reporter = new FakeReporter();
        clock = new FakeClock();
        playbackReporter = new PlaybackReporter(reporter, clock);
        PlaybackReporter.clearServerReportSuppression();
    }

    @After
    public void tearDown() {
        PlaybackReporter.clearServerReportSuppression();
    }

    @Test
    public void trackStartReportsItemIdAndSeekableState() {
        playbackReporter.onTrackStarted("song-1");
        assertEquals(1, reporter.starts.size());
        PlaybackStartInfo info = reporter.starts.get(0);
        assertEquals("song-1", info.getItemId());
        assertTrue(info.getCanSeek());
        assertEquals(Boolean.FALSE, info.getIsPaused());
    }

    @Test
    public void progressIsThrottledToTenSeconds() {
        playbackReporter.onTrackStarted("song-1");

        playbackReporter.onProgress("song-1", 1_000L, true);
        assertEquals("first tick right after start must be throttled", 0, reporter.progresses.size());

        clock.now += PlaybackReporter.PROGRESS_INTERVAL_MS;
        playbackReporter.onProgress("song-1", 12_000L, true);
        assertEquals(1, reporter.progresses.size());
        PlaybackProgressInfo info = reporter.progresses.get(0);
        assertEquals("song-1", info.getItemId());
        assertEquals(Long.valueOf(12_000L * 10_000L), info.getPositionTicks());
        assertEquals(Boolean.FALSE, info.getIsPaused());
        assertEquals(Integer.toString("song-1".hashCode()), info.getPlaySessionId());

        clock.now += 1_000L;
        playbackReporter.onProgress("song-1", 13_000L, true);
        assertEquals("sub-interval ticks must be dropped", 1, reporter.progresses.size());

        clock.now += PlaybackReporter.PROGRESS_INTERVAL_MS;
        playbackReporter.onProgress("song-1", 24_000L, false);
        assertEquals(2, reporter.progresses.size());
        assertEquals(Boolean.TRUE, reporter.progresses.get(1).getIsPaused());
    }

    @Test
    public void trackStopReportsPositionTicks() {
        playbackReporter.onTrackStopped("song-2", 30_000L);
        assertEquals(1, reporter.stops.size());
        PlaybackStopInfo info = reporter.stops.get(0);
        assertEquals("song-2", info.getItemId());
        assertEquals(Long.valueOf(30_000L * 10_000L), info.getPositionTicks());
    }

    @Test
    public void suppressionBlocksReportsForTheToggledItem() {
        PlaybackReporter.setSuppressServerReportsForItemId("song-3");

        playbackReporter.onTrackStarted("song-3");
        assertEquals("suppressed item must not fire a start report", 0, reporter.starts.size());

        clock.now += PlaybackReporter.PROGRESS_INTERVAL_MS;
        playbackReporter.onProgress("song-3", 5_000L, true);
        assertEquals("suppressed item must not fire progress reports", 0, reporter.progresses.size());

        // A different item starting clears the guard and reports normally.
        playbackReporter.onTrackStarted("song-4");
        assertEquals(1, reporter.starts.size());
        assertEquals("song-4", reporter.starts.get(0).getItemId());
        assertTrue(PlaybackReporter.isServerReportSuppressed("song-3") == false);
    }

    @Test
    public void nullItemIdsAreIgnored() {
        playbackReporter.onTrackStarted(null);
        playbackReporter.onProgress(null, 0L, true);
        playbackReporter.onTrackStopped(null, 0L);
        assertTrue(reporter.starts.isEmpty());
        assertTrue(reporter.progresses.isEmpty());
        assertTrue(reporter.stops.isEmpty());
    }
}