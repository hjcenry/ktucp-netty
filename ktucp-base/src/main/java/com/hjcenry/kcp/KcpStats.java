package com.hjcenry.kcp;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 可选的收发与重传计数。
 * <p>
 * {@link ChannelConfig#setTrace(boolean)} 打开后，连接持有一份自己的计数，并同时计入 {@link #GLOBAL}。
 * 默认关闭，flush 和收发热路径不进入这里。只记录发生了什么，不根据重传率或 RTT 给出调参结论。
 */
public final class KcpStats {

    /**
     * 进程内所有已创建连接的合计
     */
    public static final KcpStats GLOBAL = new KcpStats(true);

    private final boolean global;
    private final LongAdder appMessagesIn = new LongAdder();
    private final LongAdder appMessagesOut = new LongAdder();
    private final LongAdder appBytesIn = new LongAdder();
    private final LongAdder appBytesOut = new LongAdder();
    private final LongAdder firstSends = new LongAdder();
    private final LongAdder retransTimeout = new LongAdder();
    private final LongAdder retransFast = new LongAdder();
    private final LongAdder retransEarly = new LongAdder();
    private final LongAdder rttSamples = new LongAdder();
    private final LongAdder rttSum = new LongAdder();
    private final AtomicLong rttMax = new AtomicLong();

    public KcpStats() {
        this(false);
    }

    private KcpStats(boolean global) {
        this.global = global;
    }

    public void onAppIn(int messages, long bytes) {
        addApp(appMessagesIn, appBytesIn, messages, bytes);
        if (!global) {
            GLOBAL.addApp(GLOBAL.appMessagesIn, GLOBAL.appBytesIn, messages, bytes);
        }
    }

    public void onAppOut(int messages, long bytes) {
        addApp(appMessagesOut, appBytesOut, messages, bytes);
        if (!global) {
            GLOBAL.addApp(GLOBAL.appMessagesOut, GLOBAL.appBytesOut, messages, bytes);
        }
    }

    public void onFlush(int first, int timeout, int fast, int early) {
        addFlush(first, timeout, fast, early);
        if (!global) {
            GLOBAL.addFlush(first, timeout, fast, early);
        }
    }

    public void onRtt(int rtt) {
        addRtt(rtt);
        if (!global) {
            GLOBAL.addRtt(rtt);
        }
    }

    /**
     * 当前快照。RTT 只给样本数、平均值和最大值。
     */
    public Map<String, Object> snapshot() {
        Map<String, Object> map = new LinkedHashMap<>();
        long samples = rttSamples.sum();
        map.put("appMessagesIn", appMessagesIn.sum());
        map.put("appMessagesOut", appMessagesOut.sum());
        map.put("appBytesIn", appBytesIn.sum());
        map.put("appBytesOut", appBytesOut.sum());
        map.put("firstSends", firstSends.sum());
        map.put("retransTimeout", retransTimeout.sum());
        map.put("retransFast", retransFast.sum());
        map.put("retransEarly", retransEarly.sum());
        map.put("rttSamples", samples);
        map.put("rttAvg", samples == 0 ? 0 : rttSum.sum() / samples);
        map.put("rttMax", rttMax.get());
        return map;
    }

    /**
     * {@link #snapshot()} 的 JSON 对象。数值都是整数，可直接给调试页。
     */
    public String toJson() {
        StringBuilder builder = new StringBuilder(256);
        builder.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> entry : snapshot().entrySet()) {
            if (!first) {
                builder.append(',');
            }
            first = false;
            builder.append('"').append(entry.getKey()).append('"').append(':').append(entry.getValue());
        }
        builder.append('}');
        return builder.toString();
    }

    @Override
    public String toString() {
        return snapshot().toString();
    }

    private void addApp(LongAdder messages, LongAdder bytes, int messageCount, long byteCount) {
        if (messageCount > 0) {
            messages.add(messageCount);
        }
        if (byteCount > 0) {
            bytes.add(byteCount);
        }
    }

    private void addFlush(int first, int timeout, int fast, int early) {
        if (first > 0) {
            firstSends.add(first);
        }
        if (timeout > 0) {
            retransTimeout.add(timeout);
        }
        if (fast > 0) {
            retransFast.add(fast);
        }
        if (early > 0) {
            retransEarly.add(early);
        }
    }

    private void addRtt(int rtt) {
        if (rtt < 0) {
            return;
        }
        rttSamples.increment();
        rttSum.add(rtt);
        long prev;
        do {
            prev = rttMax.get();
            if (rtt <= prev) {
                return;
            }
        } while (!rttMax.compareAndSet(prev, rtt));
    }
}
