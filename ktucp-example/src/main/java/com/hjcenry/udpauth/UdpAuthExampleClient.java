package com.hjcenry.udpauth;

import com.hjcenry.kcp.ChannelConfig;
import com.hjcenry.kcp.Uktucp;
import com.hjcenry.kcp.listener.SimpleKtucpListener;
import com.hjcenry.net.client.KtucpClient;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * 纯 UDP 客户端。conv 和 token 都来自 {@link UdpAuthTicket}，不建立 TCP。
 * 先启动 {@link UdpAuthExampleServer}。
 */
public class UdpAuthExampleClient extends SimpleKtucpListener<ByteBuf> {

    public static void main(String[] args) {
        ChannelConfig channelConfig = new ChannelConfig();
        channelConfig.nodelay(true, 40, 2, true);
        channelConfig.setConv(UdpAuthTicket.CONV);
        channelConfig.setTimeoutMillis(10000);
        channelConfig.setUseConvChannel(true);

        KtucpClient client = new KtucpClient();
        client.init(new UdpAuthExampleClient(), channelConfig, new InetSocketAddress("127.0.0.1", 18889));
        client.connect();
    }

    @Override
    public void onConnected(int netId, Uktucp uktucp) {
        byte[] text = "ping".getBytes(StandardCharsets.UTF_8);
        ByteBuf buf = Unpooled.buffer(4 + text.length);
        buf.writeInt(UdpAuthTicket.TOKEN);
        buf.writeBytes(text);
        if (!uktucp.write(buf)) {
            buf.release();
        }
    }

    @Override
    protected void handleReceive0(ByteBuf cast, Uktucp uktucp) {
        byte[] text = new byte[cast.readableBytes()];
        cast.readBytes(text);
        System.out.println("reply: " + new String(text, StandardCharsets.UTF_8));
    }

}
