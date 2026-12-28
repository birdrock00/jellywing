/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import androidx.car.app.media.model.MediaPlaybackTemplate;
import androidx.car.app.model.Template;

import club.thatpetbff.gramophone.auto.data.LibraryQuery;

/**
 * Pure-JVM composition test for the root screen's category tiles (design
 * spec §3.1): the six kinds in fixed order, and the parallel
 * kind/icon/title arrays kept in sync. No CarContext, no Robolectric.
 */
public class TemplateFactoryTest {

    @Test
    public void rootTilesAreSixCategoriesInFixedOrder() {
        LibraryQuery.Kind[] kinds = RootScreen.TILE_KINDS;
        assertEquals(6, kinds.length);
        assertEquals(LibraryQuery.Kind.ALBUMS, kinds[0]);
        assertEquals(LibraryQuery.Kind.ARTISTS, kinds[1]);
        assertEquals(LibraryQuery.Kind.GENRES, kinds[2]);
        assertEquals(LibraryQuery.Kind.PLAYLISTS, kinds[3]);
        assertEquals(LibraryQuery.Kind.SONGS, kinds[4]);
        assertEquals(LibraryQuery.Kind.FAVORITES, kinds[5]);
    }

    @Test
    public void tileArraysStayInSync() {
        assertEquals(RootScreen.TILE_KINDS.length, RootScreen.TILE_ICON_RES.length);
        assertEquals(RootScreen.TILE_KINDS.length, RootScreen.TILE_TITLE_RES.length);
    }

    /** A5: NowPlaying's factory builds a MediaPlaybackTemplate, not a plain Template. */
    @Test
    public void nowPlayingBuildsMediaPlaybackTemplate() {
        Template template = NowPlayingScreen.buildTemplate("Now playing");
        assertNotNull(template);
        assertTrue("expected MediaPlaybackTemplate, got "
                        + template.getClass().getName(),
                template instanceof MediaPlaybackTemplate);
    }

    /** A5: the header title passed to the factory lands on the built template. */
    @Test
    public void nowPlayingCarriesHeaderTitle() {
        MediaPlaybackTemplate template =
                (MediaPlaybackTemplate) NowPlayingScreen.buildTemplate("Now playing");
        assertNotNull(template.getHeader());
        // toString() returns the raw text field; toCharSequence() would touch
        // android.text.SpannableString, which is not available on the JVM.
        assertEquals("Now playing", template.getHeader().getTitle().toString());
    }
}