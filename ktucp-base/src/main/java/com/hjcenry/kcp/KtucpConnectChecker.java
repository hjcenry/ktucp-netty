package com.hjcenry.kcp;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;

/**
 * 新会话准入。
 * <p>
 * 在创建 {@link Uktucp} 之前调用。返回 false 时丢弃这个包，不建立会话。
 * TCP 还能靠 Channel 判断包是不是来自同一条连接；纯 UDP 没有这条连接，未知 conv 或未持有凭证的包应在这里拒绝。
 * 凭证本身（token、cookie）由应用解释，本接口不规定线格式。
 */
public interface KtucpConnectChecker {

    /**
     * @param channel    收到包的 Netty Channel。UDP 上这是共享的 DatagramChannel
     * @param readObject 原始读对象。UDP 时通常是 DatagramPacket
     * @param conv       包里的 conv。尚未创建会话
     * @param byteBuf    KCP 包内容，调用方还持有引用，这里不要 release
     * @return true 允许创建会话
     */
    boolean allow(Channel channel, Object readObject, int conv, ByteBuf byteBuf);
}
