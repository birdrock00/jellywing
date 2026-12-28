/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.BaseItemType;

import java.util.ArrayList;
import java.util.List;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;
import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.PageResult;

/**
 * Search (design spec §3.8): one flat mixed result list ordered
 * artists → albums → songs (1.7.0 SearchTemplate takes a single item list);
 * disambiguation comes from the kind-label subtitles. Voice-first:
 * keyboard hidden by default.
 */
public class SearchScreen extends Screen {

    private final JellyfinApi api;
    private final Nav nav;
    private final ArtLoader artLoader = new ArtLoader();

    private boolean searching;
    private boolean failed;
    private List<BaseItemDto> results;

    public SearchScreen(CarContext carContext, JellyfinApi api, Nav nav) {
        super(carContext);
        if (api == null || nav == null) {
            throw new IllegalArgumentException("api and nav must not be null");
        }
        this.api = api;
        this.nav = nav;
    }

    private void search(final String term) {
        searching = true;
        failed = false;
        invalidate();
        api.search(term, new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
            @Override
            public void onSuccess(PageResult<BaseItemDto> result) {
                results = orderMixed(result.getItems());
                searching = false;
                invalidate();
            }

            @Override
            public void onError(Exception error) {
                failed = true;
                searching = false;
                invalidate();
            }
        });
    }

    /** Mixed results ordered artists → albums → songs, stable within kind (§3.8). */
    static List<BaseItemDto> orderMixed(List<BaseItemDto> items) {
        List<BaseItemDto> artists = new ArrayList<BaseItemDto>();
        List<BaseItemDto> albums = new ArrayList<BaseItemDto>();
        List<BaseItemDto> songs = new ArrayList<BaseItemDto>();
        for (BaseItemDto item : items) {
            BaseItemType type = item.getBaseItemType();
            if (type == BaseItemType.MusicArtist) {
                artists.add(item);
            } else if (type == BaseItemType.MusicAlbum) {
                albums.add(item);
            } else {
                songs.add(item);
            }
        }
        List<BaseItemDto> ordered = new ArrayList<BaseItemDto>();
        ordered.addAll(artists);
        ordered.addAll(albums);
        ordered.addAll(songs);
        return ordered;
    }

    @Override
    public Template onGetTemplate() {
        final Context context = getCarContext();
        if (searching) {
            return StateScreens.loading(attributionIcon(context),
                    context.getString(R.string.jw_loading_search));
        }
        if (failed) {
            return StateScreens.errorRetryable(attributionIcon(context),
                    context.getString(R.string.jw_error_generic_title),
                    context.getString(R.string.jw_error_generic_body),
                    context.getString(R.string.jw_action_try_again),
                    new Runnable() {
                        @Override
                        public void run() {
                            // The host re-submits the last term on retry.
                            invalidate();
                        }
                    });
        }

        ItemList.Builder list = new ItemList.Builder();
        if (results == null || results.isEmpty()) {
            list.setNoItemsMessage(context.getString(R.string.jw_search_empty));
        } else {
            for (BaseItemDto item : results) {
                list.addItem(buildResultRow(context, item));
            }
        }
        return new SearchTemplate.Builder(new SearchTemplate.SearchCallback() {
                    @Override
                    public void onSearchSubmitted(String term) {
                        search(term);
                    }
                })
                .setSearchHint(context.getString(R.string.jw_search_hint))
                .setShowKeyboardByDefault(false)
                .setItemList(list.build())
                .build();
    }

    /** Result row: kind label + name subtitle, art or §2.8 placeholder. */
    private GridItem buildResultRow(Context context, BaseItemDto item) {
        GridItem.Builder row = new GridItem.Builder()
                .setTitle(nameOf(item))
                .setText(subtitleFor(context, item));
        row.setImage(artFor(context, item));
        OnClickListener click = clickFor(context, item);
        if (click != null) {
            row.setOnClickListener(click);
        }
        return row.build();
    }

    /** Kind-label subtitle: "Artist" / "Album · Artist" / "Song · Artist · 3:45". */
    private CharSequence subtitleFor(Context context, BaseItemDto item) {
        StringBuilder subtitle = new StringBuilder();
        BaseItemType type = item.getBaseItemType();
        if (type == BaseItemType.MusicArtist) {
            return context.getString(R.string.jw_subtitle_artist_kind);
        }
        if (type == BaseItemType.MusicAlbum) {
            subtitle.append(context.getString(R.string.jw_subtitle_album_kind));
        } else {
            subtitle.append(context.getString(R.string.jw_subtitle_song_kind));
        }
        androidx.media3.common.MediaMetadata metadata = ItemMapper.toMediaMetadata(item);
        if (metadata != null) {
            appendPart(subtitle, metadata.artist);
            if (type != BaseItemType.MusicAlbum) {
                appendPart(subtitle, metadata.albumTitle);
                String duration = AlbumDetailScreen.formatDuration(metadata.durationMs);
                if (!duration.isEmpty()) {
                    appendPart(subtitle, duration);
                }
            }
        }
        return subtitle.toString();
    }

    private static void appendPart(StringBuilder target, CharSequence part) {
        if (part == null) {
            return;
        }
        String trimmed = part.toString().trim();
        if (trimmed.isEmpty()) {
            return;
        }
        if (target.length() > 0) {
            target.append(AlbumDetailScreen.SEPARATOR);
        }
        target.append(trimmed);
    }

    /** Tappable-to-play semantics per home catalog; albums/artists drill down, songs play in place (§3.8). */
    private OnClickListener clickFor(final Context context, final BaseItemDto item) {
        final String id = item.getId();
        final String name = nameOf(item).toString();
        BaseItemType type = item.getBaseItemType();
        if (type == BaseItemType.MusicAlbum) {
            return new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new AlbumDetailScreen(toCarContext(context), api, nav, id, name));
                }
            };
        }
        if (type == BaseItemType.MusicArtist) {
            return new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new ArtistDetailScreen(toCarContext(context), api, nav, id, name));
                }
            };
        }
        if (type == BaseItemType.Audio) {
            return new OnClickListener() {
                @Override
                public void onClick() {
                    JellywingMediaLibraryService.playTrack(id, item);
                }
            };
        }
        return null;
    }

    private CarContext toCarContext(Context context) {
        return context instanceof CarContext ? (CarContext) context : getCarContext();
    }

    private CarIcon artFor(Context context, BaseItemDto item) {
        String url = ItemMapper.artUrl(ArtLoader.safeServerUrl(), item);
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

    private CarIcon attributionIcon(Context context) {
        return ArtLoader.categoryIcon(context, R.drawable.ic_app_attribution);
    }

    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}