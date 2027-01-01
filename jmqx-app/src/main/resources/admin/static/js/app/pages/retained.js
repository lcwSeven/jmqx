import { deleteV2Retained, fetchV2Retained } from "../../api.js";

export const retainedPageMethods = {
    async loadRetainedMessages() {
        this.retained.loading = true;
        try {
            const resp = await fetchV2Retained(this.retainedSearch);
            this.retained = {
                total: Number(resp?.total || 0),
                records: Array.isArray(resp?.messages) ? resp.messages : [],
                metrics: resp?.metrics || {},
                loading: false
            };
        } catch (e) {
            this.retained.loading = false;
            this.error = this.tr("retained.message.loadFailed", { message: e?.message || "request failed" });
        }
    },
    resetRetainedSearch() {
        this.retainedSearch = { topic: "" };
        this.loadRetainedMessages();
    },
    openRetainedDetail(row) {
        this.selectedRetained = row || null;
        this.retainedDetailDialog = Boolean(row);
    },
    formatRetainedPayload(row) {
        if (!row) {
            return "";
        }
        const text = String(row.payloadText || "");
        if (row.isBinary || !text) {
            return text || "-";
        }
        try {
            return JSON.stringify(JSON.parse(text), null, 2);
        } catch (e) {
            return text;
        }
    },
    async copyRetainedPayload(row) {
        const text = this.formatRetainedPayload(row);
        if (!text) {
            return;
        }
        try {
            if (navigator?.clipboard?.writeText) {
                await navigator.clipboard.writeText(text);
                this.message = this.tr("retained.message.copied");
                this.error = "";
                return;
            }
        } catch (e) {
            // fallback below
        }
        this.error = this.tr("retained.message.copyFailed");
    },
    async deleteRetainedMessage(topic) {
        if (!topic) {
            return;
        }
        const messageBox = globalThis.ElementPlus?.ElMessageBox;
        if (messageBox?.confirm) {
            try {
                await messageBox.confirm(
                    this.tr("retained.message.deleteConfirm", { topic }),
                    this.tr("retained.message.deleteTitle"),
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
            await deleteV2Retained(topic);
            this.message = this.tr("retained.message.deleted", { topic });
            this.error = "";
            if (this.selectedRetained?.topic === topic) {
                this.retainedDetailDialog = false;
                this.selectedRetained = null;
            }
            await this.loadRetainedMessages();
            if (typeof this.refreshOverview === "function") {
                this.refreshOverview().catch(() => {});
            }
        } catch (e) {
            this.error = this.tr("retained.message.deleteFailed", { message: e?.message || "request failed" });
        }
    }
};
