package com.hjcenry.trace;

import com.hjcenry.kcp.ChannelConfig;
import com.hjcenry.kcp.KcpStats;
import com.hjcenry.kcp.Uktucp;
import com.hjcenry.kcp.listener.SimpleKtucpListener;
import com.hjcenry.net.server.KtucpServer;
import com.sun.net.httpserver.HttpServer;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

/**
 * 本进程的 KCP 追踪页。
 * <p>
 * 引擎只提供 {@link KcpStats}。调试页面、接口路径和要不要给调参建议，都由使用方决定。
 * 本示例用 JDK 自带的 HttpServer 暴露两个地址：
 * <ul>
 *     <li>http://127.0.0.1:18080/ 追踪页</li>
 *     <li>http://127.0.0.1:18080/kcp/stats 原始 JSON</li>
 * </ul>
 * KCP 端口 18888。先启动本类，再启动 {@link TraceExampleClient}，然后打开追踪页。
 * 重传次数可能集中在少数段上，页面只展示计数、RTT 平均值和最大值，不根据分位建议改 RTO。
 */
public class TraceExampleServer extends SimpleKtucpListener<ByteBuf> {

    private static final int KCP_PORT = 18888;
    private static final int HTTP_PORT = 18080;

    private final KtucpServer server;

    public TraceExampleServer(KtucpServer server) {
        this.server = server;
    }

    public static void main(String[] args) throws IOException {
        ChannelConfig channelConfig = new ChannelConfig();
        channelConfig.nodelay(true, 40, 2, true);
        channelConfig.setTimeoutMillis(30000);
        channelConfig.setUseConvChannel(true);
        channelConfig.setTrace(true);

        KtucpServer server = new KtucpServer();
        server.init(new TraceExampleServer(server), channelConfig, KCP_PORT);
        startHttp(server);
        System.out.println("KCP udp :" + KCP_PORT);
        System.out.println("trace page : http://127.0.0.1:" + HTTP_PORT + "/");
    }

    @Override
    protected void handleReceive0(ByteBuf cast, Uktucp uktucp) {
        ByteBuf reply = Unpooled.copiedBuffer(cast);
        if (!uktucp.isWritable() || !uktucp.write(reply)) {
            reply.release();
        }
    }

    private static void startHttp(KtucpServer server) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", HTTP_PORT), 0);
        byte[] page = loadPage();
        http.createContext("/", exchange -> {
            byte[] body = "/kcp/stats".equals(exchange.getRequestURI().getPath()) ? statsJson(server) : page;
            String type = body == page ? "text/html; charset=utf-8" : "application/json; charset=utf-8";
            exchange.getResponseHeaders().add("Content-Type", type);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        http.start();
    }

    private static byte[] statsJson(KtucpServer server) {
        StringBuilder builder = new StringBuilder(512);
        builder.append("{\"global\":").append(KcpStats.GLOBAL.toJson()).append(",\"sessions\":[");
        Collection<Uktucp> all = server.getChannelManager().getAll();
        boolean first = true;
        if (all != null) {
            for (Uktucp uktucp : all) {
                if (!first) {
                    builder.append(',');
                }
                first = false;
                appendSession(builder, uktucp);
            }
        }
        builder.append("]}");
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void appendSession(StringBuilder builder, Uktucp uktucp) {
        InetSocketAddress remote = uktucp.user().getCurrentNetRemoteAddress();
        KcpStats stats = uktucp.getStats();
        builder.append('{');
        builder.append("\"conv\":").append(uktucp.getConv());
        builder.append(",\"active\":").append(uktucp.isActive());
        builder.append(",\"currentNetId\":").append(uktucp.user().getCurrentNetId());
        builder.append(",\"remote\":").append(jsonString(remote == null ? "" : remote.toString()));
        builder.append(",\"stats\":").append(stats == null ? "null" : stats.toJson());
        builder.append('}');
    }

    private static String jsonString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static byte[] loadPage() throws IOException {
        InputStream in = TraceExampleServer.class.getClassLoader().getResourceAsStream("kcp-trace.html");
        if (in == null) {
            return "<p>kcp-trace.html missing</p>".getBytes(StandardCharsets.UTF_8);
        }
        try (InputStream source = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = source.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
