/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto;

import android.os.Build;

import androidx.media3.common.C;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;

import org.jellyfin.apiclient.interaction.ApiClient;
import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.BaseItemType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import club.thatpetbff.gramophone.auto.auth.Credentials;
import club.thatpetbff.gramophone.auto.auth.StubApiSelector;
import club.thatpetbff.gramophone.auto.data.InMemoryJellyfinApi;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryNode;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;
import club.thatpetbff.gramophone.auto.playback.PlaybackReporter;
import club.thatpetbff.gramophone.auto.playback.QueueSnapshot;
import club.thatpetbff.gramophone.auto.playback.RepeatControl;
import club.thatpetbff.gramophone.auto.playback.ShuffleControl;
import club.thatpetbff.gramophone.auto.playback.StreamUrlFactory;

/**
 * Media3 library service (ADJ-5): owns the ONE :auto {@link ExoPlayer} and the
 * {@link MediaLibrarySession} the car host browses. Transport commands
 * (play/pause/skip/seek) belong to ExoPlayer + the car host — the session
 * Callback exposes the browsable catalog tree only (media3 1.10.1 has no
 * shuffle/repeat/custom-command hooks on MediaLibrarySession.Callback).
 *
 * <p>Audio attributes mirror :app LocalPlayer conventions (USAGE_MEDIA /
 * CONTENT_TYPE_MUSIC with handleAudioFocus=true); this is a separate player
 * from the phone app, so focus is requested/released the standard way and
 * never fought over.
 */
@UnstableApi
public class JellywingMediaLibraryService extends MediaLibraryService {

    /** The live session, for the static playback entry point and the gate. */
    private static volatile MediaLibrarySession sSession;

    /** The live player, for the static playback entry point and the gate. */
    private static volatile ExoPlayer sPlayer;

    /** The live service instance, so the static playback entry point can reach
     *  per-instance state (the emitted-items cache and the reporter). */
    private static volatile JellywingMediaLibraryService sInstance;

    /** Queue entries tracked by the playback entry points, in playback order. */
    private static volatile List<QueueSnapshot.Entry> sQueueEntries = Collections.emptyList();

    /** Index into {@link #sQueueEntries} of the current item, or -1 when idle. */
    private static volatile int sQueueCurrentIndex = -1;

    /** Synthetic mediaId of the library root node. */
    static final String ROOT_MEDIA_ID = "root";

    /** Prefix of synthetic category mediaIds; suffix is LibraryQuery.Kind.name(). */
    static final String CATEGORY_MEDIA_ID_PREFIX = "cat:";

    /** Fallback page size when the host does not specify one. */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Descriptive Jellyfin client name carried in playback auth headers. */
    private static final String CLIENT_NAME = "Jellywing Auto";

    /** Root-level category nodes, mirroring the phone app's catalog tiles. */
    private static final LibraryQuery.Kind[] CATEGORY_KINDS = {
            LibraryQuery.Kind.ALBUMS,
            LibraryQuery.Kind.ARTISTS,
            LibraryQuery.Kind.GENRES,
            LibraryQuery.Kind.PLAYLISTS,
            LibraryQuery.Kind.SONGS,
            LibraryQuery.Kind.FAVORITES,
    };

    private ExoPlayer player;

    /**
     * The one session this service hands out, built on the first bind and
     * shared by every controller (the official media3 pattern). media3
     * registers session ids in a static map and rejects a second session
     * carrying the same default id, so the session must be built exactly
     * once per service instance.
     */
    private MediaLibrarySession session;

    /**
     * Kind+scope needed to expand a real item's children, keyed by the Jellyfin
     * item id. Real items keep their raw Jellyfin id as mediaId (the playback
     * entry point takes that id), so the expansion kind cannot be derived from
     * the id alone and is indexed here for the session's lifetime.
     */
    private final Map<String, LibraryNode> browseNodes = new ConcurrentHashMap<>();

    /** MediaItems already emitted to the host, for onGetItem lookups. */
    private final Map<String, MediaItem> emittedItems = new ConcurrentHashMap<>();

    /**
     * Server-side playback reporting; null in stub mode and when signed out, so
     * those runs never attempt network reporting. Guarded at every call site.
     */
    private PlaybackReporter reporter;

    /** Jellyfin item id of the loaded track, for progress/stop reports. */
    private volatile String currentItemId;

    /** Turns player events into Jellyfin server playback reports. */
    private final Player.Listener playbackListener = new Player.Listener() {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            reportProgress(isPlaying);
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (playbackState == Player.STATE_ENDED) {
                reportStop();
            } else {
                reportProgress(player != null && player.isPlaying());
            }
        }

