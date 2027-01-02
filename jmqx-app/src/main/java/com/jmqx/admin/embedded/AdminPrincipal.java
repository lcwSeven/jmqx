package com.jmqx.admin.embedded;

/**
 * Who is calling the console API and how they proved it.
 *
 * @param username     account name ("internal" for the reporting token, "anonymous" when no credentials are configured)
 * @param role         configured role
 * @param sessionToken token presented by the caller, null for Basic auth, the internal token or anonymous access
 */
record AdminPrincipal(
        String username,
        String role,
        String sessionToken
) {
    boolean superAdmin() {
        return "super_admin".equalsIgnoreCase(role);
    }
}
