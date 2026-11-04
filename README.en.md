# ktucp-netty

[![Powered][2]][1]

[1]: https://github.com/skywind3000/kcp
[2]: http://skywind3000.github.io/word/images/kcp.svg

[中文文档](https://github.com/hjcenry/ktucp-netty/blob/master/README.md)

> **KTUCP implementation: KCP as the application layer, TCP/UDP multi-channel protocol layer**

`KCP is a udp-based fast and reliable protocol (udp), which can reduce the average delay by 30% -40% at the cost of wasting 10% -20% of bandwidth over TCP, and reduce the maximum delay by three times the transmission effect.`

Modifications based on the original author's open source project:https://github.com/l42111996/java-Kcp.git

## Where it fits

One logical connection can hold UDP and TCP at the same time. Traffic normally rides KCP. When UDP is blocked, the peer address changes, or another path is better, the same session moves to another channel instead of reconnecting from scratch.

**Games**

- Low-latency combat servers: input, skills, hits, lockstep
- Large maps and strategy games: positions, marches, heartbeats, and the occasional large state blob
- Mobile networks: when a carrier drops UDP or a NAT mapping expires, replies move to TCP
- Wi-Fi and cellular handoff: the same conv stays, and the peer address follows
- Rooms, matchmaking, and spectating: ordered state, small packets

**Difficult networks**

- High delay and loss, where reliable UDP cuts the tail latency. Cross-border and cross-carrier links are the usual case
- UDP as the primary path, TCP as the backup, or several attachments on one side
- Long-lived connections whose public address changes, such as mobile networks and multi-homed hosts

**Outside games**

- Remote control: keyboard, mouse, and commands for a cloud desktop or remote terminal, plus status coming back
- Machines: teleoperation and acknowledged commands for robots, drones, and industrial devices
- IoT: commands that must arrive, and telemetry or alarms that must not be dropped
- Live collaboration: cursors, presence, whiteboard strokes, small room messages
- Signaling next to a live or voice stream: join, speaker order, room state, comments, and gifts
- Proxies and tunnels: a reliable layer on a lossy path, with a lower delay than TCP alone

Media frames that can be dropped belong on a lossy protocol. This library carries input, state, and signaling that must arrive in order.

## Tuning and tests

How to choose parameters, and how to read a retransmit count, is in [Tuning](docs/tuning.en.md). Library defaults are interval 100 ms, window 32, MTU 1400. A low-latency deployment can use a smaller interval and a larger window. The tuning note gives one common set.

Latency, multiple networks, pure UDP authentication, and the trace page are runnable examples below.

## Install the agent skill

Opening this repository is enough. The same [skill](.agents/skills/ktucp/SKILL.md) is already in the directories each agent scans:

| Path | Read by |
| --- | --- |
| `.agents/skills/ktucp/` | Codex, Kimi Code, Cursor, and other agents that use this shared directory |
| `.cursor/skills/ktucp/` | Cursor |
| `.claude/skills/ktucp/` | Claude Code |
| `.qoder/skills/ktucp/` | Qoder |
| `.kimi-code/skills/ktucp/` | Kimi Code |

To use the library from another project, paste this to the current agent:

```text
Install the ktucp-netty agent skill. Copy the file as-is. Do not rewrite or summarize it.

Source: https://raw.githubusercontent.com/hjcenry/ktucp-netty/master/.agents/skills/ktucp/SKILL.md
If the current directory is the ktucp-netty repo, copy .agents/skills/ktucp/SKILL.md instead.

If you know which agent you are, write only that user directory. Otherwise write ~/.agents/skills/ktucp/SKILL.md (on Windows, %USERPROFILE%\.agents\skills\ktucp\SKILL.md).
- Codex, Cursor, Kimi Code, Gemini CLI, Copilot, OpenCode, Windsurf: ~/.agents/skills/ktucp/SKILL.md
- Claude Code: ~/.claude/skills/ktucp/SKILL.md
- Qoder: ~/.qoder/skills/ktucp/SKILL.md
- Kimi Code also reads: ~/.kimi-code/skills/ktucp/SKILL.md

Create missing directories. Overwrite an existing file. Reply with only the path you wrote.
```

Original projects:

**Communication architecture**

```mermaid
flowchart LR
  app[Application] <--> udp[UDP]
  udp <--> kcp[KCP]
```

**Function realization**

- Java version of KCP basic implementation
- Optimize flush policy for KCP
- Based on event-driven, make full use of multi-core
- You can configure multiple KCP parameters
- You can configure conv or address(IP +port) to determine unique connections
- Include fec to reduce latency
- With crc32 check

New additions and optimizations based on original projects:

**Communication architecture**

```mermaid
flowchart TB
  app[Application] --> kcp["One KCP"]
  kcp --> udp[UDP]
  kcp --> tcp[TCP]
  kcp --> more["More nets"]
```

**Optimizations and additions**

- Multiple TCP/UDP networks, custom Netty options, handlers, codecs, and a pluggable clock
- Incoming packets switch the current reply link by default (`setAutoSwitchByIncoming(true)`)
- Set that flag to false to switch only through `applySwitch` / `changeCurrentNetId`. UDP peer addresses then move only after KCP advances
- Pure UDP authentication: `setConnectChecker` rejects an unknown conv before a session exists. The application checks a token on the first business message. No extra TCP channel is required
- Optional send-queue soft limit (`isWritable` / `write` returns false) and hard limit (close). Default 0 keeps the old unlimited behavior
- `closeAfterFlush` drains then closes
- The read queue is released when the session is inactive, and a packet that arrives during processing is rescheduled
- On Linux epoll, UDP `bossThreadNum > 1` binds that many sockets with `SO_REUSEPORT`. `0` still binds once
- `setAutoConnectAll(false)` then `connect(NetTypeEnum)` or `connect(netId)`. Custom net ids start at 1; 0 means auto. A later channel does not take the current link
- `setTrace(true)` then `KcpStats.toJson()`. A sample page is `TraceExampleServer` at http://127.0.0.1:18080/

MTU, interval and window defaults are unchanged.

# Why use multiple networks

According to[Origin author's recommendations on the use of KCP](https://github.com/skywind3000/kcp/wiki/Cooperate-With-Tcp-Server)
In practice, it is best to use TCP and UDP:
1. The Chinese network is special, and UDP packets may be blocked by the firewall
2. When LB is used on the TCP network, one end of the TCP network may fail to detect the connection of the other end
3. A reliable TCP connection can be used as the standby line. When UDP fails, the standby TCP connection can be used

Combined with the above requirements,**The purpose of this open source library is to integrate TCP and UDP networks into the same KCP mechanism, and even enable multiple TCP and UDP services.**
In addition, the basic Netty configuration permission is open to the maximum extent, and users can customize their own network framework according to their own requirements

`Welcome to use, there are any bugs and optimization requirements, welcome to commit issues to discuss`

# Java Doc
https://hjcenry.com/ktucp/doc/

# Quick Start

# Maven Repository
```xml
<dependency>
    <groupId>io.github.hjcenry</groupId>
    <artifactId>ktucp-net</artifactId>
    <version>1.3</version>
</dependency>
```

## Server

## 1. create ChannelConfig
```java
ChannelConfig channelConfig = new ChannelConfig();
channelConfig.nodelay(true, 40, 2, true);
channelConfig.setSndWnd(512);
channelConfig.setRcvWnd(512);
channelConfig.setMtu(512);
channelConfig.setTimeoutMillis(10000);
channelConfig.setUseConvChannel(true);
// you can configure most here
// ...
```

## 2. create KtucpListener to listener the net event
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

## 3. create and init KtucpServer
```java
KtucpServer ktucpServer = new KtucpServer();
// start a UDP port for default
ktucpServer.init(ktucpListener, channelConfig, 8888);
```

## 4. watch log

This `init` starts UDP only, so the log lists `UdpNetServer` alone. A configured TCP net adds a `TcpNetServer` line. `bossGroup.num=0` means one thread per CPU.

```
[main] INFO com.hjcenry.log.KtucpLog - KtucpServer Connect :
===========================================================
UdpNetServer{bindPort=8888, bossGroup.num=0, ioGroup.num=0}
===========================================================
```

## Client

## 1. create ChannelConfig
```java
ChannelConfig channelConfig = new ChannelConfig();
// the client has a parameter convId more than server
channelConfig.setConv(1);
channelConfig.nodelay(true, 40, 2, true);
channelConfig.setSndWnd(512);
channelConfig.setRcvWnd(512);
channelConfig.setMtu(512);
channelConfig.setTimeoutMillis(10000);
channelConfig.setUseConvChannel(true);
// you can configure most here
// ...
```

## 2. create KtucpListener to listener the net event 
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

## 3. create and init KtucpClient
```java
// start a UDP port for default
KtucpClient ktucpClient = new KtucpClient();
ktucpClient.init(ktucpListener, channelConfig, new InetSocketAddress("127.0.0.1", 8888));
// init builds the objects; connect dials
ktucpClient.connect();
```

## 4. watch log

```
[main] INFO com.hjcenry.log.KtucpLog - KtucpClient Connect :
===========================================================
UdpNetClient{connect= local:null -> remote:/127.0.0.1:8888, ioGroup.num=0}
===========================================================
```

> `The above is a simple example to quickly start the KTUCP service and client. For details about how to use multiple networks, see Examples 3 and 4 below`

# How a packet moves

One `Uktucp` is one KCP state machine. TCP and UDP are transports under it. Business bytes do not choose the wire. The reply path is `currentNetId`, unless `changeForceUseNet` overrides the next send.

The layer picture is structure, so it stays a flowchart. Receive and send are ordered calls among Netty, the session, and the application, so those are sequence diagrams.

```mermaid
flowchart TB
  biz["handleReceive / write"] --> codec["Codec, optional"]
  codec --> kcp["One KCP<br/>conv, windows, RTO, ACK"]
  kcp --> route["currentNetId or forceUseNetId"]
  route --> udp["UDP DatagramChannel<br/>one port, peers split by address"]
  route --> tcp["TCP SocketChannel<br/>one Channel per connection"]
```

```mermaid
sequenceDiagram
  participant IO as Netty IO
  participant H as ChannelHandler
  participant U as Uktucp
  participant R as ReadTask
  participant L as Listener
  IO->>H: UDP datagram or TCP bytes
  Note over H: CRC32, TCP framing, custom handlers. IO only frames
  alt New conv rejected: other TCP Channel, checker denies, or sn is not 0
    H-->>IO: Release or drop. No session
  else New conv accepted and sn is 0
    H->>U: Create the session. This net is the first reply link
    U->>L: onConnected
    H->>U: read, enqueue
    U->>R: ReadPacket
    R->>L: kcp.input, decode, handleReceive
  else Existing session, autoSwitchByIncoming true
    H->>U: Move the reply link to this net and refresh its addresses
    H->>U: read
    U->>R: ReadPacket
    R->>L: handleReceive
  else Existing session, auto-switch off, UDP
    H->>U: read(buf, netId, sender). Reply link stays
    Note over U: UDP peer address moves only after rcvNxt or sndUna advances
    U->>R: ReadPacket
    R->>L: handleReceive
  else Existing session, auto-switch off, TCP
    H->>U: Replace the Channel if it changed. Reply link stays
    H->>U: read
    U->>R: ReadPacket
    R->>L: handleReceive
  end
```

```mermaid
sequenceDiagram
  participant App as Caller
  participant U as Uktucp
  participant W as WriteTask
  participant K as KCP
  participant Out as KtucpOutput
  participant Net as Chosen net
  App->>U: write(object), any thread
  alt Inactive, closing, or soft limit
    U-->>App: false. Caller releases the ByteBuf
  else Accepted
    U->>W: Write queue
    W->>W: Decrement the pending count right after poll
    W->>K: Encode, then kcp.send
    alt Hard limit
      W->>U: Close the session
    else Under the limit
      K->>Out: Timer or fast flush. Segments, ACK, retransmit
      alt forceUseNetId is set and that net exists
        Out->>Net: Forced net
      else Not set
        Out->>Net: currentNetId
      end
      alt UDP
        Net->>Net: Datagram to the address stored for this net
      else TCP
        Net->>Net: Write the Channel bound to this net
      end
    end
  end
```

`KtucpServer.init(listener, config, port)` starts UDP only. Add a `TcpChannelConfig` and a `UdpChannelConfig`, then call `init(listener, config)`, for both. Net ids are allocated per process. A custom id starts at 1; 0 means auto. Do not send your local net id to the peer.

Receive path: the Netty IO thread only frames and enqueues. `ReadTask` runs on that session's message executor: `kcp.input`, then the optional decoder, then `handleReceive`. A new conv is accepted only when `ConnectChecker` allows it and the first segment `sn` is 0. TCP also drops the packet when that conv is already bound to a different `Channel`. If the session already exists, `autoSwitchByIncoming=true` (the default) moves the reply link onto the network that just received the packet and refreshes that network's addresses. Set it to false and the reply link stays; a UDP peer address is updated only after `rcvNxt` or `sndUna` advances.

Send path: `write` only enqueues. `WriteTask` encodes and calls `kcp.send`. Flush runs from the timer wheel. `KtucpOutput` writes a UDP datagram to the address stored for the chosen net, or writes the TCP `Channel` of that net. `sendQueueSoft=0` and `sendQueueHard=0` leave the queue unlimited. `closeAfterFlush()` drains for up to 3 seconds, then closes.

The first client channel that finishes connecting becomes the current link. A later `connect(netId)` only registers the backup. With `autoConnectAll=false`, `connect()` itself dials nothing until `connect(NetTypeEnum)` or `connect(netId)`.

# Pure UDP authentication

UDP clients share one `DatagramChannel`, so the library cannot tell them apart by a TCP connection. `conv` sits in the KCP header and is not a secret. `setConnectChecker` runs only while the session does not exist yet. After the session exists, later datagrams with that conv enter KCP directly and the checker is not called again. Put the token in the first business message that reaches `handleReceive`. Check every message in your own `MessageDecoder` if each packet must be authenticated.

`com.hjcenry.udpauth` uses port 18889, conv `1001`, and token `0x5A17C0DE`:

```mermaid
sequenceDiagram
  participant Login as Login
  participant C as Client
  participant S as Server
  Login->>C: Issue conv and token, outside this library
  C->>S: First KCP segment, sn=0, conv in the header
  alt Unknown conv or sn is not 0
    S-->>C: Release the buffer, no session
  else Accepted
    S->>S: Create Uktucp, onConnected
    C->>S: First message, int32 token plus payload
    alt Bad token
      S->>S: close
    else Good token
      S->>S: Mark the session
      S->>C: Echo the remaining payload
    end
    C->>S: Later datagrams join the session by conv
    Note over S: ConnectChecker is not called again
  end
```

A stateless cookie or rate limit that must not enter KCP belongs in a handler added with `UdpChannelConfig.addChannelHandler`. That handler sits in front of `UdpServerChannelHandler`.

# Trace

`setTrace(true)` creates a per-session `KcpStats` and also rolls it into `KcpStats.GLOBAL`. The hot path does not count while this is off. Recorded points are RTT samples inside `updateAck` (count, average, max), flush counters (first send, timeout, fast, early), and application messages in `ReadTask` / `WriteTask`. There is no percentile histogram and no advice to change RTO.

`TraceExampleServer` listens on KCP `18888` and http://127.0.0.1:18080/ . `/kcp/stats` returns `global` plus one object per session (`conv`, `active`, `currentNetId`, `remote`, `stats`). `TraceExampleClient` sends an int every 50ms. The page is `ktucp-example/src/main/resources/kcp-trace.html`.

`KtucpMultiNetExampleClient` turns auto-switch off. The last byte of its message is `1` for "reply on your UDP" or `2` for "reply on your TCP".

On Linux epoll, a UDP server binds the same port once per boss thread only when `bossThreadNum > 1` (`SO_REUSEPORT`). `0` still binds a single socket. Plain UDP with no CRC, FEC, or TCP still speaks stock KCP segments.

# Use caution
- **Client implementation** : this framework only implemented the Java version, other versions of the client needs to be implemented according to this communication architecture (UDP channel only, but also compatible with the original KCP)
- **ConvId uniqueness** : Can not verify udp address or TCP channel, only rely on convId to obtain a unique Uktucp object
- **Validation of convId** : conv is read from the packet. TCP also checks the Channel. Pure UDP has no Channel, so use `setConnectChecker` to reject an unknown conv, then check a token on the first business message. conv itself is not a secret. See the `udpauth` example
- **Handle several network connections management** : because the underlying configuration is more open, the default is KCP timeout, that is, disconnect all connections, if there are other configurations, please note the connection release time
- **Agents**: read [`.agents/skills/ktucp/SKILL.md`](.agents/skills/ktucp/SKILL.md) before changing networking code. The Cursor, Claude Code, Qoder, and Kimi Code copies are the same file. The install prompt is at the top of this document

# Use methods and examples
1. [RTT server](ktucp-example/src/main/java/com/hjcenry/rtt/KtucpRttExampleServer.java)
2. [RTT client](ktucp-example/src/main/java/com/hjcenry/rtt/KtucpRttExampleClient.java)
3. [Multi-net server](ktucp-example/src/main/java/com/hjcenry/multinet/KtucpMultiNetExampleServer.java)
4. [Multi-net client](ktucp-example/src/main/java/com/hjcenry/multinet/KtucpMultiNetExampleClient.java)
5. [Pure UDP auth server](ktucp-example/src/main/java/com/hjcenry/udpauth/UdpAuthExampleServer.java)
6. [Pure UDP auth client](ktucp-example/src/main/java/com/hjcenry/udpauth/UdpAuthExampleClient.java)
7. [Trace page server](ktucp-example/src/main/java/com/hjcenry/trace/TraceExampleServer.java)
8. [Trace page client](ktucp-example/src/main/java/com/hjcenry/trace/TraceExampleClient.java)
9. [Trace page](ktucp-example/src/main/resources/kcp-trace.html)
10. [Tuning](docs/tuning.en.md)
11. [KCP best practice](https://github.com/skywind3000/kcp/wiki/KCP-Best-Practice)
12. [C# compatible server](ktucp-example/src/main/java/com/hjcenry/Ktucp4SharpExampleServer.java)
13. [C# client](https://github.com/l42111996/csharp-kcp/blob/master/example-Kcp/KcpRttExampleClient.cs)
14. [kcp-go compatible client](ktucp-example/src/main/java/com/hjcenry/Ktucp4GoExampleClient.java)

# The relevant data

1. https://github.com/skywind3000/kcp Original C version of KCP
2. https://github.com/xtaci/kcp-go The GO version, KCP with a lot of optimizations
3. https://github.com/Backblaze/JavaReedSolomon Java version of fec
4. https://github.com/LMAX-Exchange/disruptor High performance interthread messaging library
5. https://github.com/JCTools/JCTools High performance concurrent library
6. https://github.com/szhnet/kcp-netty Java version of a KCP
7. https://github.com/l42111996/csharp-kcp DotNetty based c# version of KCP, perfect compatibility
8. https://github.com/l42111996/java-Kcp.git The original version of this open source library

# Communication

- wechat:hjcenry