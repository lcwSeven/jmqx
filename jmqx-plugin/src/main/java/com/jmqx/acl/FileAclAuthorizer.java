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

import com.jmqx.common.TopicMatcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author liucaiwen
 * @date 2026/4/4
 */
public class FileAclAuthorizer implements AclAuthorizer {
    private static final Logger LOG = Logger.getLogger(FileAclAuthorizer.class.getName());

    private final List<AclRule> rules;

    public FileAclAuthorizer(AclProperties properties) {
        this.rules = loadRules(Path.of(properties.getFilePath()));
    }

    @Override
    public AclDecision authorize(AclRequest request) {
        for (AclRule rule : rules) {
            if (rule.matches(request)) {
                return rule.allow ? AclDecision.ALLOW : AclDecision.DENY;
            }
        }
        return AclDecision.NOT_FOUND;
    }

    @Override
    public AclDecision tryAuthorizeFast(AclRequest request) {
        return authorize(request);
    }

    private List<AclRule> loadRules(Path path) {
        List<AclRule> loadedRules = new ArrayList<>();
        if (!Files.exists(path)) {
            LOG.warning("ACL file not found: " + path.toAbsolutePath());
            return loadedRules;
        }
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (String line : lines) {
                String trim = line.trim();
                if (trim.isEmpty() || trim.startsWith("#")) {
                    continue;
                }
                String[] parts = trim.split("\\s+");
                if (parts.length < 4) {
                    continue;
                }
                boolean allow = "allow".equalsIgnoreCase(parts[0]);
                String action = parts[1].toLowerCase(Locale.ROOT);
                String username = parts[2];
                String topicFilter = normalizeFilter(parts[3]);
                loadedRules.add(new AclRule(allow, action, username, topicFilter));
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Load ACL file failed: " + path.toAbsolutePath(), e);
        }
        return loadedRules;
    }

    private static String normalizeFilter(String raw) {
        if ("*".equals(raw)) {
            return "#";
        }
        return raw;
    }

    /**
     * @author liucaiwen
     * @date 2026/4/4
     */
    private static class AclRule {
        private final boolean allow;
        private final String action;
        private final String username;
        private final String topicFilter;

        private AclRule(boolean allow, String action, String username, String topicFilter) {
            this.allow = allow;
            this.action = action;
            this.username = username;
            this.topicFilter = topicFilter;
        }

        private boolean matches(AclRequest request) {
            String reqAction = request.getAction().name().toLowerCase(Locale.ROOT);
            boolean actionMatch = "*".equals(action) || action.equals(reqAction);
            if (!actionMatch) {
                return false;
            }
            boolean usernameMatch = "*".equals(username) || username.equals(request.getUsername());
            if (!usernameMatch) {
                return false;
            }
            return TopicMatcher.matches(topicFilter, request.getTopic());
        }
    }
}
