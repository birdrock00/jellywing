/* Jellywing Auto — part of Jellywing.
 * SPDX-License-Identifier: GPL-3.0-or-later
 * See LICENSE in the repository root. */
package club.thatpetbff.gramophone.auto.playback;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Universal stream URL + auth headers for the :auto player (ADJ-3). This is a
 * copy-adaptation of :app's {@code util/PlaybackAuthHeaders} and
 * {@code util/MusicUtil.getTranscodeUri} logic — :app is NOT refactored and no
 * :app classes are imported here. Header VALUES contain secrets and must never
 * be logged; only header names may appear in logs.
 *
 * <p>Everything is parameter-injected (base URL, ids, token) so the factory is
 * pure-JVM testable and no server URL or credential is ever hardcoded.
 */
public final class StreamUrlFactory {

    public static final String AUTHORIZATION = "Authorization";
    public static final String LEGACY_AUTHORIZATION = "X-Emby-Authorization";
    public static final String TOKEN_HEADER = "X-MediaBrowser-Token";

    private StreamUrlFactory() {
    }

    /**
     * Build the {@code /Audio/{id}/universal} stream URL. Mirrors :app
     * MusicUtil: UserId, PlaySessionId (stable per item), DeviceId, and ApiKey
     * (capital A/K — Jellyfin 12 rejects the legacy lowercase variant); the
     * ApiKey param is OMITTED when logged out instead of sending a literal
     * null token.
     */
    public static String buildStreamUrl(String baseUrl, String itemId, String userId,
                                        String deviceId, String accessToken) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            throw new IllegalArgumentException("baseUrl must not be empty");
        }
        if (itemId == null || itemId.isEmpty()) {
            throw new IllegalArgumentException("itemId must not be empty");
        }

        StringBuilder builder = new StringBuilder(256);
        builder.append(baseUrl);
        builder.append("/Audio/");
        builder.append(itemId);
        builder.append("/universal");
        builder.append("?UserId=").append(userId == null ? "" : userId);
        builder.append("&PlaySessionId=").append(itemId.hashCode());
        builder.append("&DeviceId=").append(deviceId == null ? "" : deviceId);
        if (accessToken != null && !accessToken.isEmpty()) {
            builder.append("&ApiKey=").append(accessToken);
        }
        return builder.toString();
    }

    /**
     * Build playback headers from discrete client fields (copy-adaptation of
     * :app PlaybackAuthHeaders.build). ExoPlayer fetches the universal stream
     * through its own DataSource, bypassing Volley's auth fix, so the stream
     * request must carry these headers itself or Jellyfin 12 answers 401.
     */
    public static Map<String, String> buildHeaders(String clientName,
                                                   String deviceName,
                                                   String deviceId,
                                                   String appVersion,
                                                   String accessToken) {
        String authParam = buildAuthParam(clientName, deviceName, deviceId, appVersion, accessToken);
        if (authParam == null || authParam.isEmpty()) {
            return Collections.emptyMap();
        }

        String authValue = "MediaBrowser " + authParam;
        Map<String, String> headers = new HashMap<>(3);
        headers.put(AUTHORIZATION, authValue);
        headers.put(LEGACY_AUTHORIZATION, authValue);
        if (accessToken != null && !accessToken.isEmpty()) {
            headers.put(TOKEN_HEADER, accessToken);
        }
        return Collections.unmodifiableMap(headers);
    }

    static String buildAuthParam(String clientName,
                                 String deviceName,
                                 String deviceId,
                                 String appVersion,
                                 String accessToken) {
        StringBuilder param = new StringBuilder();
        appendQuoted(param, "Client", clientName);
        appendQuoted(param, "Device", deviceName);
        appendQuoted(param, "DeviceId", deviceId);
        appendQuoted(param, "Version", appVersion);
        appendQuoted(param, "Token", accessToken);
        return param.toString();
    }

    private static void appendQuoted(StringBuilder out, String key, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        if (out.length() > 0) {
            out.append(", ");
        }
        out.append(key).append("=\"").append(value.replace("\"", "")).append("\"");
    }
}