package com.neu.entities.components;

import android.app.Activity;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MainActivityResultPolicyTest {

    @Test
    public void qrScanResultMustNotStartVpnLink() {
        assertFalse(MainActivity.isVpnPermissionGranted(65_536, Activity.RESULT_OK));
    }

    @Test
    public void matchingVpnResultStartsLinkOnlyWhenGranted() {
        assertTrue(MainActivity.isVpnPermissionGranted(
                MainActivity.VPN_PERMISSION_REQUEST_CODE, Activity.RESULT_OK));
        assertFalse(MainActivity.isVpnPermissionGranted(
                MainActivity.VPN_PERMISSION_REQUEST_CODE, Activity.RESULT_CANCELED));
    }

    @Test
    public void relayProviderOpensMonitorInsteadOfStartingVpn() {
        assertEquals(MainActivity.StartAction.OPEN_RELAY_MONITOR,
                MainActivity.resolveStartAction(true, true));
        assertEquals(MainActivity.StartAction.START_VPN,
                MainActivity.resolveStartAction(true, false));
        assertEquals(MainActivity.StartAction.START_VPN,
                MainActivity.resolveStartAction(false, false));
    }

    @Test
    public void relayMonitorExitNeverStopsAcceleration() {
        assertFalse(ChartActivity.shouldStopAcceleration(true));
        assertTrue(ChartActivity.shouldStopAcceleration(false));
    }
}
