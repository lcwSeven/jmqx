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

package com.jmqx.protocol;

/**
 * @author liucaiwen
 * @date 2026/4/13
 */
public record AuthResult(AuthDecision decision, boolean superuser) {
    public static AuthResult allow() {
        return new AuthResult(AuthDecision.ALLOW, false);
    }

    public static AuthResult allow(boolean superuser) {
        return new AuthResult(AuthDecision.ALLOW, superuser);
    }

    public static AuthResult deny() {
        return new AuthResult(AuthDecision.DENY, false);
    }

    public static AuthResult notFound() {
        return new AuthResult(AuthDecision.NOT_FOUND, false);
    }
}
