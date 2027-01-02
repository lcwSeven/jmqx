const API_BASE = "api/v1";
const ADMIN_AUTH_STORAGE_KEY = "jmqx_admin_auth";

function resolveCandidates(url) {
    const candidates = [url];
    if (typeof url === "string" && url && !url.startsWith("/")) {
        candidates.push("/" + url.replace(/^\/+/, ""));
    }
    return [...new Set(candidates)];
}

function normalizeErrorText(text) {
    if (!text) {
        return "request failed";
    }
    try {
        const parsed = JSON.parse(text);
        return parsed?.error || text;
    } catch (e) {
        return text;
    }
}

export async function request(url, options = {}) {
    const candidates = resolveCandidates(url);
    let lastError = null;
    for (let index = 0; index < candidates.length; index++) {
        const candidate = candidates[index];
        const authHeaders = getAdminAuthHeader();
        const mergedHeaders = { "Content-Type": "application/json", ...authHeaders, ...(options.headers || {}) };
        const response = await fetch(candidate, {
            ...options
            ,
            headers: mergedHeaders
        });
        if (response.ok) {
            const text = await response.text();
            return text ? JSON.parse(text) : null;
        }
        const errorText = normalizeErrorText(await response.text());
        lastError = new Error(candidate + " -> HTTP " + response.status + ": " + errorText);
        lastError.status = response.status;
        if (response.status === 401 && authHeaders.Authorization) {
            // The session token is no longer valid (expired, revoked, password changed): drop it so
            // the login screen shows instead of retrying with it forever.
            clearStoredAdminAuth();
        }
        if (response.status !== 404 || index === candidates.length - 1) {
            throw lastError;
        }
    }
    throw lastError || new Error("request failed");
}

/**
 * The console keeps an opaque session token (issued by /admin/login), never the password: the
 * token travels in the Authorization header, which pages on other sites cannot make a browser send.
 */
export function getStoredAdminAuth() {
    try {
        const raw = window.sessionStorage.getItem(ADMIN_AUTH_STORAGE_KEY);
        if (!raw) {
            return { username: "", token: "", expiresAt: 0 };
        }
        const parsed = JSON.parse(raw);
        const token = String(parsed?.token || "");
        const expiresAt = Number(parsed?.expiresAt || 0);
        if (!token || (expiresAt > 0 && expiresAt <= Date.now())) {
            window.sessionStorage.removeItem(ADMIN_AUTH_STORAGE_KEY);
            return { username: "", token: "", expiresAt: 0 };
        }
        return {
            username: String(parsed?.username || ""),
            token,
            expiresAt
        };
    } catch (e) {
        return { username: "", token: "", expiresAt: 0 };
    }
}

export function storeAdminAuth(username, token, expiresAt) {
    window.sessionStorage.setItem(ADMIN_AUTH_STORAGE_KEY, JSON.stringify({
        username: String(username || ""),
        token: String(token || ""),
        expiresAt: Number(expiresAt || 0)
    }));
}

export function clearStoredAdminAuth() {
    window.sessionStorage.removeItem(ADMIN_AUTH_STORAGE_KEY);
}

function getAdminAuthHeader() {
    const auth = getStoredAdminAuth();
    if (!auth.token) {
        return {};
    }
    return {
        Authorization: "Bearer " + auth.token
    };
}

export async function loginAdmin(username, password) {
    const candidates = resolveCandidates(API_BASE + "/admin/login");
    let response = null;
    let text = "";
    for (let index = 0; index < candidates.length; index++) {
        response = await fetch(candidates[index], {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ username: String(username || ""), password: String(password || "") })
        });
        text = await response.text();
        if (response.status !== 404 || index === candidates.length - 1) {
            break;
        }
    }
    let payload = null;
    try {
        payload = text ? JSON.parse(text) : null;
    } catch (e) {
        payload = null;
    }
    if (!response.ok) {
        const retryAfter = Number(response.headers.get("Retry-After") || payload?.retryAfterSeconds || 0);
        const error = new Error(normalizeErrorText(text));
        error.status = response.status;
        if (retryAfter > 0) {
            error.retryAfterSeconds = retryAfter;
        }
        throw error;
    }
    storeAdminAuth(payload?.username || username, payload?.token || "", payload?.expiresAt || 0);
    return payload;
}

