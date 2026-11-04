# Tuning

Change parameters on `ChannelConfig`. Read counters from `KcpStats`.

For the protocol itself, see [KCP Best Practice](https://github.com/skywind3000/kcp/wiki/KCP-Best-Practice).

## Library defaults

Defaults match original KCP. Change your own `ChannelConfig`. Leave the defaults in the library source as they are.

| Item | Default | How to change |
| --- | --- | --- |
| `interval` | 100 ms | `nodelay(nodelay, interval, resend, nc)` |
| send / receive window | 32 | `setSndWnd` / `setRcvWnd` |
| MTU | 1400 | `setMtu`. Both peers must use the same value |
| `nodelay` | false | `nodelay(true, ...)` lowers the minimum RTO from 100 ms to 30 ms |
| `fastresend` | 0 | Third argument of `nodelay`. `2` fast-retransmits after 2 skipped ACKs |
| `nocwnd` | false | Fourth argument. `true` disables the congestion window |
| send queue soft / hard limit | 0, unlimited | `setSendQueueSoft` / `setSendQueueHard` |
| idle timeout | 0, no idle close | `setTimeoutMillis`. A positive value closes after that long with no receive |
| trace | off | `setTrace(true)` |

A low-latency application often chooses its own set, for example `nodelay(true, 20, 2, true)`, windows 128 to 256, MTU 1200. That set is not the library default. `interval` is usually 10 to 40 ms: smaller values retransmit sooner and cost more timer work per session. Windows do not preallocate memory. The peer receive window should be at least this side's send window.

## What the counters mean

After `setTrace(true)`, read `uktucp.getStats()` or `KcpStats.GLOBAL`. `com.hjcenry.trace.TraceExampleServer` serves http://127.0.0.1:18080/ and JSON at `/kcp/stats`.

The counters are first sends, timeout / fast / early retransmits, RTT sample count, average, and maximum, plus application messages and bytes. There is no percentile histogram and no advice to change RTO.

Retransmit count divided by first sends is inflated by a few segments that are never acknowledged. A high ratio with a low average RTT means look for missing ACKs. Do not raise the minimum RTO or change `interval` for that snapshot. The maximum RTT is the largest sample, not a percentile.

## Which knob matches which symptom

| Symptom | Knob |
| --- | --- |
| Bursts fill the send window | Raise `setSndWnd`. The peer `setRcvWnd` must be large enough too |
| Average RTT is high | The path is slow. A slightly smaller `interval` can help. Do not tune from one maximum |
| The peer stops reading and memory grows | Set the soft and hard queue limits. The caller releases the buffer when `write` returns false. The hard limit closes the session |
| UDP receive threads are saturated on Linux | `SO_REUSEPORT` is used only when `bossThreadNum` is explicitly greater than 1 and the channel is an `EpollDatagramChannel`. `0` still binds once. Do not share one UDP port across processes on the same machine |
| Check that the path works | Run `rtt` under `ktucp-example`. Turn on `trace` when the retransmit split matters |

`fastFlush` defaults to on: data is flushed immediately, which lowers delay and raises CPU. Turn it off when `interval` is already very small.

## Examples

- `com.hjcenry.rtt`: one-channel latency
- `com.hjcenry.multinet`: UDP and TCP, the last message byte chooses the reply channel
- `com.hjcenry.udpauth`: creating a session over UDP only
- `com.hjcenry.trace`: counters and a page
