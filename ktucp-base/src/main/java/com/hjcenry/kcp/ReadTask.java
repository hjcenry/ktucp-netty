package com.hjcenry.kcp;

import com.hjcenry.codec.decode.IMessageDecoder;
import com.hjcenry.internal.CodecOutputList;
import com.hjcenry.threadpool.ITask;
import com.hjcenry.time.IKtucpTimeService;
import com.hjcenry.util.ReferenceCountUtil;
import com.hjcenry.fec.fec.Snmp;
import com.hjcenry.kcp.listener.KtucpListener;
import io.netty.buffer.ByteBuf;

import java.io.IOException;
import java.util.Queue;

/**
 * Created by JinMiao
 * 2018/9/11.
 */
public class ReadTask implements ITask {

    private final Uktucp uktucp;
    private final IMessageDecoder messageDecoder;
    private final IKtucpTimeService kcpTimeService;

    public ReadTask(Uktucp uktucp, IMessageDecoder messageDecoder) {
        this.uktucp = uktucp;
        this.kcpTimeService = uktucp.getKcpTimeService();
        this.messageDecoder = messageDecoder;
    }

    @Override
    public void execute() {
        CodecOutputList<ByteBuf> bufList = null;
        Uktucp uktucp = this.uktucp;
        try {
            //查看连接状态
            if (!uktucp.isActive()) {
                uktucp.releaseReadQueue();
                return;
            }
            long current = this.kcpTimeService.now();
            Queue<Uktucp.ReadPacket> receiveList = uktucp.getReadBufferQueue();
            int readCount = 0;
            for (; ; ) {
                Uktucp.ReadPacket packet = receiveList.poll();
                if (packet == null) {
                    break;
                }
                readCount++;
                inputPacket(packet, current);
            }
            if (readCount == 0) {
                return;
            }
            if (uktucp.isControlReadBufferSize()) {
                uktucp.getReadBufferIncr().addAndGet(readCount);
            }
            if (uktucp.isClosing()) {
                return;
            }
            long readBytes = 0;
            int appMessages = 0;
            if (uktucp.isStream()) {
                int size = 0;
                while (uktucp.canRecv()) {
                    if (bufList == null) {
                        bufList = CodecOutputList.newInstance();
                    }
                    uktucp.receive(bufList);
                    size = bufList.size();
                }
                appMessages = size;
                for (int i = 0; i < size; i++) {
                    ByteBuf byteBuf = bufList.getUnsafe(i);
                    readBytes += byteBuf.readableBytes();
                    readByteBuf(byteBuf, current, uktucp);
                }
            } else {
                while (uktucp.canRecv()) {
                    ByteBuf recvBuf = uktucp.mergeReceive();
                    readBytes += recvBuf.readableBytes();
                    appMessages++;
                    readByteBuf(recvBuf, current, uktucp);
                }
            }
            Snmp.snmp.addBytesReceived(readBytes);
            uktucp.getSnmp().addBytesReceived(readBytes);
            if (uktucp.getStats() != null) {
                uktucp.getStats().onAppIn(appMessages, readBytes);
            }
            //判断写事件
            if (!uktucp.getWriteObjectQueue().isEmpty() && uktucp.canSend(false)) {
                uktucp.notifyWriteEvent();
            }
        } catch (Exception e) {
            uktucp.getKcpListener().handleException(e, uktucp);
            uktucp.internalClose();
            e.printStackTrace();
        } finally {
            release();
            if (bufList != null) {
                bufList.recycle();
            }
        }
    }

    private void readByteBuf(ByteBuf buf, long current, Uktucp uktucp) {
        uktucp.setLastReceiveTime(current);
        Object object = null;
        try {
            // 消息解码
            if (this.messageDecoder == null) {
                object = buf;
            } else {
                object = this.messageDecoder.decode(uktucp, buf);
            }
            KtucpListener ktucpListener = uktucp.getKcpListener();
            // 处理读事件
            ktucpListener.handleReceive(object, uktucp);
        } catch (Throwable throwable) {
            uktucp.getKcpListener().handleException(throwable, uktucp);
        } finally {
            ReferenceCountUtil.release(buf);
            ReferenceCountUtil.release(object);
        }
    }

    private void inputPacket(Uktucp.ReadPacket packet, long current) throws IOException {
        ByteBuf byteBuf = packet.buf;
        try {
            if (packet.udpSender == null) {
                uktucp.input(byteBuf, current);
                return;
            }
            long rcvNxt = uktucp.getRcvNxt();
            long sndUna = uktucp.getSndUna();
            uktucp.input(byteBuf, current);
            if (uktucp.getRcvNxt() != rcvNxt || uktucp.getSndUna() != sndUna) {
                uktucp.followUdpAddress(packet.udpNetId, packet.udpSender);
            }
        } finally {
            packet.release();
        }
    }

    public void release() {
        uktucp.getReadProcessing().set(false);
        if (!uktucp.getReadBufferQueue().isEmpty()) {
            uktucp.notifyReadEvent();
        }
    }

}
