package com.neu.acceleration.d2d;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.Assert.assertEquals;

public class PeerHelloCodecTest {
    private static final UUID SESSION_ID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Test
    public void requestRoundTripsAllFieldsIncludingUnicodeAndroidId() {
        PeerHelloCodec.Request request = new PeerHelloCodec.Request(
            0x0a010203, SESSION_ID, "设备-A/ß");

        byte[] payload = PeerHelloCodec.encodeRequest(request);
        PeerHelloCodec.Request decoded = PeerHelloCodec.decodeRequest(payload);

        assertEquals(PeerHelloCodec.VERSION, payload[0]);
        assertEquals(PeerHelloCodec.KIND_REQUEST, payload[1]);
        assertEquals(request.getVirtualAddress(), decoded.getVirtualAddress());
        assertEquals(request.getSessionId(), decoded.getSessionId());
        assertEquals(request.getAndroidId(), decoded.getAndroidId());
    }

    @Test
    public void everyResponseStatusRoundTrips() {
        for (PeerHelloCodec.Status status : PeerHelloCodec.Status.values()) {
            byte[] payload = PeerHelloCodec.encodeResponse(new PeerHelloCodec.Response(status));
            PeerHelloCodec.Response decoded = PeerHelloCodec.decodeResponse(payload);

            assertEquals(3, payload.length);
            assertEquals(PeerHelloCodec.VERSION, payload[0]);
            assertEquals(PeerHelloCodec.KIND_RESPONSE, payload[1]);
            assertEquals(status, decoded.getStatus());
        }
    }

    @Test
    public void requestRejectsInvalidVersionKindLengthUtf8AndTrailingBytes() {
        byte[] valid = PeerHelloCodec.encodeRequest(
            new PeerHelloCodec.Request(42, SESSION_ID, "android-A"));

        byte[] invalidVersion = valid.clone();
        invalidVersion[0] = 2;
        expectIllegalArgument(() -> PeerHelloCodec.decodeRequest(invalidVersion));

        byte[] invalidKind = valid.clone();
        invalidKind[1] = PeerHelloCodec.KIND_RESPONSE;
        expectIllegalArgument(() -> PeerHelloCodec.decodeRequest(invalidKind));

        expectIllegalArgument(() -> PeerHelloCodec.decodeRequest(Arrays.copyOf(valid, valid.length - 1)));
        expectIllegalArgument(() -> PeerHelloCodec.decodeRequest(Arrays.copyOf(valid, valid.length + 1)));
        expectIllegalArgument(() -> PeerHelloCodec.decodeRequest(null));

        ByteBuffer malformedUtf8 = ByteBuffer.allocate(25);
        malformedUtf8.put(PeerHelloCodec.VERSION);
        malformedUtf8.put(PeerHelloCodec.KIND_REQUEST);
        malformedUtf8.putInt(42);
        malformedUtf8.putLong(SESSION_ID.getMostSignificantBits());
        malformedUtf8.putLong(SESSION_ID.getLeastSignificantBits());
        malformedUtf8.putShort((short) 1);
        malformedUtf8.put((byte) 0xc3);
        expectIllegalArgument(() -> PeerHelloCodec.decodeRequest(malformedUtf8.array()));
    }

    @Test
    public void responseRejectsInvalidVersionKindStatusAndLength() {
        byte[] valid = PeerHelloCodec.encodeResponse(
            new PeerHelloCodec.Response(PeerHelloCodec.Status.ACCEPTED));

        byte[] invalidVersion = valid.clone();
        invalidVersion[0] = 2;
        expectIllegalArgument(() -> PeerHelloCodec.decodeResponse(invalidVersion));

        byte[] invalidKind = valid.clone();
        invalidKind[1] = PeerHelloCodec.KIND_REQUEST;
        expectIllegalArgument(() -> PeerHelloCodec.decodeResponse(invalidKind));

        byte[] invalidStatus = valid.clone();
        invalidStatus[2] = 99;
        expectIllegalArgument(() -> PeerHelloCodec.decodeResponse(invalidStatus));

        expectIllegalArgument(() -> PeerHelloCodec.decodeResponse(new byte[2]));
        expectIllegalArgument(() -> PeerHelloCodec.decodeResponse(new byte[4]));
        expectIllegalArgument(() -> PeerHelloCodec.decodeResponse(null));
    }

    @Test
    public void encoderRejectsInvalidObjectsAndEmptyIdentity() {
        expectIllegalArgument(() -> PeerHelloCodec.encodeRequest(null));
        expectIllegalArgument(() -> new PeerHelloCodec.Request(1, null, "android-A"));
        expectIllegalArgument(() -> new PeerHelloCodec.Request(1, SESSION_ID, null));
        expectIllegalArgument(() -> new PeerHelloCodec.Request(1, SESSION_ID, ""));
        expectIllegalArgument(() -> PeerHelloCodec.encodeResponse(null));
        expectIllegalArgument(() -> new PeerHelloCodec.Response(null));
    }

    private static void expectIllegalArgument(ThrowingRunnable runnable) {
        try {
            runnable.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException");
    }

    private interface ThrowingRunnable {
        void run();
    }
}
