import { fetchV2Subscriptions } from "../../api.js";

export const subscriptionsPageMethods = {
    async loadSubscriptions() {
        this.subscriptions.loading = true;
        try {
            const resp = await fetchV2Subscriptions(this.subscriptionSearch);
            this.subscriptions = {
                total: Number(resp?.total || 0),
                records: Array.isArray(resp?.subscriptions) ? resp.subscriptions : [],
                loading: false
            };
        } catch (e) {
            this.subscriptions.loading = false;
            this.error = this.tr("subscriptions.message.loadFailed", { message: e?.message || "request failed" });
        }
    },
    resetSubscriptionSearch() {
        this.subscriptionSearch = { clientId: "", topic: "" };
        this.loadSubscriptions();
    },
    inspectSubscribedClient(clientId) {
        if (!clientId) {
            return;
        }
        this.activeMenu = "clients";
        this.viewClient(clientId);
    }
};
