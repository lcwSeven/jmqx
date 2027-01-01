import { fetchOverview, fetchV2Status } from "../../api.js";

const MAX_SERIES_POINTS = 30;

export const overviewPageMethods = {
    async refreshOverview() {
        const [overviewRes, statusRes] = await Promise.allSettled([
            fetchOverview(this.currentClusterId),
            fetchV2Status()
        ]);
        if (overviewRes.status === "fulfilled" && overviewRes.value) {
            this.overview = overviewRes.value;
        } else if (overviewRes.status === "rejected" && overviewRes.reason?.status === 401) {
            throw overviewRes.reason;
        }
        if (statusRes.status === "fulfilled" && statusRes.value) {
            this.v2Status = statusRes.value;
            if (this.wsTool && this.wsTool.status === "disconnected") {
                if (statusRes.value.websocketPort) {
                    this.wsTool.port = Number(statusRes.value.websocketPort);
                }
                if (statusRes.value.websocketPath) {
                    this.wsTool.path = statusRes.value.websocketPath;
                }
            }
        }
        this.recordOverviewSample();
    },
    startOverviewPolling() {
        this.stopOverviewPolling();
        this.overviewPollTimer = setInterval(() => {
            if (this.adminAuthenticated && this.activeMenu === "overview") {
                this.refreshOverview().catch(() => {
                    // Background poll ignores transient errors.
                });
            }
        }, 5000);
    },
    stopOverviewPolling() {
        if (this.overviewPollTimer) {
            clearInterval(this.overviewPollTimer);
            this.overviewPollTimer = null;
        }
    },
    recordOverviewSample() {
        const now = Date.now();
        const connections = Number(this.overview?.totalConnections ?? this.v2Status?.activeConnections ?? 0);
        const subscriptions = Number(this.v2Status?.activeSubscriptions || 0);
        const inboundBytes = Number(this.overview?.totalInboundBytes || this.v2Status?.inboundBytes || 0);
        const outboundBytes = Number(this.overview?.totalOutboundBytes || this.v2Status?.outboundBytes || 0);

        let inboundBps = 0;
        let outboundBps = 0;
        const prev = this.overviewLastTrafficSample;
        if (prev && now > prev.ts) {
            const elapsedSec = Math.max((now - prev.ts) / 1000, 0.5);
            inboundBps = Math.max(0, (inboundBytes - prev.inboundBytes) / elapsedSec);
            outboundBps = Math.max(0, (outboundBytes - prev.outboundBytes) / elapsedSec);
        }
        this.overviewLastTrafficSample = { ts: now, inboundBytes, outboundBytes };

        const label = new Date(now).toLocaleTimeString(this.currentUiLocale(), {
            hour12: false,
            hour: "2-digit",
            minute: "2-digit",
            second: "2-digit"
        });
        const nextSeries = Array.isArray(this.overviewSeries) ? this.overviewSeries.slice() : [];
        nextSeries.push({
            ts: now,
            label,
            connections,
            subscriptions,
            inboundBps,
            outboundBps
        });
        if (nextSeries.length > MAX_SERIES_POINTS) {
            nextSeries.splice(0, nextSeries.length - MAX_SERIES_POINTS);
        }
        this.overviewSeries = nextSeries;
    },
    formatLatencyMs(value) {
        const ms = Number(value || 0);
        return ms > 0 ? `${this.formatNumber(ms)} ms` : "-";
    },
    formatBytes(value) {
        const bytes = Number(value || 0);
        if (!Number.isFinite(bytes) || bytes <= 0) {
            return "0 B";
        }
        const units = ["B", "KB", "MB", "GB", "TB"];
        const idx = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
        const scaled = bytes / Math.pow(1024, idx);
        return (idx === 0 ? Math.round(scaled) : scaled.toFixed(scaled >= 100 ? 0 : 1)) + " " + units[idx];
    },
    formatRate(bps) {
        return this.formatBytes(bps) + "/s";
    },
    formatUptime(ms) {
        const totalSeconds = Math.floor(Number(ms || 0) / 1000);
        if (!Number.isFinite(totalSeconds) || totalSeconds <= 0) {
            return "-";
        }
        const days = Math.floor(totalSeconds / 86400);
        const hours = Math.floor((totalSeconds % 86400) / 3600);
        const minutes = Math.floor((totalSeconds % 3600) / 60);
        const seconds = totalSeconds % 60;
        if (days > 0) {
            return `${days}d ${hours}h ${minutes}m`;
        }
        if (hours > 0) {
            return `${hours}h ${minutes}m`;
        }
        if (minutes > 0) {
            return `${minutes}m ${seconds}s`;
        }
        return `${seconds}s`;
    },
    nodeHealthLabel(node) {
        const ts = Number(node?.lastReportTime || 0);
        if (!ts) {
            return this.tr("overview.nodeHealth.unknown");
        }
        return Date.now() - ts <= 15000 ? this.tr("overview.nodeHealth.online") : this.tr("overview.nodeHealth.stale");
    },
    nodeHealthClass(node) {
        const ts = Number(node?.lastReportTime || 0);
        if (!ts) {
            return "is-idle";
        }
        return Date.now() - ts <= 15000 ? "is-up" : "is-warn";
    },
    nodeRoleClass(role) {
        const norm = String(role || "").toUpperCase();
        if (norm === "CORE") {
            return "is-role-core";
        }
        if (norm === "REPLICANT") {
            return "is-role-replicant";
        }
        return "is-idle";
    },
    nodeSecurityRiskClass(node) {
        if (Number(node?.connectAuthError || 0) > 0 || Number(node?.publishAclError || 0) > 0) {
            return "is-down";
        }
        if (Number(node?.connectAuthFailure || 0) > 0 || Number(node?.publishAclDeny || 0) > 0) {
            return "is-warn";
        }
        return "is-up";
    },
    nodeSecurityRiskLabel(node) {
        if (Number(node?.connectAuthError || 0) > 0 || Number(node?.publishAclError || 0) > 0) {
            return this.tr("overview.nodeRisk.errors");
        }
        if (Number(node?.connectAuthFailure || 0) > 0 || Number(node?.publishAclDeny || 0) > 0) {
            return this.tr("overview.nodeRisk.denied");
        }
        return this.tr("overview.nodeRisk.stable");
    }
};
