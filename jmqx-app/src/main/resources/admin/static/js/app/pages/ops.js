import { fetchV2ClusterMembers, fetchV2DrainStatus, fetchV2Status, triggerV2Drain } from "../../api.js";

export const opsPageMethods = {
    async loadV2Ops() {
        try {
            const [status, membersResp, drain] = await Promise.all([
                fetchV2Status(),
                fetchV2ClusterMembers(),
                fetchV2DrainStatus()
            ]);
            this.v2Status = status || {};
            this.v2ClusterMembers = Array.isArray(membersResp?.members) ? membersResp.members : [];
            this.v2DrainStatus = drain || {};
        } catch (e) {
            this.error = this.tr("ops.message.loadFailed", { message: e?.message || String(e) });
        }
    },
    async startV2Drain() {
        this.clearTips();
        const rate = Number(this.v2DrainRate) || 500;
        try {
            await ElementPlus.ElMessageBox.confirm(
                this.tr("ops.drain.confirmText", { rate }),
                this.tr("ops.drain.confirmTitle"),
                {
                    type: "warning",
                    confirmButtonText: this.tr("ops.drain.start"),
                    cancelButtonText: this.tr("common.cancel")
                }
            );
            this.v2DrainStatus = (await triggerV2Drain(rate)) || {};
            this.message = this.tr("ops.drain.started", { rate });
            await this.loadV2Ops();
        } catch (e) {
            if (e === "cancel" || e === "close") {
                return;
            }
            this.error = this.tr("ops.drain.failed", { message: e?.message || String(e) });
        }
    },
    formatBytesMB(bytes) {
        const value = Number(bytes) || 0;
        return (value / (1024 * 1024)).toFixed(1) + " MB";
    },
    formatEpochTime(ms) {
        const value = Number(ms) || 0;
        if (!value) {
            return "-";
        }
        return new Date(value).toLocaleString();
    }
};
