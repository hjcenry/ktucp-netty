# ktucp-netty

[![Powered][2]][1]

[1]: https://github.com/skywind3000/kcp

[2]: http://skywind3000.github.io/word/images/kcp.svg

[README in english](https://github.com/hjcenry/ktucp-netty/blob/master/README.en.md)

> **KTUCP实现：以KCP为应用层，TCP/UDP为多通道协议层**

`KCP是一个基于udp的快速可靠协议(udp)，能以比 TCP浪费10%-20%的带宽的代价，换取平均延迟降低 30%-40%，且最大延迟降低三倍的传输效果。`

基于原作者的开源项目的修改：https://github.com/l42111996/java-Kcp.git

原项目：

**通信架构**

```
应用层 <--> UDP <--> KCP
```

**实现功能**

- java版kcp基本实现
- 优化kcp的flush策略
- 基于事件驱动，利用多核性能
- 支持配置多种kcp参数
- 支持配置conv或address(ip+port)确定唯一连接
- 支持fec（降低延迟）
- 支持crc32校验

基于原项目的新增和优化：

**通信架构**
```
 应用层
  ┌┴┐          
UDP TCP  ...(N个网络)
  └┬┘
  KCP
```

**优化和新增**

- 支持配置多个 TCP/UDP 底层网络服务
- 支持 TCP 和 UDP 通道切换，也支持强制使用某一个网络发送
- 支持自定义 Netty 参数、自定义 Handler 和自定义编解码
- 支持自定义时间服务，不必每次调用 `System.currentTimeMillis`
- 入站自动切换当前下行：`setAutoSwitchByIncoming(true)` 是默认值，回包跟着最近一次收到包的通道走
- 关掉自动切换后，只有 `applySwitch(netId)` 或 `changeCurrentNetId(netId)` 会改下行；UDP 对端地址只在 KCP 序号前进后更新
- 纯 UDP 连接鉴权：`setConnectChecker` 在创建会话前拒绝未知 conv。token 放在第一条业务消息里，由应用校验。不需要再绑一条 TCP
- 发送队列软限制（`isWritable` / `write` 返回 false）和硬限制（关闭连接），默认 0 表示不限制
- `closeAfterFlush` 先排空再关闭
- 读队列在连接失效时释放；处理过程中新到的包会重新调度
- Linux epoll 且 UDP `bossThreadNum > 1` 时，同一端口按该线程数 `SO_REUSEPORT` 绑定。配 0 时仍只绑定一次
- `setAutoConnectAll(false)` 后用 `connect(NetTypeEnum)` 或 `connect(netId)` 按需连接。自定义 netId 从 1 开始，0 表示自动分配。后连上的通道不会抢走当前链路
- `setTrace(true)` 后用 `uktucp.getStats()` 或 `KcpStats.GLOBAL.toJson()` 看收发、重传拆分、RTT 平均值和最大值。调试页由使用方自己做，示例里有一份

库的默认 MTU、interval、窗口没有改。

# 通道切换

默认会根据入站通道切换当前下行，旧代码不用改。只有需要自己决定回包走哪条网络时才关闭：

```java
channelConfig.setAutoSwitchByIncoming(false);
channelConfig.setAutoConnectAll(false);
channelConfig.setSendQueueSoft(1024);
channelConfig.setSendQueueHard(4096);

// 按类型连接，不必先查 netId。同类型有多条时再用 connect(netId)
// 只要 UDP 时不要调用下面的 TCP
ktucpClient.connect(NetTypeEnum.NET_UDP);
ktucpClient.connect(NetTypeEnum.NET_TCP);
if (uktucp.isWritable()) {
    uktucp.write(payload);
}
// TCP 已绑定才切得过去
uktucp.applySwitch(tcpNetId);
uktucp.closeAfterFlush();
```

多网络示例 `KtucpMultiNetExampleClient` / `KtucpMultiNetExampleServer` 关闭了自动切换，用消息最后一个字节告诉对方从 UDP（1）还是 TCP（2）回。两边的 netId 各自分配，不能把本端 id 直接写到对端。

# 纯 UDP 鉴权

TCP 能用 Channel 判断包是不是来自同一条连接。纯 UDP 只有包里的 conv，别人看到 conv 就能伪造。库不规定 token 的线格式，只给出创建会话前的入口：

```java
channelConfig.setUseConvChannel(true);
channelConfig.setConnectChecker((channel, readObject, conv, byteBuf) -> issuedConv.contains(conv));
```

conv 会出现在 KCP 包头里，不能当密码。token 放在第一条业务消息，校验失败就 `close()`。完整可运行示例：

- `com.hjcenry.udpauth.UdpAuthExampleServer`
- `com.hjcenry.udpauth.UdpAuthExampleClient`

无状态 cookie 握手、限流和登录协议留在应用里。需要在 KCP 之前吃掉握手包时，用 `UdpChannelConfig.addChannelHandler` 加自己的 Handler。

# 追踪

`setTrace(true)` 之后，热路径才会计数。`KcpStats.toJson()` 可以直接给页面。示例：

- 服务端 `com.hjcenry.trace.TraceExampleServer`，页面 http://127.0.0.1:18080/
- 客户端 `com.hjcenry.trace.TraceExampleClient`
- 页面源文件 `ktucp-example/src/main/resources/kcp-trace.html`

页面每秒拉 `/kcp/stats`。它只展示计数和 RTT 平均值、最大值，不根据重传率建议改参数。

# 为什么要使用多网络

根据[原作者对KCP的使用建议](https://github.com/skywind3000/kcp/wiki/Cooperate-With-Tcp-Server)
实际使用中，最好是通过TCP和UDP结合的方式使用：
1. 中国网络情况特殊，可能出现UDP包被防火墙拦下
2. TCP网络在使用LB的情况下，两端中的一端可能出现感知不到对方断开的情况
3. 可通过TCP的可靠连接作为备用线路，UDP不通的情况下可使用备用TCP

结合以上需求，**这套开源库的目的就是整合TCP和UDP网络到同一套KCP机制中，甚至可以支持启动多TCP多UDP服务。**
并且最大程度的开放底层Netty配置权限，用户可根据自己的需求定制化自己的网络框架

`欢迎大家使用，有任何bug以及优化需求，欢迎提issue讨论`

# Java Doc
https://hjcenry.com/ktucp/doc/

# 快速开始

# maven地址
```xml
<dependency>
    <groupId>io.github.hjcenry</groupId>
    <artifactId>ktucp-net</artifactId>
    <version>1.3</version>
</dependency>
```

## 服务端

## 1. 创建ChannelConfig
```java
ChannelConfig channelConfig = new ChannelConfig();
channelConfig.nodelay(true, 40, 2, true);
channelConfig.setSndWnd(512);
channelConfig.setRcvWnd(512);
channelConfig.setMtu(512);
channelConfig.setTimeoutMillis(10000);
channelConfig.setUseConvChannel(true);
// 默认 true：入站包自动把下行切到该通道
// channelConfig.setAutoSwitchByIncoming(false);
// 纯 UDP：未发放的 conv 不建会话。token 在第一条业务消息里检查
// channelConfig.setConnectChecker((channel, readObject, conv, byteBuf) -> true);
// channelConfig.setTrace(true);
```

## 2. 创建KtucpListener监听网络事件

`handleReceive` 必须实现。连接、关闭、闲置超时有空实现，异常默认打印堆栈。只处理一种消息时继承 `SimpleKtucpListener`，实现 `handleReceive0` 即可。

```java
KtucpListener ktucpListener = new KtucpListener() {
    @Override
    public void onConnected(int netId, Uktucp uktucp) {
        System.out.println("onConnected:" + uktucp);
    }

    @Override
    public void handleReceive(Object object, Uktucp uktucp) throws Exception {
        System.out.println("handleReceive:" + uktucp);
        ByteBuf byteBuf = (ByteBuf) object;
        // TODO read byteBuf
    }

    @Override
    public void handleException(Throwable ex, Uktucp uktucp) {
        System.out.println("handleException:" + uktucp);
        ex.printStackTrace();
    }

    @Override
    public void handleClose(Uktucp uktucp) {
        System.out.println("handleClose:" + uktucp);
        System.out.println("snmp:" + uktucp.getSnmp());
    }

    @Override
    public void handleIdleTimeout(Uktucp uktucp) {
        System.out.println("handleIdleTimeout:" + uktucp);
    }
};
```

## 3. 创建并启动KtucpServer
```java
KtucpServer ktucpServer = new KtucpServer();
// 默认启动一个UDP端口
ktucpServer.init(ktucpListener, channelConfig, 8888);
```

## 4. 观察日志
```java
[main] INFO com.hjcenry.log.KtucpLog - KtucpServer Start :
===========================================================
TcpNetServer{bindPort=8888, bossGroup.num=1, ioGroup.num=8}
UdpNetServer{bindPort=8888, bossGroup.num=8, ioGroup.num=0}
===========================================================
```


## 客户端

## 1. 创建ChannelConfig
```java
ChannelConfig channelConfig = new ChannelConfig();
// 客户端比服务端多一个设置convId
channelConfig.setConv(1);
channelConfig.nodelay(true, 40, 2, true);
channelConfig.setSndWnd(512);
channelConfig.setRcvWnd(512);
channelConfig.setMtu(512);
channelConfig.setTimeoutMillis(10000);
channelConfig.setUseConvChannel(true);
// 这里可以配置大部分的参数
// ...
```

## 2. 创建KtucpListener监听网络事件
```java
KtucpListener ktucpListener = new KtucpListener() {
    @Override
    public void onConnected(int netId, Uktucp uktucp) {
        System.out.println("onConnected:" + uktucp);
    }

    @Override
    public void handleReceive(Object object, Uktucp uktucp) throws Exception {
        System.out.println("handleReceive:" + uktucp);
        ByteBuf byteBuf = (ByteBuf) object;
        // TODO read byteBuf
    }

    @Override
    public void handleException(Throwable ex, Uktucp uktucp) {
        System.out.println("handleException:" + uktucp);
        ex.printStackTrace();
    }

    @Override
    public void handleClose(Uktucp uktucp) {
        System.out.println("handleClose:" + uktucp);
        System.out.println("snmp:" + uktucp.getSnmp());
    }

    @Override
    public void handleIdleTimeout(Uktucp uktucp) {
        System.out.println("handleIdleTimeout:" + uktucp);
    }
};
```

## 3. 创建并启动KtucpClient
```java
// 默认启动一个UDP端口
KtucpClient ktucpClient = new KtucpClient();
ktucpClient.init(ktucpListener, channelConfig, new InetSocketAddress("127.0.0.1", 8888));
```

## 4. 观察日志
```java
[main] INFO com.hjcenry.log.KtucpLog - KtucpClient Connect :
===========================================================
TcpNetClient{connect= local:null -> remote:/127.0.0.1:8888, ioGroup.num=8}
UdpNetClient{connect= local:null -> remote:/127.0.0.1:8888, ioGroup.num=0}
===========================================================
```

> `以上是简单的示例，可快速启动ktucp服务和客户端。关于多网络的详细使用方法，可参考下面的例子3和4`

# 使用注意

- **客户端实现**：该框架仅实现了Java版本，其他版本的客户端需要根据此通信架构进行实现（单纯使用UDP通道的话，也是能和原版KCP兼容的）
- **convId的唯一性**：因不能校验udp的address或tcp的channel，只能依靠convId获取唯一Uktucp对象
- **convId的有效性校验**：conv 从包里读取。TCP 会再核对是不是同一条 Channel。纯 UDP 没有这条连接，用 `setConnectChecker` 拒绝未发放的 conv，再在第一条业务消息里校验 token。conv 本身不是密码。见 `udpauth` 示例
- **处理好多网络连接管理**：因底层配置较为开放，默认为KCP超时即断开所有连接，如有其他配置，请注意连接释放时机

# 使用方法以及例子
1. [延迟 server](ktucp-example/src/main/java/com/hjcenry/rtt/KtucpRttExampleServer.java)
2. [延迟 client](ktucp-example/src/main/java/com/hjcenry/rtt/KtucpRttExampleClient.java)
3. [多网络 server](ktucp-example/src/main/java/com/hjcenry/multinet/KtucpMultiNetExampleServer.java)
4. [多网络 client](ktucp-example/src/main/java/com/hjcenry/multinet/KtucpMultiNetExampleClient.java)
5. [纯 UDP 鉴权 server](ktucp-example/src/main/java/com/hjcenry/udpauth/UdpAuthExampleServer.java)
6. [纯 UDP 鉴权 client](ktucp-example/src/main/java/com/hjcenry/udpauth/UdpAuthExampleClient.java)
7. [追踪页 server](ktucp-example/src/main/java/com/hjcenry/trace/TraceExampleServer.java)
8. [追踪页 client](ktucp-example/src/main/java/com/hjcenry/trace/TraceExampleClient.java)
9. [追踪页](ktucp-example/src/main/resources/kcp-trace.html)
10. [KCP 最佳实践](https://github.com/skywind3000/kcp/wiki/KCP-Best-Practice)
11. [C# 兼容服务端](ktucp-example/src/main/java/com/hjcenry/Ktucp4SharpExampleServer.java)
12. [C# 客户端](https://github.com/l42111996/csharp-kcp/blob/master/example-Kcp/KcpRttExampleClient.cs)
13. [兼容 kcp-go 的客户端](ktucp-example/src/main/java/com/hjcenry/Ktucp4GoExampleClient.java)

# 相关资料

1. https://github.com/skywind3000/kcp 原版c版本的kcp
2. https://github.com/xtaci/kcp-go go版本kcp,有大量优化
3. https://github.com/Backblaze/JavaReedSolomon java版本fec
4. https://github.com/LMAX-Exchange/disruptor 高性能的线程间消息传递库
5. https://github.com/JCTools/JCTools 高性能并发库
6. https://github.com/szhnet/kcp-netty java版本的一个kcp
7. https://github.com/l42111996/csharp-kcp 基于dotNetty的c#版本kcp,完美兼容
8. https://github.com/l42111996/java-Kcp.git 此开源库的原版本

# 交流

- 微信:hjcenry