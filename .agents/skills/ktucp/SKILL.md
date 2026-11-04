---
name: ktucp
description: >-
  Use when writing, reviewing, or debugging the open-source ktucp-netty library
  (com.hjcenry, KtucpServer, KtucpClient, Uktucp, ChannelConfig, ConnectChecker,
  KcpStats) or an application that depends on io.github.hjcenry:ktucp-net.
  Triggers include multi-channel KCP, UDP plus TCP, autoSwitchByIncoming,
  applySwitch, pure UDP conv authentication, send-queue backpressure,
  closeAfterFlush, SO_REUSEPORT, and the trace page. Do not use for a forked
  game server package such as com.elex.kcp.
---

# ktucp-netty

一条逻辑连接只有一个 `Uktucp`、一个 KCP 状态机。TCP 和 UDP 是它下面的传输通道。业务字节不选择网卡；回包走 `currentNetId`，除非这次输出被 `changeForceUseNet` 强制到另一条已绑定的网络。

本 skill 只覆盖 `com.hjcenry`。登录协议、cookie、封禁名单和业务自己的调试页面留在应用里，不要写进引擎。参数说明在 `docs/tuning.md`，不要据此改库默认 MTU、interval、窗口。

改行为前先读对应源码，不要按方法名猜语义。对外说明以 `README.md` 的「实现细节」为准。

## 模块

| 模块 | 放什么 |
| --- | --- |
| `ktucp-base` | `ChannelConfig`、`Uktucp`、`Kcp`、`KcpStats`、`KtucpConnectChecker`、`KtucpListener` |
| `ktucp-net` | `KtucpServer`、`KtucpClient`、`UdpChannelConfig`、`TcpChannelConfig` |
| `ktucp-fec` | FEC，默认关闭 |
| `ktucp-example` | 可运行示例，依赖坐标是目录名 `ktucp-example`，不是 `ktuc-example` |

Maven：`io.github.hjcenry:ktucp-net:1.3`。没有明确要求时不要改版本号，也不要把库默认 MTU、interval、窗口改成某个业务的值。

编译：

```text
mvn -pl ktucp-base,ktucp-net,ktucp-example -am -DskipTests compile
```

## 先选哪条路径

- 只需要一条 UDP，并且要和原版 KCP、kcp-go、C# 互通：`init(listener, config, port)` / 客户端 `init(listener, config, remote)` 后再 `connect()`。不要开 CRC32、FEC、TCP。
- TCP 与 UDP 同时存在，或要纯 UDP 鉴权：`setUseConvChannel(true)`，用 `addNetChannelConfig` 放入 `TcpChannelConfig` / `UdpChannelConfig`，再调用不带端口的 `init(listener, config)`。地址查找只能用于单一网络类型。
- 回包必须由业务决定，而不是跟着最近一个入站包走：`setAutoSwitchByIncoming(false)`，之后只靠 `applySwitch(netId)`。
- 要计数或调试页：`setTrace(true)`，读 `uktucp.getStats()` 或 `KcpStats.GLOBAL.toJson()`。照着 `trace` 示例做页面，不要在库里加分位数，也不要根据重传比例建议改 RTO。

## 启动

服务端 `init(listener, config, port)` 只加一条 UDP 并绑定。客户端同名 `init` 只创建对象和一条 UDP 配置，**不会拨号**。`connect()` 在 `autoConnectAll=true`（默认）时拉起全部已配置网络。关掉之后 `connect()` 只打日志，必须再调用 `connect(NetTypeEnum)` 或 `connect(int netId)`。

自定义 `netId` 从 1 开始，0 表示自动分配。netId 只在本进程内有效，不能写给对端。多网络示例用消息最后一个字节表示「请用你自己的 UDP / TCP」，不是把本端 id 发过去。

客户端第一条真正连上、且当前还没有 Channel 的网络成为下行。后连上的通道只登记，不抢走当前链路。

`KtucpListener.handleReceive` 必须实现。`onConnected`、`handleClose`、`handleIdleTimeout` 有空实现，`handleException` 默认打印堆栈。只处理一种消息时继承 `SimpleKtucpListener`，实现 `handleReceive0`。它在回调后会 `release` 消息；要留下这个对象就先 `retain`。

## 收包

Netty IO 线程只做 CRC、TCP 拆包、自定义 Handler 和入队。`kcp.input`、解码、`handleReceive` 都在这条会话的消息线程上。不要在 `handleReceive` 里阻塞或等待本进程别的任务。

