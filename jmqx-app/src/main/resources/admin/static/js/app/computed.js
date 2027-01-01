function buildDualLineChart(series, keyA, keyB) {
    const width = 520;
    const height = 160;
    const padX = 12;
    const padY = 14;
    const innerW = width - padX * 2;
    const innerH = height - padY * 2;
    const points = Array.isArray(series) ? series : [];
    const maxRaw = points.reduce((acc, p) => Math.max(acc, Number(p?.[keyA] || 0), Number(p?.[keyB] || 0)), 0);
    const maxVal = maxRaw > 0 ? maxRaw * 1.15 : 10;

    if (!points.length) {
        return {
            hasData: false,
            lineA: "",
            areaA: "",
            lineB: "",
            areaB: "",
            maxLabel: 0,
            midLabel: 0,
            firstLabel: "",
            lastLabel: "",
            dotsA: [],
            dotsB: []
        };
    }

    const toCoord = (idx, val) => {
        const x = points.length === 1
            ? width / 2
            : padX + (idx / (points.length - 1)) * innerW;
        const clamped = Math.max(0, Number(val || 0));
        const y = padY + innerH - (clamped / maxVal) * innerH;
        return { x: Number(x.toFixed(1)), y: Number(y.toFixed(1)) };
    };

    const coordsA = points.map((p, i) => toCoord(i, p?.[keyA]));
    const coordsB = points.map((p, i) => toCoord(i, p?.[keyB]));
    const baseY = (padY + innerH).toFixed(1);

    const toPolyline = coords => coords.map(c => `${c.x},${c.y}`).join(" ");
    const toArea = coords => {
        if (coords.length < 2) {
            return "";
        }
        return `${coords[0].x},${baseY} ${toPolyline(coords)} ${coords[coords.length - 1].x},${baseY}`;
    };

    return {
        hasData: true,
        lineA: toPolyline(coordsA),
        areaA: toArea(coordsA),
        lineB: toPolyline(coordsB),
        areaB: toArea(coordsB),
        maxLabel: maxRaw,
        midLabel: maxRaw / 2,
        firstLabel: points[0]?.label || "",
        lastLabel: points[points.length - 1]?.label || "",
        dotsA: coordsA.length === 1 ? coordsA : [coordsA[coordsA.length - 1]],
        dotsB: coordsB.length === 1 ? coordsB : [coordsB[coordsB.length - 1]]
    };
}

