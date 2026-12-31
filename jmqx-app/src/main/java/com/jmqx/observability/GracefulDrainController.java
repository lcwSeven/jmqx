package com.jmqx.observability;

import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.broker.protocol.MqttPacketFactory;
import com.jmqx.cluster.membership.ClusterMembershipHeartbeatService;
import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import io.netty.channel.Channel;
import io.netty.handler.codec.mqtt.MqttVersion;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * 优雅排水控制器（用于 K8s 滚动升级与无损摘流）。
 * 开启排水后：
 * <ol>
 *   <li>健康检查 {@code /readyz} 立即返回 {@code 503 DRAINING}；</li>
 *   <li>Broker 拒绝新 {@code CONNECT} 并上报 {@code draining=true} 心跳；</li>
 *   <li>按指定速率平滑断开存量连接（MQTT 5.0 下发 {@code DISCONNECT 0x8B Server Shutting Down}），避免重连风暴。</li>
 * </ol>
 */
public final class GracefulDrainController {
    private static final Logger LOG = Logger.getLogger(GracefulDrainController.class.getName());
    public static final int DEFAULT_RATE_PER_SECOND = 500;
    private static final byte REASON_SERVER_SHUTTING_DOWN = (byte) 0x8B;

    private final SessionRegistry sessionRegistry;
    private final MqttBrokerMessageHandler brokerHandler;
    private final ClusterMembershipHeartbeatService membershipHeartbeat;
    private final AtomicBoolean draining = new AtomicBoolean(false);
    private final AtomicInteger initialSessions = new AtomicInteger(0);
    private final AtomicLong startedAtMs = new AtomicLong(0L);
    private final AtomicLong completedAtMs = new AtomicLong(0L);

    public GracefulDrainController(
        SessionRegistry sessionRegistry,
        MqttBrokerMessageHandler brokerHandler,
        ClusterMembershipHeartbeatService membershipHeartbeat
    ) {
        this.sessionRegistry = sessionRegistry;
        this.brokerHandler = brokerHandler;
        this.membershipHeartbeat = membershipHeartbeat;
    }

    public boolean isDraining() {
        return draining.get();
    }

    public DrainStatus status() {
        int remaining = sessionRegistry == null ? 0 : sessionRegistry.list().size();
        return new DrainStatus(
            draining.get(),
            initialSessions.get(),
            remaining,
            startedAtMs.get(),
            completedAtMs.get()
        );
    }

    public DrainStatus startDrain(int ratePerSecond) {
        int effectiveRate = ratePerSecond <= 0
            ? DEFAULT_RATE_PER_SECOND
            : Math.max(10, Math.min(50_000, ratePerSecond));
        if (!draining.compareAndSet(false, true)) {
            return status();
        }
        startedAtMs.set(System.currentTimeMillis());
        if (brokerHandler != null) {
            brokerHandler.setDraining(true);
        }
        if (membershipHeartbeat != null) {
            membershipHeartbeat.setDraining(true);
        }
        List<ClientSession> snapshot = sessionRegistry == null ? List.of() : sessionRegistry.list();
        initialSessions.set(snapshot.size());
        LOG.info(() -> "[DRAIN] started draining sessions=" + snapshot.size() + ", ratePerSecond=" + effectiveRate);

        if (snapshot.isEmpty()) {
            completedAtMs.set(System.currentTimeMillis());
            return status();
        }

        long intervalNanos = TimeUnit.SECONDS.toNanos(1) / effectiveRate;
        Thread.ofVirtual().name("jmqx-graceful-drain").start(() -> {
            for (ClientSession session : snapshot) {
                Channel ch = session == null ? null : session.channel();
                if (ch != null && ch.isActive()) {
                    if (session.protocolVersion() == MqttVersion.MQTT_5) {
                        ch.writeAndFlush(MqttPacketFactory.buildMqtt5Disconnect(REASON_SERVER_SHUTTING_DOWN))
                            .addListener(future -> ch.close());
                    } else {
                        ch.close();
                    }
                    sleepNanos(intervalNanos);
                }
            }
            completedAtMs.set(System.currentTimeMillis());
            LOG.info(() -> "[DRAIN] completed disconnecting " + snapshot.size() + " sessions");
        });
        return status();
    }

    private static void sleepNanos(long nanos) {
        if (nanos < 100_000L) {
            return;
        }
        long millis = nanos / 1_000_000L;
        int remNanos = (int) (nanos % 1_000_000L);
        try {
            Thread.sleep(millis, remNanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public record DrainStatus(
        boolean draining,
        int initialSessions,
        int remainingSessions,
        long startedAtMs,
        long completedAtMs
    ) {
    }
}
