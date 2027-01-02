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

package com.jmqx.transport;

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.util.AttributeKey;
import io.netty.util.ReferenceCountUtil;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * Records the username a WebSocket client may pass in the handshake request, and answers plain HTTP
 * requests on the WebSocket port with an explicit status instead of letting them hang unanswered.
 *
 * @author liucaiwen
 * @date 2026/4/6
 */
public class WebSocketHandshakeInfoHandler extends ChannelInboundHandlerAdapter {
    private static final AttributeKey<String> WS_USERNAME = AttributeKey.valueOf("jmqx.ws.username");

    private final String websocketPath;

    /** Performs no path check; see {@link #WebSocketHandshakeInfoHandler(String)}. */
    public WebSocketHandshakeInfoHandler() {
        this(null);
    }

    /**
     * @param websocketPath the only request path served; a query string ({@code /mqtt?username=...}) is
     *                      allowed. The handshake handler itself matches by prefix, so this guard is what
     *                      keeps {@code /mqtt/other} out.
     */
    public WebSocketHandshakeInfoHandler(String websocketPath) {
        this.websocketPath = websocketPath;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        try {
            if (msg instanceof FullHttpRequest request) {
                if (websocketPath != null) {
                    HttpResponseStatus rejection = rejectStatus(request);
                    if (rejection != null) {
                        respond(ctx, request, rejection);
                        return;
                    }
                }
                String username = extractUsername(request);
                if (username != null && !username.isBlank()) {
                    ctx.channel().attr(WS_USERNAME).set(username.trim());
                }
            }
            ctx.fireChannelRead(ReferenceCountUtil.retain(msg));
        } finally {
            ReferenceCountUtil.release(msg);
        }
    }

    /** Null for a WebSocket handshake on the configured path, otherwise the status to answer with. */
    private HttpResponseStatus rejectStatus(FullHttpRequest request) {
        if (!websocketPath.equals(pathWithoutQuery(request.uri()))) {
            return HttpResponseStatus.NOT_FOUND;
        }
        boolean upgrade = request.method() == HttpMethod.GET
            && HttpHeaderValues.WEBSOCKET.contentEqualsIgnoreCase(request.headers().get(HttpHeaderNames.UPGRADE));
        return upgrade ? null : HttpResponseStatus.UPGRADE_REQUIRED;
    }

    static String pathWithoutQuery(String uri) {
        int query = uri.indexOf('?');
        int fragment = uri.indexOf('#');
        int cut = query < 0 ? fragment : fragment < 0 ? query : Math.min(query, fragment);
        return cut < 0 ? uri : uri.substring(0, cut);
    }

    private static void respond(ChannelHandlerContext ctx, FullHttpRequest request, HttpResponseStatus status) {
        FullHttpResponse response = new DefaultFullHttpResponse(
            request.protocolVersion(), status, Unpooled.EMPTY_BUFFER);
        response.headers().set(HttpHeaderNames.CONTENT_LENGTH, 0);
        if (status == HttpResponseStatus.UPGRADE_REQUIRED) {
            response.headers().set("Sec-WebSocket-Version", "13");
        }
        // An HTTP/1.1 client may reuse the connection after a 404; anything else gets it closed.
        boolean keepAlive = HttpUtil.isKeepAlive(request) && status == HttpResponseStatus.NOT_FOUND;
        if (!keepAlive) {
            response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
        }
        ctx.writeAndFlush(response);
        if (!keepAlive) {
            ctx.channel().close();
        }
    }

    private String extractUsername(FullHttpRequest request) {
        QueryStringDecoder decoder = new QueryStringDecoder(request.uri());
        String fromQuery = firstQuery(decoder, "username");
        if (fromQuery != null) {
            return fromQuery;
        }
        fromQuery = firstQuery(decoder, "user");
        if (fromQuery != null) {
            return fromQuery;
        }

        String fromHeader = request.headers().get("X-MQTT-Username");
        if (fromHeader != null && !fromHeader.isBlank()) {
            return fromHeader;
        }

        String authorization = request.headers().get(HttpHeaderNames.AUTHORIZATION);
        if (authorization != null && authorization.regionMatches(true, 0, "Basic ", 0, 6)) {
            String encoded = authorization.substring(6).trim();
            if (!encoded.isBlank()) {
                try {
                    String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
                    int split = decoded.indexOf(':');
                    if (split > 0) {
                        return decoded.substring(0, split);
                    }
                    if (!decoded.isBlank()) {
                        return decoded;
                    }
                } catch (IllegalArgumentException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private String firstQuery(QueryStringDecoder decoder, String key) {
        List<String> values = decoder.parameters().get(key);
        if (values == null || values.isEmpty()) {
            return null;
        }
        String value = values.get(0);
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }
}
