package com.neu.acceleration.d2d;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class D2dSessionDescriptor {
    public static final int VERSION = 1;
    private static final String PREFIX = "splb-d2d://join?";

    private final int version;
    private final UUID sessionId;
    private final D2dScenario scenario;
    private final String meshUri;
    private final boolean legacy;

    public D2dSessionDescriptor(UUID sessionId, D2dScenario scenario, String meshUri) {
        this(VERSION, sessionId, scenario, meshUri, false);
    }

    private D2dSessionDescriptor(int version, UUID sessionId, D2dScenario scenario,
                                 String meshUri, boolean legacy) {
        if (version != VERSION || sessionId == null || scenario == null
                || meshUri == null || meshUri.isEmpty()) {
            throw new IllegalArgumentException("Invalid D2D session descriptor");
        }
        this.version = version;
        this.sessionId = sessionId;
        this.scenario = scenario;
        this.meshUri = meshUri;
        this.legacy = legacy;
    }

    public String encode() {
        String encodedMesh = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(meshUri.getBytes(StandardCharsets.UTF_8));
        return PREFIX + "v=" + version
                + "&session=" + sessionId
                + "&scenario=" + scenario.name()
                + "&mesh=" + encodedMesh;
    }

    public static D2dSessionDescriptor decode(String payload) {
        if (payload == null || payload.isEmpty()) {
            throw new IllegalArgumentException("D2D session payload is required");
        }
        if (!payload.startsWith("splb-d2d://")) {
            UUID legacySession = UUID.nameUUIDFromBytes(payload.getBytes(StandardCharsets.UTF_8));
            return new D2dSessionDescriptor(VERSION, legacySession,
                    D2dScenario.TWO_HELP_ONE, payload, true);
        }

        try {
            URI uri = URI.create(payload);
            if (!"splb-d2d".equals(uri.getScheme()) || !"join".equals(uri.getHost())
                    || (uri.getPath() != null && !uri.getPath().isEmpty())) {
                throw new IllegalArgumentException("Unsupported D2D join URI");
            }
            Map<String, String> values = parseQuery(uri.getRawQuery());
            int version = Integer.parseInt(required(values, "v"));
            if (version != VERSION) {
                throw new IllegalArgumentException("Unsupported D2D descriptor version: " + version);
            }
            UUID sessionId = UUID.fromString(required(values, "session"));
            D2dScenario scenario = D2dScenario.valueOf(required(values, "scenario"));
            byte[] meshBytes = Base64.getUrlDecoder().decode(required(values, "mesh"));
            String meshUri = new String(meshBytes, StandardCharsets.UTF_8);
            return new D2dSessionDescriptor(version, sessionId, scenario, meshUri, false);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid D2D session payload", e);
        }
    }

    private static Map<String, String> parseQuery(String query) {
        if (query == null || query.isEmpty()) {
            throw new IllegalArgumentException("D2D join query is required");
        }
        Map<String, String> values = new HashMap<>();
        for (String item : query.split("&")) {
            int separator = item.indexOf('=');
            if (separator <= 0 || separator == item.length() - 1) {
                throw new IllegalArgumentException("Invalid D2D query item");
            }
            String previous = values.put(item.substring(0, separator), item.substring(separator + 1));
            if (previous != null) {
                throw new IllegalArgumentException("Duplicate D2D query item");
            }
        }
        return values;
    }

    private static String required(Map<String, String> values, String key) {
        String value = values.get(key);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("Missing D2D query value: " + key);
        }
        return value;
    }

    public D2dTrafficRole getCreatorRole() {
        return scenario == D2dScenario.ONE_HELP_TWO
                ? D2dTrafficRole.RELAY_PROVIDER : D2dTrafficRole.BENEFICIARY;
    }

    public D2dTrafficRole getJoinerRole() {
        return scenario == D2dScenario.ONE_HELP_TWO
                ? D2dTrafficRole.BENEFICIARY : D2dTrafficRole.RELAY_PROVIDER;
    }

    public int getVersion() {
        return version;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public D2dScenario getScenario() {
        return scenario;
    }

    public String getMeshUri() {
        return meshUri;
    }

    public boolean isLegacy() {
        return legacy;
    }
}
