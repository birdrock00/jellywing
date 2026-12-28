/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import org.jellyfin.apiclient.interaction.ApiClient;
import org.jellyfin.apiclient.interaction.EmptyResponse;
import org.jellyfin.apiclient.model.session.PlaybackProgressInfo;
import org.jellyfin.apiclient.model.session.PlaybackStartInfo;
import org.jellyfin.apiclient.model.session.PlaybackStopInfo;

import java.util.function.LongSupplier;

/**
 * Server-side playback history reporting (plan §3): player events become
 * ReportPlaybackStart/Progress/Stopped calls, mirroring :app MusicService's
 * ProgressHandler pattern — including the suppress-for-favorite-toggle
 * discipline (:app's {@code sSuppressServerReportsForItemId}; :app is not
 * imported, the discipline is mirrored locally) and throttled progress
 * (one report per {@link #PROGRESS_INTERVAL_MS}, same 10s cadence as :app).
 *
 * <p>Pure JVM testable: the server side is the {@link ServerReporter} seam and
 * the clock is injected.
 */
public final class PlaybackReporter {

    /** Throttle for progress reports; mirrors :app MusicService's 10s cadence. */
    public static final long PROGRESS_INTERVAL_MS = 10_000L;

    /** Ticks-per-millisecond factor the Jellyfin API uses (as in :app). */
    private static final long TICKS_PER_MILLIS = 10_000L;

    /** Server-report destination; production impl wraps the shared ApiClient. */
    public interface ServerReporter {
        void reportStart(PlaybackStartInfo info);

        void reportProgress(PlaybackProgressInfo info);

        void reportStop(PlaybackStopInfo info);
    }

    /** Real server reporting over the :app ApiClient (fire-and-forget, as in :app). */
    public static final class ApiClientReporter implements ServerReporter {
        private final ApiClient apiClient;

        public ApiClientReporter(ApiClient apiClient) {
            this.apiClient = apiClient;
        }

        @Override
        public void reportStart(PlaybackStartInfo info) {
            // :app ensures the websocket is up before the first report of a track.
            apiClient.ensureWebSocket();
            apiClient.ReportPlaybackStartAsync(info, new EmptyResponse());
        }

        @Override
        public void reportProgress(PlaybackProgressInfo info) {
            apiClient.ReportPlaybackProgressAsync(info, new EmptyResponse());
        }

        @Override
        public void reportStop(PlaybackStopInfo info) {
            apiClient.ReportPlaybackStoppedAsync(info, new EmptyResponse());
        }
    }

    /**
     * Mirrors :app MusicService.sSuppressServerReportsForItemId: while an item
     * is the playing one, server reports would rewrite its user data row from
     * a stale session snapshot and silently undo a favorite toggle. Armed when
     * the favorite state of an item changes; held until a different item
     * starts. Kept local to :auto — :app's own guard remains authoritative
     * for the phone player.
     */
    private static volatile String sSuppressServerReportsForItemId;

    private final ServerReporter reporter;
    private final LongSupplier clock;
    private long lastProgressReportMs = Long.MIN_VALUE;

    public PlaybackReporter(ServerReporter reporter) {
        this(reporter, System::currentTimeMillis);
    }

    public PlaybackReporter(ServerReporter reporter, LongSupplier clock) {
        if (reporter == null || clock == null) {
            throw new IllegalArgumentException("reporter and clock must not be null");
        }
        this.reporter = reporter;
        this.clock = clock;
    }

    /** Call when a new track becomes current (play, skip, resume-after-prepare). */
    public void onTrackStarted(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return;
        }
        if (isServerReportSuppressed(itemId)) {
            return;
        }
        clearServerReportSuppression();

        PlaybackStartInfo info = new PlaybackStartInfo();
        info.setItemId(itemId);
        info.setCanSeek(true);
        info.setIsPaused(false);
        reporter.reportStart(info);

        lastProgressReportMs = clock.getAsLong();
    }

    /**
     * Call on a periodic tick or position change; reports at most once per
     * {@link #PROGRESS_INTERVAL_MS} and never for a suppressed item.
     */
    public void onProgress(String itemId, long positionMs, boolean playing) {
        if (itemId == null || itemId.isEmpty() || isServerReportSuppressed(itemId)) {
            return;
        }
        long now = clock.getAsLong();
        if (now - lastProgressReportMs < PROGRESS_INTERVAL_MS) {
            return;
        }
        lastProgressReportMs = now;

        PlaybackProgressInfo info = new PlaybackProgressInfo();
        info.setItemId(itemId);
        info.setPositionTicks(positionMs * TICKS_PER_MILLIS);
        info.setIsPaused(!playing);
        info.setPlaySessionId(Integer.toString(itemId.hashCode()));
        info.setCanSeek(true);
        reporter.reportProgress(info);
    }

    /** Call when the current track ends or the player is released. */
    public void onTrackStopped(String itemId, long positionMs) {
        if (itemId == null || itemId.isEmpty()) {
            return;
        }
        PlaybackStopInfo info = new PlaybackStopInfo();
        info.setItemId(itemId);
        info.setPositionTicks(positionMs * TICKS_PER_MILLIS);
        reporter.reportStop(info);
    }

    public static void setSuppressServerReportsForItemId(String itemId) {
        sSuppressServerReportsForItemId = itemId;
    }

    public static boolean isServerReportSuppressed(String itemId) {
        return itemId != null && itemId.equals(sSuppressServerReportsForItemId);
    }

    public static void clearServerReportSuppression() {
        sSuppressServerReportsForItemId = null;
    }
}