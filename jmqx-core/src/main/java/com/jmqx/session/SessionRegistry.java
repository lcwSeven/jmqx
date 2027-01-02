package com.jmqx.session;

import io.netty.channel.Channel;

import java.util.List;
import java.util.Optional;

/**
 * @author liucaiwen
 * @date 2026/4/2
 */
public interface SessionRegistry {

    void register(ClientSession session);

    Optional<ClientSession> get(String clientId);

    List<ClientSession> list();

    void remove(String clientId);

    /**
     * Removes the session of {@code clientId} only while it is still bound to {@code channel}, atomically
     * with respect to {@link #register(ClientSession)}. Returns false when no session is registered for the
     * client id or a newer connection has taken it over.
     */
    default boolean remove(String clientId, Channel channel) {
        Optional<ClientSession> current = get(clientId);
        if (current.isEmpty() || current.get().channel() != channel) {
            return false;
        }
        remove(clientId);
        return true;
    }
}
