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

package com.jmqx.redis;

import com.jmqx.acl.AclAction;
import com.jmqx.acl.AclDecision;
import com.jmqx.acl.AclRequest;
import com.jmqx.acl.RedisAclAuthorizer;
import com.jmqx.auth.AuthRequest;
import com.jmqx.auth.RedisAuthProvider;
import com.jmqx.protocol.AuthDecision;
import org.junit.jupiter.api.Test;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RedisProvidersLettuceTest {

    @Test
    void shouldReuseSingleMultiplexedConnectionForAuthAndAclMget() throws Exception {
        Map<String, String> store = Map.of(
            "auth:alice", "secret",
            "acl:publish:alice:sensors/temp", "allow"
        );
        try (MockRespServer server = new MockRespServer(store)) {
            LettuceRedisClient authRedis = new LettuceRedisClient("127.0.0.1", server.port(), "", 0, 2000);
            LettuceRedisClient aclRedis = new LettuceRedisClient("127.0.0.1", server.port(), "", 0, 2000);
            try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
                RedisAuthProvider authProvider = new RedisAuthProvider("auth", authRedis);
                RedisAclAuthorizer aclAuthorizer = new RedisAclAuthorizer("acl", aclRedis);

                List<CompletableFuture<?>> tasks = new ArrayList<>();
                for (int i = 0; i < 20; i++) {
                    tasks.add(CompletableFuture.runAsync(() -> {
                        assertEquals(AuthDecision.ALLOW,
                            authProvider.authenticateResult(new AuthRequest("c1", "alice", "secret")).decision());
                        assertEquals(AuthDecision.DENY,
                            authProvider.authenticateAsync(new AuthRequest("c1", "alice", "bad")).join().decision());
                        assertEquals(AclDecision.ALLOW,
                            aclAuthorizer.authorize(new AclRequest("c1", "alice", "sensors/temp", AclAction.PUBLISH)));
                        assertEquals(AclDecision.NOT_FOUND,
                            aclAuthorizer.authorizeAsync(new AclRequest("c1", "bob", "sensors/other", AclAction.SUBSCRIBE)).join());
                    }, pool));
                }
                CompletableFuture.allOf(tasks.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);

                // 2 multiplexed connections total (1 for auth, 1 for acl) across 80 requests!
                assertEquals(2, server.acceptedConnections.get());
                assertEquals(40, server.mgetCommands.get());

                authProvider.close();
                aclAuthorizer.close();
            }
        }
    }

    private static final class MockRespServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final Map<String, String> store;
        private final AtomicBoolean running = new AtomicBoolean(true);
        final AtomicInteger acceptedConnections = new AtomicInteger(0);
        final AtomicInteger mgetCommands = new AtomicInteger(0);
        private final Thread acceptor;

        private MockRespServer(Map<String, String> store) throws IOException {
            this.serverSocket = new ServerSocket(0);
            this.store = store;
            this.acceptor = Thread.ofVirtual().start(this::acceptLoop);
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        private void acceptLoop() {
            while (running.get()) {
                try {
                    Socket socket = serverSocket.accept();
                    acceptedConnections.incrementAndGet();
                    Thread.ofVirtual().start(() -> handleClient(socket));
                } catch (IOException ignored) {
                    if (!running.get()) {
                        return;
                    }
                }
            }
        }

        private void handleClient(Socket socket) {
            try (Socket s = socket) {
                BufferedInputStream in = new BufferedInputStream(s.getInputStream());
                BufferedOutputStream out = new BufferedOutputStream(s.getOutputStream());
                while (running.get()) {
                    List<String> args = readCommand(in);
                    if (args == null || args.isEmpty()) {
                        return;
                    }
                    String cmd = args.get(0).toUpperCase();
                    switch (cmd) {
                        case "GET" -> writeBulk(out, args.size() > 1 ? store.get(args.get(1)) : null);
                        case "MGET" -> {
                            mgetCommands.incrementAndGet();
                            int count = args.size() - 1;
                            out.write(("*" + count + "\r\n").getBytes(StandardCharsets.UTF_8));
                            for (int i = 1; i < args.size(); i++) {
                                writeBulk(out, store.get(args.get(i)));
                            }
                        }
                        case "HELLO" -> out.write("-ERR unknown command 'HELLO'\r\n".getBytes(StandardCharsets.UTF_8));
                        case "CLIENT", "AUTH", "SELECT", "PING" -> out.write("+OK\r\n".getBytes(StandardCharsets.UTF_8));
                        default -> out.write("$-1\r\n".getBytes(StandardCharsets.UTF_8));
                    }
                    out.flush();
                }
            } catch (IOException ignored) {
            }
        }

        private static List<String> readCommand(BufferedInputStream in) throws IOException {
            int prefix = in.read();
            if (prefix == -1) {
                return null;
            }
            if (prefix != '*') {
                return List.of();
            }
            int count = Integer.parseInt(readLine(in));
            List<String> args = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                if (in.read() != '$') {
                    return List.of();
                }
                int len = Integer.parseInt(readLine(in));
                byte[] data = in.readNBytes(len);
                in.read();
                in.read();
                args.add(new String(data, StandardCharsets.UTF_8));
            }
            return args;
        }

        private static void writeBulk(BufferedOutputStream out, String value) throws IOException {
            if (value == null) {
                out.write("$-1\r\n".getBytes(StandardCharsets.UTF_8));
                return;
            }
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            out.write(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(bytes);
            out.write("\r\n".getBytes(StandardCharsets.UTF_8));
        }

        private static String readLine(BufferedInputStream in) throws IOException {
            StringBuilder sb = new StringBuilder();
            while (true) {
                int ch = in.read();
                if (ch == -1) {
                    throw new IOException("EOF");
                }
                if (ch == '\r') {
                    in.read();
                    break;
                }
                sb.append((char) ch);
            }
            return sb.toString();
        }

        @Override
        public void close() throws IOException {
            running.set(false);
            serverSocket.close();
            acceptor.interrupt();
        }
    }
}
