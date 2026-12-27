package io.github.brucespruce.pal;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

/** A connection with no client behind it: every packet is dropped. */
final class BotConnection extends Connection {
    private volatile boolean closed;

    BotConnection() {
        super(PacketFlow.SERVERBOUND);
        this.channel = new EmbeddedChannel();
        this.address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
    }

    boolean closed() {
        return closed;
    }

    @Override public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocol, T listener) { }
    @Override public void setupOutboundProtocol(ProtocolInfo<?> protocol) { }
    @Override public void send(Packet<?> packet) { }
    @Override public void send(Packet<?> packet, ChannelFutureListener listener) { }
    @Override public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) { }
    @Override public void flushChannel() { }
    @Override public void tick() { }
    @Override public boolean isConnected() { return !closed; }
    @Override public void disconnect(Component reason) { closed = true; }
    @Override public void disconnect(DisconnectionDetails details) { closed = true; }
}