export const adminComputed = {
    activeMenuLabel() {
        const labels = {
            overview: "menu.overview",
            clients: this.selectedClient ? "menu.clientDetails" : "menu.clients",
            subscriptions: "menu.subscriptions",
            retained: "menu.retained",
            blacklist: "menu.blacklist",
            acl: this.aclCreateMode ? "menu.aclCreate" : "menu.acl",
            auth: this.authCreateMode ? "menu.authCreate" : "menu.auth",
            "built-in-users": "menu.builtInUsers",
            bridge: "menu.bridge",
            rules: "menu.rules",
            websocket: "menu.websocket",
            traces: "menu.traces",
            ops: "menu.ops",
            audit: "menu.audit"
        };
        return this.tr(labels[this.activeMenu] || "app.brand.console");
    },
    activeMenuGroupLabel() {
        const groups = {
            overview: "sidebar.section.monitoring",
            clients: "sidebar.section.monitoring",
            subscriptions: "sidebar.section.monitoring",
            retained: "sidebar.section.monitoring",
            auth: "sidebar.section.access",
            "built-in-users": "sidebar.section.access",
            acl: "sidebar.section.access",
            blacklist: "sidebar.section.access",
            rules: "sidebar.section.integration",
            bridge: "sidebar.section.integration",
            websocket: "sidebar.section.diagnostics",
            traces: "sidebar.section.diagnostics",
            ops: "sidebar.section.system",
            audit: "sidebar.section.system"
        };
        return this.tr(groups[this.activeMenu] || "sidebar.section.monitoring");
    },
    activeMenuDescription() {
        const descriptions = {
            overview: "description.overview",
            clients: "description.clients",
            subscriptions: "description.subscriptions",
            retained: "description.retained",
            blacklist: "description.blacklist",
            acl: "description.acl",
            auth: "description.auth",
            "built-in-users": "description.builtInUsers",
            bridge: "description.bridge",
            rules: "description.rules",
            websocket: "description.websocket",
            traces: "description.traces",
            ops: "description.ops",
            audit: "description.audit"
        };
        return this.tr(descriptions[this.activeMenu] || "");
    },
    mqttStatusDotClass() {
        if (this.mqttStatus === "status.mqtt.connected") {
            return "is-online";
        }
        if (this.mqttStatus === "status.mqtt.connecting" || this.mqttStatus === "status.mqtt.reconnecting") {
            return "is-warn";
        }
        return "is-offline";
    },
    adminAvatarInitial() {
        const name = String(this.adminSession?.username || "A").trim();
        return name ? name.charAt(0).toUpperCase() : "A";
    },
    overviewLatestRates() {
        const series = Array.isArray(this.overviewSeries) ? this.overviewSeries : [];
        if (!series.length) {
            return { inboundBps: 0, outboundBps: 0 };
        }
        const last = series[series.length - 1];
        return {
            inboundBps: Number(last?.inboundBps || 0),
            outboundBps: Number(last?.outboundBps || 0)
        };
    },
    overviewConnChartData() {
        const series = Array.isArray(this.overviewSeries) ? this.overviewSeries : [];
        return buildDualLineChart(series, "connections", "subscriptions");
    },
    overviewTrafficChartData() {
        const series = Array.isArray(this.overviewSeries) ? this.overviewSeries : [];
        return buildDualLineChart(series, "inboundBps", "outboundBps");
    },
    subscriptionsSummaryText() {
        const total = Number(this.subscriptions?.total || 0);
        const keyword = [this.subscriptionSearch?.clientId, this.subscriptionSearch?.topic].filter(Boolean).join(" / ");
        return keyword
            ? this.tr("subscriptions.summary.filtered", { total, keyword })
            : this.tr("subscriptions.summary.total", { total });
    },
    retainedSummaryText() {
        const total = Number(this.retained?.total || 0);
        const keyword = String(this.retainedSearch?.topic || "").trim();
        return keyword
            ? this.tr("retained.summary.filtered", { total, keyword })
            : this.tr("retained.summary.total", { total });
    },
    tracesSummaryText() {
        const records = Array.isArray(this.traces?.records) ? this.traces.records : [];
        const running = records.filter(item => item?.status === "running").length;
        return this.tr("traces.summary", { total: Number(this.traces?.total || records.length), running });
    },
    filteredWsToolMessages() {
        const list = Array.isArray(this.wsTool?.messages) ? this.wsTool.messages : [];
        const filter = this.wsTool?.messageFilter || "all";
        if (filter === "all") {
            return list;
        }
        return list.filter(msg => msg && msg.direction === filter);
    },
    builtInUserIdMatchHint() {
        const hint = this.builtInUsers.accountType === "clientId"
            ? "hint.builtInUser.clientId"
            : "hint.builtInUser.username";
        return this.tr(hint);
    },
    builtInAccountFieldLabel() {
        return this.builtInUsers.accountType === "clientId" ? "clientId" : "username";
    },
    adminRoleLabel() {
        return this.adminSession?.superAdmin ? this.tr("admin.role.superAdmin") : (this.adminSession?.role || this.tr("admin.role.unknown"));
    },
    mqttStatusLabel() {
        return this.tr(this.mqttStatus);
    },
    currentClusterDisplayName() {
        const current = Array.isArray(this.clusters)
            ? this.clusters.find(cluster => cluster && cluster.clusterId === this.currentClusterId)
            : null;
        return current?.displayName || this.currentClusterId || "-";
    },
    bridgeEntries() {
        const types = Array.isArray(this.bridgeConfig?.types) ? this.bridgeConfig.types : [];
        return types
            .map((type, index) => {
                const key = String(type || "").trim().toLowerCase();
                if (!key) {
                    return null;
                }
                return {
                    type: key,
                    index,
                    displayName: this.bridgePluginDisplayName(key),
                    summary: this.describeBridgePlugin(key)
                };
            })
            .filter(Boolean);
    },
    availableBridgeDatasourceOptions() {
        const used = new Set(this.bridgeEntries.map(entry => entry.type));
        return this.bridgeDatasourceOptions.filter(option => !used.has(option.key));
    },
    bridgeDraftDatasourceOptions() {
        if (this.bridgeEditingType) {
            return this.bridgeDatasourceOptions.filter(option => option.key === this.bridgeEditingType);
        }
        return this.availableBridgeDatasourceOptions;
    },
    authStatusText() {
        if (!this.hasAuthRecord()) {
            return this.tr("status.notConfigured");
        }
        return this.securityConfig.authEnabled ? this.tr("status.enabled") : this.tr("status.disabled");
    },
    authStatusClass() {
        if (!this.hasAuthRecord()) {
            return "is-idle";
        }
        return this.securityConfig.authEnabled ? "is-up" : "is-down";
    },
    authEntries() {
        const chain = Array.isArray(this.securityConfig.authChain) ? this.securityConfig.authChain : [];
        return chain
            .map((plugin, index) => {
                const key = String(plugin || "").trim().toLowerCase();
                if (!key) {
                    return null;
                }
                return {
                    plugin: key,
                    index,
                    displayName: this.authPluginDisplayName(key),
                    summary: this.describeAuthPlugin(key)
                };
            })
            .filter(Boolean);
    },
    availableAuthDatasourceOptions() {
        const used = new Set(this.authEntries.map(entry => entry.plugin));
        return this.authDatasourceOptions.filter(option => !used.has(this.mapDatasourceToPlugin(option.key)));
    },
    authDraftDatasourceOptions() {
        if (this.authEditingPlugin) {
            return this.authDatasourceOptions.filter(option => this.mapDatasourceToPlugin(option.key) === this.authEditingPlugin);
        }
        return this.availableAuthDatasourceOptions;
    },
    aclStatusText() {
        if (!this.aclEntries.length) {
            return this.tr("status.notConfigured");
        }
        return this.securityConfig.aclEnabled ? this.tr("status.enabled") : this.tr("status.disabled");
    },
    aclStatusClass() {
        if (!this.aclEntries.length) {
            return "is-idle";
        }
        return this.securityConfig.aclEnabled ? "is-up" : "is-down";
    },
    aclEntries() {
        const chain = Array.isArray(this.securityConfig.aclChain) ? this.securityConfig.aclChain : [];
        return chain
            .map((plugin, index) => {
                const key = String(plugin || "").trim().toLowerCase();
                if (!key) {
                    return null;
                }
                return {
                    plugin: key,
                    index,
                    displayName: this.aclPluginDisplayName(key),
                    summary: this.describeAclPlugin(key)
                };
            })
            .filter(Boolean);
    },
    availableAclDatasourceOptions() {
        const used = new Set(this.aclEntries.map(entry => entry.plugin));
        return this.aclDatasourceOptions.filter(option => !used.has(this.mapAclDatasourceToPlugin(option.key)));
    },
    aclDraftDatasourceOptions() {
        if (this.aclEditingPlugin) {
            return this.aclDatasourceOptions.filter(option => this.mapAclDatasourceToPlugin(option.key) === this.aclEditingPlugin);
        }
        return this.availableAclDatasourceOptions;
    },
    totalNodes() {
        return Array.isArray(this.overview.nodes) ? this.overview.nodes.length : 0;
    },
    clientsSummaryText() {
        const total = Number(this.clients.total || 0);
        const keyword = [this.search.clientId, this.search.userName].filter(Boolean).join(" / ");
        return keyword
            ? this.tr("summary.clients.filtered", { total, keyword })
            : this.tr("summary.clients.total", { total });
    },
    blacklistSummaryText() {
        return this.tr("summary.blacklist.total", {
            count: Array.isArray(this.blacklistEntries) ? this.blacklistEntries.length : 0
        });
    },
    auditSummaryText() {
        return this.tr("summary.audit.recent", {
            count: Array.isArray(this.auditLogs) ? this.auditLogs.length : 0
        });
    },
    filteredAuditLogs() {
        if (!Array.isArray(this.auditLogs)) {
            return [];
        }
        if (this.auditFilter === "all") {
            return this.auditLogs;
        }
        return this.auditLogs.filter(entry => entry && entry.action === this.auditFilter);
    },
    auditActions() {
        const values = new Set(["all"]);
        if (Array.isArray(this.auditLogs)) {
            this.auditLogs.forEach(entry => {
                if (entry && entry.action) {
                    values.add(entry.action);
                }
            });
        }
        return Array.from(values);
    }
};
