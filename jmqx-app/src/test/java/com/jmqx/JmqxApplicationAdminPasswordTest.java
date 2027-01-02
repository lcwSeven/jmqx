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
