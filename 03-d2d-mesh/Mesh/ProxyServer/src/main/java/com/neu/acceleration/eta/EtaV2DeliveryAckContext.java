package com.neu.acceleration.eta;

import java.net.InetSocketAddress;
import java.nio.channels.DatagramChannel;

/**
 * Immutable destination snapshot for a delayed ETA V2 delivery ACK.
 *
 * <p>MappingTable can update a client's NAT endpoint while a packet is in the
 * reorder queue. Keeping this snapshot with the packet prevents a delayed
 * callback from accidentally using a later packet's address.</p>
 */
public final class EtaV2DeliveryAckContext {
    private final DatagramChannel channel;
    private final InetSocketAddress destination;
    private final byte pathNum;
    private final int connSeq;
    private final int groupId;

    public EtaV2DeliveryAckContext(DatagramChannel channel, InetSocketAddress destination,
                                   byte pathNum, int connSeq, int groupId) {
        if (channel == null || destination == null) {
            throw new IllegalArgumentException("ETA V2 ACK destination is required");
        }
        this.channel = channel;
        this.destination = destination.isUnresolved()
                ? new InetSocketAddress(destination.getHostString(), destination.getPort())
                : new InetSocketAddress(destination.getAddress(), destination.getPort());
        this.pathNum = pathNum;
        this.connSeq = connSeq;
        this.groupId = groupId;
    }

    public DatagramChannel getChannel() {
        return channel;
    }

    public InetSocketAddress getDestination() {
        return destination;
    }

    public byte getPathNum() {
        return pathNum;
    }

    public int getConnSeq() {
        return connSeq;
    }

    public int getGroupId() {
        return groupId;
    }
}
