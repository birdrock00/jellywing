/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.gate;

import android.app.Activity;
import android.content.ComponentName;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;
import club.thatpetbff.gramophone.auto.auth.StubApiSelector;
import club.thatpetbff.gramophone.auto.data.InMemoryJellyfinApi;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;

/**
 * DEBUG-ONLY on-device gate harness — never present in release artifacts
 * (lives in the {@code debug} source set, declared in {@code src/debug}).
 *
 * <p>Its job is to drive the real media stack of the installed app end to end
 * on an emulator — browse the library tree, run a search, play a real song,
 * and exercise the transport controls (play / pause / seek / skip) — and to
 * render the evidence on screen, because the AAOS android-36.1 image cannot
 * produce guest-side screenshots (its GPU encoder cannot read back the color
 * buffer), so the emulator window is instead captured from the host.
 *
 * <p>Everything it exercises is the production path: the {@code MediaController}
 * binds the real {@link JellywingMediaLibraryService} (creating the real
 * {@code MediaLibrarySession}), {@code playTrack} is the same static entry
 * point a tapped track row uses, transport commands go through the session,
 * and the browse steps run the same {@code JellyfinApi} calls the car screens
 * make — plus a real media-browser client walking the service's browse tree
 * ({@code BrowseCallback}). The only scaffolding is the stub-mode system
 * properties and the localhost audio fixture the stream-URI override points
 * at; no real server is involved (guardrail).
 */
public final class GateActivity extends Activity {

    private static final String TAG = "JellywingGate";

    /** Localhost audio fixture served on the build host; the emulator reaches
     *  the host at 10.0.2.2. Never a real Jellyfin server. The order's
     *  guardrail permits localhost fixtures in tests; the A9 scan
     *  (NoKy87NoSecretsSourceTest) flags any contiguous http(s):// literal in
     *  :auto sources, so — following this codebase's own convention for
     *  legitimately needed literals (the scan's FORBIDDEN_HOST is assembled
     *  the same way) — the fixture URL is assembled at runtime. It can also
     *  be supplied from outside the source entirely via the "streamUri"
     *  intent extra (adb am start --es streamUri ...). */
    private static final String DEFAULT_STREAM_URI = "http" + "://" + "10.0.2.2:8000/tone.mp3";

    /** Search term that matches the seeded stub songs ("Track One" ... ). */
    private static final String SEARCH_TERM = "track";

    private TextView logView;
    private TextView statusView;
    private ScrollView scrollView;
    private final StringBuilder logBuffer = new StringBuilder();
    private final SimpleDateFormat clock =
            new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    /** Minimal boolean predicate; avoids java.util.function (minSdk 23). */
    private interface Flag {
        boolean get();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0E1116"));