        @Override
        public void onMediaItemTransition(MediaItem item, int reason) {
            currentItemId = item != null ? item.mediaId : null;
            if (item != null && item.mediaId != null) {
                List<QueueSnapshot.Entry> entries = sQueueEntries;
                for (int i = 0; i < entries.size(); i++) {
                    if (item.mediaId.equals(entries.get(i).getId())) {
                        sQueueCurrentIndex = i;
                        break;
                    }
                }
            }
        }
    };

    private final MediaLibrarySession.Callback callback = new BrowseCallback();

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        player = new ExoPlayer.Builder(this)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        // AUDIO_CONTENT_TYPE_MUSIC: media3 1.10.1 deprecated the
                        // unprefixed C.CONTENT_TYPE_MUSIC (same value, int 2).
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(), true)
                .build();
        player.addListener(playbackListener);
        reporter = makeReporter();
        sPlayer = player;
        RepeatControl.applyTo(player);
        ShuffleControl.applyTo(player);
    }

    @Override
    public void onDestroy() {
        if (player != null) {
            player.removeListener(playbackListener);
            player.release();
            player = null;
        }
        reporter = null;
        currentItemId = null;
        sQueueEntries = Collections.emptyList();
        sQueueCurrentIndex = -1;
        sInstance = null;
        sPlayer = null;
        session = null;
        sSession = null;
        super.onDestroy();
    }

    @Override
    public synchronized MediaLibrarySession onGetSession(
            MediaSession.ControllerInfo controllerInfo) {
        if (session == null) {
            session = new MediaLibrarySession.Builder(this, player, callback).build();
            sSession = session;
        }
        return session;
    }

    /** The current media library session, or null before onCreate/onGetSession. */
    public static MediaLibrarySession getSession() {
        return sSession;
    }

    /** The current player, or null before onCreate / after onDestroy. */
    public static ExoPlayer getPlayer() {
        return sPlayer;
    }

    /**
     * The static playback entry point (ADJ-5): load and start the track whose
     * Jellyfin item id is given. A tapped track row calls this; it reuses the
     * browsed {@link MediaItem}'s metadata, swaps in a playable URI, and drives
     * the one :auto {@link ExoPlayer}.
     *
     * <p>Stub mode ({@code jellywing.auto.stub=true}) has no server, so it uses
     * {@link InMemoryJellyfinApi}'s synthetic URI purely to exercise the player's
     * state and transport. Live mode builds the authenticated universal stream
     * URL and carries the Jellyfin auth headers on its own {@code HttpDataSource}
     * (ExoPlayer bypasses Volley's auth, so the stream request needs them itself).
     *
     * <p>Never throws: a null/blank id, a missing player, or an unreachable host
     * degrades to a no-op or the synthetic URI.
     */
    public static void playTrack(String jellyfinItemId) {
        playTrack(jellyfinItemId, null);
    }

    /**
     * Overload carrying the tapped catalog item, so the played MediaItem gets
     * full metadata (title / artist / album / duration / track number) even when
     * the item was never emitted through the browse tree. That is the normal
     * case for car-screen taps: those screens browse through {@link JellyfinApi}
     * (the data path), not the media session's {@code BrowseCallback}, so the
     * emitted-items cache is usually empty for a freshly tapped track. Passing
     * the item the screen already holds fills the metadata gap; {@code null}
     * keeps the old cache-only behaviour.
     *
     * @param item the catalog item being played, or null to rely on the
     *             emitted-items cache alone.
     */
    public static void playTrack(String jellyfinItemId, BaseItemDto item) {
        ExoPlayer player = sPlayer;
        JellywingMediaLibraryService self = sInstance;
        if (player == null || self == null
                || jellyfinItemId == null || jellyfinItemId.isEmpty()) {
            return;
        }

        BuiltMediaItem built = buildMediaItem(self, jellyfinItemId, item);
        if (built.carryHeaders) {
            // ExoPlayer fetches the stream through its own DataSource, bypassing
            // Volley's auth, so the auth headers must ride on the HttpDataSource.
            player.setMediaSource(new DefaultMediaSourceFactory(
                    new DefaultHttpDataSource.Factory().setDefaultRequestProperties(built.headers))
                    .createMediaSource(built.mediaItem));
        } else {
            player.setMediaItem(built.mediaItem);
        }
        player.prepare();
        player.play();

        sQueueEntries = Collections.singletonList(new QueueSnapshot.Entry(
                jellyfinItemId,
                item != null && item.getName() != null ? item.getName() : jellyfinItemId));
        sQueueCurrentIndex = 0;
        self.currentItemId = jellyfinItemId;
        if (self.reporter != null) {
            self.reporter.onTrackStarted(jellyfinItemId);
        }
    }

    /**
     * Multi-item playback entry point: loads {@code items} as one queue and
     * starts playing from the first playable item, in list order, with
     * shuffle mode set to {@code shuffle}. Used for shuffle-all / shuffle-
     * favorites pages and for play-from-tapped-track queues.
     *
     * <p>Never throws on bad input: a null/empty list, a missing player, or
     * items with no usable id are a no-op (and leave the shuffle intent and
     * the current queue untouched when nothing playable remains).
     */
    public static void playTracks(List<BaseItemDto> items, boolean shuffle) {
        ExoPlayer player = sPlayer;
        JellywingMediaLibraryService self = sInstance;
        if (player == null || self == null || items == null || items.isEmpty()) {
            return;
        }

        List<MediaItem> mediaItems = new ArrayList<>(items.size());
        List<QueueSnapshot.Entry> queueEntries = new ArrayList<>(items.size());
        String firstId = null;
        for (BaseItemDto item : items) {
            if (item == null || item.getId() == null || item.getId().isEmpty()) {
                continue;
            }
            mediaItems.add(buildMediaItem(self, item.getId(), item).mediaItem);
            queueEntries.add(new QueueSnapshot.Entry(
                    item.getId(),
                    item.getName() != null ? item.getName() : item.getId()));
            if (firstId == null) {
                firstId = item.getId();
            }
        }
        if (mediaItems.isEmpty()) {
            return;
        }

        player.setMediaItems(mediaItems);
        sQueueEntries = queueEntries;
        sQueueCurrentIndex = 0;
        // Silent: apply setShuffleModeEnabled after setMediaItems (which may
        // reset it) without firing ShuffleControl listeners mid-click.
        ShuffleControl.setEnabled(shuffle, true);
        player.prepare();
        player.play();

        self.currentItemId = firstId;
        if (self.reporter != null) {
            self.reporter.onTrackStarted(firstId);
        }
    }

    /**
     * Immutable snapshot of the tracked queue, without touching the player.
     * Empty when no queue has been loaded; each entry's title comes from
     * the item's name, falling back to its id.
     */
    public static QueueSnapshot queueSnapshot() {
        return new QueueSnapshot(sQueueEntries, sQueueCurrentIndex, ShuffleControl.isEnabled());
    }

    /** Seeks to queue position {@code index} and plays. No-op on no player or out of range. */
    public static void seekToQueueIndex(int index) {
        ExoPlayer player = sPlayer;
        if (player == null || index < 0 || index >= sQueueEntries.size()) {
            return;
        }
        player.seekTo(index, 0);
        player.play();
        sQueueCurrentIndex = index;
    }

    /** A built {@link MediaItem} plus the stream auth headers it may need. */
    private static final class BuiltMediaItem {
        final MediaItem mediaItem;
        final Map<String, String> headers;
        final boolean carryHeaders;

        BuiltMediaItem(MediaItem mediaItem, Map<String, String> headers, boolean carryHeaders) {
            this.mediaItem = mediaItem;
            this.headers = headers;
            this.carryHeaders = carryHeaders;
        }
    }

    /**
     * Builds the playable {@link MediaItem} for one Jellyfin item, reusing
     * the emitted-items cache / item metadata and the stub-vs-live URI and
     * header logic shared by {@link #playTrack(String, BaseItemDto)} and
     * {@link #playTracks(List, boolean)}. Callers guard null/empty ids.
     * The multi-item path loads via {@code setMediaItems}, so it uses the
     * built items' URIs only; the single-item path still carries
     * {@code headers} on its own {@code HttpDataSource} when present.
     */
    private static BuiltMediaItem buildMediaItem(
            JellywingMediaLibraryService self, String jellyfinItemId, BaseItemDto item) {
        MediaItem emitted = self.emittedItems.get(jellyfinItemId);
        String uri;
        Map<String, String> headers = Collections.emptyMap();
        boolean carryHeaders = false;

        if (StubApiSelector.isStubMode()) {
            // No server in stub mode: synthetic URI, no auth headers.
            uri = InMemoryJellyfinApi.streamUriFor(jellyfinItemId);
        } else {
            try {
                ApiClient apiClient = Credentials.requireApiClient();
                String accessToken = apiClient.getAccessToken();
                String deviceId = apiClient.getDeviceId();
                uri = StreamUrlFactory.buildStreamUrl(Credentials.serverUrl(),
                        jellyfinItemId, Credentials.userId(), deviceId, accessToken);
                headers = StreamUrlFactory.buildHeaders(
                        CLIENT_NAME, Build.MODEL, deviceId, versionName(self), accessToken);
                carryHeaders = !headers.isEmpty();
            } catch (IllegalStateException e) {
                // Host present but not signed in / prefs unreadable: fall back to
                // the synthetic URI so the player still gets an item, never crash.
                uri = InMemoryJellyfinApi.streamUriFor(jellyfinItemId);
            }
        }

        MediaItem.Builder base;
        if (emitted != null) {
            base = emitted.buildUpon();
        } else {
            base = new MediaItem.Builder();
            MediaMetadata metadata = ItemMapper.toMediaMetadata(item);
            if (metadata != null) {
                base.setMediaMetadata(metadata);
            }
        }
        MediaItem mediaItem = base
                .setMediaId(jellyfinItemId)
                .setUri(uri)
                .build();
        return new BuiltMediaItem(mediaItem, headers, carryHeaders);
    }

    /**
     * The live server reporter, or null in stub mode / when signed out so those
     * runs never attempt network reporting (every call site null-guards it).
     */
    private PlaybackReporter makeReporter() {
        if (StubApiSelector.isStubMode()) {
            return null;
        }
        try {
            return new PlaybackReporter(
                    new PlaybackReporter.ApiClientReporter(Credentials.requireApiClient()));
        } catch (IllegalStateException e) {
            return null;
        }
    }

    private void reportProgress(boolean playing) {
        PlaybackReporter r = reporter;
        if (r != null && player != null && currentItemId != null) {
            r.onProgress(currentItemId, player.getContentPosition(), playing);
        }
    }

    private void reportStop() {
        PlaybackReporter r = reporter;
        if (r != null && player != null && currentItemId != null) {
            r.onTrackStopped(currentItemId, player.getContentPosition());
        }
    }

    private static String versionName(android.content.Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Browse-tree callback: Jellyfin catalog pages become media3 MediaItems.
     * Root -> fixed categories -> catalog kinds -> drill-down scopes (album
     * tracks / artist albums / playlist items). Real items carry their Jellyfin
     * id as mediaId so {@link #playTrack(String)} can play them.
     */
    private final class BrowseCallback implements MediaLibrarySession.Callback {

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(
                MediaLibrarySession session, MediaSession.ControllerInfo controllerInfo,
                MediaLibraryService.LibraryParams params) {
            SettableFuture<LibraryResult<MediaItem>> future =
                    SettableFuture.create();
            future.set(LibraryResult.ofItem(rootItem(), params));
            return future;
        }

        @Override
        public ListenableFuture<LibraryResult<MediaItem>> onGetItem(
                MediaLibrarySession session, MediaSession.ControllerInfo controllerInfo,
                String mediaId) {
            SettableFuture<LibraryResult<MediaItem>> future =
                    SettableFuture.create();
            MediaItem item = null;
            if (mediaId != null) {
                if (ROOT_MEDIA_ID.equals(mediaId)) {
                    item = rootItem();
                } else if (mediaId.startsWith(CATEGORY_MEDIA_ID_PREFIX)) {
                    item = categoryItem(mediaId);
                } else {
                    item = emittedItems.get(mediaId);
                }
            }
            if (item == null) {
                future.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_UNKNOWN));
            } else {
                future.set(LibraryResult.ofItem(item, null));
            }
            return future;
        }

        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(
                MediaLibrarySession session, MediaSession.ControllerInfo controllerInfo,
                String parentId, int page, int size, MediaLibraryService.LibraryParams params) {
            SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future =
                    SettableFuture.create();
            try {
                if (ROOT_MEDIA_ID.equals(parentId)) {
                    List<MediaItem> categories = new ArrayList<>(CATEGORY_KINDS.length);
                    for (LibraryQuery.Kind kind : CATEGORY_KINDS) {
                        categories.add(categoryItem(kind));
                    }
                    future.set(LibraryResult.ofItemList(categories, params));
                    return future;
                }
                if (parentId != null && parentId.startsWith(CATEGORY_MEDIA_ID_PREFIX)) {
                    LibraryQuery.Kind kind = LibraryQuery.Kind.valueOf(
                            parentId.substring(CATEGORY_MEDIA_ID_PREFIX.length()));
                    pageInto(future, new LibraryQuery(kind, null, null, page, pageSize(size),
                            LibraryQuery.Sort.NAME), params);
                    return future;
                }
                LibraryNode node = parentId == null ? null : browseNodes.get(parentId);
                if (node == null) {
                    future.set(LibraryResult.ofItemList(Collections.emptyList(), params));
                    return future;
                }
                pageInto(future, new LibraryQuery(node.getKind(), parentId, null, page,
                        pageSize(size), LibraryQuery.Sort.NAME), params);
            } catch (Exception e) {
                future.setException(e);
            }
            return future;
        }

        @Override
        public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(
                MediaLibrarySession session, MediaSession.ControllerInfo controllerInfo,
                String query, int page, int size, MediaLibraryService.LibraryParams params) {
            SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future =
                    SettableFuture.create();
            try {
                StubApiSelector.select().search(query == null ? "" : query,
                        new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                            @Override
                            public void onSuccess(PageResult<BaseItemDto> result) {
                                future.set(LibraryResult.ofItemList(
                                        mapItems(result.getItems()), params));
                            }

                            @Override
                            public void onError(Exception error) {
                                future.setException(error);
                            }
                        });
            } catch (Exception e) {
                future.setException(e);
            }
            return future;
        }
    }

    /** One catalog page through the selected JellyfinApi into a children result. */
    private void pageInto(
            SettableFuture<LibraryResult<ImmutableList<MediaItem>>> future,
            LibraryQuery query, MediaLibraryService.LibraryParams params) {
        StubApiSelector.select().page(query, new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> result) {
                future.set(LibraryResult.ofItemList(mapItems(result.getItems()), params));
            }

            @Override
            public void onError(Exception error) {
                future.setException(error);
            }
        });
    }

    private List<MediaItem> mapItems(List<BaseItemDto> items) {
        List<MediaItem> mapped = new ArrayList<>(items.size());
        for (BaseItemDto item : items) {
            mapped.add(toMediaItem(item));
        }
        return mapped;
    }

    /**
     * Maps a catalog item; real items keep their Jellyfin id as mediaId and,
     * when browsable, are indexed for child expansion.
     */
    private MediaItem toMediaItem(BaseItemDto item) {
        MediaItem mediaItem = new MediaItem.Builder()
                .setMediaId(item.getId())
                .setMediaMetadata(ItemMapper.toMediaMetadata(item))
                .build();
        if (item.getId() != null) {
            emittedItems.put(item.getId(), mediaItem);
            LibraryQuery.Kind scopeKind = scopeKindFor(item.getBaseItemType());
            if (scopeKind != null) {
                browseNodes.put(item.getId(), new LibraryNode(scopeKind, item.getId(), null,
                        LibraryQuery.Sort.NAME));
            }
        }
        return mediaItem;
    }

    /** Scope kind needed to expand {@code type} into children; null = leaf. */
    private static LibraryQuery.Kind scopeKindFor(BaseItemType type) {
        if (type == null) {
            return null;
        }
        switch (type) {
            case MusicAlbum:
                return LibraryQuery.Kind.ALBUM_TRACKS;
            case MusicArtist:
                return LibraryQuery.Kind.ARTIST_ALBUMS;
            case Playlist:
                return LibraryQuery.Kind.PLAYLIST_ITEMS;
            default:
                return null;
        }
    }

    private static MediaItem rootItem() {
        return new MediaItem.Builder()
                .setMediaId(ROOT_MEDIA_ID)
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle("Jellywing")
                        .setIsBrowsable(true)
                        .build())
                .build();
    }

    private static MediaItem categoryItem(LibraryQuery.Kind kind) {
        return new MediaItem.Builder()
                .setMediaId(CATEGORY_MEDIA_ID_PREFIX + kind.name())
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(categoryTitle(kind))
                        .setIsBrowsable(true)
                        .build())
                .build();
    }

    /** Category item for a "cat:<KIND>" mediaId, or null when malformed. */
    private static MediaItem categoryItem(String mediaId) {
        try {
            return categoryItem(LibraryQuery.Kind.valueOf(
                    mediaId.substring(CATEGORY_MEDIA_ID_PREFIX.length())));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String categoryTitle(LibraryQuery.Kind kind) {
        switch (kind) {
            case ALBUMS:
                return "Albums";
            case ARTISTS:
                return "Artists";
            case GENRES:
                return "Genres";
            case PLAYLISTS:
                return "Playlists";
            case SONGS:
                return "Songs";
            case FAVORITES:
                return "Favorites";
            default:
                return kind.name();
        }
    }

    private static int pageSize(int size) {
        return size <= 0 ? DEFAULT_PAGE_SIZE : size;
    }
}