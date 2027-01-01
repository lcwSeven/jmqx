import { createInitialState } from "./state.js";
import { adminComputed } from "./computed.js";
import { commonMethods } from "./shared/common.js";
import { dashboardMethods } from "./shared/dashboard.js";
import { overviewPageMethods } from "./pages/overview.js";
import { clientsPageMethods } from "./pages/clients.js";
import { subscriptionsPageMethods } from "./pages/subscriptions.js";
import { retainedPageMethods } from "./pages/retained.js";
import { blacklistPageMethods } from "./pages/blacklist.js";
import { securityPageMethods } from "./pages/security.js";
import { builtInUsersPageMethods } from "./pages/built-in-users.js";
import { bridgePageMethods } from "./pages/bridge.js";
import { rulesPageMethods } from "./pages/rules.js";
import { websocketPageMethods } from "./pages/websocket.js";
import { tracesPageMethods } from "./pages/traces.js";
import { opsPageMethods } from "./pages/ops.js";
import { auditPageMethods } from "./pages/audit.js";
import { adminTemplate } from "./template.js";
import { getStoredAdminAuth } from "../api.js";

const { createApp } = Vue;

export function createAdminApp() {
    const app = createApp({
        data: createInitialState,
        computed: adminComputed,
        async mounted() {
            this.applyTheme(this.theme);
            this._onThemeStorage = event => {
                if (event.key === "jmqx-admin-theme" && (event.newValue === "dark" || event.newValue === "light")) {
                    this.applyTheme(event.newValue);
                }
            };
            window.addEventListener("storage", this._onThemeStorage);
            const auth = getStoredAdminAuth();
            this.adminLoginForm.username = auth.username || "";
            this.adminLoginForm.password = auth.password || "";
            try {
                await this.reloadCurrentClusterData();
            } finally {
                if (this.adminAuthenticated) {
                    this.connectDashboardStream();
                    this.startOverviewPolling();
                } else {
                    this.disconnectDashboardStream();
                    this.stopOverviewPolling();
                }
            }
        },
        beforeUnmount() {
            if (this._onThemeStorage) {
                window.removeEventListener("storage", this._onThemeStorage);
                this._onThemeStorage = null;
            }
            this.disconnectDashboardStream();
            this.stopOverviewPolling();
            this.disconnectWsTool();
            this.stopTraceLogPolling();
            if (this.refreshClientsTimer) {
                clearTimeout(this.refreshClientsTimer);
                this.refreshClientsTimer = null;
            }
        },
        methods: {
            ...commonMethods,
            ...dashboardMethods,
            ...overviewPageMethods,
            ...clientsPageMethods,
            ...subscriptionsPageMethods,
            ...retainedPageMethods,
            ...blacklistPageMethods,
            ...securityPageMethods,
            ...builtInUsersPageMethods,
            ...bridgePageMethods,
            ...rulesPageMethods,
            ...websocketPageMethods,
            ...tracesPageMethods,
            ...opsPageMethods,
            ...auditPageMethods
        },
        template: adminTemplate
    });
    app.use(ElementPlus, { size: "default" });
    return app;
}
