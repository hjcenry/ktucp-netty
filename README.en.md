# ktucp-netty

[![Powered][2]][1]

[1]: https://github.com/skywind3000/kcp
[2]: http://skywind3000.github.io/word/images/kcp.svg

[中文文档](https://github.com/hjcenry/ktucp-netty/blob/master/README.md)

> **KTUCP implementation: KCP as the application layer, TCP/UDP multi-channel protocol layer**

`KCP is a udp-based fast and reliable protocol (udp), which can reduce the average delay by 30% -40% at the cost of wasting 10% -20% of bandwidth over TCP, and reduce the maximum delay by three times the transmission effect.`

Modifications based on the original author's open source project:https://github.com/l42111996/java-Kcp.git

Original projects:

**Communication architecture**

```
Application <--> UDP <--> KCP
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
```
 Application
     ┌┴┐          
   UDP TCP  ...(several nets)
     └┬┘
     KCP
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

Pure UDP has no TCP Channel to bind a session to. `conv` is visible in the KCP header, so it is not a secret. Issue the conv, reject anything else in `ConnectChecker`, and verify a token on the first application message. See `com.hjcenry.udpauth`. A stateless cookie handshake stays in the application; put it in a custom handler before KCP if the handshake must not enter KCP.

`KtucpMultiNetExampleClient` turns auto-switch off and tells the peer which network to reply on. `com.hjcenry.trace` is a small debug page over `KcpStats`. It shows counts and RTT average/max, and does not recommend parameter changes.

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
```java
[main] INFO com.hjcenry.log.KtucpLog - KtucpServer Start :
===========================================================
TcpNetServer{bindPort=8888, bossGroup.num=1, ioGroup.num=8}
UdpNetServer{bindPort=8888, bossGroup.num=8, ioGroup.num=0}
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
```

## 4. watch log
```java
[main] INFO com.hjcenry.log.KtucpLog - KtucpClient Connect :
===========================================================
TcpNetClient{connect= local:null -> remote:/127.0.0.1:8888, ioGroup.num=8}
UdpNetClient{connect= local:null -> remote:/127.0.0.1:8888, ioGroup.num=0}
===========================================================
```

> `The above is a simple example to quickly start the KTUCP service and client. For details about how to use multiple networks, see Examples 3 and 4 below`

# Use caution
- **Client implementation** : this framework only implemented the Java version, other versions of the client needs to be implemented according to this communication architecture (UDP channel only, but also compatible with the original KCP)
- **ConvId uniqueness** : Can not verify udp address or TCP channel, only rely on convId to obtain a unique Uktucp object
- **Validation of convId** : conv is read from the packet. TCP also checks the Channel. Pure UDP has no Channel, so use `setConnectChecker` to reject an unknown conv, then check a token on the first business message. conv itself is not a secret. See the `udpauth` example
- **Handle several network connections management** : because the underlying configuration is more open, the default is KCP timeout, that is, disconnect all connections, if there are other configurations, please note the connection release time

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
10. [KCP best practice](https://github.com/skywind3000/kcp/wiki/KCP-Best-Practice)
11. [C# compatible server](ktucp-example/src/main/java/com/hjcenry/Ktucp4SharpExampleServer.java)
12. [C# client](https://github.com/l42111996/csharp-kcp/blob/master/example-Kcp/KcpRttExampleClient.cs)
13. [kcp-go compatible client](ktucp-example/src/main/java/com/hjcenry/Ktucp4GoExampleClient.java)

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