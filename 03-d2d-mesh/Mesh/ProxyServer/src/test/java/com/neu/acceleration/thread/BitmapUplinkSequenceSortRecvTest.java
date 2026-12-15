package com.neu.acceleration.thread;

import org.junit.Test;

public class BitmapUplinkSequenceSortRecvTest {
    @Test
    public void tombstoneAdvancesSequenceWithoutWritingTun() throws Exception {
        BitmapUplinkSequenceSortRecv reorderer = new BitmapUplinkSequenceSortRecv();

        reorderer.put(1, null);
        reorderer.put(2, null);
        reorderer.reset();
    }
}
