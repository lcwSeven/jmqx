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

package com.jmqx.acl;

/**
 * @author liucaiwen
 * @date 2026/4/4
 */
public class AclRequest {
    private final String clientId;
    private final String username;
    private final String topic;
    private final AclAction action;

    public AclRequest(String clientId, String username, String topic, AclAction action) {
        this.clientId = clientId;
        this.username = username;
        this.topic = topic;
        this.action = action;
    }

    public String getClientId() {
        return clientId;
    }

    public String getUsername() {
        return username;
    }

    public String getTopic() {
        return topic;
    }

    public AclAction getAction() {
        return action;
    }
}
