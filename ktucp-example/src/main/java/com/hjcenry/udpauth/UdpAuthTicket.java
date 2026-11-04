package com.hjcenry.udpauth;

/**
 * 示例用的会话凭证。
 * <p>
 * 正式环境不要写死。登录成功后由服务端发放 conv 和 token，客户端拿着这两个值来连纯 UDP。
 * conv 会进 KCP 包头，能被别人看到，不能当密码。token 只出现在第一条业务消息里。
 */
public final class UdpAuthTicket {

    public static final int CONV = 1001;
    public static final int TOKEN = 0x5A17C0DE;

    private UdpAuthTicket() {
    }
}
