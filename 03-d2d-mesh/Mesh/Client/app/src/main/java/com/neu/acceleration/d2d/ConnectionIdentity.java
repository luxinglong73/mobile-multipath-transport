package com.neu.acceleration.d2d;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.CRC32;

public final class ConnectionIdentity {
    private final UUID sessionId;
    private final String androidId;
    private final int connSeq;

    public ConnectionIdentity(UUID sessionId, String androidId) {
        requireIdentity(sessionId, androidId);
        this.sessionId = sessionId;
        this.androidId = androidId;
        this.connSeq = deriveConnSeq(sessionId, androidId);
    }

    public static int deriveConnSeq(UUID sessionId, String androidId) {
        requireIdentity(sessionId, androidId);
        CRC32 crc32 = new CRC32();
        crc32.update((sessionId.toString() + "\0" + androidId).getBytes(StandardCharsets.UTF_8));
        int value = (int) (crc32.getValue() & 0x7fffffffL);
        return value == 0 ? 1 : value;
    }

    private static void requireIdentity(UUID sessionId, String androidId) {
        if (sessionId == null || androidId == null || androidId.trim().isEmpty()) {
            throw new IllegalArgumentException("sessionId and androidId are required");
        }
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public String getAndroidId() {
        return androidId;
    }

    public int getConnSeq() {
        return connSeq;
    }
}
