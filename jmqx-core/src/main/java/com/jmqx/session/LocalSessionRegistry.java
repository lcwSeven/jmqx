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

package com.jmqx.session;

import io.netty.channel.Channel;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * In-memory session registry for the local node.
 *
 * @author liucaiwen
 * @date 2026/4/11
 */
public class LocalSessionRegistry implements SessionRegistry {
    // Local sessions
    private final ConcurrentMap<String, ClientSession> sessions = new ConcurrentHashMap<>();

    @Override
    public void register(ClientSession session) {
        // Ensure each clientId has a single active session by closing any previous active channel.
        ClientSession previous = sessions.put(session.clientId(), session);
        if (previous != null && previous.channel().isActive()) {
            previous.channel().close();
        }
    }

    @Override
    public Optional<ClientSession> get(String clientId) {
        return Optional.ofNullable(sessions.get(clientId));
    }

    @Override
    public List<ClientSession> list() {
        return new ArrayList<>(sessions.values());
    }

    @Override
    public void remove(String clientId) {
        sessions.remove(clientId);
    }

    @Override
    public boolean remove(String clientId, Channel channel) {
        ClientSession current = sessions.get(clientId);
        // Compare-and-remove on the exact instance: a session registered in between must survive.
        return current != null && current.channel() == channel && sessions.remove(clientId, current);
    }
}
