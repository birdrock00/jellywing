/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import android.content.Context;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Tab;
import androidx.car.app.model.TabContents;
import androidx.car.app.model.TabTemplate;
import androidx.car.app.model.Template;
import androidx.media3.common.C;

import org.jellyfin.apiclient.model.dto.BaseItemDto;

import java.util.ArrayList;
import java.util.List;

import club.thatpetbff.gramophone.auto.JellywingMediaLibraryService;
import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.ItemMapper;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;
import club.thatpetbff.gramophone.auto.playback.RepeatControl;

/**
 * Session root (jellywing-auto-bottombar plan §1): one screen holding a
 * {@link TabTemplate} with the four persistent tabs — Library (default),
 * Search, Favorites, Playlists — so the user's "button on the bottom" is a
 * host-rendered tab strip instead of a stack hop. Tab switching is IN-SCREEN
 * state ({@link #onTabSelected} updates {@link #activeTab} and invalidates),
 * never stack navigation (plan fact 7, official showcase pattern).
 *
 * <p>Layout forced by verified platform facts: the host owns the literal
 * bottom bar (plan fact 2 forbids {@code TabTemplate.setEndAction} — Car API
 * 9, minCarApiLevel=8); tabs are capped at 4 with STATIC icons (fact 4), so
 * the state-changing repeat control cannot live in the tab bar; tab content
 * templates may carry NO title, NO header action and NO action strip (fact 6)
 * and {@code SearchTemplate} is not valid tab content (hence the search tab
 * is a landing row pushing the reused {@link SearchScreen}). The repeat
 * toggle therefore rides as the FIRST item of every tab's content at a fixed
 * position: a tile on the library grid, a row on the three list tabs. Its
 * label/icon reflect {@link RepeatControl#mode()} and a tap calls
 * {@link RepeatControl#cycle()} → listener → {@link #invalidate()}.
 *
 * <p>Refresh contract (plan fact 4): every {@link #onGetTemplate()} rebuild
 * re-adds the same four tabs; the immutable {@link Tab} instances are built
 * once in the constructor so count/titles/icons are literally identical
 * across rebuilds.
 *
 * <p>Listener lifecycle (plan §4, builder's documented choice): the
 * {@link RepeatControl} listener is registered in the constructor and removed
 * in {@link #onDestroy()}; while attached, every mode change repaints the
 * visible repeat control. {@link RootScreen}'s two root header actions
 * (Now playing, Libraries) are re-homed here as library-tab tiles because
 * TabContents ignores content headers (fact 6) — no predecessor entry point
 * is lost. Row/recents/paging duplication against {@link RootScreen} and
 * {@link CatalogScreen} is accepted per plan risk R4; each duplicated builder
 * carries a cross-reference comment.
 */
public class TabHostScreen extends Screen implements TabTemplate.TabCallback {

    /** Tab content ids (plan §1 table); frozen strings, also asserted by TabHostScreenTest. */
    static final String CONTENT_LIBRARY = "library";
    static final String CONTENT_SEARCH = "search";
    static final String CONTENT_FAVORITES = "favorites";
    static final String CONTENT_PLAYLISTS = "playlists";

    /** Mirrors RootScreen.RECENTS_PAGE_SIZE (R4 duplication, cross-referenced). */
    private static final int RECENTS_PAGE_SIZE = 10;

    private final JellyfinApi api;
    private final Nav nav;
    private final ArtLoader artLoader = new ArtLoader();

    /** The four tabs, built once so the refresh contract sees identical instances. */
    private final Tab[] tabs;

    private String activeTab = CONTENT_LIBRARY;

    /** Jump-back-in recents state (replicates RootScreen.fetchRecents, R4). */
    private boolean recentsLoading = true;
    private boolean recentsFailed;
    private List<BaseItemDto> jumpBackIn;

    /** Favorites/playlists tab page state; fields mirror CatalogScreen's. */
    private final TabPage favoritesPage = new TabPage();
    private final TabPage playlistsPage = new TabPage();

    /**
     * RepeatControl notifies listeners synchronously on cycle(); the listener
     * only repaints (plan §4). Registered in the constructor, removed in
     * onDestroy — a session-scoped screen must not outlive its registration.
     */
    private final Runnable repeatListener = new Runnable() {
        @Override
        public void run() {
            invalidate();
        }
    };

