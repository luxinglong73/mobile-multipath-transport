package com.neu.entities;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class D2dMultiMappingTest {
    @Test
    public void forcedD2dMaskSelectsBothD2dLanes() {
        LinkMsg linkMsg = new LinkMsg();
        linkMsg.setForcedD2dPathMask(LinkMsg.D2D_PATH_MASK_ALL);

        assertTrue(linkMsg.isD2dPathForced(HonHdr.PATH_D2D_1));
        assertTrue(linkMsg.isD2dPathForced(HonHdr.PATH_D2D_2));
        assertFalse(linkMsg.isD2dPathForced(HonHdr.PATH_LTE));

        linkMsg.destroy();
    }
}
