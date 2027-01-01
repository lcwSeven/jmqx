export const websocketPageMethods = {
    syncWsToolDefaults() {
        if (this.wsTool.status === "connected" || this.wsTool.status === "connecting") {
            return;
        }
        if (this.v2Status?.websocketPort) {
            this.wsTool.port = Number(this.v2Status.websocketPort);
        }
        if (this.v2Status?.websocketPath) {
            this.wsTool.path = this.v2Status.websocketPath;
        }
    },
    regenerateWsClientId() {
        this.wsTool.clientId = "jmqx-ws-" + Math.random().toString(16).slice(2, 8);
    },
    buildWsToolUrl() {
        const protocol = this.wsTool.protocol === "wss" ? "wss" : "ws";
        const host = String(this.wsTool.host || window.location.hostname || "127.0.0.1").trim();
        const port = Number(this.wsTool.port || 8083);
        const rawPath = String(this.wsTool.path || "/mqtt").trim();
        const path = rawPath.startsWith("/") ? rawPath : "/" + rawPath;
        return `${protocol}://${host}:${port}${path}`;
    },
    connectWsTool() {
        this.clearTips();
        if (!window.mqtt) {
            this.wsTool.status = "error";
            this.wsTool.errorMessage = this.tr("websocket.message.unavailable");
            this.error = this.wsTool.errorMessage;
            return;
        }
        this.disconnectWsTool();
        const url = this.buildWsToolUrl();
        this.wsTool.status = "connecting";
        this.wsTool.errorMessage = "";
        const options = {
            clientId: String(this.wsTool.clientId || "jmqx-ws-" + Math.random().toString(16).slice(2, 8)).trim(),
            protocolVersion: Number(this.wsTool.protocolVersion || 5),
            clean: Boolean(this.wsTool.clean),
            keepalive: Number(this.wsTool.keepalive || 60),
            reconnectPeriod: 0,
            connectTimeout: 6000
        };
        if (this.wsTool.username) {
            options.username = this.wsTool.username;
        }
        if (this.wsTool.password) {
            options.password = this.wsTool.password;
        }
        let client;
        try {
            client = window.mqtt.connect(url, options);
        } catch (e) {
            this.wsTool.status = "error";
            this.wsTool.errorMessage = e?.message || "connect failed";
            this.error = this.wsTool.errorMessage;
            return;
        }
        // Keep MQTT.js instance outside Vue reactive Proxy.
        this._wsToolClient = client;
        client.on("connect", () => {
            if (this._wsToolClient !== client) {
                return;
            }
            this.wsTool.status = "connected";
            this.wsTool.errorMessage = "";
            this.message = this.tr("websocket.message.connected", { url });
        });
        client.on("message", (topic, payload, packet) => {
            if (this._wsToolClient !== client) {
                return;
            }
            this.appendWsToolMessage("in", topic, payload ? payload.toString() : "", packet?.qos ?? 0, Boolean(packet?.retain));
        });
        client.on("error", err => {
            if (this._wsToolClient !== client) {
                return;
            }
            this.wsTool.status = "error";
            this.wsTool.errorMessage = err?.message || "connection error";
            this.error = this.wsTool.errorMessage;
        });
        client.on("close", () => {
            if (this._wsToolClient !== client) {
                return;
            }
            if (this.wsTool.status !== "error") {
                this.wsTool.status = "disconnected";
            }
            this.wsTool.subscriptions = [];
            this._wsToolClient = null;
        });
    },
    disconnectWsTool() {
        const client = this._wsToolClient;
        this._wsToolClient = null;
        if (client) {
            try {
                client.end(true);
            } catch (e) {
                // ignore
            }
        }
        this.wsTool.status = "disconnected";
        this.wsTool.subscriptions = [];
    },
    subscribeWsToolTopic() {
        const client = this._wsToolClient;
        if (!client || this.wsTool.status !== "connected") {
            this.error = this.tr("websocket.message.notConnected");
            return;
        }
        const topic = String(this.wsTool.subTopic || "").trim();
        const qos = Number(this.wsTool.subQos || 0);
        if (!topic) {
            return;
        }
        client.subscribe(topic, { qos }, err => {
            if (err) {
                this.error = this.tr("websocket.message.subscribeFailed", { message: err.message || "error" });
                return;
            }
            const existing = this.wsTool.subscriptions.findIndex(item => item.topic === topic);
            if (existing >= 0) {
                this.wsTool.subscriptions.splice(existing, 1, { topic, qos });
            } else {
                this.wsTool.subscriptions.push({ topic, qos });
            }
            this.message = this.tr("websocket.message.subscribed", { topic });
        });
    },
    unsubscribeWsToolTopic(topic) {
        const client = this._wsToolClient;
        if (client && this.wsTool.status === "connected") {
            client.unsubscribe(topic);
        }
        this.wsTool.subscriptions = this.wsTool.subscriptions.filter(item => item.topic !== topic);
    },
    publishWsToolMessage() {
        const client = this._wsToolClient;
        if (!client || this.wsTool.status !== "connected") {
            this.error = this.tr("websocket.message.notConnected");
            return;
        }
        const topic = String(this.wsTool.pubTopic || "").trim();
        const payload = String(this.wsTool.pubPayload ?? "");
        const qos = Number(this.wsTool.pubQos || 0);
        const retain = Boolean(this.wsTool.pubRetain);
        if (!topic) {
            return;
        }
        client.publish(topic, payload, { qos, retain }, err => {
            if (err) {
                this.error = this.tr("websocket.message.publishFailed", { message: err.message || "error" });
                return;
            }
            this.appendWsToolMessage("out", topic, payload, qos, retain);
            this.message = this.tr("websocket.message.published", { topic });
        });
    },
    appendWsToolMessage(direction, topic, payload, qos, retain) {
        const next = this.wsTool.messages.slice();
        next.unshift({
            id: Date.now() + "-" + Math.random().toString(16).slice(2, 8),
            direction,
            topic,
            payload,
            qos: Number(qos || 0),
            retain: Boolean(retain),
            timestamp: Date.now()
        });
        if (next.length > 200) {
            next.splice(200);
        }
        this.wsTool.messages = next;
    },
    formatWsToolPayload() {
        try {
            this.wsTool.pubPayload = JSON.stringify(JSON.parse(this.wsTool.pubPayload || ""), null, 2);
            this.error = "";
        } catch (e) {
            this.error = this.tr("websocket.message.invalidJson");
        }
    },
    clearWsToolMessages() {
        this.wsTool.messages = [];
    },
    async copyWsMessagePayload(msg) {
        try {
            if (navigator?.clipboard?.writeText) {
                await navigator.clipboard.writeText(String(msg?.payload || ""));
                this.message = this.tr("websocket.message.copied");
                this.error = "";
                return;
            }
        } catch (e) {
            // fallback below
        }
        this.error = this.tr("retained.message.copyFailed");
    }
};