    public TabHostScreen(CarContext carContext, JellyfinApi api, Nav nav) {
        super(carContext);
        if (api == null || nav == null) {
            throw new IllegalArgumentException("api and nav must not be null");
        }
        this.api = api;
        this.nav = nav;
        RepeatControl.addListener(repeatListener);
        // Static icons only (plan fact 4): tab icons never change with state.
        this.tabs = new Tab[]{
                buildTab(CONTENT_LIBRARY, R.string.jw_tab_library, R.drawable.ic_tab_library),
                buildTab(CONTENT_SEARCH, R.string.jw_tab_search, R.drawable.ic_tab_search),
                buildTab(CONTENT_FAVORITES, R.string.jw_tab_favorites, R.drawable.ic_cat_favorites),
                buildTab(CONTENT_PLAYLISTS, R.string.jw_tab_playlists, R.drawable.ic_cat_playlists),
        };
        fetchRecents();
        fetchPage(favoritesPage, LibraryQuery.Kind.FAVORITES, 0, true);
        fetchPage(playlistsPage, LibraryQuery.Kind.PLAYLISTS, 0, true);
    }

    // ---- tab strip (plan facts 1, 5, 7) ----

    private Tab buildTab(String contentId, int titleRes, int iconRes) {
        return new Tab.Builder()
                .setTitle(getCarContext().getString(titleRes))
                .setIcon(ArtLoader.categoryIcon(getCarContext(), iconRes))
                .setContentId(contentId)
                .build();
    }

    @Override
    public Template onGetTemplate() {
        // Canonical showcase pattern (plan fact 7): header action is the
        // prebuilt Action.APP_ICON — TabTemplate.build() throws without it
        // (plan fact 5; Action.Builder has no setType, so APP_ICON is the only
        // TYPE_APP_ICON action constructible in 1.7.0).
        return new TabTemplate.Builder(this)
                .setHeaderAction(Action.APP_ICON)
                .addTab(tabs[0])
                .addTab(tabs[1])
                .addTab(tabs[2])
                .addTab(tabs[3])
                .setTabContents(new TabContents.Builder(contentFor(activeTab)).build())
                .setActiveTabContentId(activeTab)
                .build();
    }

    /** Host-invoked tab selection: in-screen state switch, then repaint (plan fact 7). */
    @Override
    public void onTabSelected(String tabContentId) {
        if (tabContentId == null || tabContentId.equals(activeTab)) {
            return;
        }
        if (CONTENT_LIBRARY.equals(tabContentId)
                || CONTENT_SEARCH.equals(tabContentId)
                || CONTENT_FAVORITES.equals(tabContentId)
                || CONTENT_PLAYLISTS.equals(tabContentId)) {
            activeTab = tabContentId;
            invalidate();
        }
    }

    @Override
    protected void onDestroy() {
        // Plan §4 lifecycle choice: the listener registered in the constructor
        // is removed here so a destroyed screen never repaints.
        RepeatControl.removeListener(repeatListener);
        super.onDestroy();
    }

    /**
     * Package-visible per-tab content seam (plan §5 B1): tests assert each
     * tab's content template without host callbacks. Content shapes obey
     * plan fact 6 — ListTemplate/GridTemplate/MessageTemplate only, no
     * headers, no header actions, no action strips.
     */
    Template contentFor(String tabContentId) {
        if (CONTENT_LIBRARY.equals(tabContentId)) {
            return libraryContent();
        }
        if (CONTENT_SEARCH.equals(tabContentId)) {
            return searchContent();
        }
        if (CONTENT_FAVORITES.equals(tabContentId)) {
            return favoritesContent();
        }
        if (CONTENT_PLAYLISTS.equals(tabContentId)) {
            return playlistsContent();
        }
        throw new IllegalArgumentException("Unknown tab content id: " + tabContentId);
    }

    // ---- library tab ----