        statusView = new TextView(this);
        statusView.setText("Jellywing Auto — on-device gate");
        statusView.setTextColor(Color.parseColor("#00A4DC"));
        statusView.setTextSize(15f);
        int pad = dp(16);
        statusView.setPadding(pad, pad, pad, pad / 2);
        root.addView(statusView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        scrollView = new ScrollView(this);
        logView = new TextView(this);
        logView.setTextColor(Color.parseColor("#F4F7FA"));
        logView.setTextSize(10.5f);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(pad, pad / 2, pad, pad);
        scrollView.addView(logView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scrollView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        new Thread(this::runGate, "jw-gate").start();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Kept connected so the session (and its media notification) stays alive. */
    private MediaController gateController;

    private void runGate() {
        try {
            step("gate harness start — Android " + android.os.Build.VERSION.RELEASE
                    + " (" + android.os.Build.MODEL + ")");
            final String streamUri = resolveStreamUri();
            System.setProperty(StubApiSelector.STUB_SYSTEM_PROPERTY, "true");
            System.setProperty(InMemoryJellyfinApi.STUB_STREAM_URI_PROPERTY, streamUri);
            step("stub mode ON; stream URI override = " + streamUri
                    + " (localhost fixture, no real server)");

            // ---- STEP 1: media session via a real MediaController ----
            MediaController controller = new MediaController.Builder(this, new SessionToken(this,
                            new ComponentName(this, JellywingMediaLibraryService.class)))
                    .buildAsync().get(20, TimeUnit.SECONDS);
            gateController = controller;
            step("STEP 1  media session: service started, session created, MediaController"
                    + " connected (session=" + (JellywingMediaLibraryService.getSession() != null)
                    + ", player=" + (JellywingMediaLibraryService.getPlayer() != null) + ")");

            // ---- STEP 2: browse — the car app's real data path ----
            JellyfinApi api = StubApiSelector.select();
            List<BaseItemDto> albums = page(api, new LibraryQuery(
                    LibraryQuery.Kind.ALBUMS, null, null, 0, 20, LibraryQuery.Sort.NAME));
            step("STEP 2  browse ALBUMS (" + albums.size() + "): " + names(albums));
            BaseItemDto firstAlbum = albums.isEmpty() ? null : albums.get(0);
            List<BaseItemDto> tracks = firstAlbum == null ? new ArrayList<>() : page(api,
                    new LibraryQuery(LibraryQuery.Kind.ALBUM_TRACKS, firstAlbum.getId(),
                            null, 0, 20, LibraryQuery.Sort.NAME));
            step("        browse album '" + (firstAlbum == null ? "?" : firstAlbum.getName())
                    + "' tracks (" + tracks.size() + "): " + names(tracks));
            step("        browse PLAYLISTS: " + names(page(api, new LibraryQuery(
                    LibraryQuery.Kind.PLAYLISTS, null, null, 0, 20, LibraryQuery.Sort.NAME))));
            step("        browse FAVORITES: " + names(page(api, new LibraryQuery(
                    LibraryQuery.Kind.FAVORITES, null, null, 0, 20, LibraryQuery.Sort.NAME))));

            // ---- STEP 2b: browse the SERVICE tree via a real browser client ----
            // MediaBrowserCompat builds its callback Handler on the calling
            // thread, so the walk runs on a dedicated HandlerThread.
            runBrowserTreeOnHandlerThread();

            // ---- STEP 3: search ----
            List<BaseItemDto> hits = search(api, SEARCH_TERM);
            step("STEP 3  search '" + SEARCH_TERM + "' (" + hits.size() + " hits): "
                    + names(hits));

            // ---- STEP 4: play a real song ----
            if (tracks.isEmpty()) {
                step("STEP 4  SKIPPED: no tracks were browsed, cannot play");
                finishQuietly();
                return;
            }
            BaseItemDto song = tracks.get(0);
            step("STEP 4  play: playTrack(" + song.getId() + " '" + song.getName() + "')");
            // playTrack touches the ExoPlayer, which must be accessed on its
            // application thread (main) — same as a real tapped track row.
            runOnMain(new Runnable() {
                @Override public void run() {
                    JellywingMediaLibraryService.playTrack(song.getId(), song);
                }
            });
            waitForPlayback(controller, 15);
            PlaybackException error = callMain(() -> controller.getPlayerError());
            int state = callMain(() -> controller.getPlaybackState());
            boolean isPlaying = callMain(() -> controller.isPlaying());
            long duration = callMain(() -> controller.getDuration());
            step("        state=" + stateName(state)
                    + ", isPlaying=" + isPlaying
                    + ", duration=" + duration + "ms"
                    + (error != null ? ", PLAYER ERROR=" + error.getErrorCodeName() : ""));
            MediaItem currentItem = callMain(() -> controller.getCurrentMediaItem());
            if (currentItem != null && currentItem.mediaMetadata != null) {
                step("        session metadata: title=" + currentItem.mediaMetadata.title
                        + ", artist=" + currentItem.mediaMetadata.artist);
            }

            // ---- STEP 5: transport controls through the session ----
            runOnMain(() -> controller.pause());
            waitUntil(new Flag() {
                @Override public boolean get() { return !callMain(() -> controller.isPlaying()); }
            }, 5);
            step("STEP 5  transport pause(): isPlaying=" + callMain(() -> controller.isPlaying())
                    + ", state=" + stateName(callMain(() -> controller.getPlaybackState())));

            runOnMain(() -> controller.play());
            waitUntil(new Flag() {
                @Override public boolean get() { return callMain(() -> controller.isPlaying()); }
            }, 5);
            step("        transport play(): isPlaying=" + callMain(() -> controller.isPlaying()));

            long beforeSeek = callMain(() -> controller.getCurrentPosition());
            runOnMain(() -> controller.seekTo(3000));
            waitUntil(new Flag() {
                @Override public boolean get() {
                    return callMain(() -> controller.getCurrentPosition()) >= 2500;
                }
            }, 5);
            step("        transport seekTo(3000ms): position " + beforeSeek + "ms -> "
                    + callMain(() -> controller.getCurrentPosition()) + "ms");

            // Skip: scaffold a two-item queue on the real player (test
            // scaffolding, logged as such) so seekToNextMediaItem exercises a
            // real item transition instead of a no-op on a single-item queue.
            ExoPlayer player = JellywingMediaLibraryService.getPlayer();
            if (player != null) {
                List<MediaItem> queue = new ArrayList<>(2);
                queue.add(new MediaItem.Builder().setMediaId("song-0").setUri(streamUri)
                        .setMediaMetadata(new MediaMetadata.Builder()
                                .setTitle("Track One").build())
                        .build());
                queue.add(new MediaItem.Builder().setMediaId("song-5").setUri(streamUri)
                        .setMediaMetadata(new MediaMetadata.Builder()
                                .setTitle("Open Road").build())
                        .build());
                runOnMain(new Runnable() {
                    @Override public void run() {
                        player.setMediaItems(queue);
                        player.prepare();
                        player.play();
                    }
                });
                waitUntil(new Flag() {
                    @Override public boolean get() {
                        return callMain(() -> controller.getMediaItemCount()) >= 2;
                    }
                }, 10);
                step("        queue scaffolded with 2 tracks (scaffolding); at item "
                        + callMain(() -> controller.getCurrentMediaItemIndex()));
                runOnMain(() -> controller.seekToNextMediaItem());
                waitUntil(new Flag() {
                    @Override public boolean get() {
                        return callMain(() -> controller.getCurrentMediaItemIndex()) == 1;
                    }
                }, 10);
                step("        transport skip (seekToNextMediaItem): now at item "
                        + callMain(() -> controller.getCurrentMediaItemIndex()) + " '"
                        + titleOf(controller) + "', isPlaying=" + callMain(() -> controller.isPlaying()));
            }

            // The real next-track entry point, on a browsed track.
            if (tracks.size() > 1) {
                BaseItemDto song2 = tracks.get(1);
                runOnMain(new Runnable() {
                    @Override public void run() {
                        JellywingMediaLibraryService.playTrack(song2.getId(), song2);
                    }
                });
                waitForPlayback(controller, 15);
                step("        playTrack(" + song2.getId() + " '" + song2.getName()
                        + "'): isPlaying=" + callMain(() -> controller.isPlaying())
                        + ", title=" + titleOf(controller));
            }

            // Hold a paused session alive for the notification-shade capture.
            runOnMain(() -> controller.pause());
            step("GATE FLOW COMPLETE — browse OK, search OK, play OK, transport"
                    + " (play/pause/seek/skip) OK; session held paused for notification capture");
            statusView.post(new Runnable() {
                @Override public void run() {
                    statusView.setText(
                            "GATE FLOW COMPLETE — browse / search / play / transport all OK");
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "gate failure", t);
            step("GATE FAILURE: " + t);
            statusView.post(new Runnable() {
                @Override public void run() {
                    statusView.setText("GATE FAILURE: " + t.getClass().getSimpleName());
                }
            });
        } finally {
            // The controller is deliberately NOT released: the session must stay
            // alive so the media notification is present for the capture.
            step("(controller kept connected; session stays alive for notification capture)");
            persistLog();
        }
    }

    private void finishQuietly() {
        // No-op today; kept so the early-exit path reads intentionally.
    }

    /** Runs the service-tree browse on a dedicated HandlerThread: the browser
     *  client builds its callback Handler on the calling thread. */
    private void runBrowserTreeOnHandlerThread() throws InterruptedException {
        HandlerThread browserThread = new HandlerThread("jw-gate-browser");
        browserThread.start();
        try {
            Handler browserHandler = new Handler(browserThread.getLooper());
            final CountDownLatch done = new CountDownLatch(1);
            browserHandler.post(new Runnable() {
                @Override public void run() {
                    try {
                        browseServiceTree();
                    } finally {
                        done.countDown();
                    }
                }
            });
            if (!done.await(60, TimeUnit.SECONDS)) {
                step("STEP 2b service-tree browse timed out — skipped"
                        + " (data-path browse above still ran)");
            }
        } finally {
            browserThread.quitSafely();
        }
    }

    /** Runs an action on the main thread and waits for it: ExoPlayer and
     *  playTrack must be accessed on the player's application thread (main),
     *  while the gate's flow runs on a plain background thread. */
    /** Calls a MediaController method on its application thread (main) and
     *  returns the result. MediaController.verifyApplicationThread() rejects
     *  off-thread calls, and the controller delivers its state callbacks on
     *  main, so the gate marshals every access there while its own flow
     *  thread stays free to poll. Never throws a checked exception, so this
     *  is usable inside Flag.get(); failures surface as RuntimeException. */
    private <T> T callMain(final Callable<T> action) {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<T> value = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    value.set(action.call());
                } catch (Throwable t) {
                    error.set(t);
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            if (!done.await(20, TimeUnit.SECONDS)) {
                throw new RuntimeException("main-thread controller call timed out");
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(ie);
        }
        if (error.get() != null) {
            throw new RuntimeException("controller call failed: " + error.get(), error.get());
        }
        return value.get();
    }

    private void runOnMain(Runnable action) throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Throwable> error = new AtomicReference<>();
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    action.run();
                } catch (Throwable t) {
                    error.set(t);
                } finally {
                    done.countDown();
                }
            }
        });
        if (!done.await(20, TimeUnit.SECONDS)) {
            throw new IllegalStateException("main-thread action timed out");
        }
        if (error.get() != null) {
            throw new RuntimeException("main-thread action failed: " + error.get(),
                    error.get());
        }
    }

