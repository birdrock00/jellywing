/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;
import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.PageResult;
import club.thatpetbff.gramophone.auto.playback.QueuePlanner;

/**
 * Playlist detail (design spec §3.6): track rows with anatomy identical to
 * {@link AlbumDetailScreen} ({@code Artist · 3:45} subtitle, album-cover art,
 * the one allowed "Add to playlist" row action). Playlist editing is out of
 * scope; playback actions are S3's (templates never play directly).
 */
public class PlaylistScreen extends Screen {

    private final JellyfinApi api;
    private final Nav nav;
    private final String playlistId;
    private final String playlistName;
    private final ArtLoader artLoader = new ArtLoader();

    private boolean loading = true;
    private boolean failed;
    private List<BaseItemDto> tracks;

    public PlaylistScreen(CarContext carContext, JellyfinApi api, Nav nav,
            String playlistId, String playlistName) {
        super(carContext);
        if (api == null || nav == null || playlistId == null || playlistId.isEmpty()) {
            throw new IllegalArgumentException("api, nav and playlistId must not be null/empty");
        }
        this.api = api;
        this.nav = nav;
        this.playlistId = playlistId;
        this.playlistName = playlistName == null ? "" : playlistName;
        // The playlist picker pops back to us after a successful add.
        Nav.setMarker(this, PlaylistPickerScreen.CALLER_MARKER);
        fetch();
    }

    private void fetch() {
        loading = true;
        failed = false;
        api.playlistItems(playlistId, new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> result) {
                tracks = result.getItems();
                loading = false;
                invalidate();
            }

            @Override
            public void onError(Exception error) {
                failed = true;
                loading = false;
                invalidate();
            }
        });
    }

    @Override
    public Template onGetTemplate() {
        final CarContext context = getCarContext();
        if (loading) {
            return StateScreens.loading(categoryIcon(context),
                    context.getString(R.string.jw_loading_library));
        }
        if (failed) {
            return StateScreens.errorRetryable(categoryIcon(context),
                    context.getString(R.string.jw_error_generic_title),
                    context.getString(R.string.jw_error_generic_body),
                    context.getString(R.string.jw_action_try_again),
                    new Runnable() {
                        @Override
                        public void run() {
                            fetch();
                        }
                    });
        }
        if (tracks == null || tracks.isEmpty()) {
            return StateScreens.empty(categoryIcon(context),
                    context.getString(R.string.jw_playlist_empty));
        }

        ItemList.Builder items = new ItemList.Builder();
        for (int index = 0; index < tracks.size(); index++) {
            final BaseItemDto track = tracks.get(index);
            final int start = index;
            Row.Builder row = new Row.Builder()
                    .setTitle(nameOf(track))
                    .addText(songSubtitle(track, context))
                    .setImage(artFor(context, track))
                    .setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick() {
                            // Play from the tapped track forward through the
                            // retained loaded list, not just this one track.
                            playFromIndex(start);
                        }
                    })
                    .addAction(new Action.Builder()
                            .setTitle(context.getString(R.string.jw_action_add_to_playlist))
                            .setOnClickListener(new OnClickListener() {
                                @Override
                                public void onClick() {
                                    nav.push(new PlaylistPickerScreen(context, api, nav,
                                            Collections.singletonList(track.getId())));
                                }
                            })
                            .build());
            items.addItem(row.build());
        }
        return new ListTemplate.Builder()
                .setHeader(new Header.Builder()
                        .setTitle(playlistName)
                        .build())
                .setSingleList(items.build())
                .build();
    }

    /**
     * Plays the loaded {@code tracks} from {@code start} to the end as one
     * unshuffled queue. {@code tracks} is the retained fetch result, so the
     * tapped index still resolves against the full playlist after repaint.
     */
    private void playFromIndex(int start) {
        if (tracks == null || tracks.isEmpty()) {
            return;
        }
        List<String> ids = new ArrayList<>(tracks.size());
        for (BaseItemDto track : tracks) {
            ids.add(track.getId());
        }
        List<String> queueIds = QueuePlanner.queueFromIndex(ids, start);
        if (queueIds.isEmpty()) {
            return;
        }
        List<BaseItemDto> queue = new ArrayList<>(queueIds.size());
        for (String id : queueIds) {
            for (BaseItemDto track : tracks) {
                if (id != null && id.equals(track.getId())) {
                    queue.add(track);
                    break;
                }
            }
        }
        JellywingMediaLibraryService.playTracks(queue, false);
    }

    private CarIcon categoryIcon(Context context) {
        return ArtLoader.categoryIcon(context, R.drawable.ic_cat_playlists);
    }

    private CarIcon artFor(Context context, BaseItemDto track) {
        String url = ItemMapper.artUrl(ArtLoader.safeServerUrl(), track);
        if (url == null) {
            return ArtLoader.placeholderIcon(context, false);
        }
        CarIcon cached = artLoader.peek(url);
        if (cached != null) {
            return cached;
        }
        artLoader.load(context, url, new Runnable() {
            @Override
            public void run() {
                invalidate();
            }
        });
        return ArtLoader.placeholderIcon(context, false);
    }

    /** Track row subtitle: {@code Artist · 3:45}; parts omitted when null (§4.2). */
    private static CharSequence songSubtitle(BaseItemDto track, Context context) {
        androidx.media3.common.MediaMetadata metadata = ItemMapper.toMediaMetadata(track);
        StringBuilder subtitle = new StringBuilder();
        if (metadata != null && metadata.artist != null && !metadata.artist.isEmpty()) {
            subtitle.append(metadata.artist);
        }
        String duration = metadata == null ? "" : AlbumDetailScreen.formatDuration(metadata.durationMs);
        if (!duration.isEmpty()) {
            if (subtitle.length() > 0) {
                subtitle.append(AlbumDetailScreen.SEPARATOR);
            }
            subtitle.append(duration);
        }
        return subtitle.toString();
    }

    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}