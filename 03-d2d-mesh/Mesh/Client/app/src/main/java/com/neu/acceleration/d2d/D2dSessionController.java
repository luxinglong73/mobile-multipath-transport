package com.neu.acceleration.d2d;

import com.neu.acceleration.controller.Downlink;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.entities.HonHdr;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class D2dSessionController {
    private static final D2dSessionController INSTANCE = new D2dSessionController();

    private D2dSessionDescriptor descriptor;
    private D2dTrafficRole role;
    private boolean hotspotCreator;
    private boolean lteAvailable = true;
    private boolean manualBorrowOnly;
    private int activeD2dMask;

    private D2dSessionController() {
    }

    public static D2dSessionController getInstance() {
        return INSTANCE;
    }

    public synchronized D2dSessionDescriptor configureCreator(D2dScenario scenario,
                                                               String meshUri,
                                                               String androidId) {
        descriptor = new D2dSessionDescriptor(UUID.randomUUID(), scenario, meshUri);
        role = descriptor.getCreatorRole();
        hotspotCreator = true;
        configureIdentityAndRelay(androidId);
        return descriptor;
    }

    public synchronized D2dSessionDescriptor configureJoiner(String payload, String androidId) {
        descriptor = D2dSessionDescriptor.decode(payload);
        role = descriptor.getJoinerRole();
        hotspotCreator = false;
        configureIdentityAndRelay(androidId);
        return descriptor;
    }

    private void configureIdentityAndRelay(String androidId) {
        if (androidId == null || androidId.trim().isEmpty()) {
            throw new IllegalArgumentException("androidId is required");
        }
        Uplink uplink = Uplink.getInstance();
        RelayTrafficStats.shared().reset();
        uplink.ANDROID_ID = androidId.getBytes(StandardCharsets.UTF_8);
        uplink.configureSession(descriptor.getSessionId());
        if (role == D2dTrafficRole.RELAY_PROVIDER) {
            RelaySessionRegistry.shared().configure(descriptor.getSessionId(), getExpectedPeerCount());
            Downlink.getInstance().setRelayOnly(true);
        } else {
            RelaySessionRegistry.shared().reset();
            Downlink.getInstance().setRelayOnly(false);
            Downlink.getInstance().setAuxiliaryDevice(false);
        }
    }

    public synchronized void applyInitialPolicy() {
        if (role != D2dTrafficRole.BENEFICIARY || descriptor == null) {
            return;
        }
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        if (descriptor.getScenario() == D2dScenario.ONE_HELP_TWO) {
            scheduler.setLaneAvailable(HonHdr.PATH_D2D_1, false);
            scheduler.setLaneAvailable(HonHdr.PATH_D2D_2, false);
            activeD2dMask = 0;
            Uplink.getInstance().setD2dOnly(true);
        } else {
            applyEffectivePolicy();
        }
    }

    public synchronized void onLteAvailabilityChanged(boolean available) {
        lteAvailable = available;
        if (isTwoHelpOneBeneficiary()) {
            applyEffectivePolicy();
        }
    }

    public synchronized void onD2dMaskChanged(int mask) {
        int normalized = mask & 0x03;
        if (activeD2dMask == normalized) {
            return;
        }
        activeD2dMask = normalized;
        if (isTwoHelpOneBeneficiary()) {
            applyEffectivePolicy();
        }
    }

    public synchronized void setManualBorrowOnly(boolean enabled) {
        manualBorrowOnly = enabled;
        if (isTwoHelpOneBeneficiary()) {
            applyEffectivePolicy();
        }
    }

    private void applyEffectivePolicy() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        Uplink uplink = Uplink.getInstance();
        // Rehydrate scheduler availability after an experiment Stop/reset,
        // even when MeshNeighborDiscovery's mask itself has not changed.
        scheduler.setLaneAvailable(HonHdr.PATH_D2D_1, (activeD2dMask & 0x01) != 0);
        scheduler.setLaneAvailable(HonHdr.PATH_D2D_2, (activeD2dMask & 0x02) != 0);
        if (manualBorrowOnly || !lteAvailable) {
            scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);
            uplink.sendPathControl(Uplink.PATHCTRL_D2D_MULTI_ONLY, (byte) activeD2dMask);
        } else {
            scheduler.setMode(UplinkScheduler.Mode.AUTO);
            uplink.sendPathControl(Uplink.PATHCTRL_AUTO, (byte) activeD2dMask);
        }
    }

    private boolean isTwoHelpOneBeneficiary() {
        return descriptor != null && role == D2dTrafficRole.BENEFICIARY
                && descriptor.getScenario() == D2dScenario.TWO_HELP_ONE;
    }

    public synchronized boolean isConfigured() {
        return descriptor != null;
    }

    public synchronized boolean isBeneficiary() {
        return role == D2dTrafficRole.BENEFICIARY;
    }

    public synchronized boolean isRelayProvider() {
        return role == D2dTrafficRole.RELAY_PROVIDER;
    }

    public synchronized int getExpectedPeerCount() {
        if (descriptor == null) {
            return 1;
        }
        if (descriptor.getScenario() == D2dScenario.ONE_HELP_TWO) {
            return role == D2dTrafficRole.RELAY_PROVIDER ? 2 : 1;
        }
        return role == D2dTrafficRole.BENEFICIARY ? 2 : 1;
    }

    public synchronized D2dSessionDescriptor getDescriptor() {
        return descriptor;
    }

    public synchronized D2dTrafficRole getRole() {
        return role;
    }

    public synchronized D2dAccessPolicy getEffectivePolicy() {
        if (descriptor != null && role == D2dTrafficRole.BENEFICIARY
                && descriptor.getScenario() == D2dScenario.ONE_HELP_TWO) {
            return D2dAccessPolicy.BORROW_ONLY;
        }
        return manualBorrowOnly || !lteAvailable
                ? D2dAccessPolicy.BORROW_ONLY : D2dAccessPolicy.AUTO_AGGREGATE;
    }

    public synchronized int getActiveD2dMask() {
        return activeD2dMask;
    }

    public synchronized boolean isHotspotCreator() {
        return hotspotCreator;
    }

    public synchronized void clear() {
        descriptor = null;
        role = null;
        hotspotCreator = false;
        manualBorrowOnly = false;
        lteAvailable = true;
        activeD2dMask = 0;
        UplinkScheduler.getInstance().reset();
        RelaySessionRegistry.shared().reset();
        RelayTrafficStats.shared().reset();
    }
}
