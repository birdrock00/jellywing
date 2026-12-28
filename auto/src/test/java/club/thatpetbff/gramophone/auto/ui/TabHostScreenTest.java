/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.car.app.OnClickDelegate;
import androidx.car.app.OnDoneCallback;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.GridItem;
import androidx.car.app.model.GridTemplate;
import androidx.car.app.model.Item;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Tab;
import androidx.car.app.model.TabTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.testing.TestCarContext;
import androidx.media3.common.C;
import androidx.test.core.app.ApplicationProvider;

import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import club.thatpetbff.gramophone.auto.R;
import club.thatpetbff.gramophone.auto.data.InMemoryJellyfinApi;
import club.thatpetbff.gramophone.auto.data.JellyfinApi;
import club.thatpetbff.gramophone.auto.data.LibraryQuery;
import club.thatpetbff.gramophone.auto.data.PageResult;
import club.thatpetbff.gramophone.auto.playback.RepeatControl;

/**
 * Gate for jellywing-auto-bottombar B1–B5 (plan §5): drives the real
 * {@link TabHostScreen} on a real Android framework runtime against the stub
 * Jellyfin API. Harness mirrors {@code CarAppBrowseSearchTest} exactly —
 * {@code TestCarContext.createCarContext}, {@code InMemoryJellyfinApi}
 * (callbacks fire inline, so every tab resolves synchronously and is never
 * stuck loading), {@code @Config(sdk = 35)} (Robolectric 4.14 max).
 *
 * <p>Per-tab content is asserted through the package-visible
 * {@link TabHostScreen#contentFor(String)} seam (plan §5 B1) so tests never
 * depend on host tab callbacks. Playback itself stays host-dependent
 * (predecessor L5); these tests prove templates + navigation + state
 * reflection only. {@link RepeatControl} state is static, so it is reset in
 * @Before AND @After (plan §5: resetForTests for hygiene).
 */
@RunWith(RobolectricTestRunner.class)
// Robolectric 4.14 supports up to API 35; the module targets 36. The framework
// surface these screens use is identical, so pin the newest supported SDK.
@Config(sdk = 35)
public class TabHostScreenTest {

    private TestCarContext carContext;
    private JellyfinApi api;
    private Nav nav;
    private ScreenManager screenManager;

    @Before
    public void setUp() {
        Context target = ApplicationProvider.getApplicationContext();
        carContext = TestCarContext.createCarContext(target);
        // Stub API: InMemoryJellyfinApi invokes its callbacks inline, so the
        // tab contents resolve synchronously and are never stuck loading.
        api = new InMemoryJellyfinApi();
        screenManager = carContext.getCarService(ScreenManager.class);
        assertNotNull("TestCarContext must provide a ScreenManager car service", screenManager);
        nav = new Nav(screenManager);
        RepeatControl.resetForTests();
    }

    @After
    public void tearDown() {
        // Static repeat state must not leak across tests (plan risk R6).
        RepeatControl.resetForTests();
    }

