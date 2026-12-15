package com.neu.speedtest;

import java.util.Locale;

final class SpeedTestResult {
    final String protocol;
    final String direction;
    final long bytes;
    final long packets;
    final long elapsedMs;
    final long lostPackets;
    final boolean receiverMeasured;
    long nicTxBytes = -1;
    long nicTxElapsedMs;

    SpeedTestResult(String protocol, String direction, long bytes, long packets,
                    long elapsedMs, long lostPackets, boolean receiverMeasured) {
        this.protocol = protocol;
        this.direction = direction;
        this.bytes = bytes;
        this.packets = packets;
        this.elapsedMs = Math.max(1L, elapsedMs);
        this.lostPackets = Math.max(0L, lostPackets);
        this.receiverMeasured = receiverMeasured;
    }

    SpeedTestResult withNicTx(long txBytes, long txElapsedMs) {
        this.nicTxBytes = txBytes;
        this.nicTxElapsedMs = Math.max(1L, txElapsedMs);
        return this;
    }

    double nicTxMbps() {
        return nicTxBytes * 8.0 / nicTxElapsedMs / 1000.0;
    }
    double mbps() {
        return bytes * 8.0 / elapsedMs / 1000.0;
    }

    double lossPercent() {
        long expected = packets + lostPackets;
        return expected == 0 ? 0.0 : lostPackets * 100.0 / expected;
    }

    String format() {
        String directionText = "UPLOAD".equals(direction)
                ? "\u4e0a\u4f20" : "\u4e0b\u8f7d";
        StringBuilder value = new StringBuilder();
        value.append(protocol).append(' ').append(directionText).append('\n');
        value.append(String.format(Locale.US,
                "\u5b8c\u6574%s\u5e73\u5747\u901f\u7387\uff1a%.3f Mbps%n",
                directionText, mbps()));
        value.append(String.format(Locale.US,
                "\u603b\u6570\u636e\u91cf\uff1a%.2f MB%n"
                        + "\u6570\u636e\u5305\uff1a%d%n"
                        + "\u603b\u8017\u65f6\uff1a%.3f s%n",
                bytes / 1024.0 / 1024.0, packets, elapsedMs / 1000.0));
        if (nicTxBytes >= 0 && "UPLOAD".equals(direction)) {
            value.append(String.format(Locale.US,
                    "\u7f51\u5361\u4fa7\u53d1\u9001\u603b\u91cf\uff1a%.2f MB%n"
                            + "\u7f51\u5361\u4fa7\u5e73\u5747\u53d1\u9001\u901f\u7387\uff1a%.3f Mbps%n",
                    nicTxBytes / 1024.0 / 1024.0, nicTxMbps()));
        }
        if (protocol.startsWith("UDP")) {
            if (receiverMeasured) {
                value.append(String.format(Locale.US,
                        "UDP \u4e22\u5305\u6570\uff1a%d%n"
                                + "UDP \u4e22\u5305\u7387\uff1a%.3f%%%n",
                        lostPackets, lossPercent()));
            } else {
                value.append("UDP \u4e22\u5305\u7edf\u8ba1\uff1a\u4e0d\u53ef\u7528"
                        + "\uff08\u672a\u6536\u5230\u670d\u52a1\u7aef\u7ed3\u679c\uff09\n");
            }
        } else {
            value.append("TCP \u5e94\u7528\u5c42\u7f3a\u5931\u6570\u636e\u5757\uff1a0\n");
            value.append("TCP \u5e94\u7528\u5c42\u4e22\u5931\u7387\uff1a0.000%\n");
            value.append("TCP \u5e95\u5c42\u4e22\u5305\u7531\u534f\u8bae\u6808\u91cd\u4f20\u6062\u590d\uff0c"
                    + "\u666e\u901a\u5e94\u7528\u65e0\u6cd5\u7cbe\u786e\u8bfb\u53d6\u7f51\u7edc\u5c42\u4e22\u5305\u6570\u3002\n");
        }
        value.append("\u7edf\u8ba1\u4f4d\u7f6e\uff1a")
                .append(receiverMeasured
                        ? "\u63a5\u6536\u7aef"
                        : "\u53d1\u9001\u7aef/\u672c\u673a");
        return value.toString();
    }
}
