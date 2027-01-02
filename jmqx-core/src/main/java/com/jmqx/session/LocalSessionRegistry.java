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
