package com.hjcenry.udpauth;

import com.hjcenry.kcp.ChannelConfig;
import com.hjcenry.kcp.Uktucp;
import com.hjcenry.kcp.listener.SimpleKtucpListener;
import com.hjcenry.net.server.KtucpServer;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.util.AttributeKey;

/**
 * 纯 UDP 连接鉴权。
 * <p>
 * UDP 没有 TCP 那种 Channel 绑定，别人只要猜到 conv 就能往同一条会话里灌包。
 * 这里做两层，都不需要再开一条 TCP：
 * <ol>
 *     <li>{@link ChannelConfig#setConnectChecker}：conv 不是发放出去的，直接丢弃，不创建会话</li>
 *     <li>第一条业务消息带 token，对不上就关闭。对上之后才开始回包</li>
 * </ol>
 * 先启动本类，再启动 {@link UdpAuthExampleClient}。端口 18889。
 */
public class UdpAuthExampleServer extends SimpleKtucpListener<ByteBuf> {

    private static final AttributeKey<Boolean> AUTHED = AttributeKey.valueOf("udpAuthed");
    private static final int PORT = 18889;

    public static void main(String[] args) {
        ChannelConfig channelConfig = new ChannelConfig();
        channelConfig.nodelay(true, 40, 2, true);
        channelConfig.setTimeoutMillis(10000);
        channelConfig.setUseConvChannel(true);
        channelConfig.setConnectChecker((channel, readObject, conv, byteBuf) -> conv == UdpAuthTicket.CONV);

        KtucpServer server = new KtucpServer();
        server.init(new UdpAuthExampleServer(), channelConfig, PORT);
        System.out.println("UDP auth server :" + PORT + " conv=" + UdpAuthTicket.CONV);
    }

    @Override
    protected void handleReceive0(ByteBuf cast, Uktucp uktucp) {
        if (!Boolean.TRUE.equals(uktucp.attr(AUTHED).get())) {
            if (cast.readableBytes() < 4 || cast.readInt() != UdpAuthTicket.TOKEN) {
                System.out.println("token rejected, conv=" + uktucp.getConv());
                uktucp.close();
                return;
            }
            uktucp.attr(AUTHED).set(true);
            System.out.println("token accepted, conv=" + uktucp.getConv());
        }
        if (!cast.isReadable()) {
            return;
        }
        ByteBuf reply = Unpooled.copiedBuffer(cast);
        if (!uktucp.isWritable() || !uktucp.write(reply)) {
            reply.release();
        }
    }

}
