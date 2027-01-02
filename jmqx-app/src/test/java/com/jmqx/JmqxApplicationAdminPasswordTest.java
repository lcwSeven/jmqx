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

package com.jmqx;

import com.jmqx.admin.embedded.AdminAuthRuntime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * First-boot admin password policy and the console's scoped dashboard token.
 */
class JmqxApplicationAdminPasswordTest {
    private static final String PASSWORD_PROPERTY = "jmqx.admin.auth.password";

    @AfterEach
    void clearProperty() {
        System.clearProperty(PASSWORD_PROPERTY);
    }

    @Test
    void shouldReplaceTheWellKnownDefaultPasswordOnlyWhenNotConfiguredExplicitly() {
        assertTrue(JmqxApplication.isWellKnownDefaultPassword(null));
        assertTrue(JmqxApplication.isWellKnownDefaultPassword(""));
        assertTrue(JmqxApplication.isWellKnownDefaultPassword("  "));
        assertTrue(JmqxApplication.isWellKnownDefaultPassword("public"));
        assertFalse(JmqxApplication.isWellKnownDefaultPassword("s3cret"));

        // An operator who explicitly asks for the default (local-cluster scripts do) keeps it.
        System.setProperty(PASSWORD_PROPERTY, "public");
        assertFalse(JmqxApplication.isWellKnownDefaultPassword("public"));
    }

    @Test
    void dashboardTokenIsRandomPerProcessAndDistinctFromTheAdminPassword() {
        AdminAuthRuntime first = new AdminAuthRuntime(new AdminAuthRuntime.Config("admin", "public", "super_admin"));
        AdminAuthRuntime second = new AdminAuthRuntime(new AdminAuthRuntime.Config("admin", "public", "super_admin"));

        assertTrue(first.matchesDashboardToken(first.dashboardToken()));
        assertFalse(first.matchesDashboardToken(second.dashboardToken()));
        assertFalse(first.matchesDashboardToken("public"));
        assertFalse(first.matchesDashboardToken(null));
        assertNotEquals(first.dashboardToken(), second.dashboardToken());
        assertEquals(64, first.dashboardToken().length());
    }

    @Test
    void blankAdminPasswordFallsBackToTheDefaultInsteadOfMatchingEmptyLogins() {
        assertEquals(AdminAuthRuntime.DEFAULT_PASSWORD, new AdminAuthRuntime.Config("admin", "", "super_admin").normalize().password());
        assertEquals(AdminAuthRuntime.DEFAULT_PASSWORD, new AdminAuthRuntime.Config("admin", null, "super_admin").normalize().password());
    }
}