export async function logoutAdmin() {
    const auth = getStoredAdminAuth();
    if (auth.token) {
        // Best effort: the token also expires on its own.
        for (const candidate of resolveCandidates(API_BASE + "/admin/logout")) {
            try {
                const response = await fetch(candidate, {
                    method: "POST",
                    headers: { "Content-Type": "application/json", Authorization: "Bearer " + auth.token }
                });
                if (response.status !== 404) {
                    break;
                }
            } catch (e) {
                // signing out is best effort
            }
        }
    }
    clearStoredAdminAuth();
}

export function fetchClusters() {
    return request(API_BASE + "/clusters");
}

export function fetchAdminSession() {
    return request(API_BASE + "/admin/session");
}

export function changeAdminPassword(payload) {
    return request(API_BASE + "/admin/password", {
        method: "PUT",
        body: JSON.stringify(payload)
    });
}

export function createCluster(payload) {
    return request(API_BASE + "/clusters", {
        method: "POST",
        body: JSON.stringify(payload)
    });
}

export function fetchOverview(clusterId) {
    return request(API_BASE + "/cluster/overview?clusterId=" + encodeURIComponent(clusterId));
}

export function fetchClients(clusterId, search) {
    const query = new URLSearchParams({
        clusterId: clusterId || "default",
        clientId: search.clientId || "",
        userName: search.userName || "",
        pageNo: String(search.pageNo || 1),
        pageSize: String(search.pageSize || 20)
    });
    return request(API_BASE + "/clients?" + query.toString());
}

export function fetchClientDetail(clusterId, clientId) {
    const query = new URLSearchParams({
        clusterId: clusterId || "default"
    });
    return request(API_BASE + "/clients/" + encodeURIComponent(clientId) + "?" + query.toString());
}

export function kickClient(clusterId, clientId) {
    return request(API_BASE + "/clients/" + encodeURIComponent(clientId) + "/kick?clusterId=" + encodeURIComponent(clusterId), {
        method: "POST",
        body: "{}"
    });
}

export function fetchBlacklistEntries(clusterId) {
    return request(API_BASE + "/blacklist?clusterId=" + encodeURIComponent(clusterId));
}

export function createBlacklistEntry(clusterId, payload) {
    return request(API_BASE + "/blacklist?clusterId=" + encodeURIComponent(clusterId), {
        method: "POST",
        body: JSON.stringify(payload)
    });
}

export function deleteBlacklistEntry(clusterId, type, value) {
    return request(
        API_BASE + "/blacklist/" + encodeURIComponent(type) + "/" + encodeURIComponent(value) + "?clusterId=" + encodeURIComponent(clusterId),
        { method: "DELETE" }
    );
}

export function fetchSecurityConfig(clusterId) {
    return request(API_BASE + "/security/config?clusterId=" + encodeURIComponent(clusterId));
}

export function saveSecurityConfig(clusterId, payload) {
    return request(API_BASE + "/security/config?clusterId=" + encodeURIComponent(clusterId), {
        method: "PUT",
        body: JSON.stringify(payload)
    });
}

export function fetchClusterConfig(clusterId) {
    return request(API_BASE + "/cluster/config?clusterId=" + encodeURIComponent(clusterId));
}

export function saveClusterConfig(clusterId, payload) {
    return request(API_BASE + "/cluster/config?clusterId=" + encodeURIComponent(clusterId), {
        method: "PUT",
        body: JSON.stringify(payload)
    });
}

export function fetchBridgeConfig(clusterId) {
    return request(API_BASE + "/bridge/config?clusterId=" + encodeURIComponent(clusterId));
}

export function saveBridgeConfig(clusterId, payload) {
    return request(API_BASE + "/bridge/config?clusterId=" + encodeURIComponent(clusterId), {
        method: "PUT",
        body: JSON.stringify(payload)
    });
}

export function fetchClusterFullConfig(clusterId) {
    return request(API_BASE + "/cluster/full-config?clusterId=" + encodeURIComponent(clusterId));
}

export function fetchAuditLogs(clusterId, limit = 20) {
    return request(API_BASE + "/audit/logs?clusterId=" + encodeURIComponent(clusterId) + "&limit=" + encodeURIComponent(limit));
}

export function fetchBuiltInUsers(clusterId) {
    return request(API_BASE + "/auth/built-in/users?clusterId=" + encodeURIComponent(clusterId));
}

