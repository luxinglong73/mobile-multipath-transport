package com.neu.acceleration.thread;
import com.neu.entities.HonData;
import com.neu.entities.MappingTable;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.io.IOException;
/** Echo only to an existing LINK-bound endpoint; never enter data ACK/reorder/TUN paths. */
final class MrttProbeResponder {
    static boolean reply(HonData packet, InetSocketAddress source, DatagramChannel channel)
            throws IOException {
        if (!packet.getHdr().isMrttProbe() || packet.getData().length != 0) return false;
        MappingTable binding = MappingTable.resolveOuter(packet.getHdr().getConnSeq(),
                packet.getHdr().getPathNum(), source);
        if (binding == null) return false;
        binding.touchOuter(source);
        byte[] bytes = packet.toByteArray();
        return channel.send(ByteBuffer.wrap(bytes), source) == bytes.length;
    }
}
