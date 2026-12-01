package club.thatpetbff.gramophone.util;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import club.thatpetbff.gramophone.App;
import club.thatpetbff.gramophone.R;
import club.thatpetbff.gramophone.model.Album;
import club.thatpetbff.gramophone.model.Artist;
import club.thatpetbff.gramophone.model.Codec;
import club.thatpetbff.gramophone.model.Genre;
import club.thatpetbff.gramophone.model.Song;
import club.thatpetbff.gramophone.service.MusicService;

import org.jellyfin.apiclient.interaction.ApiClient;
import org.jellyfin.apiclient.interaction.Response;
import org.jellyfin.apiclient.model.dto.UserItemDataDto;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public class MusicUtil {
    public static String getTranscodeUri(Song song) {
        PreferenceUtil preferenceUtil = PreferenceUtil.getInstance(App.getInstance());

        // Ensure the in-memory client carries the saved token before building
        // the URL: right after a process restart it is unauthenticated until
        // LoginService's async chain finishes, and a URL built without ?ApiKey=
        // gets 401'd by Jellyfin 12 (local DB restore, no network I/O).
        App.ensureAuthenticatedApiClient();

        StringBuilder builder = new StringBuilder(256);
        ApiClient apiClient = App.getApiClient();

        builder.append(apiClient.getApiUrl());
        builder.append("/Audio/");
        builder.append(song.id);
        builder.append("/universal");
        builder.append("?UserId=").append(apiClient.getCurrentUserId());
        builder.append("&PlaySessionId=").append(song.id.hashCode());
        builder.append("&DeviceId=").append(apiClient.getDeviceId());

        // web client maximum is 12444445 and 320kbps is 320000
        builder.append("&MaxStreamingBitrate=").append(preferenceUtil.getMaximumBitrate());

        List<Codec> codecs = preferenceUtil.getDirectPlayCodecs();
        // Jellyfin /Audio/universal expects Container as comma-separated container
        // names (e.g. "mp3,flac,m4a"). Codec.value is "container|codec" for UI
        // display and must not be sent; pipes yield HTTP 400 on Jellyfin 12.
        String containers = codecs.stream()
                .map(codec -> codec.container.toLowerCase(Locale.ROOT))
                .distinct()
                .collect(Collectors.joining(","));

        if (!containers.isEmpty()) {
            builder.append("&Container=").append(containers);
        }

        builder.append("&TranscodingContainer=ts");
        builder.append("&TranscodingProtocol=hls");

        // preferred codec when transcoding
        // ToDo: Think about removing this. The server doesn't seem to respect it anyways
        builder.append("&AudioCodec=").append(preferenceUtil.getTranscodeCodec());
        // Jellyfin 12 disables legacy auth by default; only ApiKey (capital A/K)
        // and Authorization: MediaBrowser Token="..." work. Omit the query when
        // logged out instead of sending a literal null token.
        String token = apiClient.getAccessToken();
        if (token != null && !token.isEmpty()) {
            builder.append("&ApiKey=").append(token);
        }

        Log.i(MusicUtil.class.getName(), "playing audio: " + song.title);
        return builder.toString();
    }

    public static String getDownloadUri(Song song) {
        StringBuilder builder = new StringBuilder(256);

        builder.append(App.getApiClient().getApiUrl());
        builder.append("/Items/");
        builder.append(song.id);
        builder.append("/Download");

        // Jellyfin 12: ApiKey with capital A/K; lowercase variant is legacy and 401s.
        // Omit when logged out instead of sending a literal null token.
        String token = App.getApiClient().getAccessToken();
        if (token != null && !token.isEmpty()) {
            builder.append("?ApiKey=").append(token);
        }

        return builder.toString();
    }

    public static String getFileUri(Song song) {
        File root = new File(PreferenceUtil.getInstance(App.getInstance()).getLocationDownload(), "music");

        String path = "/" + ascii(song.artistName) + "/" + ascii(song.albumName);
        String name = "/" + song.discNumber + "." + song.trackNumber + " - " + ascii(song.title) + "." + song.container;

        return root + path + name;
    }

    @NonNull
    public static String ascii(String string) {
        return string == null ? "Unknown" : string.replaceAll("[\\x00-\\x1F\\x22\\x2A\\x2F\\x3A\\x3C\\x3E\\x3F\\x5C\\x7C\\x7F]", "");
    }

    @NonNull
    public static Intent createShareSongFileIntent(@NonNull final Song song, Context context) {
        try {
            return new Intent();
        } catch (IllegalArgumentException e) {
            e.printStackTrace();
            Toast.makeText(context, R.string.error_share_file, Toast.LENGTH_SHORT).show();
            return new Intent();
        }
    }

    @NonNull
    public static String getArtistInfoString(@NonNull final Context context, @NonNull final Artist artist) {
        return artist.genres.size() != 0 ? artist.genres.get(0).name : "";
    }

    @NonNull
    public static String getAlbumInfoString(@NonNull final Context context, @NonNull final Album album) {
        return album.artistName;
    }

    @NonNull
    public static String getSongInfoString(@Nullable final Song song) {
        if (song == null) {
            return "";
        }

        return buildInfoString(song.artistName, song.albumName);
    }

    @NonNull
    public static String getSongTitle(@Nullable final Song song) {
        if (song == null) {
            return "Unknown song";
        }

        return song.getDisplayTitle();
    }

    @NonNull
    public static String getGenreInfoString(@NonNull final Context context, @NonNull final Genre genre) {
        int songCount = genre.songCount;
        return MusicUtil.getSongCountString(context, songCount);
    }

    @NonNull
    public static String getPlaylistInfoString(@NonNull final Context context, @NonNull List<Song> songs) {
        final long duration = getTotalDuration(context, songs);

        return MusicUtil.buildInfoString(
            MusicUtil.getSongCountString(context, songs.size()),
            MusicUtil.getReadableDurationString(duration)
        );
    }

    @NonNull
    public static String getSongCountString(@NonNull final Context context, int songCount) {
        final String songString = songCount == 1 ? context.getResources().getString(R.string.song) : context.getResources().getString(R.string.songs);
        return songCount + " " + songString;
    }

    @NonNull
    public static String getAlbumCountString(@NonNull final Context context, int albumCount) {
        final String albumString = albumCount == 1 ? context.getResources().getString(R.string.album) : context.getResources().getString(R.string.albums);
        return albumCount + " " + albumString;
    }

    @NonNull
    public static String getYearString(int year) {
        return year > 0 ? String.valueOf(year) : "-";
    }

    public static long getTotalDuration(@NonNull final Context context, @NonNull List<Song> songs) {
        long duration = 0;
        for (int i = 0; i < songs.size(); i++) {
            duration += songs.get(i).duration;
        }

        return duration;
    }

    public static String getReadableDurationString(long songDurationMillis) {
        long minutes = (songDurationMillis / 1000) / 60;
        long seconds = (songDurationMillis / 1000) % 60;

        if (minutes < 60) {
            return String.format(Locale.getDefault(), "%01d:%02d", minutes, seconds);
        } else {
            long hours = minutes / 60;
            minutes = minutes % 60;
            return String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds);
        }
    }

    @NonNull
    public static String buildInfoString(@Nullable final String one, @Nullable final String two) {
        if (isBlank(one)) {
            return isBlank(two) ? "" : two;
        }

        if (isBlank(two)) {
            return isBlank(one) ? "" : one;
        }

        return one + "  •  " + two;
    }

    private static boolean isBlank(@Nullable final String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * Log tag for everything that can move a favorite, including the playback reports that
     * are held back to protect one. A favorite that "disappears" is otherwise impossible to
     * attribute: the server happily re-persists a stale session snapshot with no trace of
     * the client that caused it.
     */
    public static final String FAVORITE_LOG = "FavoriteFlow";

    public static void toggleFavorite(Song song) {
        setFavorite(song, song == null || !song.favorite);
    }

    /**
     * Set the favorite flag of one song on the server and keep the UI honest about it.
     * <p>
     * Used by the heart button (any direction) and by the external entry points
     * ({@link MusicService#ACTION_FAVORITE} and {@link MusicService#ACTION_TOGGLE_FAVORITE}).
     * The assistant-facing one asks for a state instead of a flip: a phrase repeated by a
     * misheard command or a retry must not un-favorite what the first one just favorited.
     */
    public static void setFavorite(Song song, boolean desired) {
        if (song == null || TextUtils.isEmpty(song.id)) {
            Log.i(FAVORITE_LOG, "ignored: no song");
            return;
        }

        // A fresh process starts with an unauthenticated ApiClient; without this
        // getCurrentUserId() is empty and the update would target /Users//... or
        // throw, leaving the UI toggled while the server never heard anything.
        App.ensureAuthenticatedApiClient();

        final boolean previous = song.favorite;
        if (previous == desired) {
            // Nothing to write. Note that this is the app's own cached state, which can be
            // stale if the server dropped the favorite behind our back; callers that know
            // the server state (the assistant pre-check) simply do not ask in that case.
            Log.i(FAVORITE_LOG, "no write: " + song.id + " already favorite=" + desired
                    + " in app state");
            return;
        }
        song.favorite = desired;

        // While an item is the playing one, every server playback report rewrites its user
        // data row from the session's item instance, which predates this toggle and never
        // refreshes while the session lives. Go silent on that item until a different one
        // becomes current (MusicService enforces this); a later fresh playback rebuilds a
        // session from current database data, so reports become harmless again. Persisted:
        // reopening the app used to fire Sessions/Playing restores that reverted the
        // favorite before the user even reached the tab again.
        Log.i(FAVORITE_LOG, "writing favorite=" + desired + " for " + song.id
                + " and arming report suppression for it");
        MusicService.sSuppressServerReportsForItemId = song.id;
        App.getInstance().getSharedPreferences(MusicService.GUARD_PREFS, Context.MODE_PRIVATE)
                .edit().putString(MusicService.GUARD_KEY, song.id).apply();

        String user = App.getApiClient().getCurrentUserId();
        if (TextUtils.isEmpty(user)) {
            song.favorite = previous;
            Log.w(FAVORITE_LOG, "write dropped for " + song.id + ": no logged-in user id");
            toast(R.string.favorite_failed);
            return;
        }

        App.getApiClient().UpdateFavoriteStatusAsync(song.id, user, desired, new Response<UserItemDataDto>() {
                @Override
                public void onResponse(UserItemDataDto data) {
                    // The server response is the source of truth.
                    song.favorite = data != null && data.getIsFavorite();
                    FavoritesStore.notifyChanged();
                    Log.i(FAVORITE_LOG, "server accepted favorite=" + song.favorite + " for "
                            + song.id);
                    // The server's own session bookkeeping still holds the pre-write value
                    // and will flush it back later (FavoriteReconciler documents the
                    // measurement), so "accepted" is not the end of the story.
                    FavoriteReconciler.start(song.id, desired);
                    toast(song.favorite
                            ? R.string.action_add_to_favorites
                            : R.string.action_remove_from_favorites);

                    // A progress report sent just before the suppression above can still be
                    // in flight and land after this write, re-persisting the stale snapshot.
                    // Re-assert once the smoke settles; nothing else writes afterwards.
                    if (song.favorite) {
                        final Runnable reassert = () -> {
                            if (song.favorite) {
                                App.getApiClient().UpdateFavoriteStatusAsync(song.id,
                                        App.getApiClient().getCurrentUserId(), true,
                                        new Response<UserItemDataDto>() {
                                            @Override
                                            public void onResponse(UserItemDataDto ignored) {
                                                Log.i(FAVORITE_LOG, "re-assert confirmed for "
                                                        + song.id);
                                            }

                                            @Override
                                            public void onError(Exception exception) {
                                                Log.w(FAVORITE_LOG, "re-assert failed for "
                                                        + song.id, exception);
                                            }
                                        });
                            }
                        };
                        // A report already in flight when the suppression armed can still
                        // land after this write and re-persist the stale snapshot.
                        new Handler(Looper.getMainLooper()).postDelayed(reassert, 3000);
                    }
                }

                @Override
                public void onError(Exception exception) {
                    exception.printStackTrace();
                    // Roll the optimistic toggle back so the heart never lies:
                    // a later tap then re-sends the same desired state instead of
                    // an opposite DELETE that silently "unfavorites" nothing.
                    song.favorite = previous;
                    FavoritesStore.notifyChanged();
                    Log.w(FAVORITE_LOG, "server refused favorite=" + desired + " for " + song.id,
                            exception);
                    toast(R.string.favorite_failed);
                }
            }
        );
    }

    private static void toast(int stringRes) {
        try {
            Toast.makeText(App.getInstance(), stringRes, Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {
        }
    }

    @NonNull
    public static String getSectionName(String musicMediaTitle) {
        if (TextUtils.isEmpty(musicMediaTitle)) return "";

        musicMediaTitle = musicMediaTitle.trim().toLowerCase();
        if (musicMediaTitle.startsWith("the ")) {
            musicMediaTitle = musicMediaTitle.substring(4);
        } else if (musicMediaTitle.startsWith("a ")) {
            musicMediaTitle = musicMediaTitle.substring(2);
        }

        if (musicMediaTitle.isEmpty()) {
            return "";
        }

        return String.valueOf(musicMediaTitle.charAt(0)).toUpperCase();
    }
}
