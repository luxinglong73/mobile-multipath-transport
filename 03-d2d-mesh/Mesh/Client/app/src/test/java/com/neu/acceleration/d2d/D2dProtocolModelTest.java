package com.neu.acceleration.d2d;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class D2dProtocolModelTest {
    private static final UUID SESSION_ID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Test
    public void enumsExposeBothScenariosRolesAndPolicies() {
        assertSame(D2dScenario.ONE_HELP_TWO, D2dScenario.valueOf("ONE_HELP_TWO"));
        assertSame(D2dScenario.TWO_HELP_ONE, D2dScenario.valueOf("TWO_HELP_ONE"));
        assertSame(D2dTrafficRole.BENEFICIARY, D2dTrafficRole.valueOf("BENEFICIARY"));
        assertSame(D2dTrafficRole.RELAY_PROVIDER, D2dTrafficRole.valueOf("RELAY_PROVIDER"));
        assertSame(D2dAccessPolicy.AUTO_AGGREGATE, D2dAccessPolicy.valueOf("AUTO_AGGREGATE"));
        assertSame(D2dAccessPolicy.BORROW_ONLY, D2dAccessPolicy.valueOf("BORROW_ONLY"));
    }

    @Test
    public void connectionIdentityIsStablePositiveAndInputSensitive() {
        ConnectionIdentity first = new ConnectionIdentity(SESSION_ID, "android-A");
        ConnectionIdentity second = new ConnectionIdentity(SESSION_ID, "android-A");
        ConnectionIdentity anotherDevice = new ConnectionIdentity(SESSION_ID, "android-B");
        ConnectionIdentity anotherSession = new ConnectionIdentity(
            UUID.fromString("123e4567-e89b-12d3-a456-426614174001"), "android-A");

        assertEquals(first.getConnSeq(), second.getConnSeq());
        assertEquals(first.getConnSeq(), ConnectionIdentity.deriveConnSeq(SESSION_ID, "android-A"));
        assertTrue(first.getConnSeq() > 0);
        assertNotEquals(first.getConnSeq(), anotherDevice.getConnSeq());
        assertNotEquals(first.getConnSeq(), anotherSession.getConnSeq());
        assertEquals(SESSION_ID, first.getSessionId());
        assertEquals("android-A", first.getAndroidId());
    }

    @Test
    public void connectionIdentityRejectsInvalidInput() {
        expectIllegalArgument(() -> new ConnectionIdentity(null, "android-A"));
        expectIllegalArgument(() -> new ConnectionIdentity(SESSION_ID, null));
        expectIllegalArgument(() -> new ConnectionIdentity(SESSION_ID, ""));
    }

    @Test
    public void descriptorRoundTripsUnicodeAndReservedMeshUriCharacters() {
        String meshUri = "mesh://join/节点 A?ssid=热点 +/%&token=a=b#片段";
        D2dSessionDescriptor original = new D2dSessionDescriptor(
            SESSION_ID, D2dScenario.ONE_HELP_TWO, meshUri);

        String encoded = original.encode();
        D2dSessionDescriptor decoded = D2dSessionDescriptor.decode(encoded);

        assertTrue(encoded.startsWith("splb-d2d://join?"));
        assertFalse(encoded.contains("节点"));
        assertEquals(D2dSessionDescriptor.VERSION, decoded.getVersion());
        assertEquals(SESSION_ID, decoded.getSessionId());
        assertEquals(D2dScenario.ONE_HELP_TWO, decoded.getScenario());
        assertEquals(meshUri, decoded.getMeshUri());
        assertFalse(decoded.isLegacy());
    }

    @Test
    public void descriptorDerivesRolesFromScenario() {
        D2dSessionDescriptor oneHelpsTwo = new D2dSessionDescriptor(
            SESSION_ID, D2dScenario.ONE_HELP_TWO, "mesh://one-helps-two");
        assertEquals(D2dTrafficRole.RELAY_PROVIDER, oneHelpsTwo.getCreatorRole());
        assertEquals(D2dTrafficRole.BENEFICIARY, oneHelpsTwo.getJoinerRole());

        D2dSessionDescriptor twoHelpOne = new D2dSessionDescriptor(
            SESSION_ID, D2dScenario.TWO_HELP_ONE, "mesh://two-help-one");
        assertEquals(D2dTrafficRole.BENEFICIARY, twoHelpOne.getCreatorRole());
        assertEquals(D2dTrafficRole.RELAY_PROVIDER, twoHelpOne.getJoinerRole());
    }

    @Test
    public void rawMeshUriUsesStableLegacyFallback() {
        String rawMeshUri = "mesh://legacy/join?ssid=旧热点 +/%&token=a=b#片段";

        D2dSessionDescriptor first = D2dSessionDescriptor.decode(rawMeshUri);
        D2dSessionDescriptor second = D2dSessionDescriptor.decode(rawMeshUri);

        assertTrue(first.isLegacy());
        assertEquals(D2dSessionDescriptor.VERSION, first.getVersion());
        assertEquals(D2dScenario.TWO_HELP_ONE, first.getScenario());
        assertEquals(rawMeshUri, first.getMeshUri());
        assertEquals(first.getSessionId(), second.getSessionId());
        assertEquals(D2dTrafficRole.BENEFICIARY, first.getCreatorRole());
        assertEquals(D2dTrafficRole.RELAY_PROVIDER, first.getJoinerRole());
    }

    @Test
    public void descriptorRejectsInvalidInputAndUnsupportedVersions() {
        String session = SESSION_ID.toString();
        expectIllegalArgument(() -> new D2dSessionDescriptor(null, D2dScenario.ONE_HELP_TWO, "mesh://join"));
        expectIllegalArgument(() -> new D2dSessionDescriptor(SESSION_ID, null, "mesh://join"));
        expectIllegalArgument(() -> new D2dSessionDescriptor(SESSION_ID, D2dScenario.ONE_HELP_TWO, ""));
        expectIllegalArgument(() -> D2dSessionDescriptor.decode(null));
        expectIllegalArgument(() -> D2dSessionDescriptor.decode(""));
        expectIllegalArgument(() -> D2dSessionDescriptor.decode(
            "splb-d2d://join?v=2&session=" + session
                + "&scenario=TWO_HELP_ONE&mesh=bWVzaDovL2pvaW4"));
        expectIllegalArgument(() -> D2dSessionDescriptor.decode(
            "splb-d2d://join?v=1&session=" + session + "&scenario=TWO_HELP_ONE"));
        expectIllegalArgument(() -> D2dSessionDescriptor.decode(
            "splb-d2d://join?v=1&session=" + session
                + "&scenario=TWO_HELP_ONE&mesh=*"));
        expectIllegalArgument(() -> D2dSessionDescriptor.decode(
            "splb-d2d://other?v=1&session=" + session
                + "&scenario=TWO_HELP_ONE&mesh=bWVzaDovL2pvaW4"));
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
