/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jmqx;

import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.mqtt.MqttConnAckMessage;
import io.netty.handler.codec.mqtt.MqttConnectReturnCode;
import io.netty.handler.codec.mqtt.MqttDecoder;
import io.netty.handler.codec.mqtt.MqttEncoder;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttMessageBuilders;
import io.netty.handler.codec.mqtt.MqttMessageType;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Boots the real application in a separate JVM, pumps QoS 1 traffic into it and sends SIGTERM while the
 * traffic is flowing. The process must terminate through the shutdown hook with status 143 and leave no
 * JVM crash log: storage used to be released before the endpoints stopped, and the resulting native crash
 * (use-after-free in RocksDB) is only visible at process level.
 */
class JmqxApplicationShutdownProcessTest {
    private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(90);
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(45);

    @Test
    void shouldTerminateGracefullyOnSigtermUnderQos1Traffic(@TempDir Path workDir) throws Exception {
        int mqttPort = freePort();
        int adminPort = freePort();
        int corePort = freePort();
        int messagePort = freePort();
        int raftPort = freePort();
        Path data = Files.createDirectory(workDir.resolve("data"));
        Path logFile = workDir.resolve("broker.log");

        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Xms256m");
        command.add("-Xmx512m");
        command.add("--add-opens=java.base/java.util=ALL-UNNAMED");
        command.add("--add-opens=java.base/java.lang=ALL-UNNAMED");
        command.add("-Djmqx.node.id=shutdown-test");
        command.add("-Djmqx.broker.host=127.0.0.1");
        command.add("-Djmqx.broker.port=" + mqttPort);
        command.add("-Djmqx.broker.mqtts.enabled=false");
        command.add("-Djmqx.broker.websocket.enabled=false");
        command.add("-Djmqx.broker.wss.enabled=false");
        command.add("-Djmqx.admin.panel.enabled=false");
        command.add("-Djmqx.admin.enabled=false");
        command.add("-Djmqx.storage.rocksdb.path=" + data.resolve("rocksdb"));
        command.add("-Djmqx.storage.durability=balanced");
        command.add("-Djmqx.cluster.role=core");
        command.add("-Djmqx.cluster.core.bindHost=127.0.0.1");
        command.add("-Djmqx.cluster.core.port=" + corePort);
        command.add("-Djmqx.cluster.coreEndpoints=127.0.0.1:" + corePort);
        command.add("-Djmqx.cluster.message.bindHost=127.0.0.1");
        command.add("-Djmqx.cluster.message.port=" + messagePort);
        command.add("-Djmqx.cluster.message.advertiseEndpoint=127.0.0.1:" + messagePort);
        command.add("-Djmqx.cluster.raft.serverId=127.0.0.1:" + raftPort);
        command.add("-Djmqx.cluster.raft.initialConf=127.0.0.1:" + raftPort);
        command.add("-Djmqx.cluster.raft.dataPath=" + data.resolve("raft"));
        command.add("-Djmqx.cluster.nodeEndpoints=shutdown-test=127.0.0.1:" + messagePort);
        command.add("-cp");
        command.add(testRuntimeClasspath());
        command.add(JmqxApplication.class.getName());

        Process broker = new ProcessBuilder(command)
            .directory(workDir.toFile())
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(logFile.toFile()))
            .start();
        try {
            assertTrue(waitForStartup(logFile, STARTUP_TIMEOUT), () -> "broker did not start; log:\n" + tail(logFile));

            AtomicBoolean running = new AtomicBoolean(true);
            AtomicInteger published = new AtomicInteger();
            ConcurrentLinkedQueue<Throwable> clientFailures = new ConcurrentLinkedQueue<>();
            List<WireClient> clients = new CopyOnWriteArrayList<>();
            int clientCount = 8;
            CountDownLatch subscribed = new CountDownLatch(clientCount);
            List<Thread> threads = new ArrayList<>();
            for (int i = 0; i < clientCount; i++) {
                String clientId = "shutdown-client-" + i;
                String topic = "shutdown/topic/" + i;
                Thread thread = Thread.ofVirtual().name("traffic-" + i).start(() -> {
                    try (WireClient client = WireClient.connect("127.0.0.1", mqttPort, clientId)) {
                        client.subscribe(topic, MqttQoS.AT_LEAST_ONCE);
                        clients.add(client);
                        subscribed.countDown();
                        int packetId = 1;
                        while (running.get()) {
                            client.publishQos1(topic, packetId, ("payload-" + packetId).getBytes(StandardCharsets.UTF_8));
                            published.incrementAndGet();
                            packetId = packetId % 65535 + 1;
                        }
                    } catch (Throwable failure) {
                        // A closed connection is the expected outcome once the broker shuts down.
                        if (running.get()) {
                            clientFailures.add(failure);
                        }
                    }
                });
                threads.add(thread);
            }
            assertTrue(subscribed.await(30, TimeUnit.SECONDS), "clients could not subscribe");
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (published.get() < 200 && System.nanoTime() < deadline) {
                Thread.sleep(20L);
            }
            assertTrue(published.get() >= 200, "traffic did not flow before shutdown: " + published.get());
            int publishedBeforeSigterm = published.get();

            // SIGTERM while traffic is still flowing.
            broker.destroy();
            // From here on a closed connection is the expected outcome, not a client failure.
            running.set(false);
            boolean exited = broker.waitFor(SHUTDOWN_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            for (Thread thread : threads) {
                thread.join(TimeUnit.SECONDS.toMillis(10));
            }
            assertTrue(exited, "broker process did not exit within " + SHUTDOWN_TIMEOUT + "; log:\n" + tail(logFile));
            int status = broker.exitValue();
            assertEquals(143, status, "SIGTERM must end in the regular shutdown path (exit 143); log:\n" + tail(logFile));
            assertTrue(clientFailures.isEmpty(), () -> "clients failed before the shutdown: " + clientFailures);
            assertTrue(published.get() >= publishedBeforeSigterm);

            try (Stream<Path> files = Files.list(workDir)) {
                List<String> crashLogs = files.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("hs_err_pid"))
                    .toList();
                assertTrue(crashLogs.isEmpty(), "JVM crash log produced: " + crashLogs);
            }
            String log = Files.readString(logFile);
            assertTrue(!log.contains("A fatal error has been detected"), "native crash reported in the log");
            assertTrue(log.contains("JMQX started"), "startup banner missing");
            assertTrue(!log.contains("SIGSEGV") && !log.contains("EXCEPTION_ACCESS_VIOLATION"), "native crash reported in the log");
        } finally {
            if (broker.isAlive()) {
                broker.destroyForcibly();
            }
        }
    }

    private static boolean waitForStartup(Path logFile, Duration timeout) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (Files.exists(logFile) && Files.readString(logFile).contains("JMQX started")) {
                return true;
            }
            Thread.sleep(250L);
        }
        return false;
    }

    private static String tail(Path logFile) {
        try {
            if (!Files.exists(logFile)) {
                return "(no log)";
            }
            List<String> lines = Files.readAllLines(logFile);
            return String.join("\n", lines.subList(Math.max(0, lines.size() - 40), lines.size()));
        } catch (Exception e) {
            return "(log unavailable: " + e + ")";
        }
    }

    @AfterAll
    static void releaseClientEventLoops() {
        WireClient.GROUP.shutdownGracefully(0, 2, TimeUnit.SECONDS);
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }

    /**
     * The classpath of this test JVM, so the child runs against the same classes. Under Surefire the
     * system classpath is a manifest-only booter jar whose manifest lists the real entries.
     */
    private static String testRuntimeClasspath() throws Exception {
        String classPath = System.getProperty("java.class.path");
        String[] entries = classPath.split(File.pathSeparator);
        StringBuilder resolved = new StringBuilder();
        for (String entry : entries) {
            File file = new File(entry);
            if (file.getName().endsWith(".jar") && file.getName().contains("surefirebooter")) {
                try (JarFile jar = new JarFile(file)) {
                    String manifestClassPath = jar.getManifest().getMainAttributes().getValue("Class-Path");
                    for (String item : manifestClassPath.trim().split("\\s+")) {
                        URL url = new URL(file.toURI().toURL(), item);
                        appendPath(resolved, Path.of(url.toURI()));
                    }
                }
            } else {
                appendPath(resolved, file.toPath());
            }
        }
        return resolved.toString();
    }

    private static void appendPath(StringBuilder builder, Path path) {
        if (!builder.isEmpty()) {
            builder.append(File.pathSeparator);
        }
        builder.append(path.toAbsolutePath());
    }

    /** Minimal MQTT 3.1.1 client on the Netty codec: enough for QoS 1 publish/subscribe round trips. */
    private static final class WireClient implements AutoCloseable {
        private static final EventLoopGroup GROUP = new NioEventLoopGroup(1);

        private final Channel channel;
        private final ConcurrentLinkedQueue<MqttMessage> inbound = new ConcurrentLinkedQueue<>();

        private WireClient(Channel channel) {
            this.channel = channel;
        }

        static WireClient connect(String host, int port, String clientId) throws Exception {
            AtomicReference<WireClient> reference = new AtomicReference<>();
            Channel channel = new Bootstrap()
                .group(GROUP)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        WireClient client = new WireClient(ch);
                        reference.set(client);
                        ch.pipeline().addLast(new MqttDecoder(256 * 1024), MqttEncoder.INSTANCE,
                            new ChannelInboundHandlerAdapter() {
                                @Override
                                public void channelRead(ChannelHandlerContext ctx, Object msg) {
                                    client.inbound.add((MqttMessage) msg);
                                }
                            });
                    }
                })
                .connect(host, port)
                .sync()
                .channel();
            WireClient client = reference.get();
            channel.writeAndFlush(MqttMessageBuilders.connect()
                .protocolVersion(MqttVersion.MQTT_3_1_1)
                .clientId(clientId)
                .cleanSession(true)
                .keepAlive(30)
                .build())
                .sync();
            MqttMessage connAck = client.await(MqttMessageType.CONNACK, 10, TimeUnit.SECONDS);
            MqttConnectReturnCode code = ((MqttConnAckMessage) connAck).variableHeader().connectReturnCode();
            if (code != MqttConnectReturnCode.CONNECTION_ACCEPTED) {
                throw new IllegalStateException("connect refused: " + code);
            }
            return client;
        }

        void subscribe(String topicFilter, MqttQoS qos) throws Exception {
            channel.writeAndFlush(MqttMessageBuilders.subscribe()
                .messageId(1)
                .addSubscription(qos, topicFilter)
                .build())
                .sync();
            await(MqttMessageType.SUBACK, 10, TimeUnit.SECONDS);
        }

        void publishQos1(String topic, int packetId, byte[] payload) throws Exception {
            channel.writeAndFlush(MqttMessageBuilders.publish()
                .messageId(packetId)
                .topicName(topic)
                .qos(MqttQoS.AT_LEAST_ONCE)
                .payload(Unpooled.wrappedBuffer(payload))
                .build())
                .sync();
            // The PUBACK (or any later ack) proves the broker accepted the write; the inflight
            // persistence behind it is what used to race with the shutdown.
            await(MqttMessageType.PUBACK, 10, TimeUnit.SECONDS);
        }

        private MqttMessage await(MqttMessageType type, long timeout, TimeUnit unit) throws Exception {
            long deadline = System.nanoTime() + unit.toNanos(timeout);
            while (System.nanoTime() < deadline) {
                for (MqttMessage message : inbound) {
                    if (message.fixedHeader().messageType() == type) {
                        inbound.remove(message);
                        return message;
                    }
                }
                if (!channel.isActive()) {
                    throw new IllegalStateException("connection closed while waiting for " + type);
                }
                Thread.sleep(2L);
            }
            throw new IllegalStateException("timed out waiting for " + type);
        }

        @Override
        public void close() {
            channel.close().awaitUninterruptibly(2, TimeUnit.SECONDS);
        }
    }
}
