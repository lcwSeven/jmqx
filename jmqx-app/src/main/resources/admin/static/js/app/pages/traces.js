import {
    clearV2TraceLogs,
    createV2Trace,
    deleteV2Trace,
    downloadV2TraceLogs,
    fetchV2TraceLogs,
    fetchV2Traces,
    stopV2Trace
} from "../../api.js";

export const tracesPageMethods = {
    async loadTraces() {
        this.traces.loading = true;
        try {
            const resp = await fetchV2Traces();
            this.traces = {
                total: Number(resp?.total || 0),
                records: Array.isArray(resp?.traces) ? resp.traces : [],
                loading: false
            };
        } catch (e) {
            this.traces.loading = false;
            this.error = this.tr("traces.message.loadFailed", { message: e?.message || "request failed" });
        }
    },
    openCreateTraceDialog() {
        this.clearTips();
        const suffix = new Date().toISOString().slice(11, 19).replace(/:/g, "");
        this.traceForm = {
            name: "trace-" + suffix,
            type: "clientid",
            filter: "",
            durationMinutes: 30,
            payloadFormat: "text"
        };
        this.traceCreateDialog = true;
    },
    traceFilterPlaceholder(type) {
        if (type === "topic") {
            return this.tr("traces.placeholder.topic");
        }
        if (type === "ip_address") {
            return this.tr("traces.placeholder.ip");
        }
        if (type === "username") {
            return this.tr("traces.placeholder.username");
        }
        return this.tr("traces.placeholder.clientid");
    },
    traceTypeLabel(type) {
        const key = "traces.type." + (type || "clientid");
        return this.tr(key);
    },
    traceStatusLabel(status) {
        return this.tr("traces.status." + (status || "stopped"));
    },
    traceStatusClass(status) {
        if (status === "running") {
            return "is-up";
        }
        if (status === "waiting") {
            return "is-warn";
        }
        return "is-idle";
    },
    async submitCreateTrace() {
        this.clearTips();
        const name = String(this.traceForm.name || "").trim();
        const filter = String(this.traceForm.filter || "").trim();
        if (!name || !filter) {
            this.error = this.tr("traces.message.required");
            return;
        }
        try {
            const created = await createV2Trace({
                name,
                type: this.traceForm.type,
                filter,
                durationMinutes: Number(this.traceForm.durationMinutes || 30),
                payloadFormat: this.traceForm.payloadFormat || "text"
            });
            this.traceCreateDialog = false;
            this.message = this.tr("traces.message.created", { name: created?.name || name });
            await this.loadTraces();
        } catch (e) {
            this.error = this.tr("traces.message.createFailed", { message: e?.message || "request failed" });
        }
    },
    async stopTraceTask(name) {
        if (!name) {
            return;
        }
        try {
            await stopV2Trace(name);
            this.message = this.tr("traces.message.stopped", { name });
            this.error = "";
            await this.loadTraces();
            if (this.activeTraceName === name) {
                await this.loadActiveTraceLogs();
            }
        } catch (e) {
            this.error = this.tr("traces.message.stopFailed", { message: e?.message || "request failed" });
        }
    },
    async deleteTraceTask(name) {
        if (!name) {
            return;
        }
        const messageBox = globalThis.ElementPlus?.ElMessageBox;
        if (messageBox?.confirm) {
            try {
                await messageBox.confirm(
                    this.tr("traces.message.deleteConfirm", { name }),
                    this.tr("traces.message.deleteTitle"),
                    {
                        confirmButtonText: this.tr("common.delete"),
                        cancelButtonText: this.tr("common.cancel"),
                        type: "warning"
                    }
                );
            } catch (e) {
                return;
            }
        }
        try {
            await deleteV2Trace(name);
            this.message = this.tr("traces.message.deleted", { name });
            this.error = "";
            if (this.activeTraceName === name) {
                this.closeTraceViewer();
            }
            await this.loadTraces();
        } catch (e) {
            this.error = this.tr("traces.message.deleteFailed", { message: e?.message || "request failed" });
        }
    },
    async openTraceViewer(name) {
        if (!name) {
            return;
        }
        this.clearTips();
        this.activeTraceName = name;
        this.traceLogSearch = "";
        this.traceLogEventFilter = "all";
        this.traceLogs = [];
        await this.loadActiveTraceLogs();
        if (this.traceAutoRefresh) {
            this.startTraceLogPolling();
        }
    },
    closeTraceViewer() {
        this.stopTraceLogPolling();
        this.activeTraceName = "";
        this.activeTraceMeta = null;
        this.traceLogs = [];
        this.loadTraces();
    },
    async loadActiveTraceLogs() {
        if (!this.activeTraceName) {
            return;
        }
        try {
            const resp = await fetchV2TraceLogs(this.activeTraceName, {
                search: this.traceLogSearch,
                event: this.traceLogEventFilter,
                limit: 500
            });
            this.activeTraceMeta = resp?.trace || null;
            this.traceLogs = Array.isArray(resp?.entries) ? resp.entries : [];
        } catch (e) {
            this.error = this.tr("traces.message.loadLogsFailed", { message: e?.message || "request failed" });
            this.stopTraceLogPolling();
        }
    },
    toggleTraceAutoRefresh(val) {
        this.traceAutoRefresh = Boolean(val);
        if (this.traceAutoRefresh && this.activeMenu === "traces" && this.activeTraceName) {
            this.startTraceLogPolling();
        } else {
            this.stopTraceLogPolling();
        }
    },
    startTraceLogPolling() {
        this.stopTraceLogPolling();
        this.tracePollTimer = setInterval(() => {
            if (this.adminAuthenticated && this.activeMenu === "traces" && this.activeTraceName && this.traceAutoRefresh) {
                this.loadActiveTraceLogs().catch(() => {});
            }
        }, 2000);
    },
    stopTraceLogPolling() {
        if (this.tracePollTimer) {
            clearInterval(this.tracePollTimer);
            this.tracePollTimer = null;
        }
    },
    async clearActiveTraceLogs() {
        if (!this.activeTraceName) {
            return;
        }
        try {
            await clearV2TraceLogs(this.activeTraceName);
            this.traceLogs = [];
            this.message = this.tr("traces.message.cleared", { name: this.activeTraceName });
            await this.loadActiveTraceLogs();
        } catch (e) {
            this.error = this.tr("traces.message.clearFailed", { message: e?.message || "request failed" });
        }
    },
    async downloadTraceLogFile(name) {
        const target = name || this.activeTraceName;
        if (!target) {
            return;
        }
        try {
            const resp = await downloadV2TraceLogs(target);
            const filename = resp?.filename || (target + ".log");
            const content = String(resp?.content || "");
            const blob = new Blob([content], { type: "text/plain;charset=utf-8" });
            const url = URL.createObjectURL(blob);
            const anchor = document.createElement("a");
            anchor.href = url;
            anchor.download = filename;
            document.body.appendChild(anchor);
            anchor.click();
            document.body.removeChild(anchor);
            URL.revokeObjectURL(url);
            this.message = this.tr("traces.message.downloaded", { name: filename });
        } catch (e) {
            this.error = this.tr("traces.message.downloadFailed", { message: e?.message || "request failed" });
        }
    },
    formatTraceTimestamp(ms) {
        const ts = Number(ms || 0);
        if (!Number.isFinite(ts) || ts <= 0) {
            return "-";
        }
        const d = new Date(ts);
        const pad = (n, len = 2) => String(n).padStart(len, "0");
        return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}.${pad(d.getMilliseconds(), 3)}`;
    },
    async copyTraceEntry(entry) {
        if (!entry) {
            return;
        }
        const parts = [
            new Date(entry.timestampMs).toISOString(),
            `[${entry.level}]`,
            `[${entry.event}]`,
            entry.clientId ? `clientId=${entry.clientId}` : "",
            entry.clientIp ? `ip=${entry.clientIp}` : "",
            entry.topic ? `topic=${entry.topic} qos=${entry.qos}` : "",
            entry.payloadPreview ? `payload=${entry.payloadPreview}` : "",
            entry.detail || ""
        ].filter(Boolean);
        try {
            if (navigator?.clipboard?.writeText) {
                await navigator.clipboard.writeText(parts.join(" "));
                this.message = this.tr("traces.message.copied");
                this.error = "";
                return;
            }
        } catch (e) {
            // fallback
        }
        this.error = this.tr("retained.message.copyFailed");
    }
};