新 conv 建会话前：

1. TCP 上这个 conv 已经绑在另一条 `Channel`：丢弃。
2. `ConnectChecker.allow` 返回 false：释放 `ByteBuf`，不建会话。
3. 第一个段的 `sn` 不是 0：同样释放，不建会话。
4. 通过之后才创建 `Uktucp`，这条网络作为初始下行，然后 `onConnected`。

`ConnectChecker` 看到的是原始 KCP 包，不是解码后的业务消息。这里只判断 conv 有没有发放。不要 `release` 传入的 `ByteBuf`，也不要在这里解析应用 token。会话一旦存在，后续包按 conv 进入，**不会再调用** checker。

token 放在第一条到达 `handleReceive` 的业务消息里。每个业务包都要验，就写进自己的 `MessageDecoder`。字节还不能进 KCP 的 cookie 或限流，用 `UdpChannelConfig.addChannelHandler`，挂在 `UdpServerChannelHandler` 前面，自己回包并吞掉。

已有会话时，`autoSwitchByIncoming=true`（默认）会把下行切到这个包的网络，并刷新该网络地址；已有的 TCP `Channel` 不会因此被关掉。设为 false 时下行不变：UDP 只在这次 input 让 `rcvNxt` 或 `sndUna` 前进后更新对端地址；TCP 的 `Channel` 对象变了就替换旧连接，仍然不改下行。

## 发包

`write` 线程安全，成功返回 true 后由库 `release`，调用方不要再释放。返回 false 时对象还在调用方手里，`ByteBuf` 必须自己 `release`。false 的原因是未激活、正在 `closeAfterFlush`、达到 `sendQueueSoft`，或旧的 `writeBufferSize` 已满。

`isWritable()` 为 false 时不要写。`sendQueueSoft` 和 `sendQueueHard` 默认 0，表示不限制。硬限制在 `WriteTask` 里关闭会话。`closeAfterFlush()` 默认最多等 3 秒，排空后关闭；等待期间不再把新的业务消息交给监听器，但会继续 input 以收 ACK。

输出选择：`forceUseNetId` 有值且网络存在就用它，否则用 `currentNetId`。UDP 发到该网络记下的对端地址；TCP 写入该网络绑定的 `Channel`。

| 方法 | 作用 |
| --- | --- |
| `applySwitch(netId)` | 网络已绑定才改下行，否则 false |
| `changeCurrentNetId(netId)` | 改下行，并按 `netChangeMinPeriod` / `netChangeMaxCount` 计数 |
| `changeForceUseNet(netId)` | 不改当前下行，只让随后的输出走这条网络 |
| `resetForceUseNet()` | 取消强制 |

## 不要做

- 不要把 conv 当密码。它在 KCP 包头里，抓包可见。
- 不要在 `autoConnectAll=false` 时调用 `connect(NET_TCP)` 却以为自己只连了 UDP。
- 不要因为 `bossThreadNum=0` 就期待 `SO_REUSEPORT`。只有 UDP 是 `EpollDatagramChannel` 且 `bossThreadNum` 显式大于 1 才按该次数绑定同一端口。
- 不要用重传次数除以首发次数判断丢包或调 `minrto`。少数一直未确认的段会把次数放大。`KcpStats` 只有次数、RTT 平均值和最大值。
- 不要把登录握手、洪水防护或按重传率改 RTO 的规则写进引擎。协议留在应用或示例里。
- 会话失效时读队列会释放；不要再从外部持有那些 `ByteBuf`。

## 示例

先改最接近的示例，不要从零发明一套启动代码。

| 需求 | 类 |
| --- | --- |
| 单通道延迟 | `com.hjcenry.rtt` |
| 双通道，消息尾字节 1=对端 UDP、2=对端 TCP | `com.hjcenry.multinet` |
| 纯 UDP：checker 认 conv，首包 int32 token | `com.hjcenry.udpauth` |
| `setTrace(true)`，HTTP 18080，页面 `/`，JSON `/kcp/stats` | `com.hjcenry.trace` |

正文以仓库里的 `.agents/skills/ktucp/SKILL.md` 为准。`.cursor/skills`、`.claude/skills`、`.qoder/skills`、`.kimi-code/skills` 下的同名文件必须与它一致。
