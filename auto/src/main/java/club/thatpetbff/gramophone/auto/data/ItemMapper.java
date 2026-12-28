/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.data;

import androidx.media3.common.MediaMetadata;

import org.jellyfin.apiclient.model.dto.BaseItemDto;
import org.jellyfin.apiclient.model.dto.BaseItemType;
import org.jellyfin.apiclient.model.dto.NameIdPair;
import org.jellyfin.apiclient.model.entities.ImageType;

import java.util.HashMap;

/**
 * Maps {@link BaseItemDto} to media3 {@link MediaMetadata} (plan §3). Null-safe
 * throughout; art URL selection mirrors :app's Song.getPrimaryImageItemId
 * (album primary tag → album id, own primary tag → item id, else the parent
 * primary image item id) and the URL shape mirrors what :app's image loading
 * resolves to ({@code /Items/{id}/Images/Primary}).
 *
 * <p>Remote art URIs need {@code android.net.Uri} at call time, so the art URL
 * is exposed as a String; S2's art loader turns it into a {@code CarIcon}.
 */
public final class ItemMapper {

    private ItemMapper() {
    }

    public static MediaMetadata toMediaMetadata(BaseItemDto item) {
        if (item == null) {
            return null;
        }

        MediaMetadata.Builder builder = new MediaMetadata.Builder();
        builder.setTitle(nameOrPlaceholder(item));
        builder.setArtist(firstArtistName(item));
        builder.setAlbumTitle(item.getAlbum());
        builder.setDurationMs(durationMs(item));

        Integer track = item.getIndexNumber();
        if (track != null) {
            builder.setTrackNumber(track);
        }
        Integer disc = item.getParentIndexNumber();
        if (disc != null) {
            builder.setDiscNumber(disc);
        }
        Integer year = item.getProductionYear();
        if (year != null) {
            builder.setYear(year);
        }

        builder.setMediaType(mediaTypeFor(item.getBaseItemType()));
        builder.setIsPlayable(item.getBaseItemType() == BaseItemType.Audio);
        builder.setIsBrowsable(isBrowsable(item.getBaseItemType()));
        return builder.build();
    }

    /**
     * Primary-image item id for {@code item}, mirroring :app Song's
     * getPrimaryImageItemId; null when the item can have no art.
     */
    public static String artworkItemId(BaseItemDto item) {
        if (item == null) {
            return null;
        }
        if (item.getAlbumPrimaryImageTag() != null && item.getAlbumId() != null) {
            return item.getAlbumId();
        }
        HashMap<ImageType, String> imageTags = item.getImageTags();
        if (imageTags != null && imageTags.containsKey(ImageType.Primary)) {
            return item.getId();
        }
        return item.getParentPrimaryImageItemId();
    }

    /**
     * Full primary-image URL for {@code item}, or null when there is no art.
     * {@code baseUrl} is the server URL from the shared :app preferences —
     * never hardcoded (order guardrail).
     */
    public static String artUrl(String baseUrl, BaseItemDto item) {
        String artItemId = artworkItemId(item);
        if (baseUrl == null || baseUrl.isEmpty() || artItemId == null || artItemId.isEmpty()) {
            return null;
        }
        return baseUrl + "/Items/" + artItemId + "/Images/Primary";
    }

    private static String nameOrPlaceholder(BaseItemDto item) {
        String name = item.getName();
        return name == null || name.trim().isEmpty() ? "Unknown item" : name.trim();
    }

    private static String firstArtistName(BaseItemDto item) {
        String fromArtistItems = firstName(item.getArtistItems());
        if (fromArtistItems != null) {
            return fromArtistItems;
        }
        return firstName(item.getAlbumArtists());
    }

    private static String firstName(java.util.ArrayList<NameIdPair> pairs) {
        if (pairs == null || pairs.isEmpty()) {
            return null;
        }
        NameIdPair first = pairs.get(0);
        return first == null ? null : first.getName();
    }

    private static Long durationMs(BaseItemDto item) {
        Long ticks = item.getRunTimeTicks();
        return ticks == null ? null : ticks / 10000;
    }

    private static int mediaTypeFor(BaseItemType type) {
        if (type == null) {
            return MediaMetadata.MEDIA_TYPE_MIXED;
        }
        switch (type) {
            case Audio:
                return MediaMetadata.MEDIA_TYPE_MUSIC;
            case MusicAlbum:
                return MediaMetadata.MEDIA_TYPE_ALBUM;
            case MusicArtist:
                return MediaMetadata.MEDIA_TYPE_ARTIST;
            case Playlist:
                return MediaMetadata.MEDIA_TYPE_PLAYLIST;
            case MusicGenre:
            case Genre:
                return MediaMetadata.MEDIA_TYPE_GENRE;
            case UserView:
                return MediaMetadata.MEDIA_TYPE_FOLDER_MIXED;
            default:
                return MediaMetadata.MEDIA_TYPE_MIXED;
        }
    }

    private static boolean isBrowsable(BaseItemType type) {
        if (type == null) {
            return false;
        }
        switch (type) {
            case MusicAlbum:
            case MusicArtist:
            case Playlist:
            case MusicGenre:
            case Genre:
            case UserView:
            case Folder:
                return true;
            default:
                return false;
        }
    }
}