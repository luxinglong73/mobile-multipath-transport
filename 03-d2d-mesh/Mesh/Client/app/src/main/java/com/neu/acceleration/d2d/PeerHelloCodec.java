package com.neu.acceleration.d2d;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class PeerHelloCodec {
    public static final byte VERSION = 1;
    public static final byte KIND_REQUEST = 0;
    public static final byte KIND_RESPONSE = 1;
    private static final int REQUEST_FIXED_LENGTH = 24;

    private PeerHelloCodec() {
    }

    public enum Status {
        ACCEPTED((byte) 0),
        FULL((byte) 1),
        SESSION_MISMATCH((byte) 2),
        IDENTITY_CONFLICT((byte) 3);

        private final byte code;

        Status(byte code) {
            this.code = code;
        }

        private static Status fromCode(byte code) {
            for (Status status : values()) {
                if (status.code == code) {
                    return status;
                }
            }
            throw new IllegalArgumentException("Unknown PEERHELLO status: " + code);
        }
    }

    public static final class Request {
        private final int virtualAddress;
        private final UUID sessionId;
        private final String androidId;

        public Request(int virtualAddress, UUID sessionId, String androidId) {
            if (sessionId == null || androidId == null || androidId.trim().isEmpty()) {
                throw new IllegalArgumentException("PEERHELLO identity is required");
            }
            this.virtualAddress = virtualAddress;
            this.sessionId = sessionId;
            this.androidId = androidId;
        }

        public int getVirtualAddress() {
            return virtualAddress;
        }

        public UUID getSessionId() {
            return sessionId;
        }

        public String getAndroidId() {
            return androidId;
        }
    }

    public static final class Response {
        private final Status status;

        public Response(Status status) {
            if (status == null) {
                throw new IllegalArgumentException("PEERHELLO status is required");
            }
            this.status = status;
        }

        public Status getStatus() {
            return status;
        }
    }

    public static byte[] encodeRequest(Request request) {
        if (request == null) {
            throw new IllegalArgumentException("PEERHELLO request is required");
        }
        byte[] androidId = request.androidId.getBytes(StandardCharsets.UTF_8);
        if (androidId.length == 0 || androidId.length > 0xffff) {
            throw new IllegalArgumentException("Invalid PEERHELLO Android ID length");
        }
        ByteBuffer buffer = ByteBuffer.allocate(REQUEST_FIXED_LENGTH + androidId.length);
        buffer.put(VERSION);
        buffer.put(KIND_REQUEST);
        buffer.putInt(request.virtualAddress);
        buffer.putLong(request.sessionId.getMostSignificantBits());
        buffer.putLong(request.sessionId.getLeastSignificantBits());
        buffer.putShort((short) androidId.length);
        buffer.put(androidId);
        return buffer.array();
    }

    public static Request decodeRequest(byte[] payload) {
        if (payload == null || payload.length < REQUEST_FIXED_LENGTH + 1) {
            throw new IllegalArgumentException("Invalid PEERHELLO request length");
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        requireHeader(buffer, KIND_REQUEST);
        int virtualAddress = buffer.getInt();
        UUID sessionId = new UUID(buffer.getLong(), buffer.getLong());
        int androidIdLength = Short.toUnsignedInt(buffer.getShort());
        if (androidIdLength == 0 || androidIdLength != buffer.remaining()) {
            throw new IllegalArgumentException("Invalid PEERHELLO Android ID length");
        }
        byte[] androidIdBytes = new byte[androidIdLength];
        buffer.get(androidIdBytes);
        try {
            String androidId = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(androidIdBytes)).toString();
            return new Request(virtualAddress, sessionId, androidId);
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid PEERHELLO Android ID encoding", e);
        }
    }

    public static byte[] encodeResponse(Response response) {
        if (response == null) {
            throw new IllegalArgumentException("PEERHELLO response is required");
        }
        return new byte[]{VERSION, KIND_RESPONSE, response.status.code};
    }

    public static Response decodeResponse(byte[] payload) {
        if (payload == null || payload.length != 3) {
            throw new IllegalArgumentException("Invalid PEERHELLO response length");
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        requireHeader(buffer, KIND_RESPONSE);
        return new Response(Status.fromCode(buffer.get()));
    }

    private static void requireHeader(ByteBuffer buffer, byte expectedKind) {
        byte version = buffer.get();
        byte kind = buffer.get();
        if (version != VERSION || kind != expectedKind) {
            throw new IllegalArgumentException("Unsupported PEERHELLO header");
        }
    }
}
