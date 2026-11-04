package com.hjcenry.kcp;

import com.hjcenry.codec.decode.IMessageDecoder;
import com.hjcenry.codec.encode.IMessageEncoder;
import com.hjcenry.threadpool.IMessageExecutor;
import com.hjcenry.time.IKtucpTimeService;
import com.hjcenry.util.ReferenceCountUtil;
import com.hjcenry.fec.FecAdapt;
import com.hjcenry.fec.IFecDecode;
import com.hjcenry.fec.IFecEncode;
import com.hjcenry.fec.fec.Fec;
import com.hjcenry.fec.fec.FecPacket;
import com.hjcenry.fec.fec.Snmp;
import com.hjcenry.kcp.listener.KtucpListener;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufAllocator;
import io.netty.util.DefaultAttributeMap;
import io.netty.util.internal.logging.InternalLogger;
import io.netty.util.internal.logging.InternalLoggerFactory;
import org.jctools.queues.MpscLinkedQueue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class Uktucp extends DefaultAttributeMap {

    private static final InternalLogger LOG = InternalLoggerFactory.getInstance(Uktucp.class);

    private final IKcp kcp;

    private boolean fastFlush = true;

    private long tsUpdate = -1;

    private boolean active;

    private IFecEncode fecEncode = null;
    private IFecDecode fecDecode = null;

    /**
     * 写消息队列：按Object写
     */
    private final Queue<Object> writeObjectQueue;
    /**
     * 读消息队列。携带 UDP 来源，供地址跟随使用
     */
    private final Queue<ReadPacket> readBufferQueue;

    private final IMessageExecutor messageExecutor;

    private final KtucpListener ktucpListener;

    private final IChannelManager channelManager;

    private final AtomicBoolean writeProcessing = new AtomicBoolean(false);

    private final AtomicBoolean readProcessing = new AtomicBoolean(false);

    private final AtomicInteger readBufferIncr = new AtomicInteger(-1);

    private final AtomicInteger writeBufferIncr = new AtomicInteger(-1);

    private final WriteTask writeTask;

    private final ReadTask readTask;

    /**
     * 超时时间可修改
     */
    private long timeoutMillis;

    private boolean controlReadBufferSize = false;

    private boolean controlWriteBufferSize = false;
    /**
     * 上次收到消息时间
     **/
    private long lastReceiveTime;
    /**
     * 网络切换最小检测时间长度
     */
    private long netChangeMinPeriod = 30 * 1000;
    /**
     * 网络切换最大次数，超过这个次数，则进行处理
     */
    private int netChangeMaxCount = 0;
    /**
     * 时间服务
     */
    private IKtucpTimeService kcpTimeService;
    /**
     * 是否处理过超时
     */
    private boolean handledTimeout;
    /**
     * 应用层尚未进入 KCP 发送队列的对象数
     */
    private final AtomicInteger pendingWriteCount = new AtomicInteger();
    /**
     * 软限制。达到后 {@link #write(Object)} 返回 false。0 表示不限制
     */
    private int sendQueueSoft;
    /**
     * 硬限制。达到后关闭连接。0 表示不限制
     */
    private int sendQueueHard;
    /**
     * closeAfterFlush 已发出，等待发送队列排空
     */
    private volatile boolean closing;
    /**
     * 排空等待的截止时间
     */
    private long closeDeadline;
    /**
     * 本连接统计。未打开 trace 时为空，flush 和收发热路径不计数
     */
    private KcpStats stats;

    /**
     * Creates a new instance.
     *
     * @param output output for kcp
     */
    public Uktucp(KtucpOutput output,
                  KtucpListener ktucpListener,
                  IMessageExecutor messageExecutor,
                  ChannelConfig channelConfig,
                  IChannelManager channelManager,
                  IMessageEncoder messageEncoder,
                  IMessageDecoder messageDecoder) {
        this.kcpTimeService = channelConfig.getTimeService();
        long now = this.kcpTimeService.now();

        this.timeoutMillis = channelConfig.getTimeoutMillis();
        this.lastReceiveTime = now;

        // 网络切换检测时间
        long configNetChangeMinPeriod = channelConfig.getNetChangeMinPeriod();
        if (configNetChangeMinPeriod > 0) {
            this.netChangeMinPeriod = configNetChangeMinPeriod;
        }
        this.netChangeMinPeriod = channelConfig.getNetChangeMinPeriod();
        // 网络最大切换次数
        int configNetChangeMaxCount = channelConfig.getNetChangeMaxCount();
        if (configNetChangeMaxCount > 0) {
            this.netChangeMaxCount = configNetChangeMaxCount;
        }

        this.kcp = new Kcp(channelConfig.getConv(), now, output);
        if (channelConfig.isTrace()) {
            this.stats = new KcpStats();
            ((Kcp) this.kcp).setStats(this.stats);
        }
        this.sendQueueSoft = Math.max(0, channelConfig.getSendQueueSoft());
        this.sendQueueHard = Math.max(0, channelConfig.getSendQueueHard());
        this.active = true;
        this.ktucpListener = ktucpListener;
        this.messageExecutor = messageExecutor;
        this.channelManager = channelManager;

        // 写任务
        this.writeTask = new WriteTask(this, messageEncoder);
        // 读任务
        this.readTask = new ReadTask(this, messageDecoder);

        this.writeObjectQueue = new MpscLinkedQueue<>();
        this.readBufferQueue = new MpscLinkedQueue<>();

        if (channelConfig.getReadBufferSize() != -1) {
            this.controlReadBufferSize = true;
            this.readBufferIncr.set(channelConfig.getReadBufferSize() / channelConfig.getMtu());
        }

        if (channelConfig.getWriteBufferSize() != -1) {
            this.controlWriteBufferSize = true;
            this.writeBufferIncr.set(channelConfig.getWriteBufferSize() / channelConfig.getMtu());
        }

        int headerSize = 0;
        FecAdapt fecAdapt = channelConfig.getFecAdapt();
        if (channelConfig.isCrc32Check()) {
            headerSize += ChannelConfig.CRC_32_SIZE;
        }

        //init fec
        if (fecAdapt != null) {
            KtucpOutput ktucpOutput = kcp.getOutput();
            fecEncode = fecAdapt.fecEncode(headerSize, channelConfig.getMtu());
            fecDecode = fecAdapt.fecDecode(channelConfig.getMtu());
            ktucpOutput = new FecOutPut(ktucpOutput, fecEncode);
            kcp.setOutput(ktucpOutput);
            headerSize += Fec.fecHeaderSizePlus2;
        }

        kcp.setReserved(headerSize);
        initKcpConfig(channelConfig);
    }

    public void setClientMode() {
        user().setClient(true);
    }

    public void setServerMode() {
        user().setClient(false);
    }

    /**
     * 网络切换计数
     */
    private AtomicInteger netChangeCounter = new AtomicInteger(0);
    /**
     * 网络切换计数过期时间
     */
    private long netChangeExpireTime = 0L;

    /**
     * 修改网络
     * <p>直接修改，不提供网络切换踢下线策略，需要切换检测调用{@link Uktucp#changeCurrentNetId(int)}</p>
     *
     * @param netId 网络id
     */
    public void setCurrentNetId(int netId) {
        // 设置当前网络id
        User user = this.user();
        user.setCurrentNetId(netId);
    }

    /**
     * 切换网络
     * <p>客户端可自定切换策略</p>
     * <p>提供网络切换踢下线策略</p>
     *
     * @param netId 网络id
     */
    public void changeCurrentNetId(int netId) {
        User user = this.user();
        int oldNetId = user.getCurrentNetId();
        // 设置当前网络id
        this.setCurrentNetId(netId);

        if (netChangeMaxCount <= 0 || netChangeMinPeriod <= 0) {
            // 未配置开启网络切换检测
            return;
        }

        // 网络切换
        if (oldNetId != netId) {
            // 网络切换计数
            long now = this.kcpTimeService.now();
            if (now >= this.netChangeExpireTime) {
                // 计数超时，归零，计数1
                netChangeCounter.set(1);
                this.netChangeExpireTime = now + netChangeMinPeriod;
                return;
            }
            // 切换计数
            int counter = netChangeCounter.incrementAndGet();
            if (counter > netChangeMaxCount) {
                // 切换计数超了最大值，关闭所有连接
                this.closeChannel();
            }
        }
    }

    private void initKcpConfig(ChannelConfig channelConfig) {
        kcp.nodelay(channelConfig.isNodelay(), channelConfig.getInterval(), channelConfig.getFastResend(), channelConfig.isNocWnd());
        kcp.setSndWnd(channelConfig.getSndWnd());
        kcp.setRcvWnd(channelConfig.getRcvWnd());
        kcp.setMtu(channelConfig.getMtu());
        kcp.setStream(channelConfig.isStream());
        kcp.setAckNoDelay(channelConfig.isAckNoDelay());
        kcp.setAckMaskSize(channelConfig.getAckMaskSize());
        this.fastFlush = channelConfig.isFastFlush();
    }

    /**
     * Receives ByteBufs.
     *
     * @param bufList received ByteBuf will be add to the list
     */
    protected void receive(List<ByteBuf> bufList) {
        kcp.recv(bufList);
    }

    protected ByteBuf mergeReceive() {
        return kcp.mergeRecv();
    }

    protected void input(ByteBuf data, long current) throws IOException {
        Snmp.snmp.addInPackets(1);
        Snmp.snmp.addInBytes(data.readableBytes());
        getSnmp().addInPackets(1);
        getSnmp().addInBytes(data.readableBytes());

        if (fecDecode != null) {
            FecPacket fecPacket = FecPacket.newFecPacket(data);
            if (fecPacket.getFlag() == Fec.typeData) {
                data.skipBytes(2);
                input(data, true, current);
            }
            if (fecPacket.getFlag() == Fec.typeData || fecPacket.getFlag() == Fec.typeParity) {
                List<ByteBuf> byteBufs = fecDecode.decode(fecPacket);
                if (byteBufs != null) {
                    ByteBuf byteBuf;
                    for (ByteBuf buf : byteBufs) {
                        byteBuf = buf;
                        input(byteBuf, false, current);
                        byteBuf.release();
                    }
                }
            }
        } else {
            input(data, true, current);
        }
    }

    private void input(ByteBuf data, boolean regular, long current) throws IOException {
        int ret = kcp.input(data, regular, current);
        switch (ret) {
            case -1:
                throw new IOException("No enough bytes of head");
            case -2:
                throw new IOException("No enough bytes of data");
            case -3:
                throw new IOException("Mismatch cmd");
            case -4:
                throw new IOException("Conv inconsistency");
            default:
                break;
        }
    }

    /**
     * Sends a Bytebuf.
     *
     * @param buf
     * @throws IOException
     */
    void send(ByteBuf buf) throws IOException {
        int ret = kcp.send(buf);
        switch (ret) {
            case -2:
                throw new IOException("Too many fragments");
            default:
                break;
        }
    }

    /**
     * Returns {@code true} if there are bytes can be received.
     *
     * @return
     */
    protected boolean canRecv() {
        return kcp.canRecv();
    }

    protected long getLastReceiveTime() {
        return lastReceiveTime;
    }

    protected void setLastReceiveTime(long lastReceiveTime) {
        this.lastReceiveTime = lastReceiveTime;
    }

    /**
     * Returns {@code true} if the kcp can send more bytes.
     *
     * @param curCanSend last state of canSend
     * @return {@code true} if the kcp can send more bytes
     */
    protected boolean canSend(boolean curCanSend) {
        int max = kcp.getSndWnd() * 2;
        int waitSnd = kcp.waitSnd();
        if (curCanSend) {
            return waitSnd < max;
        } else {
            int threshold = Math.max(1, max / 2);
            return waitSnd < threshold;
        }
    }

    /**
     * Udpates the kcp.
     *
     * @param current current time in milliseconds
     * @return the next time to update
     */
    protected long update(long current) {
        kcp.update(current);
        long nextTsUp = check(current);
        setTsUpdate(nextTsUp);

        return nextTsUp;
    }

    protected long flush(long current) {
        return kcp.flush(false, current);
    }

    /**
     * Determines when should you invoke udpate.
     *
     * @param current current time in milliseconds
     * @return
     * @see Kcp#check(long)
     */
    protected long check(long current) {
        return kcp.check(current);
    }

    /**
     * Returns {@code true} if the kcp need to flush.
     *
     * @return {@code true} if the kcp need to flush
     */
    protected boolean checkFlush() {
        return kcp.checkFlush();
    }

    /**
     * Returns conv of kcp.
     *
     * @return conv of kcp
     */
    public int getConv() {
        return kcp.getConv();
    }

    /**
     * Set the conv of kcp.
     *
     * @param conv the conv of kcp
     */
    public void setConv(int conv) {
        kcp.setConv(conv);
    }

    /**
     * Returns update interval.
     *
     * @return update interval
     */
    public int getInterval() {
        return kcp.getInterval();
    }

    protected boolean isStream() {
        return kcp.isStream();
    }

    /**
     * Sets the {@link ByteBufAllocator} which is used for the kcp to allocate buffers.
     *
     * @param allocator the allocator is used for the kcp to allocate buffers
     * @return this object
     */
    public Uktucp setByteBufAllocator(ByteBufAllocator allocator) {
        kcp.setByteBufAllocator(allocator);
        return this;
    }

    protected boolean isFastFlush() {
        return fastFlush;
    }

    public void read(ByteBuf byteBuf) {
        offerRead(ReadPacket.message(byteBuf));
    }

    /**
     * 读入一个 UDP 包，并记下它来自哪条网络、哪个地址。
     * 当前下行链路不会因此改变。
     */
    public void read(ByteBuf byteBuf, int udpNetId, InetSocketAddress udpSender) {
        offerRead(ReadPacket.udp(byteBuf, udpNetId, udpSender));
    }

    private void offerRead(ReadPacket packet) {
        if (controlReadBufferSize) {
            int readBufferSize = readBufferIncr.getAndUpdate(operand -> {
                if (operand == 0) {
                    return operand;
                }
                return --operand;
            });
            if (readBufferSize == 0) {
                //TODO 这里做的不对 应该丢弃队列最早的那个消息包  这样子丢弃有一定的概率会卡死 以后优化
                packet.release();
                LOG.error("conv {} readBuffer is full", kcp.getConv());
                return;
            }
        }
        this.readBufferQueue.offer(packet);
        notifyReadEvent();
    }

    /**
     * 发送有序可靠消息<br/>
     * 线程安全的<br/>
     *
     * @param object 写ByteBuf时不要调用release，内部会调用，否则可能抛出{@link io.netty.util.IllegalReferenceCountException}异常
     * @return true发送成功  false缓冲区满了
     */
    public boolean write(Object object) {
        if (!active || closing) {
            return false;
        }
        if (sendQueueSoft > 0 && pendingWriteCount.get() + kcp.waitSnd() >= sendQueueSoft) {
            return false;
        }
        if (controlWriteBufferSize) {
            int bufferSize = writeBufferIncr.getAndUpdate(operand -> {
                if (operand == 0) {
                    return operand;
                }
                return --operand;
            });
            if (bufferSize == 0) {
                //log.error("conv {} address {} writeBuffer is full",kcp.getConv(),((User)kcp.getUser()).getRemoteAddress());
                return false;
            }
        }
        writeObjectQueue.offer(object);
        pendingWriteCount.incrementAndGet();
        notifyWriteEvent();
        return true;
    }

    /**
     * 发送队列未达到软限制，且连接仍在收发。
     */
    public boolean isWritable() {
        if (!active || closing) {
            return false;
        }
        if (sendQueueSoft <= 0) {
            return true;
        }
        return pendingWriteCount.get() + kcp.waitSnd() < sendQueueSoft;
    }

    /**
     * 先把已经交给 KCP 的数据发出去，再关闭。默认最多等 3 秒。
     */
    public void closeAfterFlush() {
        closeAfterFlush(3000L);
    }

    /**
     * 先排空发送队列再关闭。到期仍未排空则直接关闭。
     */
    public void closeAfterFlush(long waitMillis) {
        this.messageExecutor.execute(() -> {
            if (!active || closing) {
                return;
            }
            closing = true;
            closeDeadline = kcpTimeService.now() + Math.max(0L, waitMillis);
            tryFinishClosing(kcpTimeService.now());
            if (active) {
                notifyWriteEvent();
            }
        });
    }

    protected AtomicInteger getReadBufferIncr() {
        return readBufferIncr;
    }

    /**
     * 主动关闭连接调用
     */
    public void close() {
        this.messageExecutor.execute(() -> internalClose());
    }

    void notifyReadEvent() {
        if (readProcessing.compareAndSet(false, true)) {
            this.messageExecutor.execute(this.readTask);
        }
    }

    protected void notifyWriteEvent() {
        if (writeProcessing.compareAndSet(false, true)) {
            this.messageExecutor.execute(this.writeTask);
        }
    }

    protected long getTsUpdate() {
        return tsUpdate;
    }

    protected Queue<ReadPacket> getReadBufferQueue() {
        return readBufferQueue;
    }

    protected Uktucp setTsUpdate(long tsUpdate) {
        this.tsUpdate = tsUpdate;
        return this;
    }

    protected Queue<Object> getWriteObjectQueue() {
        return writeObjectQueue;
    }

    public KtucpListener getKcpListener() {
        return ktucpListener;
    }

    public boolean isActive() {
        return active;
    }

    void internalClose() {
        if (!active) {
            return;
        }
        this.active = false;
        this.resetHandledTimeout();
        notifyReadEvent();
        ktucpListener.handleClose(this);
        //关闭之前尽量把消息都发出去
        notifyWriteEvent();
        //连接删除
        kcp.flush(false, this.kcpTimeService.now());
        channelManager.remove(this);
        //关闭channel
        closeChannel();
        release();
    }

    void closeChannel() {
        this.user().getUserNetManager().closeAllChannel();
    }

    void release() {
        kcp.setState(-1);
        kcp.release();
        for (; ; ) {
            Object object = writeObjectQueue.poll();
            if (object == null) {
                break;
            }
            ReferenceCountUtil.release(object);
        }
        releaseReadQueue();
        if (this.fecEncode != null) {
            this.fecEncode.release();
        }

        if (this.fecDecode != null) {
            this.fecDecode.release();
        }
    }

    protected AtomicBoolean getWriteProcessing() {
        return writeProcessing;
    }

    protected AtomicBoolean getReadProcessing() {
        return readProcessing;
    }

    public IMessageExecutor getMessageExecutor() {
        return messageExecutor;
    }

    public boolean isHandledTimeout() {
        return handledTimeout;
    }

    public void setHandledTimeout(boolean handledTimeout) {
        this.handledTimeout = handledTimeout;
    }

    protected long getTimeoutMillis() {
        return timeoutMillis;
    }

    public void changeTimeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
        // 修改超时，可再次处理超时
        this.resetHandledTimeout();
    }

    protected void resetHandledTimeout() {
        this.handledTimeout = false;
    }

    protected AtomicInteger getWriteBufferIncr() {
        return writeBufferIncr;
    }

    protected boolean isControlReadBufferSize() {
        return controlReadBufferSize;
    }

    protected boolean isControlWriteBufferSize() {
        return controlWriteBufferSize;
    }

    public IKtucpTimeService getKcpTimeService() {
        return kcpTimeService;
    }

    /**
     * 获取强制使用网络id
     *
     * @return 强制使用网络id
     */
    public int getForceUseNet() {
        User user = user();
        return user.getForceUseNetId();
    }

    /**
     * 是否强制使用网络
     *
     * @return 是否强制使用网络
     */
    public boolean isForceUseNet() {
        User user = user();
        return user.getForceUseNetId() != INet.NO_USE_FORCE_NET_ID;
    }

    /**
     * 重置为不强制使用网络
     */
    public void resetForceUseNet() {
        User user = user();
        user.setForceUseNetId(INet.NO_USE_FORCE_NET_ID);
    }

    /**
     * 修改强制使用网络
     *
     * @param netId 网络id
     * @return 修改结果
     */
    public boolean changeForceUseNet(int netId) {
        User user = user();
        if (!user.getUserNetManager().containsNet(netId)) {
            return false;
        }
        user.setForceUseNetId(netId);
        return true;
    }

    @SuppressWarnings("unchecked")
    public User user() {
        return (User) kcp.getUser();
    }

    public Uktucp user(User user) {
        kcp.setUser(user);
        return this;
    }

    public Snmp getSnmp() {
        return ((Kcp) kcp).snmp;
    }

    public KcpStats getStats() {
        return stats;
    }

    public long getRcvNxt() {
        return kcp.getRcvNxt();
    }

    public long getSndUna() {
        return kcp.getSndUna();
    }

    /**
     * 显式切换当前下行链路。网络尚未绑定成功时返回 false。
     * {@link ChannelConfig#isAutoSwitchByIncoming()} 为 false 时，入站包不会改当前链路，需要调用本方法。
     */
    public boolean applySwitch(int netId) {
        User user = user();
        if (user == null || !user.getUserNetManager().containsNet(netId)) {
            return false;
        }
        changeCurrentNetId(netId);
        return true;
    }

    /**
     * KCP 确认这段数据确实推进后，才把该 UDP 网络的回包地址改成发送方。
     * 不改变当前下行网络。
     */
    public void followUdpAddress(int netId, InetSocketAddress remoteAddress) {
        if (remoteAddress == null) {
            return;
        }
        User user = user();
        if (user == null || !user.getUserNetManager().containsNet(netId)) {
            return;
        }
        InetSocketAddress current = user.getNetRemoteAddress(netId);
        if (remoteAddress.equals(current)) {
            return;
        }
        user.changeRemoteAddress(netId, remoteAddress);
    }

    public boolean isClosing() {
        return closing;
    }

    void onWritePolled() {
        pendingWriteCount.decrementAndGet();
    }

    void checkSendBacklog() {
        if (sendQueueHard > 0 && pendingWriteCount.get() + kcp.waitSnd() >= sendQueueHard) {
            internalClose();
        }
    }

    void tryFinishClosing(long now) {
        if (!closing || !active) {
            return;
        }
        boolean drained = writeObjectQueue.isEmpty() && kcp.waitSnd() == 0;
        if (drained || now >= closeDeadline) {
            internalClose();
        }
    }

    public void releaseReadQueue() {
        for (; ; ) {
            ReadPacket packet = readBufferQueue.poll();
            if (packet == null) {
                break;
            }
            packet.release();
        }
    }

    /**
     * 一次读入的字节，以及它是否来自 UDP。
     */
    public static final class ReadPacket {
        public final ByteBuf buf;
        public final int udpNetId;
        public final InetSocketAddress udpSender;

        private ReadPacket(ByteBuf buf, int udpNetId, InetSocketAddress udpSender) {
            this.buf = buf;
            this.udpNetId = udpNetId;
            this.udpSender = udpSender;
        }

        public static ReadPacket message(ByteBuf buf) {
            return new ReadPacket(buf, -1, null);
        }

        public static ReadPacket udp(ByteBuf buf, int udpNetId, InetSocketAddress udpSender) {
            return new ReadPacket(buf, udpNetId, udpSender);
        }

        public void release() {
            if (buf != null) {
                buf.release();
            }
        }
    }

    @Override
    public String toString() {
        return "Ukcp(" +
                "getConv=" + kcp.getConv() +
                ", state=" + kcp.getState() +
                ", active=" + active +
                ')';
    }
}