    /**
     * Library grid: [Repeat tile][Now-playing tile][Libraries tile] +
     * jump-back-in recents + the six frozen category tiles (RootScreen
     * .TILE_KINDS order untouched; control tiles live OUTSIDE that array,
     * plan A4 / B6). No header — TabContents ignores content headers (fact 6);
     * RootScreen's two header actions are re-homed as the tiles below.
     */
    private Template libraryContent() {
        final CarContext context = getCarContext();
        if (recentsLoading) {
            return StateScreens.loading(ArtLoader.categoryIcon(context, R.drawable.ic_tab_library),
                    context.getString(R.string.jw_loading_library));
        }
        if (recentsFailed) {
            return errorContent(context, new Runnable() {
                @Override
                public void run() {
                    fetchRecents();
                }
            });
        }
        ItemList.Builder list = new ItemList.Builder();
        // Repeat first, fixed position, on every tab (plan §1).
        list.addItem(buildRepeatTile(context));
        // Re-homed RootScreen header actions; click wiring identical to
        // RootScreen.buildHeader (Now playing / Libraries end actions).
        list.addItem(buildTile(context, context.getString(R.string.jw_action_now_playing),
                R.drawable.ic_now_playing, new OnClickListener() {
                    @Override
                    public void onClick() {
                        nav.push(new NowPlayingScreen(getCarContext()));
                    }
                }));
        list.addItem(buildTile(context, context.getString(R.string.jw_action_libraries),
                R.drawable.ic_libraries, new OnClickListener() {
                    @Override
                    public void onClick() {
                        nav.push(new LibraryPickerScreen(getCarContext(), api, nav));
                    }
                }));
        if (jumpBackIn != null) {
            for (BaseItemDto recent : jumpBackIn) {
                list.addItem(buildRecentItem(context, recent));
            }
        }
        for (int i = 0; i < RootScreen.TILE_KINDS.length; i++) {
            list.addItem(buildTile(context, context.getString(RootScreen.TILE_TITLE_RES[i]),
                    RootScreen.TILE_ICON_RES[i], catalogListener(context, i)));
        }
        // Grid chrome mirrors RootScreen.buildTemplate (LARGE items), minus
        // the header TabContents would ignore anyway (fact 6).
        return new GridTemplate.Builder()
                .setSingleList(list.build())
                .setItemSize(GridTemplate.ITEM_SIZE_LARGE)
                .build();
    }

    /** Category tile click → the reused CatalogScreen for that kind (as RootScreen's tiles). */
    private OnClickListener catalogListener(final CarContext context, final int index) {
        return new OnClickListener() {
            @Override
            public void onClick() {
                nav.push(new CatalogScreen(context, api, nav, RootScreen.TILE_KINDS[index]));
            }
        };
    }

    private GridItem buildTile(Context context, CharSequence title, int iconRes,
            OnClickListener click) {
        return new GridItem.Builder()
                .setTitle(title)
                .setImage(ArtLoader.categoryIcon(context, iconRes))
                .setOnClickListener(click)
                .build();
    }

    /**
     * Recents item: square art (or §2.8 fallback) with the Resume subtitle —
     * replicated from RootScreen.buildRecentItem (R4 duplication, accepted).
     */
    private GridItem buildRecentItem(Context context, BaseItemDto recent) {
        GridItem.Builder item = new GridItem.Builder()
                .setTitle(nameOf(recent))
                .setText(context.getString(R.string.jw_subtitle_resume));
        String url = ItemMapper.artUrl(ArtLoader.safeServerUrl(), recent);
        CarIcon art = url == null ? null : artLoader.peek(url);
        if (art == null && url != null) {
            artLoader.load(context, url, new Runnable() {
                @Override
                public void run() {
                    invalidate();
                }
            });
        }
        item.setImage(art != null ? art : ArtLoader.placeholderIcon(context, false),
                GridItem.IMAGE_TYPE_LARGE);
        return item.build();
    }

