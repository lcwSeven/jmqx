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

import com.jmqx.common.BrokerProperties;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;

import java.io.File;

/**
 * TLS SSLContext builder shared by MQTTS and WSS servers.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public final class TlsSslContextProvider {
    private TlsSslContextProvider() {
    }

    public static SslContext buildServerSslContext(BrokerProperties properties) {
        String certPath = trim(properties.getTlsCertChainFile());
        String keyPath = trim(properties.getTlsPrivateKeyFile());
        String keyPassword = trim(properties.getTlsPrivateKeyPassword());
        if (certPath == null || keyPath == null) {
            throw new IllegalStateException(
                "TLS is enabled but cert/key is missing. Please set jmqx.broker.tls.certChainFile and jmqx.broker.tls.privateKeyFile"
            );
        }

        File certFile = new File(certPath);
        File keyFile = new File(keyPath);
        if (!certFile.isFile()) {
            throw new IllegalStateException("TLS cert chain file does not exist: " + certPath);
        }
        if (!keyFile.isFile()) {
            throw new IllegalStateException("TLS private key file does not exist: " + keyPath);
        }

        try {
            if (keyPassword == null) {
                return SslContextBuilder.forServer(certFile, keyFile).build();
            }
            return SslContextBuilder.forServer(certFile, keyFile, keyPassword).build();
        } catch (Exception e) {
            throw new IllegalStateException("Build TLS ssl context failed: " + e.getMessage(), e);
        }
    }

    private static String trim(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
