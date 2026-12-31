import { deleteV2Rule, fetchV2Rules, saveV2Rule } from "../../api.js";

function createDefaultRuleForm() {
    return {
        id: "",
        sql: 'SELECT clientid, topic, payload.temp AS temp FROM "sensors/+/data" WHERE payload.temp > 80',
        enabled: true,
        sinkType: "republish",
        sinkId: "sink-1",
        topic: "alerts/${clientid}",
        qos: 1,
        retain: false,
        url: "http://127.0.0.1:9000/hook",
        timeoutMs: 3000,
        bootstrapServers: "127.0.0.1:9092",
        keyField: "clientid",
        jdbcUrl: "jdbc:mysql://127.0.0.1:3306/jmqx",
        username: "root",
        password: "",
        insertSql: "INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
        paramFieldsText: "clientid, temp, _json",
        maxPoolSize: 4
    };
}

export const rulesPageMethods = {
    async loadV2Rules() {
        try {
            const resp = await fetchV2Rules();
            this.v2Rules = Array.isArray(resp?.rules) ? resp.rules : [];
        } catch (e) {
            this.error = this.tr("rules.message.loadFailed", { message: e?.message || String(e) });
        }
    },
    openCreateV2RuleDialog() {
        this.v2RuleForm = createDefaultRuleForm();
        this.v2RuleDialog = true;
        this.clearTips();
    },
    closeV2RuleDialog() {
        this.v2RuleDialog = false;
    },
    async submitV2Rule() {
        this.clearTips();
        const form = this.v2RuleForm || createDefaultRuleForm();
        const id = String(form.id || "").trim();
        const sql = String(form.sql || "").trim();
        if (!id || !sql) {
            this.error = this.tr("rules.message.required");
            return;
        }
        const sinkId = String(form.sinkId || (id + "-sink-0")).trim();
        const sinkType = String(form.sinkType || "log").trim().toLowerCase();
        const sink = { id: sinkId, type: sinkType };
        if (sinkType === "republish") {
            sink.topic = String(form.topic || "").trim();
            sink.qos = Number(form.qos) || 0;
            sink.retain = Boolean(form.retain);
        } else if (sinkType === "webhook") {
            sink.url = String(form.url || "").trim();
            sink.timeoutMs = Number(form.timeoutMs) || 3000;
        } else if (sinkType === "kafka") {
            sink.bootstrapServers = String(form.bootstrapServers || "").trim();
            sink.topic = String(form.topic || "").trim();
            sink.keyField = String(form.keyField || "").trim();
        } else if (sinkType === "jdbc") {
            sink.jdbcUrl = String(form.jdbcUrl || "").trim();
            sink.username = String(form.username || "");
            sink.password = String(form.password || "");
            sink.sql = String(form.insertSql || "").trim();
            sink.maxPoolSize = Number(form.maxPoolSize) || 4;
            sink.paramFields = String(form.paramFieldsText || "")
                .split(",")
                .map(s => s.trim())
                .filter(Boolean);
        }
        try {
            await saveV2Rule({
                id,
                sql,
                enabled: Boolean(form.enabled),
                sinks: [sink]
            });
            this.v2RuleDialog = false;
            this.message = this.tr("rules.message.saved", { id });
            await this.loadV2Rules();
        } catch (e) {
            this.error = this.tr("rules.message.saveFailed", { message: e?.message || String(e) });
        }
    },
    async removeV2Rule(ruleId) {
        this.clearTips();
        try {
            await deleteV2Rule(ruleId);
            this.message = this.tr("rules.message.deleted", { id: ruleId });
            await this.loadV2Rules();
        } catch (e) {
            this.error = this.tr("rules.message.deleteFailed", { message: e?.message || String(e) });
        }
    },
    formatRuleSinks(sinks) {
        if (!Array.isArray(sinks) || !sinks.length) {
            return "-";
        }
        return sinks
            .map(s => {
                const m = s?.metrics || {};
                return `${s.type || "log"}(${s.id || "-"}) delivered:${m.delivered || 0} dropped:${m.dropped || 0} dlq:${m.deadLetter || 0}`;
            })
            .join("; ");
    }
};
