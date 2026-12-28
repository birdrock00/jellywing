/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Row;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Template;

import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.BaseItemType;
import org.jellyfin.apiclient.model.dto.UserItemDataDto;

import java.util.ArrayList;
import java.util.List;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;
import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;

/**
 * Generic catalog (design spec §3.3) for the six browsing kinds. One screen,
 * six data bindings; rows are {@link Row}s (Item is a bare marker — no
 * Item.Builder in 1.7.0). car-app 1.7.0: Row has no setImage(CarIcon, Badge)
 * overload, so the §6.1 favorite heart badge cannot overlay a ListTemplate row.
 *
 * <p>Paging is the only 1.7.0 hook (ADJ-4): tail visibility via
 * {@code ItemList.Builder.setOnItemsVisibilityChangedListener}, {@code
 * setLoading(true)} between pages, {@code invalidate()} on arrival. There is
 * no OnContentRefreshListener in 1.7.0.
 */
public class CatalogScreen extends Screen {

    static final int PAGE_SIZE = 30;

    private final LibraryQuery.Kind kind;
    private final JellyfinApi api;
    private final Nav nav;
    private final ArtLoader artLoader = new ArtLoader();

    private LibraryQuery.Sort sort = LibraryQuery.Sort.NAME;

    private final List<BaseItemDto> items = new ArrayList<BaseItemDto>();
    private int nextPage;
    private int totalCount;
    private boolean loading = true;
    private boolean loadingMore;
    private boolean failed;

    public CatalogScreen(CarContext carContext, JellyfinApi api, Nav nav,
            LibraryQuery.Kind kind) {
        super(carContext);
        if (api == null || nav == null || kind == null) {
            throw new IllegalArgumentException("api, nav and kind must not be null");
        }
        this.api = api;
        this.nav = nav;
        this.kind = kind;
        fetchPage(0, true);
    }

