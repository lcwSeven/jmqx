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