    private void fetchRecents() {
        recentsLoading = true;
        recentsFailed = false;
        // Same query shape as RootScreen.fetchRecents (JUMP_BACK_IN, R4).
        api.page(new LibraryQuery(LibraryQuery.Kind.JUMP_BACK_IN, null, null, 0,
                RECENTS_PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        jumpBackIn = result.getItems();
                        recentsLoading = false;
                        invalidate();
                    }

                    @Override
                    public void onError(Exception error) {
                        recentsFailed = true;
                        recentsLoading = false;
                        invalidate();
                    }
                });
    }

    // ---- search tab ----

    /**
     * Search tab: [Repeat row] + landing row. SearchTemplate is NOT valid tab
     * content (plan fact 6), so the landing row pushes the reused, unedited
     * SearchScreen (plan A3 / B2).
     */
    private Template searchContent() {
        final CarContext context = getCarContext();
        ItemList.Builder list = new ItemList.Builder();
        list.addItem(buildRepeatRow(context));
        list.addItem(new Row.Builder()
                .setTitle(context.getString(R.string.jw_search_landing))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        nav.push(new SearchScreen(getCarContext(), api, nav));
                    }
                })
                .build());
        return new ListTemplate.Builder()
                .setSingleList(list.build())
                .build();
    }

    // ---- favorites tab ----

    /** Favorites tab: [Repeat row] + FAVORITES rows + "Load more…" (plan §1). */
    private Template favoritesContent() {
        final CarContext context = getCarContext();
        if (favoritesPage.loading) {
            return StateScreens.loading(ArtLoader.categoryIcon(context, R.drawable.ic_cat_favorites),
                    context.getString(R.string.jw_loading_library));
        }
        if (favoritesPage.failed) {
            return errorContent(context, new Runnable() {
                @Override
                public void run() {
                    fetchPage(favoritesPage, LibraryQuery.Kind.FAVORITES, 0, true);
                }
            });
        }
        if (favoritesPage.items.isEmpty()) {
            // §6.5's LongMessageTemplate is NOT valid tab content (fact 6),
            // so the long favorites copy rides a plain MessageTemplate here.
            return StateScreens.empty(ArtLoader.categoryIcon(context, R.drawable.ic_cat_favorites),
                    context.getString(R.string.jw_favorites_empty));
        }
        ItemList.Builder list = new ItemList.Builder();
        list.addItem(buildRepeatRow(context));
        for (final BaseItemDto item : favoritesPage.items) {
            // Tap-to-play mirrors CatalogScreen's play listener (S3 static
            // playback entry point); R4 duplication accepted, never a crash —
            // playTrack no-ops while no player exists.
            list.addItem(new Row.Builder()
                    .setTitle(nameOf(item))
                    .setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick() {
                            JellywingMediaLibraryService.playTrack(item.getId(), item);
                        }
                    })
                    .build());
        }
        addLoadMoreRow(list, context, favoritesPage, LibraryQuery.Kind.FAVORITES);
        return new ListTemplate.Builder()
                .setSingleList(list.build())
                .build();
    }

    // ---- playlists tab ----

    /** Playlists tab: [Repeat row] + PLAYLISTS rows + "Load more…" (plan §1). */
    private Template playlistsContent() {
        final CarContext context = getCarContext();
        if (playlistsPage.loading) {
            return StateScreens.loading(ArtLoader.categoryIcon(context, R.drawable.ic_cat_playlists),
                    context.getString(R.string.jw_loading_library));
        }
        if (playlistsPage.failed) {
            return errorContent(context, new Runnable() {
                @Override
                public void run() {
                    fetchPage(playlistsPage, LibraryQuery.Kind.PLAYLISTS, 0, true);
                }
            });
        }
        if (playlistsPage.items.isEmpty()) {
            return StateScreens.empty(ArtLoader.categoryIcon(context, R.drawable.ic_cat_playlists),
                    context.getString(R.string.jw_playlists_empty));
        }
        ItemList.Builder list = new ItemList.Builder();
        list.addItem(buildRepeatRow(context));
        for (final BaseItemDto item : playlistsPage.items) {
            // Row click pushes PlaylistScreen exactly like CatalogScreen's
            // PLAYLISTS branch (R4 duplication accepted; B4 reuse, not new data).
            list.addItem(new Row.Builder()
                    .setTitle(nameOf(item))
                    .setOnClickListener(new OnClickListener() {
                        @Override
                        public void onClick() {
                            nav.push(new PlaylistScreen(getCarContext(), api, nav,
                                    item.getId(), nameOf(item).toString()));
                        }
                    })
                    .build());
        }
        addLoadMoreRow(list, context, playlistsPage, LibraryQuery.Kind.PLAYLISTS);
        return new ListTemplate.Builder()
                .setSingleList(list.build())
                .build();
    }

    // ---- paged tab state (mirrors CatalogScreen's fetch/load-more, R4) ----

    /** One tab's paged list state; fields mirror CatalogScreen's instance fields. */
    private static final class TabPage {
        final List<BaseItemDto> items = new ArrayList<BaseItemDto>();
        int totalCount;
        int nextPage;
        boolean loading = true;
        boolean loadingMore;
        boolean failed;
    }

    /** Page fetch/load-more logic mirrors CatalogScreen.fetchPage (R4). */
    private void fetchPage(final TabPage page, final LibraryQuery.Kind kind,
            final int pageIndex, final boolean reset) {
        if (reset) {
            page.loading = true;
            page.failed = false;
        } else {
            page.loadingMore = true;
        }
        invalidate();
        api.page(new LibraryQuery(kind, nav.getLibraryScope(), null, pageIndex,
                CatalogScreen.PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        if (reset) {
                            page.items.clear();
                        }
                        page.items.addAll(result.getItems());
                        page.totalCount = result.getTotalCount();
                        page.nextPage = pageIndex + 1;
                        page.loading = false;
                        page.loadingMore = false;
                        invalidate();
                    }

                    @Override
                    public void onError(Exception error) {
                        page.loading = false;
                        page.loadingMore = false;
                        page.failed = true;
                        invalidate();
                    }
                });
    }

    /** Tail "Load more…" row; guard mirrors CatalogScreen.loadMore (R4). */
    private void addLoadMoreRow(ItemList.Builder list, CarContext context,
            final TabPage page, final LibraryQuery.Kind kind) {
        if (!CatalogScreen.hasMore(page.items.size(), page.totalCount)) {
            return;
        }
        list.addItem(new Row.Builder()
                .setTitle(context.getString(R.string.jw_load_more))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        if (CatalogScreen.hasMore(page.items.size(), page.totalCount)
                                && !page.loading && !page.loadingMore && !page.failed) {
                            fetchPage(page, kind, page.nextPage, false);
                        }
                    }
                })
                .build());
    }

    // ---- repeat control (plan §1 / §4 contract; icons are seam A's files) ----

    /** Repeat tile: first item of the library grid, fixed position. */
    private GridItem buildRepeatTile(Context context) {
        return new GridItem.Builder()
                .setTitle(repeatLabel(context))
                .setImage(ArtLoader.categoryIcon(context, repeatIconRes()))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        // cycle() notifies the constructor-registered listener,
                        // which invalidates this screen so label/icon reflect
                        // the new mode (plan B5).
                        RepeatControl.cycle();
                    }
                })
                .build();
    }

    /** Repeat row: first item of the three list tabs, fixed position. */
    private Row buildRepeatRow(Context context) {
        return new Row.Builder()
                .setTitle(repeatLabel(context))
                .setImage(ArtLoader.categoryIcon(context, repeatIconRes()))
                .setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick() {
                        RepeatControl.cycle();
                    }
                })
                .build();
    }

    private static CharSequence repeatLabel(Context context) {
        int mode = RepeatControl.mode();
        if (mode == C.REPEAT_MODE_ALL) {
            return context.getString(R.string.jw_repeat_all);
        }
        if (mode == C.REPEAT_MODE_ONE) {
            return context.getString(R.string.jw_repeat_one);
        }
        return context.getString(R.string.jw_repeat_off);
    }

    /** Mode-specific icon res; ic_repeat_* vectors ship with seam A (plan §3). */
    private static int repeatIconRes() {
        int mode = RepeatControl.mode();
        if (mode == C.REPEAT_MODE_ALL) {
            return R.drawable.ic_repeat_all;
        }
        if (mode == C.REPEAT_MODE_ONE) {
            return R.drawable.ic_repeat_one;
        }
        return R.drawable.ic_repeat_off;
    }

    // ---- shared helpers ----

    /**
     * Tab-content error state: a BARE MessageTemplate. Plan fact 6 forbids
     * titles on tab content, so StateScreens.errorRetryable (which sets a
     * title) is not usable here; retry rides a MessageTemplate action.
     */
    private Template errorContent(CarContext context, final Runnable retry) {
        return new MessageTemplate.Builder(context.getString(R.string.jw_error_generic_body))
                .addAction(new Action.Builder()
                        .setTitle(context.getString(R.string.jw_action_try_again))
                        .setOnClickListener(new OnClickListener() {
                            @Override
                            public void onClick() {
                                retry.run();
                            }
                        })
                        .build())
                .build();
    }

    /** Mirrors RootScreen/CatalogScreen nameOf (R4 duplication, accepted). */
    private static CharSequence nameOf(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "" : name.trim();
    }
}