    private void fetchPage(final int pageIndex, final boolean reset) {
        if (reset) {
            loading = true;
            failed = false;
        } else {
            loadingMore = true;
        }
        invalidate();
        api.page(new LibraryQuery(kind, nav.getLibraryScope(), null, pageIndex, PAGE_SIZE, sort),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        if (reset) {
                            items.clear();
                        }
                        items.addAll(result.getItems());
                        totalCount = result.getTotalCount();
                        nextPage = pageIndex + 1;
                        loading = false;
                        loadingMore = false;
                        invalidate();
                    }

                    @Override
                    public void onError(Exception error) {
                        loading = false;
                        loadingMore = false;
                        failed = true;
                        invalidate();
                    }
                });
    }

    private void loadMore() {
        if (hasMore(items.size(), totalCount) && !loading && !loadingMore && !failed) {
            fetchPage(nextPage, false);
        }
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
                            fetchPage(0, true);
                        }
                    });
        }
        if (items.isEmpty()) {
            if (kind == LibraryQuery.Kind.FAVORITES) {
                // Personality copy exceeds one line — LongMessageTemplate (§6.5).
                return StateScreens.emptyLongMessage(
                        context.getString(R.string.jw_favorites_empty));
            }
            return StateScreens.empty(categoryIcon(context),
                    context.getString(emptyMessageRes(kind)));
        }

        ItemList.Builder list = new ItemList.Builder()
                .setOnItemsVisibilityChangedListener(new ItemList.OnItemVisibilityChangedListener() {
                    @Override
                    public void onItemVisibilityChanged(int firstVisibleItem, int lastVisibleItem) {
                        loadMore();
                    }
                });
        for (BaseItemDto item : items) {
            list.addItem(buildRow(context, item));
        }

        Header.Builder header = new Header.Builder()
                .setTitle(context.getString(titleRes(kind)));
        if (supportsSortCycle(kind)) {
            // Gate finding 2026-12-15: ListTemplate.setHeaderAction validates
            // against ACTIONS_CONSTRAINTS_HEADER, which allows 0 actions with
            // custom titles AND disallows click listeners on non-standard
            // actions — while the default Action.Builder type is TYPE_CUSTOM and
            // the only public standard types are BACK/PAN/APP_ICON/COMPOSE_MESSAGE.
            // A clickable titled sort action is therefore impossible through
            // setHeaderAction on car-app 1.7.0. Header.Builder.addEndHeaderAction
            // performs no client-side validation (the host enforces its own
            // constraints at render) and is the pattern RootScreen already uses
            // for its "Now playing"/"Libraries" actions.
            header.addEndHeaderAction(buildSortAction(context));
        }
        ListTemplate.Builder template = new ListTemplate.Builder()
                .setHeader(header.build())
                .setSingleList(list.build());
        if (loadingMore) {
            template.setLoading(true);
        }
        return template.build();
    }

    /** One catalog row: title, kind-specific subtitle and art. */
    private Row buildRow(CarContext context, BaseItemDto item) {
        Row.Builder row = new Row.Builder()
                .setTitle(nameOf(item))
                .addText(subtitleFor(context, item));
        // car-app 1.7.0: Row has no setImage(CarIcon, Badge) overload, so the
        // §6.1 favorite heart badge cannot overlay row art in a ListTemplate.
        // Favorites remain toggleable via their action and the FAVORITES catalog
        // lists them; the art badge is a documented car-app surface limitation.
        row.setImage(artFor(context, item));
        OnClickListener click = clickFor(context, item);
        if (click != null) {
            row.setOnClickListener(click);
        }
        return row.build();
    }

    /**
     * Drill-down routing. Albums, artists and playlists push their detail
     * screen; songs play in place; favorites route by the item's own Jellyfin
     * type (a favorite song plays, a favorite album drills down). Genres stay
     * non-clickable: car-app 1.7.0 offers no genre drill-down target.
     */
    private OnClickListener clickFor(final CarContext context, final BaseItemDto item) {
        final String id = item.getId();
        final String name = nameOf(item).toString();
        OnClickListener click = null;
        if (kind == LibraryQuery.Kind.ALBUMS) {
            click = new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new AlbumDetailScreen(context, api, nav, id, name));
                }
            };
        } else if (kind == LibraryQuery.Kind.ARTISTS) {
            click = new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new ArtistDetailScreen(context, api, nav, id, name));
                }
            };
        } else if (kind == LibraryQuery.Kind.PLAYLISTS) {
            click = new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new PlaylistScreen(context, api, nav, id, name));
                }
            };
        } else if (kind == LibraryQuery.Kind.SONGS) {
            click = playListener(item);
        } else if (kind == LibraryQuery.Kind.FAVORITES) {
            click = favoriteListener(context, item, id, name);
        }
        return click;
    }

    /** Tap-to-play a song row through the S3 static playback entry point. */
    private OnClickListener playListener(final BaseItemDto item) {
        return new OnClickListener() {
            @Override
            public void onClick() {
                JellywingMediaLibraryService.playTrack(item.getId(), item);
            }
        };
    }

    /** Favorites mix songs and albums, so route by the item's own Jellyfin type. */
    private OnClickListener favoriteListener(final CarContext context, final BaseItemDto item,
            final String id, final String name) {
        BaseItemType type = item.getBaseItemType();
        if (type == BaseItemType.Audio) {
            return playListener(item);
        }
        if (type == BaseItemType.MusicAlbum) {
            return new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new AlbumDetailScreen(context, api, nav, id, name));
                }
            };
        }
        if (type == BaseItemType.MusicArtist) {
            return new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new ArtistDetailScreen(context, api, nav, id, name));
                }
            };
        }
        if (type == BaseItemType.Playlist) {
            return new OnClickListener() {
                @Override
                public void onClick() {
                    nav.push(new PlaylistScreen(context, api, nav, id, name));
                }
            };
        }
        return null;
    }

    /** Kind-specific subtitle (design spec §3.3 table); parts omitted when unavailable. */
    private CharSequence subtitleFor(Context context, BaseItemDto item) {
        androidx.media3.common.MediaMetadata metadata = ItemMapper.toMediaMetadata(item);
        StringBuilder subtitle = new StringBuilder();
        switch (kind) {
            case ALBUMS: {
                append(context, subtitle, metadata == null ? null : metadata.artist);
                appendCount(context, subtitle, childCountOf(item), R.string.jw_subtitle_songs_count);
                break;
            }
            case ARTISTS:
            case GENRES: {
                appendCount(context, subtitle, childCountOf(item), R.string.jw_subtitle_albums_count);
                break;
            }
            case PLAYLISTS: {
                appendCount(context, subtitle, childCountOf(item), R.string.jw_subtitle_songs_count);
                break;
            }
            case SONGS:
            case FAVORITES:
            default: {
                append(context, subtitle, metadata == null ? null : metadata.artist);
                append(context, subtitle, metadata == null ? null : metadata.albumTitle);
                String duration = metadata == null
                        ? ""
                        : AlbumDetailScreen.formatDuration(metadata.durationMs);
                if (!duration.isEmpty()) {
                    append(context, subtitle, duration);
                }
                break;
            }
        }
        return subtitle.toString();
    }

    private static void append(Context context, StringBuilder target, CharSequence part) {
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

    private static void appendCount(Context context, StringBuilder target, Integer count,
            int countStringRes) {
        if (count == null) {
            return;
        }
        if (target.length() > 0) {
            target.append(AlbumDetailScreen.SEPARATOR);
        }
        target.append(context.getString(countStringRes, String.valueOf(count.intValue())));
    }

    private CarIcon artFor(Context context, BaseItemDto item) {
        // Genres have no server art — they get the bright §2.8 gradient (§6.3).
        boolean genreArt = kind == LibraryQuery.Kind.GENRES;
        String url = genreArt ? null : ItemMapper.artUrl(ArtLoader.safeServerUrl(), item);
        if (url == null) {
            return ArtLoader.placeholderIcon(context, genreArt);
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

    private Action buildSortAction(final Context context) {
        final CharSequence label = context.getString(sort == LibraryQuery.Sort.NAME
                ? R.string.jw_action_sort_az
                : R.string.jw_action_sort_newest);
        return new Action.Builder()
                .setTitle(label)
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        sort = nextSort(sort);
                        fetchPage(0, true);
                    }
                })
                .build();
    }

    private CarIcon categoryIcon(Context context) {
        return ArtLoader.categoryIcon(context, categoryIconRes(kind));
    }

    // ---- Pure seams for TemplateFactoryTest (design spec §3.3) ----

    /** Sort cycle exists on Albums and Songs only; server sort fields for the other kinds are unverified. */
    static boolean supportsSortCycle(LibraryQuery.Kind kind) {
        return kind == LibraryQuery.Kind.ALBUMS || kind == LibraryQuery.Kind.SONGS;
    }

    /** The Name ↔ DateCreated cycle (ADJ-10), label-visible per §6.4. */
    static LibraryQuery.Sort nextSort(LibraryQuery.Sort current) {
        return current == LibraryQuery.Sort.NAME
                ? LibraryQuery.Sort.DATE_CREATED
                : LibraryQuery.Sort.NAME;
    }

    /** Tail-visibility paging guard: more pages exist iff fewer loaded than the server total. */
    static boolean hasMore(int loadedCount, int totalCount) {
        return loadedCount < totalCount;
    }

    static boolean isFavorite(BaseItemDto item) {
        UserItemDataDto userData = item.getUserData();
        return userData != null && Boolean.TRUE.equals(userData.getIsFavorite());
    }

    static int emptyMessageRes(LibraryQuery.Kind kind) {
        switch (kind) {
            case ALBUMS:
                return R.string.jw_albums_empty;
            case ARTISTS:
                return R.string.jw_artists_empty;
            case GENRES:
                return R.string.jw_genres_empty;
            case PLAYLISTS:
                return R.string.jw_playlists_empty;
            case FAVORITES:
                return R.string.jw_favorites_empty;
            case SONGS:
            default:
                return R.string.jw_songs_empty;
        }
    }

    static int categoryIconRes(LibraryQuery.Kind kind) {
        switch (kind) {
            case ALBUMS:
                return R.drawable.ic_cat_albums;
            case ARTISTS:
                return R.drawable.ic_cat_artists;
            case GENRES:
                return R.drawable.ic_cat_genres;
            case PLAYLISTS:
                return R.drawable.ic_cat_playlists;
            case FAVORITES:
                return R.drawable.ic_cat_favorites;
            case SONGS:
            default:
                return R.drawable.ic_cat_songs;
        }
    }

    static int titleRes(LibraryQuery.Kind kind) {
        switch (kind) {
            case ALBUMS:
                return R.string.jw_tile_albums;
            case ARTISTS:
                return R.string.jw_tile_artists;
            case GENRES:
                return R.string.jw_tile_genres;
            case PLAYLISTS:
                return R.string.jw_tile_playlists;
            case FAVORITES:
                return R.string.jw_tile_favorites;
            case SONGS:
            default:
                return R.string.jw_tile_songs;
        }
    }

    private static Integer childCountOf(BaseItemDto item) {
        return item.getChildCount();
    }

    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}