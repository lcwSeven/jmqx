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

import com.jmqx.rule.sink.CallbackRuleSink;
import com.jmqx.rule.sink.RepublishRuleSink;
import com.jmqx.rule.sql.RuleSqlException;
import com.jmqx.rule.sql.RuleSqlParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleEngineTest {

    @Test
    void shouldCompileAndEvaluateSqlFunctionsWherePrecedenceAndNestedJson() throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        List<RuleActionEvent> events = new CopyOnWriteArrayList<>();
        CallbackRuleSink sink = new CallbackRuleSink("cb-1", batch -> {
            events.addAll(batch);
            delivered.countDown();
        }, 128, 16, 20L, 1);

        try (RuleEngine engine = new RuleEngine()) {
            engine.registerRule(new RuleDefinition(
                "r1",
                "SELECT clientid, upper(payload.sensor.loc) AS loc, round(payload.sensor.temp, 1) AS temp, "
                    + "coalesce(headers.trace, 'none') AS trace, strlen(clientid) AS id_len "
                    + "FROM \"sensors/+/data\" "
                    + "WHERE payload.sensor.temp > 80 AND (payload.sensor.loc LIKE 'lab%' OR qos IN (1, 2)) "
                    + "AND payload.sensor.err IS NULL AND regex_match(topic, '^sensors/dev[0-9]+/data$')",
                true,
                List.of(sink)
            ));

            byte[] missJson = "{\"sensor\":{\"loc\":\"lab-a\",\"temp\":70}}".getBytes(StandardCharsets.UTF_8);
            engine.onPublish(new RuleMessage("dev1", "u", "sensors/dev1/data", missJson, 1, false, 1000L, Map.of()));

            byte[] hitJson = "{\"sensor\":{\"loc\":\"lab-a\",\"temp\":85.67}}".getBytes(StandardCharsets.UTF_8);
            engine.onPublish(new RuleMessage("dev1", "u", "sensors/dev1/data", hitJson, 1, false, 2000L, Map.of("trace", "t-9")));

            assertTrue(delivered.await(3, TimeUnit.SECONDS));
            assertEquals(1, events.size());
            Map<String, Object> data = events.get(0).data();
            assertEquals("dev1", data.get("clientid"));
            assertEquals("LAB-A", data.get("loc"));
            assertEquals(85.7, data.get("temp"));
            assertEquals("t-9", data.get("trace"));
            assertEquals(4L, data.get("id_len"));
            assertEquals(2L, engine.metrics("r1").evaluated());
            assertEquals(1L, engine.metrics("r1").matched());
        }
    }

    @Test
    void shouldRejectInvalidSqlSyntax() {
        assertThrows(RuleSqlException.class, () -> RuleSqlParser.parse("SELECT FROM"));
        assertThrows(RuleSqlException.class, () -> RuleSqlParser.parse("DELETE FROM \"a/b\""));
    }

    @Test
    void shouldRefuseExpressionsNestedTooDeeplyInsteadOfOverflowingTheStack() {
        String deepParentheses = "SELECT * FROM \"t\" WHERE " + "(".repeat(300) + "1 = 1" + ")".repeat(300);
        RuleSqlException tooDeep = assertThrows(RuleSqlException.class, () -> RuleSqlParser.parse(deepParentheses));
        assertTrue(tooDeep.getMessage().contains("nested too deeply"), tooDeep.getMessage());
        assertThrows(RuleSqlException.class,
            () -> RuleSqlParser.parse("SELECT * FROM \"t\" WHERE " + "NOT ".repeat(300) + "1 = 1"));

        // The limit is far above anything a readable rule needs.
        assertTrue(RuleSqlParser.parse("SELECT * FROM \"t\" WHERE " + "(".repeat(200) + "1 = 1" + ")".repeat(200))
            .evaluate(new RuleEvalContext(ruleMessage("t/x"))) != null);
    }

    @Test
    void shouldKeepThePreviousRulesWhenAReplacementFailsToCompile() throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        List<RuleActionEvent> events = new CopyOnWriteArrayList<>();
        CallbackRuleSink sink = new CallbackRuleSink("cb-keep", batch -> {
            events.addAll(batch);
            delivered.countDown();
        }, 128, 16, 20L, 1);
        try (RuleEngine engine = new RuleEngine()) {
            engine.registerRule(new RuleDefinition("keep", "SELECT * FROM \"keep/#\"", true, List.of(sink)));

            assertThrows(RuleSqlException.class, () -> engine.replaceRules(List.of(
                new RuleDefinition("new-ok", "SELECT * FROM \"new/#\"", true, List.of()),
                new RuleDefinition("new-bad", "SELECT FROM", true, List.of())
            )));

            assertEquals(List.of("keep"), engine.listRules().stream().map(RuleDefinition::id).toList());
            engine.onPublish(ruleMessage("keep/x"));
            assertTrue(delivered.await(3, TimeUnit.SECONDS), "the previous rule set must stay active");
            assertEquals(1, events.size());
        }
    }

    @Test
    void shouldTreatAMalformedRegexOrLikePatternAsNoMatch() throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        List<RuleActionEvent> events = new CopyOnWriteArrayList<>();
        CallbackRuleSink sink = new CallbackRuleSink("cb-regex", batch -> {
            events.addAll(batch);
            delivered.countDown();
        }, 128, 16, 20L, 1);
        try (RuleEngine engine = new RuleEngine()) {
            // The pattern is built from message content, so it cannot be validated when the rule compiles.
            engine.registerRule(new RuleDefinition(
                "regex",
                "SELECT * FROM \"re/#\" WHERE regex_match(topic, payload.pattern) OR topic LIKE payload.pattern",
                true,
                List.of(sink)
            ));

            engine.onPublish(new RuleMessage("c", "u", "re/x", "{\"pattern\":\"[unclosed\"}".getBytes(StandardCharsets.UTF_8),
                0, false, 1L, Map.of()));
            engine.onPublish(new RuleMessage("c", "u", "re/y", "{\"pattern\":\"^re/.*$\"}".getBytes(StandardCharsets.UTF_8),
                0, false, 2L, Map.of()));

            assertTrue(delivered.await(3, TimeUnit.SECONDS), "only the message with a well-formed pattern matches");
            Thread.sleep(50L);
            assertEquals(2L, engine.metrics("regex").evaluated());
            assertEquals(0L, engine.metrics("regex").failed());
            assertEquals(1, events.size(), "the malformed pattern must not match anything");
            assertEquals("re/y", events.get(0).sourceTopic());
        }
    }

    private static RuleMessage ruleMessage(String topic) {
        return new RuleMessage("c", "u", topic, "{}".getBytes(StandardCharsets.UTF_8), 0, false, 1L, Map.of());
    }

    @Test
    void shouldIsolateSlowSinkAndRenderRepublishTemplateWithoutBlockingCaller() throws Exception {
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch releaseSlowSink = new CountDownLatch(1);
        CountDownLatch slowDelivered = new CountDownLatch(1);
        CallbackRuleSink slowSink = new CallbackRuleSink("slow", batch -> {
            slowStarted.countDown();
            releaseSlowSink.await(5, TimeUnit.SECONDS);
            slowDelivered.countDown();
        }, 2, 10, 10L, 0);

        CountDownLatch republishLatch = new CountDownLatch(1);
        List<String> republishTopics = new CopyOnWriteArrayList<>();
        RepublishRuleSink republishSink = new RepublishRuleSink(
            "repub",
            "alerts/${clientid}",
            1,
            false,
            (topic, payload, qos, retain) -> {
                republishTopics.add(topic);
                republishLatch.countDown();
            },
            64,
            16,
            10L
        );

        try (RuleEngine engine = new RuleEngine()) {
            engine.registerRule(new RuleDefinition(
                "r-iso",
                "SELECT * FROM \"alerts/#\"",
                true,
                List.of(slowSink, republishSink)
            ));

            try {
                // Emit all 20 events while slowSink is latched open, proving onPublish never waits on it.
                for (int i = 0; i < 20; i++) {
                    engine.onPublish(new RuleMessage("c-" + i, "u", "alerts/fire", "{}".getBytes(StandardCharsets.UTF_8), 0, false, i, Map.of()));
                }

                assertTrue(slowStarted.await(3, TimeUnit.SECONDS), "slow sink should start processing first batch");
                assertTrue(republishLatch.await(3, TimeUnit.SECONDS), "fast sink should deliver while slow sink is blocked");
                assertTrue(republishTopics.contains("alerts/c-0"));
                long deadline = System.currentTimeMillis() + 1000L;
                while (System.currentTimeMillis() < deadline && slowSink.metrics().dropped() == 0L) {
                    Thread.sleep(10L);
                }
                assertTrue(slowSink.metrics().dropped() > 0L, "bounded slow sink should drop overflow events instead of blocking");
            } finally {
                releaseSlowSink.countDown();
            }

            assertTrue(slowDelivered.await(3, TimeUnit.SECONDS));
        }
    }

    @Test
    void shouldSupportRetryAndDeadLetterAccounting() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        CallbackRuleSink failingSink = new CallbackRuleSink("fail", batch -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("downstream down");
        }, 16, 10, 10L, 2);

        try (RuleEngine engine = new RuleEngine()) {
            engine.registerRule(new RuleDefinition("r-dlq", "SELECT topic FROM \"dlq\"", true, List.of(failingSink)));
            engine.onPublish(new RuleMessage("c1", "u", "dlq", new byte[0], 0, false, 1L, Map.of()));

            long deadline = System.currentTimeMillis() + 3000L;
            while (System.currentTimeMillis() < deadline && failingSink.metrics().deadLetter() == 0L) {
                Thread.sleep(20L);
            }
            assertEquals(1L, failingSink.metrics().deadLetter());
            assertEquals(2L, failingSink.metrics().retried());
            assertEquals(3, attempts.get());
        }
    }
}
