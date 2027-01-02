import { changeAdminPassword, clearStoredAdminAuth, fetchAdminSession, fetchClusters, loginAdmin, logoutAdmin } from "../../api.js";
import { normalizeAdminLocale, storeAdminLocale, translate } from "../i18n.js";
import { createInitialState } from "../state.js";

export const commonMethods = {
    tr(key, params) {
        return translate(this.locale, key, params);
    },
    switchLocale(locale) {
        this.locale = normalizeAdminLocale(locale);
        storeAdminLocale(this.locale);
        this.message = "";
        this.error = "";
    },
    handleLocaleCommand(locale) {
        this.switchLocale(locale);
    },
    currentUiLocale() {
        return this.locale === "en-US" ? "en-US" : "zh-CN";
    },
    clearTips() {
        this.message = "";
        this.error = "";
    },
    applyTheme(theme) {
        const resolved = theme === "dark" ? "dark" : "light";
        this.theme = resolved;
        document.documentElement.setAttribute("data-theme", resolved);
        const meta = document.querySelector('meta[name="color-scheme"]');
        if (meta) {
            meta.setAttribute("content", resolved);
        }
    },
    toggleTheme() {
        const next = this.theme === "dark" ? "light" : "dark";
        this.applyTheme(next);
        try {
            window.localStorage.setItem("jmqx-admin-theme", next);
        } catch (e) {
            // Ignore local storage failures.
        }
    },
    toggleSidebar() {
        this.sidebarCollapsed = !this.sidebarCollapsed;
        try {
            window.localStorage.setItem("jmqx-admin-sidebar-collapsed", this.sidebarCollapsed ? "1" : "0");
        } catch (e) {
            // Ignore local storage failures.
        }
    },
    setMenu(menu) {
        this.activeMenu = menu;
        this.selectedClient = null;
        if (menu !== "acl") {
            this.aclCreateMode = false;
            this.aclStep = 1;
        }
        if (menu !== "auth") {
            this.authCreateMode = false;
            this.authStep = 1;
        }
        if (menu !== "bridge") {
            this.bridgeCreateMode = false;
            this.bridgeEditingType = "";
            this.bridgeStep = 1;
        }
        if (menu === "overview" && typeof this.refreshOverview === "function") {
            this.refreshOverview().catch(() => {});
        }
        if (menu === "subscriptions" && typeof this.loadSubscriptions === "function") {
            this.loadSubscriptions();
        }
        if (menu === "retained" && typeof this.loadRetainedMessages === "function") {
            this.loadRetainedMessages();
        }
        if (menu === "websocket" && typeof this.syncWsToolDefaults === "function") {
            this.syncWsToolDefaults();
        }
        if (menu === "traces" && typeof this.loadTraces === "function") {
            this.loadTraces();
        } else if (typeof this.stopTraceLogPolling === "function") {
            this.stopTraceLogPolling();
        }
        if (menu === "blacklist" && typeof this.loadBlacklistEntries === "function") {
            this.loadBlacklistEntries();
        }
        if (menu === "bridge" && typeof this.loadBridgeConfig === "function") {
            this.loadBridgeConfig();
        }
        if (menu === "rules" && typeof this.loadV2Rules === "function") {
            this.loadV2Rules();
        }
        if (menu === "ops" && typeof this.loadV2Ops === "function") {
            this.loadV2Ops();
        }
        if (menu === "audit" && typeof this.loadAuditLogs === "function") {
            this.loadAuditLogs();
        }
        this.clearTips();
    },
    resetAdminWorkspace() {
        const initial = createInitialState();
        this.activeMenu = initial.activeMenu;
        this.clusters = initial.clusters;
        this.currentClusterId = initial.currentClusterId;
        this.clusterSelectionTouched = initial.clusterSelectionTouched;
        this.mqttStatus = initial.mqttStatus;
        this.realtimeNodeMap = {};
        this.overview = initial.overview;
        this.clients = initial.clients;
        this.search = initial.search;
        this.selectedClient = null;
        this.blacklistEntries = initial.blacklistEntries;
        this.blacklistForm = initial.blacklistForm;
        this.builtInUsers = initial.builtInUsers;
        this.builtInUserForm = initial.builtInUserForm;
        this.builtInUserImportText = "";
        this.builtInUserImportFile = null;
        this.builtInUserDialogs = initial.builtInUserDialogs;
        this.auditLogs = [];
        this.auditFilter = initial.auditFilter;
        this.expandedAuditIds = [];
        this.securityConfig = initial.securityConfig;
        this.bridgeConfig = initial.bridgeConfig;
        this.bridgeCreateMode = false;
        this.bridgeEditingType = "";
        this.bridgeStep = 1;
        this.bridgeDraft = initial.bridgeDraft;
        this.clusterConfig = initial.clusterConfig;
        this.aclCreateMode = false;
        this.aclEditingPlugin = "";
        this.aclStep = 1;
        this.aclDraft = initial.aclDraft;
        this.authCreateMode = false;
        this.authEditingPlugin = "";
        this.authStep = 1;
        this.authDraft = initial.authDraft;
        this.adminSession = initial.adminSession;
        this.adminDialogs = initial.adminDialogs;
        this.adminPasswordForm = initial.adminPasswordForm;
        this.v2Rules = initial.v2Rules;
        this.v2RuleDialog = initial.v2RuleDialog;
        this.v2RuleForm = initial.v2RuleForm;
        this.v2Status = initial.v2Status;
        this.v2ClusterMembers = initial.v2ClusterMembers;
        this.v2DrainStatus = initial.v2DrainStatus;
        this.v2DrainRate = initial.v2DrainRate;
        this.overviewSeries = [];
        this.overviewLastTrafficSample = null;
        this.subscriptions = initial.subscriptions;
        this.subscriptionSearch = initial.subscriptionSearch;
        this.retained = initial.retained;
        this.retainedSearch = initial.retainedSearch;
        this.retainedDetailDialog = false;
        this.selectedRetained = null;
        this.traces = initial.traces;
        this.traceCreateDialog = false;
        this.traceForm = initial.traceForm;
        this.activeTraceName = "";
        this.activeTraceMeta = null;
        this.traceLogs = [];
        this.traceLogSearch = "";
        this.traceLogEventFilter = "all";
    },
    async reloadCurrentClusterData() {
        this.clearTips();
        try {
            await this.loadClusters();
        } catch (e) {
            if (e?.status === 401) {
                clearStoredAdminAuth();
                this.adminAuthRequired = true;
                this.adminAuthenticated = false;
                this.disconnectDashboardStream();
                this.resetAdminWorkspace();
                this.error = this.tr("message.adminAuthRequired");
                return;
            }
            throw e;
        }
        const tasks = [
            { label: this.tr("message.sessionLabel"), run: () => this.loadAdminSession() },
            { label: this.tr("menu.overview"), run: () => this.refreshOverview() },
            { label: this.tr("menu.clients"), run: () => this.queryClients() },
            { label: this.tr("menu.blacklist"), optional: true, run: () => this.loadBlacklistEntries() },
            { label: this.tr("message.securityConfigLabel"), run: () => this.loadSecurityConfig() },
            { label: this.tr("message.bridgeConfigLabel"), run: () => this.loadBridgeConfig() }
        ];
        const results = await Promise.allSettled(tasks.map(task => task.run()));
        const failures = [];
        results.forEach((result, index) => {
            if (result.status === "rejected") {
                failures.push({
                    label: tasks[index].label,
                    optional: Boolean(tasks[index].optional),
                    status: result.reason?.status || 0,
                    message: result.reason?.message || "request failed"
                });
            }
        });
        if (failures.some(item => item.status === 401)) {
            clearStoredAdminAuth();
            this.adminAuthRequired = true;
            this.adminAuthenticated = false;
            this.disconnectDashboardStream();
            this.resetAdminWorkspace();
            this.error = this.tr("message.adminAuthRequired");
            return;
        }
        this.adminAuthRequired = false;
        this.adminAuthenticated = true;
        const blockingFailures = failures.filter(item => !item.optional);
        if (blockingFailures.length > 0) {
            this.error = this.tr("message.loadClusterDataFailed", {
                details: blockingFailures.map(item => item.label + " (" + item.message + ")").join("; ")
            });
        }
        const optionalFailures = failures.filter(item => item.optional);
        if (optionalFailures.length > 0) {
            this.message = optionalFailures
                .map(item => this.tr("message.optionalLoadSkipped", { label: item.label }))
                .join("; ");
        }
    },
    async loadClusters() {
        const clusters = await fetchClusters();
        this.clusters = Array.isArray(clusters) ? clusters : [];
        this.currentClusterId = this.resolvePreferredClusterId(this.clusters, this.currentClusterId, this.clusterSelectionTouched);
    },
    resolvePreferredClusterId(clusters, currentClusterId, preserveSelection) {
        const records = Array.isArray(clusters) ? clusters.filter(Boolean) : [];
        if (records.length === 0) {
            return currentClusterId || "default";
        }
        if (preserveSelection && currentClusterId && records.some(cluster => cluster.clusterId === currentClusterId)) {
            return currentClusterId;
        }
        const preferred = records.find(cluster => cluster.clusterId && cluster.clusterId !== "default");
        if (preferred?.clusterId) {
            return preferred.clusterId;
        }
        return records[0]?.clusterId || currentClusterId || "default";
    },
    async switchCluster(clusterId) {
        const nextClusterId = String(clusterId || "").trim();
        if (!nextClusterId || nextClusterId === this.currentClusterId) {
            return;
        }
        this.clearTips();
        this.clusterSelectionTouched = true;
        this.currentClusterId = nextClusterId;
        this.realtimeNodeMap = {};
        this.selectedClient = null;
        this.disconnectDashboardStream();
        try {
            await this.reloadCurrentClusterData();
            if (this.adminAuthenticated) {
                this.connectDashboardStream();
                this.message = this.tr("message.clusterSwitched", { clusterId: this.currentClusterId });
            }
        } catch (e) {
            this.error = this.tr("message.switchClusterFailed", { message: e?.message || "request failed" });
        }
    },
    async loadAdminSession() {
        const session = await fetchAdminSession();
        this.adminSession = {
            authenticated: session?.authenticated === true,
            username: String(session?.username || ""),
            role: String(session?.role || ""),
            superAdmin: session?.superAdmin === true,
            permissions: Array.isArray(session?.permissions) ? session.permissions : [],
            // Scoped credential for the live-data MQTT connection; the admin password itself is
            // never sent over the MQTT listener.
            dashboardToken: String(session?.dashboardToken || "")
        };
    },
    async loginAdminPanel() {
        this.clearTips();
        this.disconnectDashboardStream();
        try {
            // The password is exchanged for a session token and is not kept by the browser.
            await loginAdmin(this.adminLoginForm.username, this.adminLoginForm.password);
            this.adminLoginForm.password = "";
            await this.reloadCurrentClusterData();
            if (this.adminAuthenticated) {
                this.connectDashboardStream();
                if (typeof this.startOverviewPolling === "function") {
                    this.startOverviewPolling();
                }
                this.message = this.tr("message.loginSuccess");
            }
        } catch (e) {
            this.error = this.tr("message.loginFailed", { message: e?.message || "request failed" });
        }
    },
    openAdminPasswordDialog() {
        this.clearTips();
        this.adminPasswordForm.currentPassword = "";
        this.adminPasswordForm.newPassword = "";
        this.adminPasswordForm.confirmPassword = "";
        this.adminDialogs.password = true;
    },
    closeAdminPasswordDialog() {
        this.adminDialogs.password = false;
    },
    async submitAdminPasswordChange() {
        this.clearTips();
        if (!this.adminPasswordForm.currentPassword) {
            this.error = this.tr("message.currentPasswordRequired");
            return;
        }
        if (!this.adminPasswordForm.newPassword) {
            this.error = this.tr("message.newPasswordRequired");
            return;
        }
        if (this.adminPasswordForm.newPassword !== this.adminPasswordForm.confirmPassword) {
            this.error = this.tr("message.passwordMismatch");
            return;
        }
        await changeAdminPassword({
            currentPassword: this.adminPasswordForm.currentPassword,
            newPassword: this.adminPasswordForm.newPassword,
            confirmPassword: this.adminPasswordForm.confirmPassword
        });
        // The server ends every session on a password change; sign in again with the new one.
        await loginAdmin(this.adminLoginForm.username, this.adminPasswordForm.newPassword);
        this.adminLoginForm.password = "";
        this.adminDialogs.password = false;
        this.adminPasswordForm.currentPassword = "";
        this.adminPasswordForm.newPassword = "";
        this.adminPasswordForm.confirmPassword = "";
        this.disconnectDashboardStream();
        this.connectDashboardStream();
        this.message = this.tr("message.passwordUpdated");
    },
    handleAdminMenuCommand(command) {
        if (command === "change-password") {
            this.openAdminPasswordDialog();
            return;
        }
        if (command === "logout") {
            this.logoutAdminPanel();
        }
    },
    logoutAdminPanel() {
        this.disconnectDashboardStream();
        if (typeof this.stopOverviewPolling === "function") {
            this.stopOverviewPolling();
        }
        if (typeof this.disconnectWsTool === "function") {
            this.disconnectWsTool();
        }
        if (typeof this.stopTraceLogPolling === "function") {
            this.stopTraceLogPolling();
        }
        logoutAdmin();
        this.adminAuthenticated = false;
        this.adminAuthRequired = true;
        this.resetAdminWorkspace();
        this.adminLoginForm.password = "";
        this.error = "";
        this.message = this.tr("message.loggedOut");
    },
    toCommaList(val) {
        if (Array.isArray(val)) {
            return val;
        }
        return String(val || "").split(",").map(s => s.trim()).filter(Boolean);
    },
    toLineList(val) {
        if (Array.isArray(val)) {
            return val;
        }
        return String(val || "").split("\n").map(s => s.trim()).filter(Boolean);
    },
    joinComma(val) {
        return Array.isArray(val) ? val.join(", ") : val;
    },
    joinLine(val) {
        return Array.isArray(val) ? val.join("\n") : val;
    },
    formatDateTime(value) {
        if (value === null || value === undefined || value === "") {
            return "-";
        }
        const timestamp = Number(value);
        if (!Number.isFinite(timestamp) || timestamp <= 0) {
            return "-";
        }
        return new Date(timestamp).toLocaleString(this.currentUiLocale(), { hour12: false });
    },
    formatNumber(value) {
        const num = Number(value || 0);
        return Number.isFinite(num) ? num.toLocaleString(this.currentUiLocale()) : "0";
    }
};
