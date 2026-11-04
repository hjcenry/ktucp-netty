package com.hjcenry.trace;

import com.hjcenry.kcp.ChannelConfig;
import com.hjcenry.kcp.Uktucp;
import com.hjcenry.kcp.listener.SimpleKtucpListener;
import com.hjcenry.net.client.KtucpClient;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 给 {@link TraceExampleServer} 造一点流量，方便在追踪页上看首发、重传和 RTT。
 */
public class TraceExampleClient extends SimpleKtucpListener<ByteBuf> {

    private final AtomicInteger seq = new AtomicInteger();

    public static void main(String[] args) {
        ChannelConfig channelConfig = new ChannelConfig();
        channelConfig.nodelay(true, 40, 2, true);
        channelConfig.setConv(7);
        channelConfig.setTimeoutMillis(30000);
        channelConfig.setUseConvChannel(true);
        channelConfig.setTrace(true);

        KtucpClient client = new KtucpClient();
        client.init(new TraceExampleClient(), channelConfig, new InetSocketAddress("127.0.0.1", 18888));
        client.connect();
    }

    @Override
    public void onConnected(int netId, Uktucp uktucp) {
        Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(() -> {
            ByteBuf buf = Unpooled.buffer(4);
            buf.writeInt(seq.incrementAndGet());
            if (!uktucp.isWritable() || !uktucp.write(buf)) {
                buf.release();
            }
        }, 0, 50, TimeUnit.MILLISECONDS);
    }

    @Override
    protected void handleReceive0(ByteBuf cast, Uktucp uktucp) {
    }
}
