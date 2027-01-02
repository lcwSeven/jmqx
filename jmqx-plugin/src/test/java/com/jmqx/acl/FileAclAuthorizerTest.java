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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileAclAuthorizerTest {
    @TempDir
    Path tempDir;

    @Test
    void shouldAllowAndDenyByMatchingRules() throws IOException {
        Path ruleFile = tempDir.resolve("acl-rules.txt");
        Files.writeString(
            ruleFile,
            """
            allow subscribe alice sensor/+/status
            deny publish alice sensor/secret
            """
        );

        AclProperties properties = new AclProperties();
        properties.setFilePath(ruleFile.toString());
        FileAclAuthorizer authorizer = new FileAclAuthorizer(properties);

        assertEquals(
            AclDecision.ALLOW,
            authorizer.authorize(new AclRequest("client-1", "alice", "sensor/device-1/status", AclAction.SUBSCRIBE))
        );
        assertEquals(
            AclDecision.DENY,
            authorizer.authorize(new AclRequest("client-1", "alice", "sensor/secret", AclAction.PUBLISH))
        );
        assertEquals(
            AclDecision.NOT_FOUND,
            authorizer.authorize(new AclRequest("client-1", "bob", "sensor/device-1/status", AclAction.SUBSCRIBE))
        );
    }

    @Test
    void shouldTreatWildcardAsteriskAsMultiLevelMatch() throws IOException {
        Path ruleFile = tempDir.resolve("acl-rules.txt");
        Files.writeString(ruleFile, "allow subscribe * *");

        AclProperties properties = new AclProperties();
        properties.setFilePath(ruleFile.toString());
        FileAclAuthorizer authorizer = new FileAclAuthorizer(properties);

        assertEquals(
            AclDecision.ALLOW,
            authorizer.authorize(new AclRequest("client-1", "alice", "sensor/device-1/status", AclAction.SUBSCRIBE))
        );
    }
}
