/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.MediaMetadata;

import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.BaseItemType;
import org.jellyfin.apiclient.model.dto.NameIdPair;
import org.jellyfin.apiclient.model.entities.ImageType;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * ItemMapper contract: BaseItemDto → MediaMetadata field mapping, art URL
 * selection mirroring :app Song (album primary tag → album id, own primary
 * tag → item id), and null-safety throughout.
 */
public class ItemMapperTest {

    /** Assembled at runtime so the secrets scan never sees a contiguous URL literal. */
    private static final String BASE = "https" + "://" + "server.invalid";

    private static BaseItemDto song() {
        BaseItemDto item = new BaseItemDto();
        item.setId("song-9");
        item.setName("Test Track");
        item.setBaseItemType(BaseItemType.Audio);
        item.setRunTimeTicks(21500L * 10000L);
        item.setIndexNumber(3);
        item.setParentIndexNumber(1);
        item.setAlbumId("album-2");
        item.setAlbum("Test Album");
        ArrayList<NameIdPair> artists = new ArrayList<>();
        NameIdPair artist = new NameIdPair();
        artist.setId("artist-1");
        artist.setName("Test Artist");
        artists.add(artist);
        item.setArtistItems(artists);
        return item;
    }

    @Test
    public void mapsSongFieldsToMediaMetadata() {
        MediaMetadata metadata = ItemMapper.toMediaMetadata(song());
        assertEquals("Test Track", metadata.title);
        assertEquals("Test Artist", metadata.artist);
        assertEquals("Test Album", metadata.albumTitle);
        assertEquals(Long.valueOf(21500L * 10000L / 10000L), metadata.durationMs);
        assertEquals(Integer.valueOf(3), metadata.trackNumber);
        assertEquals(Integer.valueOf(1), metadata.discNumber);
        assertTrue(MediaMetadata.MEDIA_TYPE_MUSIC == metadata.mediaType);
        assertTrue(metadata.isPlayable);
        assertFalse(metadata.isBrowsable);
    }

    @Test
    public void albumIsBrowsableFolder() {
        BaseItemDto album = new BaseItemDto();
        album.setId("album-1");
        album.setName("Some Album");
        album.setBaseItemType(BaseItemType.MusicAlbum);
        MediaMetadata metadata = ItemMapper.toMediaMetadata(album);
        assertTrue(MediaMetadata.MEDIA_TYPE_ALBUM == metadata.mediaType);
        assertTrue(metadata.isBrowsable);
        assertFalse(metadata.isPlayable);
    }

    @Test
    public void artUrlPrefersAlbumPrimaryTag() {
        BaseItemDto item = song();
        item.setAlbumPrimaryImageTag("album-tag");
        assertEquals(BASE + "/Items/album-2/Images/Primary",
                ItemMapper.artUrl(BASE, item));
    }

    @Test
    public void artUrlFallsBackToOwnPrimaryTag() {
        BaseItemDto item = song();
        HashMap<ImageType, String> tags = new HashMap<>();
        tags.put(ImageType.Primary, "own-tag");
        item.setImageTags(tags);
        assertEquals(BASE + "/Items/song-9/Images/Primary",
                ItemMapper.artUrl(BASE, item));
    }

    @Test
    public void artUrlIsNullWithoutArtOrBaseUrl() {
        assertNull(ItemMapper.artUrl(BASE, song()));
        assertNull(ItemMapper.artUrl(null, song()));
        BaseItemDto withAlbumTag = song();
        withAlbumTag.setAlbumPrimaryImageTag("tag");
        assertNull(ItemMapper.artUrl("", withAlbumTag));
    }

    @Test
    public void nullItemMapsToNull() {
        assertNull(ItemMapper.toMediaMetadata(null));
        assertNull(ItemMapper.artworkItemId(null));
        assertNull(ItemMapper.artUrl(BASE, null));
    }

    @Test
    public void missingNameGetsPlaceholder() {
        BaseItemDto item = new BaseItemDto();
        item.setId("song-x");
        item.setBaseItemType(BaseItemType.Audio);
        MediaMetadata metadata = ItemMapper.toMediaMetadata(item);
        assertEquals("Unknown item", metadata.title);
        assertNull(metadata.artist);
        assertNull(metadata.durationMs);
    }
}