    /** B1: the root builds a TabTemplate with the four tabs, library active, APP_ICON header. */
    @Test
    public void tabHostBuildsTabTemplateWithFourTabs() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        Template template = tabHost.onGetTemplate();
        assertNotNull("TabHostScreen must return a template", template);
        assertTrue("TabHostScreen must build a TabTemplate, got " + template.getClass().getName(),
                template instanceof TabTemplate);
        TabTemplate tabTemplate = (TabTemplate) template;
        List<Tab> tabs = tabTemplate.getTabs();
        assertNotNull("TabTemplate must carry a tab list", tabs);
        assertEquals("TabTemplate must carry exactly four tabs (plan fact 3 caps tabs at 4)",
                4, tabs.size());
        assertEquals(carContext.getString(R.string.jw_tab_library),
                tabs.get(0).getTitle().toString());
        assertEquals("library", tabs.get(0).getContentId());
        assertEquals(carContext.getString(R.string.jw_tab_search),
                tabs.get(1).getTitle().toString());
        assertEquals("search", tabs.get(1).getContentId());
        assertEquals(carContext.getString(R.string.jw_tab_favorites),
                tabs.get(2).getTitle().toString());
        assertEquals("favorites", tabs.get(2).getContentId());
        assertEquals(carContext.getString(R.string.jw_tab_playlists),
                tabs.get(3).getTitle().toString());
        assertEquals("playlists", tabs.get(3).getContentId());
        assertEquals("Library tab is the default active content (plan §1)",
                "library", tabTemplate.getActiveTabContentId());
        // Plan fact 5: the TabTemplate header action must be Action.TYPE_APP_ICON
        // or build() throws; 1.7.0 exposes that type only as the prebuilt
        // Action.APP_ICON (Action.Builder has no setType), so identity with the
        // constant IS the type assertion.
        assertSame("Tab header action must be the prebuilt Action.APP_ICON",
                Action.APP_ICON, tabTemplate.getHeaderAction());
    }

    /** B1: the library grid carries the persistent controls + recents + six frozen tiles. */
    @Test
    public void libraryContentCarriesPersistentControls() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        Template content = tabHost.contentFor(TabHostScreen.CONTENT_LIBRARY);
        assertNotNull("Library tab content must exist", content);
        assertTrue("Library tab content must be a GridTemplate, got "
                + content.getClass().getName(), content instanceof GridTemplate);
        GridTemplate grid = (GridTemplate) content;
        assertNotNull("Library grid must carry an item list", grid.getSingleList());
        List<Item> items = grid.getSingleList().getItems();
        // 3 control tiles + 3 stub recents + 6 category tiles = 12 (stub API).
        assertTrue("Library grid must carry controls + recents + six tiles (>= 9), got "
                + items.size(), items.size() >= 9);
        assertEquals("First Library grid item must be the repeat control",
                repeatLabel(), ((GridItem) items.get(0)).getTitle().toString());
        List<String> titles = new ArrayList<String>();
        for (Item item : items) {
            titles.add(((GridItem) item).getTitle().toString());
        }
        assertTrue("Library grid must carry the re-homed Now-playing tile",
                titles.contains(carContext.getString(R.string.jw_action_now_playing)));
        assertTrue("Library grid must carry the re-homed Libraries tile",
                titles.contains(carContext.getString(R.string.jw_action_libraries)));
        // B6: the six category tiles keep RootScreen's frozen order — scan past
        // the repeat control and require the TILE_TITLE_RES titles in order.
        int expected = 0;
        for (int i = 1; i < items.size() && expected < RootScreen.TILE_KINDS.length; i++) {
            if (titles.get(i).equals(carContext.getString(RootScreen.TILE_TITLE_RES[expected]))) {
                expected++;
            }
        }
        assertEquals("All six category tiles must appear in frozen order after controls+recents",
                RootScreen.TILE_KINDS.length, expected);
    }

    /** B1/B5: the search tab's first row is the repeat control. */
    @Test
    public void searchTabContentCarriesRepeatRow() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        Template content = tabHost.contentFor(TabHostScreen.CONTENT_SEARCH);
        assertTrue("Search tab content must be a ListTemplate, got "
                + content.getClass().getName(), content instanceof ListTemplate);
        List<Item> rows = ((ListTemplate) content).getSingleList().getItems();
        assertEquals("Search tab = repeat row + landing row", 2, rows.size());
        assertEquals("First Search row must be the repeat control",
                repeatLabel(), ((Row) rows.get(0)).getTitle().toString());
        assertEquals("Second Search row must be the landing row",
                carContext.getString(R.string.jw_search_landing),
                ((Row) rows.get(1)).getTitle().toString());
    }

    /** B1/B5: the favorites tab's first row is the repeat control. */
    @Test
    public void favoritesTabContentCarriesRepeatRow() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        Template content = tabHost.contentFor(TabHostScreen.CONTENT_FAVORITES);
        assertTrue("Favorites tab content must be a ListTemplate, got "
                + content.getClass().getName(), content instanceof ListTemplate);
        List<Item> rows = ((ListTemplate) content).getSingleList().getItems();
        assertTrue("Favorites tab must carry the repeat row plus data rows, got "
                + rows.size(), rows.size() >= 2);
        assertEquals("First Favorites row must be the repeat control",
                repeatLabel(), ((Row) rows.get(0)).getTitle().toString());
    }

    /** B1/B5: the playlists tab's first row is the repeat control. */
    @Test
    public void playlistsTabContentCarriesRepeatRow() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        Template content = tabHost.contentFor(TabHostScreen.CONTENT_PLAYLISTS);
        assertTrue("Playlists tab content must be a ListTemplate, got "
                + content.getClass().getName(), content instanceof ListTemplate);
        List<Item> rows = ((ListTemplate) content).getSingleList().getItems();
        assertTrue("Playlists tab must carry the repeat row plus data rows, got "
                + rows.size(), rows.size() >= 2);
        assertEquals("First Playlists row must be the repeat control",
                repeatLabel(), ((Row) rows.get(0)).getTitle().toString());
    }

    /** B2: the search landing row pushes the reused SearchScreen onto the stack. */
    @Test
    public void searchLandingRowPushesSearchScreen() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        List<Item> rows = ((ListTemplate) tabHost.contentFor(TabHostScreen.CONTENT_SEARCH))
                .getSingleList().getItems();
        int before = nav.stackSize();
        click(rows.get(1));
        assertEquals("Search landing row must push SearchScreen", before + 1, nav.stackSize());
        Screen top = screenManager.getTop();
        assertNotNull("Pushed screen must become the stack top", top);
        assertTrue("Top screen after the landing row must be SearchScreen, got "
                        + top.getClass().getName(),
                top instanceof SearchScreen);
    }

    /** B3: the favorites tab lists the stub favorites; a row click never throws with a null player. */
    @Test
    public void favoritesTabListsStubFavorites() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        List<Item> rows = ((ListTemplate) tabHost.contentFor(TabHostScreen.CONTENT_FAVORITES))
                .getSingleList().getItems();
        // Repeat row + at least one stub favorite (InMemoryJellyfinApi seeds 3).
        assertTrue("Favorites tab must list at least one stub favorite, got "
                + rows.size(), rows.size() >= 2);
        final List<String> expectedNames = new ArrayList<String>();
        api.page(new LibraryQuery(LibraryQuery.Kind.FAVORITES, null, null, 0,
                CatalogScreen.PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        for (BaseItemDto item : result.getItems()) {
                            expectedNames.add(item.getName());
                        }
                    }

                    @Override
                    public void onError(Exception error) {
                        throw new AssertionError("stub FAVORITES page call failed", error);
                    }
                });
        assertFalse("The stub API must seed favorites for this gate", expectedNames.isEmpty());
        Row firstData = (Row) rows.get(1);
        assertTrue("First favorites data row must be a stub favorite: " + firstData.getTitle(),
                expectedNames.contains(firstData.getTitle().toString()));
        // Tap-to-play with no live player must be a documented no-op, not a
        // crash (playTrack null-guards; plan B3 "no-throw with null player").
        click(firstData);
    }

    /** B4: the playlists tab lists the stub playlists. */
    @Test
    public void playlistsTabListsStubPlaylists() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        List<Item> rows = ((ListTemplate) tabHost.contentFor(TabHostScreen.CONTENT_PLAYLISTS))
                .getSingleList().getItems();
        // Repeat row + the two seeded playlists ("Road Trip", "Chill Evening").
        assertTrue("Playlists tab must list the stub playlists, got " + rows.size(),
                rows.size() >= 3);
        final List<String> expectedNames = new ArrayList<String>();
        api.page(new LibraryQuery(LibraryQuery.Kind.PLAYLISTS, null, null, 0,
                CatalogScreen.PAGE_SIZE, LibraryQuery.Sort.NAME),
                new JellyfinApi.Callback<PageResult<BaseItemDto>>() {
                    @Override
                    public void onSuccess(PageResult<BaseItemDto> result) {
                        for (BaseItemDto item : result.getItems()) {
                            expectedNames.add(item.getName());
                        }
                    }

                    @Override
                    public void onError(Exception error) {
                        throw new AssertionError("stub PLAYLISTS page call failed", error);
                    }
                });
        assertEquals("The stub API must seed two playlists", 2, expectedNames.size());
        List<String> titles = new ArrayList<String>();
        for (Item row : rows) {
            titles.add(((Row) row).getTitle().toString());
        }
        assertTrue("Playlists tab must carry every stub playlist: " + titles,
                titles.containsAll(expectedNames));
    }

    /** B4: a playlist row pushes PlaylistScreen onto the stack (CatalogScreen click parity). */
    @Test
    public void playlistsRowPushesPlaylistScreen() {
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        List<Item> rows = ((ListTemplate) tabHost.contentFor(TabHostScreen.CONTENT_PLAYLISTS))
                .getSingleList().getItems();
        Row playlistRow = (Row) rows.get(1); // first playlist after the repeat row
        int before = nav.stackSize();
        click(playlistRow);
        assertEquals("Playlist row must push PlaylistScreen", before + 1, nav.stackSize());
        Screen top = screenManager.getTop();
        assertNotNull("Pushed screen must become the stack top", top);
        assertTrue("Top screen after a playlist row must be PlaylistScreen, got "
                        + top.getClass().getName(),
                top instanceof PlaylistScreen);
    }

    /** B5: the repeat control's label reflects each cycle step (OFF→ALL→ONE, plan A2). */
    @Test
    public void repeatRowReflectsMode() {
        // Belt-and-braces: @Before already reset; the plan names both hooks.
        RepeatControl.resetForTests();
        TabHostScreen tabHost = new TabHostScreen(carContext, api, nav);
        assertEquals("Repeat starts OFF (predecessor L2 baseline)",
                C.REPEAT_MODE_OFF, RepeatControl.mode());
        RepeatControl.cycle(); // OFF -> ALL
        assertEquals(C.REPEAT_MODE_ALL, RepeatControl.mode());
        assertEquals("Repeat row must reflect ALL after one cycle",
                carContext.getString(R.string.jw_repeat_all),
                firstRowTitle(tabHost, TabHostScreen.CONTENT_SEARCH));
        RepeatControl.cycle(); // ALL -> ONE
        assertEquals(C.REPEAT_MODE_ONE, RepeatControl.mode());
        assertEquals("Repeat row must reflect ONE after two cycles",
                carContext.getString(R.string.jw_repeat_one),
                firstRowTitle(tabHost, TabHostScreen.CONTENT_SEARCH));
        // Icon swap (ic_repeat_off/all/one) is asserted by code review — a
        // CarIcon equality check is not a stable oracle (plan §5 B5 note).
    }

    // ---- helpers ----

    /**
     * Delivers a click through the row's REAL public click path. car-app
     * 1.7.0 does not expose the OnClickListener set on a Row (there is no
     * Row.getOnClickListener); the head unit delivers clicks via
     * Row.getOnClickDelegate().sendClick(OnDoneCallback), so the gate drives
     * the same delegate the host uses (verified against the frozen
     * car/app/app/api/1.7.0-beta03.txt surface: Row.getOnClickDelegate()
     * returns OnClickDelegate{isParkedOnly, sendClick(OnDoneCallback)}).
     * OnDoneCallback has default methods, so an empty anonymous subclass is
     * a valid no-op completion callback.
     */
    private void click(Row row) {
        OnClickDelegate delegate = row.getOnClickDelegate();
        assertNotNull("Row must carry a click delegate", delegate);
        delegate.sendClick(new OnDoneCallback() {});
    }

    /** First row title of a list-tab content (the repeat control's slot). */
    private String firstRowTitle(TabHostScreen tabHost, String contentId) {
        List<Item> rows = ((ListTemplate) tabHost.contentFor(contentId)).getSingleList().getItems();
        return ((Row) rows.get(0)).getTitle().toString();
    }

    /** The repeat label for the current static mode (same mapping as TabHostScreen). */
    private String repeatLabel() {
        int mode = RepeatControl.mode();
        if (mode == C.REPEAT_MODE_ALL) {
            return carContext.getString(R.string.jw_repeat_all);
        }
        if (mode == C.REPEAT_MODE_ONE) {
            return carContext.getString(R.string.jw_repeat_one);
        }
        return carContext.getString(R.string.jw_repeat_off);
    }
}