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

package com.jmqx.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopicFilterValidatorTest {

    @Test
    void shouldAcceptWellFormedFilters() {
        for (String filter : new String[]{"#", "+", "sport/#", "sport/+", "+/+", "sport/tennis/player1/#", "/sport", "sport//x", "a/+/c"}) {
            assertTrue(TopicFilterValidator.isValidSubscriptionFilter(filter), filter);
        }
        for (String filter : new String[]{"$share/g/#", "$share/consumers/sport/+/x", "$share/a|b/c"}) {
            assertTrue(TopicFilterValidator.isValidSubscriptionFilter(filter), filter);
        }
    }

    @Test
    void shouldRefuseMalformedFilters() {
        assertEquals(TopicFilterValidator.Result.BAD_WILDCARD, TopicFilterValidator.validateSubscriptionFilter("sport/#/x"));
        assertEquals(TopicFilterValidator.Result.BAD_WILDCARD, TopicFilterValidator.validateSubscriptionFilter("sport#"));
        assertEquals(TopicFilterValidator.Result.BAD_WILDCARD, TopicFilterValidator.validateSubscriptionFilter("sport+"));
        assertEquals(TopicFilterValidator.Result.BAD_WILDCARD, TopicFilterValidator.validateSubscriptionFilter("sp+rt/x"));
        assertEquals(TopicFilterValidator.Result.EMPTY, TopicFilterValidator.validateSubscriptionFilter(""));
        assertEquals(TopicFilterValidator.Result.BAD_SHARE_NAME, TopicFilterValidator.validateSubscriptionFilter("$share/g"));
        assertEquals(TopicFilterValidator.Result.BAD_SHARE_NAME, TopicFilterValidator.validateSubscriptionFilter("$share/g+/x"));
        assertEquals(TopicFilterValidator.Result.BAD_SHARE_NAME, TopicFilterValidator.validateSubscriptionFilter("$share/g#/x"));
        assertEquals(TopicFilterValidator.Result.BAD_SHARE_FILTER, TopicFilterValidator.validateSubscriptionFilter("$share/g/a/#/b"));
        assertEquals(TopicFilterValidator.Result.BAD_SHARE_FILTER, TopicFilterValidator.validateSubscriptionFilter("$share/g/$share/h/x"));
        assertFalse(TopicFilterValidator.isValidTopicFilter("a/#/b"));
    }
}
