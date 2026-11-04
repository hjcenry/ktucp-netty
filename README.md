# ktucp-netty

[![Powered][2]][1]

[1]: https://github.com/skywind3000/kcp

[2]: http://skywind3000.github.io/word/images/kcp.svg

[README in english](https://github.com/hjcenry/ktucp-netty/blob/master/README.en.md)

> **KTUCP实现：以KCP为应用层，TCP/UDP为多通道协议层**

`KCP是一个基于udp的快速可靠协议(udp)，能以比 TCP浪费10%-20%的带宽的代价，换取平均延迟降低 30%-40%，且最大延迟降低三倍的传输效果。`

基于原作者的开源项目的修改：https://github.com/l42111996/java-Kcp.git

## 常用场景

一条逻辑连接下面可以同时挂 UDP 和 TCP。平时走 KCP，延迟低；UDP 被拦、地址变了或要换线路时，同一条会话改走另一条通道，不用把连接拆掉重建。

**游戏**

- 低延迟战斗服：操作、技能、命中、帧同步
- 大地图和 SLG：位置、行军、心跳，以及偶尔下发的大块状态
- 手游弱网：运营商拦截 UDP，或 NAT 超时之后，回包改走 TCP
- Wi-Fi 和蜂窝来回切换：还是原来的 conv，对端地址跟着更新
- 房间、匹配、观战：人数和状态要按序到达，单包又不能太大

**复杂网络**

- 高延迟、有丢包的链路，用可靠 UDP 把尾延迟压下来。跨境、跨运营商很常见
- 主线路用 UDP，备用线路用 TCP，或同一端挂多条接入
- 连接要活很久，中间出口 IP 会变，例如移动网络、多出口机房

**游戏之外**

- 远程操作：云桌面和远程终端的键鼠、指令，以及状态回传
- 机器和设备：机器人、无人机、工控设备的遥操作，以及必须确认的命令
- 物联网：命令下发，以及不能丢的遥测和告警
- 实时协作：光标、在线状态、白板笔迹、房间里的小消息
- 直播和语音旁边的信令：进房、麦序、房间状态、弹幕和礼物
- 代理和隧道：在丢包链路上加一层可靠传输，换比纯 TCP 更低的延迟

音视频帧、可以丢的媒体流，用允许丢包的协议。本库传的是必须按序到达的操作、状态和信令。

## 调参与测试

参数怎么选、重传次数怎么看，见 [调参说明](docs/tuning.md)。库默认是 interval 100 毫秒、窗口 32、MTU 1400。低延迟场景可以自己改小 interval、加大窗口，说明里有一组常见取值。

延迟、多网络、纯 UDP 鉴权和追踪页都在下面的例子里，可以直接跑。

## 给 Agent 安装 skill

打开本仓库时不用再装。同一份 [skill](.agents/skills/ktucp/SKILL.md) 已经放在这些目录，对应的 agent 会自己加载：

| 目录 | 谁会读 |
| --- | --- |
| `.agents/skills/ktucp/` | Codex、Kimi Code、Cursor，以及认这个公共目录的 agent |
| `.cursor/skills/ktucp/` | Cursor |
| `.claude/skills/ktucp/` | Claude Code |
| `.qoder/skills/ktucp/` | Qoder |
| `.kimi-code/skills/ktucp/` | Kimi Code |

要在别的项目里用这个库，把下面这段原样发给当前 agent：

```text
安装 ktucp-netty 的 Agent skill。正文原样复制，不要改写，不要总结。

来源：https://raw.githubusercontent.com/hjcenry/ktucp-netty/master/.agents/skills/ktucp/SKILL.md
如果当前目录就是 ktucp-netty 仓库，改为复制 .agents/skills/ktucp/SKILL.md。

认得出自己是哪一家，就只写入对应的用户级目录。认不出，就写入 ~/.agents/skills/ktucp/SKILL.md（Windows 是 %USERPROFILE%\.agents\skills\ktucp\SKILL.md）。
- Codex、Cursor、Kimi Code、Gemini CLI、Copilot、OpenCode、Windsurf：~/.agents/skills/ktucp/SKILL.md
- Claude Code：~/.claude/skills/ktucp/SKILL.md
- Qoder：~/.qoder/skills/ktucp/SKILL.md
- Kimi Code 另外也认：~/.kimi-code/skills/ktucp/SKILL.md

目录不存在就创建。同名文件已存在就覆盖。完成后只回复实际写入的路径。
```

原项目：

**通信架构**

```mermaid
flowchart LR
  app[应用层] <--> udp[UDP]
  udp <--> kcp[KCP]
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

```mermaid
flowchart TB
  app[应用层] --> kcp["一个 KCP"]
  kcp --> udp[UDP]
  kcp --> tcp[TCP]
  kcp --> more["更多网络"]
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

上面这个 `init` 只启动 UDP，日志里也只有 `UdpNetServer`。同时配置了 TCP 时，才会再多一行 `TcpNetServer`。`bossGroup.num=0` 表示按 CPU 核数创建线程。

```
[main] INFO com.hjcenry.log.KtucpLog - KtucpServer Connect :
===========================================================
UdpNetServer{bindPort=8888, bossGroup.num=0, ioGroup.num=0}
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
// init 只创建对象，connect 才会真正拨号
ktucpClient.connect();
```

## 4. 观察日志

`init(listener, config, remoteAddress)` 同样只建立 UDP。日志在 `connect()` 之后打印。

```
[main] INFO com.hjcenry.log.KtucpLog - KtucpClient Connect :
===========================================================
UdpNetClient{connect= local:null -> remote:/127.0.0.1:8888, ioGroup.num=0}
===========================================================
```

> `以上是简单的示例，可快速启动ktucp服务和客户端。关于多网络的详细使用方法，可参考下面的例子3和4`

# 实现细节

一个玩家（或一条逻辑连接）只有一个 `Uktucp` / 一个 KCP 状态机。TCP 和 UDP 是它下面的多条传输通道，业务字节不关心包从哪条通道进来。回复走哪条通道，由「当前下行」决定，不由 KCP 协议自己决定。

分层是结构关系，没有先后，用流程图。收包和发包是 Netty、会话和业务之间的调用顺序，用时序图。

```mermaid
flowchart TB
  biz["业务 handleReceive / write"] --> codec["编解码，可选"]
  codec --> kcp["一个 KCP<br/>conv、窗口、RTO、ACK"]
  kcp --> route["当前下行 currentNetId<br/>或 forceUseNetId"]
  route --> udp["UDP DatagramChannel<br/>同一端口，按对端地址区分"]
  route --> tcp["TCP SocketChannel<br/>每条连接一个 Channel"]
  route --> more["还可再挂更多网络"]
```

`KtucpServer.init(listener, config, port)` 只拉起一条 UDP。要 TCP + UDP，就往 `ChannelConfig` 里各加一份 `TcpChannelConfig`、`UdpChannelConfig`，再 `init(listener, config)`。两条网络在各自进程里拿到的 netId 互不相通，不能把本端 id 原样写给对端。自定义 netId 从 1 开始，0 表示自动分配。

## 收一条包

Netty 的 IO 线程只做切包和入队，KCP 与业务回调都在这条会话的消息线程上。

```mermaid
sequenceDiagram
  participant IO as Netty IO
  participant H as ChannelHandler
  participant U as Uktucp
  participant R as 消息线程 ReadTask
  participant L as Listener
  IO->>H: UDP 数据报或 TCP 字节
  Note over H: CRC32、TCP 拆包、自定义 Handler，只做切包
  alt 新 conv：TCP 已绑在别的 Channel，或 ConnectChecker 拒绝，或 sn 不是 0
    H-->>IO: 释放或丢弃，不建会话
  else 新 conv：允许，且 sn 是 0
    H->>U: 创建会话，这条网络作为初始下行
    U->>L: onConnected
    H->>U: read，进入读队列
    U->>R: ReadPacket
    R->>R: kcp.input，拼包，解码
    R->>L: handleReceive
  else 已有会话，autoSwitchByIncoming 为 true
    H->>U: 下行切到这个包的网络，并刷新该网络地址
    H->>U: read
    U->>R: ReadPacket
    R->>L: handleReceive
  else 已有会话，自动切换关闭，包来自 UDP
    H->>U: read(buf, netId, sender)，不改下行
    Note over U: rcvNxt 或 sndUna 前进后才改 UDP 对端地址
    U->>R: ReadPacket
    R->>L: handleReceive
  else 已有会话，自动切换关闭，包来自 TCP
    H->>U: Channel 变了就替换旧连接，不改下行
    H->>U: read
    U->>R: ReadPacket
    R->>L: handleReceive
  end
```

会话查找：`useConvChannel=true`（多网络必须这样）时用包里的 conv。只有一种网络、并且 `useConvChannel=false` 时，才用对端地址查找。地址查找不能同时用于 TCP 和 UDP。

读队列有两个收尾：

- 会话已经失效时，排队的 `ByteBuf` 会被释放，避免泄漏。
- 消息线程还在处理时又来了包，处理结束会再调度一次，不会停在队列里。

## 发一条包

```mermaid
sequenceDiagram
  participant App as 调用方
  participant U as Uktucp
  participant W as 消息线程 WriteTask
  participant K as KCP
  participant Out as KtucpOutput
  participant Net as 选中的网络
  App->>U: write(object)，任意线程
  alt 已失效、正在关闭，或达到软限制
    U-->>App: 返回 false，ByteBuf 仍由调用方 release
  else 接受
    U->>W: 进入写队列
    W->>W: poll 之后立刻减少待发计数
    W->>K: 编码后 kcp.send
    alt 达到硬限制
      W->>U: 关闭会话
    else 未超限
      K->>Out: 时间轮或快速 flush，组段、ACK、重传
      alt 设置了 forceUseNetId 且该网络存在
        Out->>Net: 走强制网络
      else 未设置
        Out->>Net: 走 currentNetId
      end
      alt UDP
        Net->>Net: DatagramPacket，对端是这条网络记下的地址
      else TCP
        Net->>Net: 写入这条网络绑定的 Channel
      end
    end
  end
```

两条限制默认都是 0，等于不限制，原有 `writeBufferSize` 仍然有效。`closeAfterFlush()` 先把已经交给 KCP 的数据发出去再关，默认最多等 3 秒。

## 当前下行怎么变

| 事件 | `autoSwitchByIncoming=true`（默认） | `false` |
| --- | --- | --- |
| 服务端收到包 | 下行切到这个包的网络，并更新该网络地址 | 下行不变 |
| UDP 对端 IP/端口变了 | 每个包都更新 | 仅当这次 input 让 `rcvNxt` 或 `sndUna` 前进 |
| 客户端后连上一条备用通道 | 只登记，不抢走当前下行 | 同左 |
| 应用调用 `applySwitch(netId)` | 网络已绑定才成功 | 同左 |

默认打开是为了旧代码不用改：客户端改从 TCP 发包，服务端的回包会跟着走到 TCP。要自己决定回包网络时关掉它，再用业务消息通知对端。多网络示例把自动切换关掉，消息最后一个字节 `1` 表示「请从你自己的 UDP 回」，`2` 表示 TCP。

```java
channelConfig.setAutoSwitchByIncoming(false);
channelConfig.setAutoConnectAll(false);
channelConfig.setSendQueueSoft(1024);
channelConfig.setSendQueueHard(4096);

// 按类型连接。同类型有多条时再用 connect(netId)
// 只要 UDP 时不要调用 connect(NET_TCP)，并且保持 autoConnectAll=false
ktucpClient.connect(NetTypeEnum.NET_UDP);
ktucpClient.connect(NetTypeEnum.NET_TCP);
if (uktucp.isWritable() && !uktucp.write(payload)) {
    // write 返回 false 时 ByteBuf 还在调用方手里，需要自己 release
}
uktucp.applySwitch(tcpNetId);   // 这条网络还没绑定成功会返回 false
uktucp.closeAfterFlush();
```

`changeCurrentNetId` 也会改下行，并按 `netChangeMinPeriod` / `netChangeMaxCount` 统计切换次数。`applySwitch` 多了一步：网络还没绑定就拒绝。`changeForceUseNet` 不改当前下行，只让下一次输出强制走那条网络。

客户端 `connect()` 在 `autoConnectAll=true` 时拉起全部已配置网络。第一条真正连上的通道成为当前下行，后连上的只登记。

## 纯 UDP 鉴权

TCP 创建和查找会话时能拿到一条独立的 `Channel`。同一个 conv 若已经绑在另一条 TCP 连接上，新连接会被丢掉。纯 UDP 上所有客户端共享一个 `DatagramChannel`，库只能看到「这个 conv + 这个对端地址」。conv 写在 KCP 包头里，抓包就能看到，不能当密码。

库不做登录协议，也不规定 token 的字节布局。它只在**创建会话之前**留了一个口子。会话一旦建好，后续包按 conv 直接进入这条 KCP，不会再问 `ConnectChecker`。所以 token 要放在第一条能到达 `handleReceive` 的业务消息里；如果希望每个业务包都验，就放进自己的 `MessageDecoder`。

示例 `udpauth` 的时序如下。端口 18889，conv `1001`，token `0x5A17C0DE`。正式环境由登录服发放，不要写死。

```mermaid
sequenceDiagram
  participant Login as 登录服
  participant C as 客户端
  participant S as 服务端
  Login->>C: 发放 conv 和 token，库不参与
  C->>S: 第一个 KCP 段，sn=0，包头里是 conv
  alt conv 未发放
    S-->>C: 释放包，不建会话
  else sn 不是 0
    S-->>C: 释放包，不建会话
  else 检查通过
    S->>S: 创建 Uktucp，回调 onConnected
    C->>S: 第一条业务消息，4 字节 token 加后续载荷
    alt token 不对
      S->>S: close
    else token 正确
      S->>S: 记到会话 Attribute
      S->>C: 回写剩余载荷
    end
    C->>S: 之后的 UDP 包，按 conv 进入已有会话
    Note over S: 不再调用 ConnectChecker
  end
```

对应代码：

```java
channelConfig.setUseConvChannel(true);
channelConfig.setConnectChecker((channel, readObject, conv, byteBuf) -> issuedConv.contains(conv));
```

```java
// 客户端 onConnected 里发出的第一包。服务端读完 token 后，剩余字节是载荷
ByteBuf buf = Unpooled.buffer();
buf.writeInt(token);
buf.writeBytes(payload);
uktucp.write(buf);
```

要在字节进入 KCP 之前做无状态 cookie 握手或限流，用 `UdpChannelConfig.addChannelHandler`。这个 Handler 在 `UdpServerChannelHandler` 前面，可以自己回握手包并吞掉，不交给 KCP。cookie 的算法、时钟和封禁策略留在应用里。

可运行的两端：

- `com.hjcenry.udpauth.UdpAuthExampleServer`
- `com.hjcenry.udpauth.UdpAuthExampleClient`

## 追踪计数

`setTrace(true)` 之后，这条会话才有自己的 `KcpStats`，并滚入 `KcpStats.GLOBAL`。默认关闭，flush 和收发不进入计数。

计数点：

| 位置 | 记什么 |
| --- | --- |
| `Kcp.updateAck` | 一次 RTT 样本，最后给出样本数、平均值、最大值 |
| `Kcp.flush` | 本轮首发段、超时重传、快速重传、提前重传 |
| `ReadTask` / `WriteTask` | 交给业务的消息数和字节数 |

没有分位直方图，也不根据重传率建议修改 RTO、interval 或窗口。重传次数会被少数一直未确认的段反复累加，单看比例会偏大。

示例用 JDK 的 `HttpServer` 把 JSON 和页面放在本进程里：

- `com.hjcenry.trace.TraceExampleServer`：KCP `18888`，页面 http://127.0.0.1:18080/ ，JSON 是 `/kcp/stats`
- `com.hjcenry.trace.TraceExampleClient`：每 50ms 发一个 int，用来把计数打出来
- 页面源文件 `ktucp-example/src/main/resources/kcp-trace.html`，每秒拉一次 JSON

`/kcp/stats` 的形状：

```json
{
  "global": {"firstSends": 0, "retransTimeout": 0, "retransFast": 0, "retransEarly": 0, "rttSamples": 0, "rttAvg": 0, "rttMax": 0, "appMessagesIn": 0, "appMessagesOut": 0},
  "sessions": [{"conv": 7, "active": true, "currentNetId": 1, "remote": "/127.0.0.1:50000", "stats": {}}]
}
```

`stats` 与 `global` 字段相同。`setTrace(false)` 时会话上的 `stats` 为 null，全局也不再增加。

## Linux 上的 UDP 多队列

只有 UDP Channel 是 `EpollDatagramChannel`，并且 `bossThreadNum` **显式大于 1** 时，同一个端口会绑定那么多次，并打开 `SO_REUSEPORT`。`bossThreadNum=0` 仍然只绑定一次，避免在没改配置时突然变成多个 socket。非 Linux、或 epoll 不可用时也只绑定一次。

## 和原版 KCP 的关系

只走 UDP、不打开本库额外的外层包装时，线上字节仍是 KCP 段，可以和原版 KCP、kcp-go、C# 端口互通。CRC32、FEC、TCP 通道、鉴权 token 都是本库或应用加上的，对端必须用同一套约定。Java 以外的客户端需要按这个分层自己实现多通道和鉴权，库里带了 C# 服务端兼容示例和 kcp-go 客户端示例。

# 使用注意

- **客户端实现**：该框架仅实现了Java版本，其他版本的客户端需要根据此通信架构进行实现（单纯使用UDP通道的话，也是能和原版KCP兼容的）
- **convId的唯一性**：因不能校验udp的address或tcp的channel，只能依靠convId获取唯一Uktucp对象
- **convId的有效性校验**：conv 从包里读取。TCP 会再核对是不是同一条 Channel。纯 UDP 没有这条连接，用 `setConnectChecker` 拒绝未发放的 conv，再在第一条业务消息里校验 token。conv 本身不是密码。见 `udpauth` 示例
- **处理好多网络连接管理**：因底层配置较为开放，默认为KCP超时即断开所有连接，如有其他配置，请注意连接释放时机
- **Agent**：写或改网络代码前先读 [`.agents/skills/ktucp/SKILL.md`](.agents/skills/ktucp/SKILL.md)。Cursor、Claude Code、Qoder、Kimi Code 的目录是同一份，安装提示词在文档开头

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
10. [调参说明](docs/tuning.md)
11. [KCP 最佳实践](https://github.com/skywind3000/kcp/wiki/KCP-Best-Practice)
12. [C# 兼容服务端](ktucp-example/src/main/java/com/hjcenry/Ktucp4SharpExampleServer.java)
13. [C# 客户端](https://github.com/l42111996/csharp-kcp/blob/master/example-Kcp/KcpRttExampleClient.cs)
14. [兼容 kcp-go 的客户端](ktucp-example/src/main/java/com/hjcenry/Ktucp4GoExampleClient.java)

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