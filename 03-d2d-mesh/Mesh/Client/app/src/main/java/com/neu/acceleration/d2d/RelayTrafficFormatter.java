package com.neu.acceleration.d2d;

import java.util.Locale;
import java.util.List;

public final class RelayTrafficFormatter {
    private RelayTrafficFormatter() {
    }

    public static String format(RelayTrafficStats.Snapshot snapshot,
                                List<Integer> onlineConnSeqs,
                                int expectedPeers,
                                double uplinkBytesPerSecond,
                                double downlinkBytesPerSecond) {
        int onlinePeers = onlineConnSeqs == null ? 0 : onlineConnSeqs.size();
        StringBuilder text = new StringBuilder();
        text.append("在线终端：").append(onlinePeers).append('/').append(expectedPeers)
                .append('\n');
        text.append("实时速率：上行 ").append(formatRate(uplinkBytesPerSecond))
                .append("  下行 ").append(formatRate(downlinkBytesPerSecond))
                .append("\n\n");
        appendLeg(text, "D2D 上行接收", snapshot,
                RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED);
        appendLeg(text, "LTE 上行发送", snapshot,
                RelayTrafficStats.Leg.LTE_UPLINK_SENT);
        appendLeg(text, "LTE 下行接收", snapshot,
                RelayTrafficStats.Leg.LTE_DOWNLINK_RECEIVED);
        appendLeg(text, "D2D 下行发送", snapshot,
                RelayTrafficStats.Leg.D2D_DOWNLINK_SENT);

        int index = 1;
        if (onlineConnSeqs == null) {
            return text.toString();
        }
        for (Integer connSeq : onlineConnSeqs) {
            RelayTrafficStats.SessionSnapshot session = connSeq == null
                    ? null : snapshot.getSession(connSeq);
            long uplinkPackets = session == null ? 0L
                    : session.get(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED).getPackets();
            long downlinkPackets = session == null ? 0L
                    : session.get(RelayTrafficStats.Leg.D2D_DOWNLINK_SENT).getPackets();
            text.append("\n终端 ").append(index++)
                    .append("：上行 ").append(uplinkPackets).append(" 包")
                    .append("  下行 ").append(downlinkPackets).append(" 包");
        }
        return text.toString();
    }

    private static void appendLeg(StringBuilder text,
                                  String label,
                                  RelayTrafficStats.Snapshot snapshot,
                                  RelayTrafficStats.Leg leg) {
        RelayTrafficStats.CounterSnapshot counter = snapshot.get(leg);
        text.append(label).append("：")
                .append(counter.getPackets()).append(" 包  ")
                .append(formatBytes(counter.getBytes())).append('\n');
    }

    private static String formatRate(double bytesPerSecond) {
        return String.format(Locale.CHINA, "%.2f Mbps",
                Math.max(0.0, bytesPerSecond) * 8.0 / 1_000_000.0);
    }

    private static String formatBytes(long bytes) {
        return String.format(Locale.CHINA, "%.2f MB", bytes / (1024.0 * 1024.0));
    }
}