export function createBuiltInUser(clusterId, payload) {
    return request(API_BASE + "/auth/built-in/users?clusterId=" + encodeURIComponent(clusterId), {
        method: "POST",
        body: JSON.stringify(payload)
    });
}

export function importBuiltInUsers(clusterId, lines) {
    return request(API_BASE + "/auth/built-in/users/import?clusterId=" + encodeURIComponent(clusterId), {
        method: "POST",
        body: JSON.stringify({ lines })
    });
}

export function deleteBuiltInUser(clusterId, userId) {
    return request(API_BASE + "/auth/built-in/users/" + encodeURIComponent(userId) + "?clusterId=" + encodeURIComponent(clusterId), {
        method: "DELETE"
    });
}

export function deleteAllBuiltInUsers(clusterId) {
    return request(API_BASE + "/auth/built-in/users?clusterId=" + encodeURIComponent(clusterId), {
        method: "DELETE"
    });
}

const API_V2_BASE = "/api/v2";

export function fetchV2Status() {
    return request(API_V2_BASE + "/status");
}

export function fetchV2ClusterMembers() {
    return request(API_V2_BASE + "/cluster/members");
}

export function fetchV2Rules() {
    return request(API_V2_BASE + "/rules");
}

export function saveV2Rule(payload) {
    return request(API_V2_BASE + "/rules", {
        method: "POST",
        body: JSON.stringify(payload)
    });
}

export function deleteV2Rule(ruleId) {
    return request(API_V2_BASE + "/rules/" + encodeURIComponent(ruleId), {
        method: "DELETE"
    });
}

export function fetchV2DrainStatus() {
    return request(API_V2_BASE + "/node/drain");
}

export function triggerV2Drain(ratePerSecond) {
    return request(API_V2_BASE + "/node/drain", {
        method: "POST",
        body: JSON.stringify({ ratePerSecond: Number(ratePerSecond) || 500 })
    });
}

export function fetchV2Subscriptions({ clientId = "", topic = "" } = {}) {
    const query = new URLSearchParams();
    if (clientId && String(clientId).trim()) {
        query.set("clientId", String(clientId).trim());
    }
    if (topic && String(topic).trim()) {
        query.set("topic", String(topic).trim());
    }
    const qs = query.toString();
    return request(API_V2_BASE + "/subscriptions" + (qs ? "?" + qs : ""));
}

export function fetchV2Retained({ topic = "" } = {}) {
    const query = new URLSearchParams();
    if (topic && String(topic).trim()) {
        query.set("topic", String(topic).trim());
    }
    const qs = query.toString();
    return request(API_V2_BASE + "/retained" + (qs ? "?" + qs : ""));
}

export function deleteV2Retained(topic) {
    return request(API_V2_BASE + "/retained/delete", {
        method: "POST",
        body: JSON.stringify({ topic: String(topic || "") })
    });
}

export function fetchV2Traces() {
    return request(API_V2_BASE + "/traces");
}

export function createV2Trace(payload) {
    return request(API_V2_BASE + "/traces", {
        method: "POST",
        body: JSON.stringify(payload)
    });
}

export function stopV2Trace(name) {
    return request(API_V2_BASE + "/traces/" + encodeURIComponent(name) + "/stop", {
        method: "POST",
        body: "{}"
    });
}

export function deleteV2Trace(name) {
    return request(API_V2_BASE + "/traces/" + encodeURIComponent(name), {
        method: "DELETE"
    });
}

export function fetchV2TraceLogs(name, { search = "", event = "all", limit = 500 } = {}) {
    const query = new URLSearchParams();
    if (search && String(search).trim()) {
        query.set("search", String(search).trim());
    }
    if (event && event !== "all") {
        query.set("event", String(event));
    }
    if (limit) {
        query.set("limit", String(limit));
    }
    const qs = query.toString();
    return request(API_V2_BASE + "/traces/" + encodeURIComponent(name) + "/logs" + (qs ? "?" + qs : ""));
}

export function clearV2TraceLogs(name) {
    return request(API_V2_BASE + "/traces/" + encodeURIComponent(name) + "/clear", {
        method: "POST",
        body: "{}"
    });
}

export function downloadV2TraceLogs(name) {
    return request(API_V2_BASE + "/traces/" + encodeURIComponent(name) + "/download");
}
