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

package com.jmqx.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Declarative SQL rule loader: reads rule definitions from classpath {@code config/rules.yaml} and optional external file {@code -Djmqx.rules.file},
 * serializes them to unified JSON, and registers them via {@link com.jmqx.admin.embedded.AdminApiV2Router#loadDeclarativeRules(List)}.
 */
public final class DeclarativeRuleLoader {
    private static final Logger LOG = Logger.getLogger(DeclarativeRuleLoader.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DEFAULT_RESOURCE = "config/rules.yaml";
    private static final String EXTERNAL_FILE_PROPERTY = "jmqx.rules.file";

    private DeclarativeRuleLoader() {
    }

    public static List<String> loadDefault() {
        List<String> rules = new ArrayList<>();
        try (InputStream in = DeclarativeRuleLoader.class.getClassLoader().getResourceAsStream(DEFAULT_RESOURCE)) {
            if (in != null) {
                rules.addAll(loadFromInputStream(in));
            }
        } catch (IOException exception) {
            LOG.log(Level.WARNING, "[RULE][LOADER] failed to read classpath " + DEFAULT_RESOURCE, exception);
        }
        String externalPath = System.getProperty(EXTERNAL_FILE_PROPERTY);
        if (externalPath != null && !externalPath.isBlank()) {
            Path path = Path.of(externalPath.trim());
            if (Files.isRegularFile(path)) {
                try (InputStream in = Files.newInputStream(path)) {
                    rules.addAll(loadFromInputStream(in));
                } catch (IOException exception) {
                    LOG.log(Level.WARNING, "[RULE][LOADER] failed to read external rules file " + path, exception);
                }
            } else {
                LOG.warning(() -> "[RULE][LOADER] external rules file not found: " + path);
            }
        }
        return rules;
    }

    @SuppressWarnings("unchecked")
    public static List<String> loadFromInputStream(InputStream inputStream) {
        if (inputStream == null) {
            return List.of();
        }
        Object loaded = new Yaml().load(inputStream);
        if (!(loaded instanceof Map<?, ?> root)) {
            return List.of();
        }
        Object jmqxNode = root.get("jmqx");
        Object rulesNode = jmqxNode instanceof Map<?, ?> jmqxMap ? jmqxMap.get("rules") : root.get("rules");
        if (!(rulesNode instanceof Map<?, ?> rulesMap)) {
            return List.of();
        }
        Object enabledRaw = rulesMap.get("enabled");
        if (enabledRaw instanceof Boolean b && !b) {
            return List.of();
        }
        if (enabledRaw instanceof String s && "false".equalsIgnoreCase(s.trim())) {
            return List.of();
        }
        Object defsRaw = rulesMap.get("definitions");
        if (!(defsRaw instanceof List<?> defsList)) {
            return List.of();
        }
        List<String> jsonList = new ArrayList<>(defsList.size());
        for (Object item : defsList) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                continue;
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            rawMap.forEach((k, v) -> normalized.put(String.valueOf(k), v));
            Object id = normalized.get("id");
            Object sql = normalized.get("sql");
            if (id == null || String.valueOf(id).isBlank() || sql == null || String.valueOf(sql).isBlank()) {
                continue;
            }
            normalized.putIfAbsent("enabled", true);
            try {
                jsonList.add(MAPPER.writeValueAsString(normalized));
            } catch (Exception exception) {
                LOG.log(Level.WARNING, "[RULE][LOADER] serialize rule failed id=" + id, exception);
            }
        }
        return jsonList;
    }
}
