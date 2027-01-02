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

package com.jmqx.bench;

import com.jmqx.common.TopicMatcher;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.router.SubscriptionMatchResult;
import com.jmqx.rule.RuleEvalContext;
import com.jmqx.rule.RuleMessage;
import com.jmqx.rule.sql.CompiledRuleSql;
import com.jmqx.rule.sql.RuleSqlParser;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * JMH microbenchmarks covering JMQX hot paths: topic matching, subscription registry lookup,
 * and compiled SQL rule evaluation.
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 2, time = 1)
@Measurement(iterations = 3, time = 1)
@Fork(1)
public class BrokerHotPathBenchmark {
    private LocalSubscriptionRegistry registry;
    private CompiledRuleSql compiledRule;
    private RuleMessage sampleMessage;

    @Setup(Level.Trial)
    public void setUp() {
        registry = new LocalSubscriptionRegistry();
        for (int i = 0; i < 1000; i++) {
            registry.subscribeAndCheckFirst("exact-client-" + i, "devices/factory-" + i + "/telemetry", 1);
        }
        for (int i = 0; i < 100; i++) {
            registry.subscribeAndCheckFirst("wild-client-" + i, "devices/+/zone-" + i + "/#", 0);
        }
        compiledRule = RuleSqlParser.parse(
            "SELECT payload.temp AS t, clientid FROM \"devices/+/telemetry\" WHERE payload.temp > 30"
        );
        sampleMessage = new RuleMessage(
            "sensor-42",
            "device-user",
            "devices/factory-42/telemetry",
            "{\"temp\":36.5,\"humidity\":48}".getBytes(StandardCharsets.UTF_8),
            1,
            false,
            1_700_000_000_000L,
            Map.of()
        );
    }

    @Benchmark
    public boolean topicMatcherExact() {
        return TopicMatcher.matches("devices/factory-42/telemetry", "devices/factory-42/telemetry");
    }

    @Benchmark
    public boolean topicMatcherWildcard() {
        return TopicMatcher.matches("devices/+/zone-7/#", "devices/factory-42/zone-7/sensor-1/temp");
    }

    @Benchmark
    public SubscriptionMatchResult subscriptionRegistryExact() {
        return registry.findSubscriptionMatch("devices/factory-512/telemetry");
    }

    @Benchmark
    public SubscriptionMatchResult subscriptionRegistryWildcard() {
        return registry.findSubscriptionMatch("devices/factory-512/zone-42/sensor-9");
    }

    @Benchmark
    public Map<String, Object> ruleSqlEvaluate() {
        return compiledRule.evaluate(new RuleEvalContext(sampleMessage));
    }
}