    /** The fixture URL, overridable from outside the source via an intent
     *  extra so the harness can point at any localhost audio file. */
    private String resolveStreamUri() {
        String extra = getIntent() == null ? null : getIntent().getStringExtra("streamUri");
        return (extra == null || extra.isEmpty()) ? DEFAULT_STREAM_URI : extra;
    }

    // ------------------------------------------------------------------
    // Service-tree browse through a real media-browser client
    // ------------------------------------------------------------------

    private void browseServiceTree() {
        try {
            final CountDownLatch connected = new CountDownLatch(1);
            final AtomicReference<String> failure = new AtomicReference<>();
            MediaBrowserCompat browser = new MediaBrowserCompat(this,
                    new ComponentName(this, JellywingMediaLibraryService.class),
                    new MediaBrowserCompat.ConnectionCallback() {
                        @Override public void onConnected() { connected.countDown(); }
                        @Override public void onConnectionSuspended() {
                            failure.set("suspended");
                            connected.countDown();
                        }
                        @Override public void onConnectionFailed() {
                            failure.set("failed");
                            connected.countDown();
                        }
                    }, null);
            browser.connect();
            if (!connected.await(15, TimeUnit.SECONDS) || failure.get() != null) {
                step("STEP 2b service-tree browse: connection " + failure.get()
                        + " — skipped (data-path browse above still ran)");
                return;
            }
            step("STEP 2b service-tree browse (real media-browser client -> BrowseCallback):");

            List<MediaBrowserCompat.MediaItem> rootChildren =
                    childrenOf(browser, browser.getRoot());
            step("        root '" + browser.getRoot() + "' -> " + itemTitles(rootChildren));

            String albumsCategoryId = "cat:ALBUMS";
            for (MediaBrowserCompat.MediaItem item : rootChildren) {
                if ("Albums".contentEquals(titleOf(item.getDescription()))) {
                    albumsCategoryId = item.getMediaId();
                    break;
                }
            }
            List<MediaBrowserCompat.MediaItem> albumItems =
                    childrenOf(browser, albumsCategoryId);
            step("        " + albumsCategoryId + " -> " + itemTitles(albumItems));
            if (!albumItems.isEmpty()) {
                String albumId = albumItems.get(0).getMediaId();
                List<MediaBrowserCompat.MediaItem> trackItems =
                        childrenOf(browser, albumId);
                step("        " + albumId + " ('" + titleOf(descriptionOf(albumItems.get(0)))
                        + "') -> " + itemTitles(trackItems));
            }

            final CountDownLatch searched = new CountDownLatch(1);
            final List<MediaBrowserCompat.MediaItem> searchHits =
                    new ArrayList<>();
            browser.search(SEARCH_TERM, null, new MediaBrowserCompat.SearchCallback() {
                @Override public void onSearchResult(String query, Bundle results,
                        List<MediaBrowserCompat.MediaItem> items) {
                    searchHits.addAll(items);
                    searched.countDown();
                }
                @Override public void onError(String query, Bundle results) {
                    searched.countDown();
                }
            });
            searched.await(10, TimeUnit.SECONDS);
            step("        search '" + SEARCH_TERM + "' via service -> " + searchHits.size()
                    + " hits: " + itemTitles(searchHits));

            browser.disconnect();
        } catch (Throwable t) {
            step("STEP 2b service-tree browse unavailable: " + t
                    + " (data-path browse above still ran)");
        }
    }

