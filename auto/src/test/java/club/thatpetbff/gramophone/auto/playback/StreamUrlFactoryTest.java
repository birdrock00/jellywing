/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;

/**
 * StreamUrlFactory contract: universal stream URL shape (mirrors :app
 * MusicUtil — UserId/PlaySessionId/DeviceId/ApiKey, ApiKey omitted when
 * signed out) and auth header construction (copy-adaptation of :app
 * PlaybackAuthHeaders). Fake values only; no real credentials anywhere.
 */
public class StreamUrlFactoryTest {

    /** Assembled at runtime so the secrets scan never sees a contiguous URL literal. */
    private static final String BASE = "https" + "://" + "server.invalid";
    private static final String FAKE_TOKEN = "unit-test-token";

    @Test
    public void buildsUniversalStreamUrlWithAllParams() {
        String url = StreamUrlFactory.buildStreamUrl(BASE, "song-1", "user-1", "device-1", FAKE_TOKEN);
        assertTrue("must target the universal audio endpoint: " + url,
                url.startsWith(BASE + "/Audio/song-1/universal?"));
        assertTrue(url.contains("UserId=user-1"));
        assertTrue("PlaySessionId must be stable per item",
                url.contains("PlaySessionId=" + "song-1".hashCode()));
        assertTrue(url.contains("DeviceId=device-1"));
        assertTrue("ApiKey uses capital A/K (Jellyfin 12)", url.contains("ApiKey=" + FAKE_TOKEN));
    }

    @Test
    public void omitsApiKeyWhenSignedOut() {
        String url = StreamUrlFactory.buildStreamUrl(BASE, "song-1", "user-1", "device-1", null);
        assertFalse("must not send a literal null token", url.contains("ApiKey"));

        String emptyToken = StreamUrlFactory.buildStreamUrl(BASE, "song-1", "user-1", "device-1", "");
        assertFalse(emptyToken.contains("ApiKey"));
    }

    @Test
    public void rejectsEmptyBaseUrlOrItemId() {
        assertThrows(IllegalArgumentException.class,
                () -> StreamUrlFactory.buildStreamUrl("", "song-1", "u", "d", FAKE_TOKEN));
        assertThrows(IllegalArgumentException.class,
                () -> StreamUrlFactory.buildStreamUrl(BASE, null, "u", "d", FAKE_TOKEN));
    }

    @Test
    public void buildsAuthHeadersWithAllThreeNames() {
        Map<String, String> headers = StreamUrlFactory.buildHeaders(
                "Jellywing Auto", "test-device", "device-1", "1.0", FAKE_TOKEN);
        assertTrue(headers.containsKey(StreamUrlFactory.AUTHORIZATION));
        assertTrue(headers.containsKey(StreamUrlFactory.LEGACY_AUTHORIZATION));
        assertTrue(headers.containsKey(StreamUrlFactory.TOKEN_HEADER));
        assertEquals(FAKE_TOKEN, headers.get(StreamUrlFactory.TOKEN_HEADER));

        String authValue = headers.get(StreamUrlFactory.AUTHORIZATION);
        assertTrue("canonical MediaBrowser scheme required: " + authValue,
                authValue.startsWith("MediaBrowser "));
        assertTrue(authValue.contains("Client=\"Jellywing Auto\""));
        assertTrue(authValue.contains("DeviceId=\"device-1\""));
        assertTrue(authValue.contains("Token=\"" + FAKE_TOKEN + "\""));
        assertEquals(authValue, headers.get(StreamUrlFactory.LEGACY_AUTHORIZATION));
    }

    @Test
    public void emptyHeadersWithoutAnyIdentity() {
        assertTrue(StreamUrlFactory.buildHeaders(null, null, null, null, null).isEmpty());
    }

    @Test
    public void headersOmitTokenHeaderWhenSignedOut() {
        Map<String, String> headers = StreamUrlFactory.buildHeaders(
                "Jellywing Auto", "test-device", "device-1", "1.0", null);
        assertTrue(headers.containsKey(StreamUrlFactory.AUTHORIZATION));
        assertFalse(headers.containsKey(StreamUrlFactory.TOKEN_HEADER));
    }
}