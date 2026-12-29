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
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;
import club.thatpetbff.gramophone.auto.playback.QueuePlanner;

/**
 * Album detail (design spec §3.4): the album's tracks as rows — album-cover
 * art repeated (the album's identity in this context), title, and a
 * {@code 3 · 3:45} track subtitle — each with the one allowed row action,
 * "Add to playlist", scoped to that single track.
 *
 * <p>Playback actions (play/queue) are intentionally absent in S2: templates
 * never play directly, the media session does (S2/S3 contract), and a control
 * that does nothing when tapped is worse than one that isn't there (design
 * spec §5.3). S3 wires playback on top of this screen.
 */
public class AlbumDetailScreen extends Screen {

    /** Row subtitle separator (design spec §4.2): middle dot, single spaces. */
    static final String SEPARATOR = " · ";

    /** Albums are bounded; one page covers every real album. */
    private static final int PAGE_SIZE = 200;

    private final JellyfinApi api;
    private final Nav nav;
    private final String albumId;
    private final String albumTitle;
    private final ArtLoader artLoader = new ArtLoader();

    private boolean loading = true;
    private boolean failed;
    private List<BaseItemDto> tracks;

    public AlbumDetailScreen(CarContext carContext, JellyfinApi api, Nav nav,
            String albumId, String albumTitle) {
        super(carContext);
        if (api == null || nav == null || albumId == null || albumId.isEmpty()) {
            throw new IllegalArgumentException("api, nav and albumId must not be null/empty");
        }
        this.api = api;
        this.nav = nav;
        this.albumId = albumId;
        this.albumTitle = albumTitle == null ? "" : albumTitle;
        // The playlist picker pops back to us after a successful add.
        Nav.setMarker(this, PlaylistPickerScreen.CALLER_MARKER);
        fetch();
    }

    private void fetch() {
        loading = true;
        failed = false;
        api.page(new LibraryQuery(LibraryQuery.Kind.ALBUM_TRACKS, albumId, null, 0, PAGE_SIZE,
                LibraryQuery.Sort.NAME), new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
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
                    context.getString(R.string.jw_album_empty));
        }

        ItemList.Builder items = new ItemList.Builder();
        for (int index = 0; index < tracks.size(); index++) {
            final BaseItemDto track = tracks.get(index);
            final int start = index;
            Row.Builder row = new Row.Builder()
                    .setTitle(nameOf(track))
                    .addText(trackSubtitle(track))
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
                        .setTitle(albumTitle)
                        .build())
                .setSingleList(items.build())
                .build();
    }

    /**
     * Plays the loaded {@code tracks} from {@code start} to the end as one
     * unshuffled queue. {@code tracks} is the retained fetch result, so the
     * tapped index still resolves against the full album after repaint.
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
        return ArtLoader.categoryIcon(context, R.drawable.ic_cat_albums);
    }

    /**
     * Album cover (repeated art is the album's identity here) with the §2.8
     * placeholder already set, so a slow fetch degrades to gradient, never to
     * blank (design spec §3).
     */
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

    /** Track row subtitle: {@code 3 · 3:45} — track number · duration (§4.2). */
    static CharSequence trackSubtitle(BaseItemDto track) {
        StringBuilder subtitle = new StringBuilder();
        Integer index = track.getIndexNumber();
        if (index != null) {
            subtitle.append(index.intValue());
        }
        String duration = formatDuration(durationMs(track));
        if (!duration.isEmpty()) {
            if (subtitle.length() > 0) {
                subtitle.append(SEPARATOR);
            }
            subtitle.append(duration);
        }
        return subtitle.toString();
    }

    /** Duration via S1's null-safe mapping; ticks → ms exactly as ItemMapper. */
    static Long durationMs(BaseItemDto item) {
        androidx.media3.common.MediaMetadata metadata = ItemMapper.toMediaMetadata(item);
        return metadata == null ? null : metadata.durationMs;
    }

    /** {@code m:ss} under one hour, {@code h:mm:ss} at or above (§4 rule 4). */
    static String formatDuration(Long millis) {
        if (millis == null || millis < 0) {
            return "";
        }
        long totalSeconds = millis / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            return hours + ":" + pad2(minutes) + ":" + pad2(seconds);
        }
        return minutes + ":" + pad2(seconds);
    }

    private static String pad2(long value) {
        return value < 10 ? "0" + value : Long.toString(value);
    }

    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}