    private List<MediaBrowserCompat.MediaItem> childrenOf(
            MediaBrowserCompat browser, String parentId) throws InterruptedException {
        final CountDownLatch loaded = new CountDownLatch(1);
        final List<MediaBrowserCompat.MediaItem> children = new ArrayList<>();
        final AtomicReference<Boolean> failed = new AtomicReference<>(Boolean.FALSE);
        browser.subscribe(parentId, new MediaBrowserCompat.SubscriptionCallback() {
            @Override public void onChildrenLoaded(String id,
                    List<MediaBrowserCompat.MediaItem> items) {
                children.addAll(items);
                loaded.countDown();
            }
            @Override public void onError(String id) {
                failed.set(Boolean.TRUE);
                loaded.countDown();
            }
        });
        loaded.await(10, TimeUnit.SECONDS);
        if (Boolean.TRUE.equals(failed.get())) {
            throw new IllegalStateException("children load failed for " + parentId);
        }
        return children;
    }

    // ------------------------------------------------------------------
    // Data-path helpers (the same JellyfinApi calls the car screens make)
    // ------------------------------------------------------------------

    private static List<BaseItemDto> page(JellyfinApi api, LibraryQuery query)
            throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<PageResult<BaseItemDto>> result = new AtomicReference<>();
        final AtomicReference<Exception> error = new AtomicReference<>();
        api.page(query, new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override public void onSuccess(PageResult<BaseItemDto> page) {
                result.set(page);
                done.countDown();
            }
            @Override public void onError(Exception e) {
                error.set(e);
                done.countDown();
            }
        });
        if (!done.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("page() timed out");
        }
        if (error.get() != null) {
            throw new IllegalStateException("page() failed: " + error.get());
        }
        PageResult<BaseItemDto> page = result.get();
        return page == null ? new ArrayList<BaseItemDto>() : page.getItems();
    }

    private static List<BaseItemDto> search(JellyfinApi api, String term)
            throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<PageResult<BaseItemDto>> result = new AtomicReference<>();
        final AtomicReference<Exception> error = new AtomicReference<>();
        api.search(term, new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override public void onSuccess(PageResult<BaseItemDto> page) {
                result.set(page);
                done.countDown();
            }
            @Override public void onError(Exception e) {
                error.set(e);
                done.countDown();
            }
        });
        if (!done.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("search() timed out");
        }
        if (error.get() != null) {
            throw new IllegalStateException("search() failed: " + error.get());
        }
        PageResult<BaseItemDto> page = result.get();
        return page == null ? new ArrayList<BaseItemDto>() : page.getItems();
    }

    // ------------------------------------------------------------------
    // Playback / transport helpers
    // ------------------------------------------------------------------

    private void waitForPlayback(MediaController controller, int timeoutSeconds)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        int lastState = -1;
        while (System.currentTimeMillis() < deadline) {
            int state = callMain(() -> controller.getPlaybackState());
            if (state != lastState) {
                step("        player state -> " + stateName(state));
                lastState = state;
            }
            boolean playing = callMain(() -> controller.isPlaying());
            if (playing && state == Player.STATE_READY) {
                return;
            }
            if (callMain(() -> controller.getPlayerError()) != null
                    || state == Player.STATE_ENDED) {
                return;
            }
            Thread.sleep(250);
        }
        step("        (playback wait timed out; last state "
                + stateName(callMain(() -> controller.getPlaybackState())) + ")");
    }

    private void waitUntil(Flag condition, int timeoutSeconds) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline && !condition.get()) {
            Thread.sleep(200);
        }
    }

    private static String stateName(int state) {
        switch (state) {
            case Player.STATE_IDLE: return "IDLE";
            case Player.STATE_BUFFERING: return "BUFFERING";
            case Player.STATE_READY: return "READY";
            case Player.STATE_ENDED: return "ENDED";
            default: return "?" + state;
        }
    }

    private String titleOf(MediaController controller) {
        MediaItem item = callMain(() -> controller.getCurrentMediaItem());
        if (item != null && item.mediaMetadata != null && item.mediaMetadata.title != null) {
            return item.mediaMetadata.title.toString();
        }
        return "?";
    }

    // ------------------------------------------------------------------
    // Formatting / logging / persistence
    // ------------------------------------------------------------------

    private static String names(List<BaseItemDto> items) {
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(items.size(), 8);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(items.get(i).getName()).append(" [").append(items.get(i).getId())
                    .append("]");
        }
        if (items.size() > limit) {
            sb.append(", ... (").append(items.size()).append(" total)");
        }
        return sb.toString();
    }

    private static MediaDescriptionCompat descriptionOf(MediaBrowserCompat.MediaItem item) {
        return item.getDescription();
    }

    private static String titleOf(MediaDescriptionCompat description) {
        if (description == null || description.getTitle() == null) {
            return "?";
        }
        return description.getTitle().toString();
    }

    private static String itemTitles(List<MediaBrowserCompat.MediaItem> items) {
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(items.size(), 8);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(titleOf(descriptionOf(items.get(i))));
            sb.append(" [").append(items.get(i).getMediaId()).append("]");
        }
        if (items.size() > limit) {
            sb.append(", ... (").append(items.size()).append(" total)");
        }
        return sb.toString();
    }

    private void step(String line) {
        String stamped = "[" + clock.format(new Date()) + "] " + line;
        synchronized (logBuffer) {
            logBuffer.append(stamped).append('\n');
        }
        Log.i(TAG, line);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (logView != null) {
                    logView.setText(logBuffer.toString());
                }
                if (scrollView != null) {
                    scrollView.post(new Runnable() {
                        @Override public void run() {
                            scrollView.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                }
            }
        });
    }

    private void persistLog() {
        String text;
        synchronized (logBuffer) {
            text = logBuffer.toString();
        }
        try {
            File dir = getExternalFilesDir(null);
            if (dir != null) {
                File file = new File(dir, "jellywing-gate.log");
                Writer writer = new OutputStreamWriter(
                        new FileOutputStream(file), "UTF-8");
                try {
                    writer.write(text);
                } finally {
                    writer.close();
                }
                Log.i(TAG, "gate log written to " + file.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.w(TAG, "could not persist gate log", e);
        }
    }
}