# 调参说明

参数在 `ChannelConfig` 上改，计数看 `KcpStats`。

协议层的一般建议见 [KCP 最佳实践](https://github.com/skywind3000/kcp/wiki/KCP-Best-Practice)。

## 库默认值

默认值跟原版 KCP 一致。要改参数就改自己的 `ChannelConfig`，不要改库源码里的默认值。

| 项 | 默认 | 怎么改 |
| --- | --- | --- |
| `interval` | 100 毫秒 | `nodelay(nodelay, interval, resend, nc)` |
| 发送窗口 / 接收窗口 | 32 | `setSndWnd` / `setRcvWnd` |
| MTU | 1400 | `setMtu`。两端必须相同 |
| `nodelay` | false | `nodelay(true, ...)` 后最小 RTO 从 100 毫秒降到 30 毫秒 |
| `fastresend` | 0 | `nodelay` 的第三个参数。2 表示跳过 2 次确认就快速重传 |
| `nocwnd` | false | `nodelay` 的第四个参数。true 表示关闭拥塞窗口 |
| 发送队列软限制 / 硬限制 | 0，不限制 | `setSendQueueSoft` / `setSendQueueHard` |
| 空闲超时 | 0，不因空闲关闭 | `setTimeoutMillis`。大于 0 时，这么久没收到包会进入空闲处理 |
| 追踪 | 关 | `setTrace(true)` |

低延迟业务常见的一组是应用自己的选择，例如 `nodelay(true, 20, 2, true)`、窗口 128 到 256、MTU 1200。这不是本库的默认值。`interval` 多落在 10 到 40 毫秒：越小重传越勤，每个会话的定时开销越大。窗口不预分配内存。客户端接收窗口要不少于对端发送窗口，否则发送方会被对端窗口卡住。

## 看哪些数

`setTrace(true)` 之后看 `uktucp.getStats()` 或 `KcpStats.GLOBAL`。示例是 `com.hjcenry.trace.TraceExampleServer`，页面在 http://127.0.0.1:18080/ ，JSON 在 `/kcp/stats`。

计数只有这些：首发段、超时重传、快速重传、提前重传、RTT 样本数、平均值、最大值，以及交给业务的消息数和字节数。没有分位数，也没有「因此去改 RTO」的建议。

重传次数除以首发次数，会被少数一直没被确认的段放大。比例很高、RTT 平均值仍然很低时，先找没有 ACK 的会话或中间把 ACK 拖住的调度。这种情况不要加大最小 RTO，也不要改 `interval`。RTT 最大值是样本里的最大一次，不是分位数。

## 现象对应哪个旋钮

| 现象 | 可以动的配置 |
| --- | --- |
| 下行突发大，待确认段顶满发送窗口 | 加大 `setSndWnd`。对端 `setRcvWnd` 也要够 |
| RTT 平均值本身就高 | 链路慢。`interval` 可以略减小。不要只看一次最大值 |
| 对端不读，本端内存一直涨 | 设置软限制和硬限制。`write` 返回 false 时调用方自己 `release`。硬限制会关闭会话 |
| Linux 上 UDP 收包线程打满 | `bossThreadNum` 显式大于 1，并且 Channel 是 `EpollDatagramChannel`，才会按该次数 `SO_REUSEPORT`。配 0 仍然只绑一次。同机多进程不要共用一个 UDP 端口，否则内核会把包分到不同进程 |
| 只想确认链路能通 | 跑 `ktucp-example` 里的 `rtt`。要看重传拆分再开 `trace` |

`fastFlush` 默认打开：有数据就尽快 flush，延迟更低，CPU 更高。`interval` 已经很小的时候可以关掉。

## 示例

- `com.hjcenry.rtt`：单通道延迟
- `com.hjcenry.multinet`：UDP 与 TCP，消息尾字节决定回包通道
- `com.hjcenry.udpauth`：纯 UDP 建会话
- `com.hjcenry.trace`：计数和页面
