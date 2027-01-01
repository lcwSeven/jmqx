export const tracesPageTemplate = `
  <section class="panel" v-if="activeMenu==='traces' && !activeTraceName">
    <div class="section-head">
      <div>
        <h2 class="title">{{ tr('traces.title') }}</h2>
        <div class="section-subtitle">{{ tracesSummaryText }}</div>
      </div>
      <div class="section-head-actions">
        <button class="btn secondary" @click="loadTraces">{{ tr('common.refresh') }}</button>
        <button class="btn" @click="openCreateTraceDialog">{{ tr('traces.action.create') }}</button>
      </div>
    </div>

    <div class="table-scroll" tabindex="0" role="region" :aria-label="tr('traces.title')">
      <table class="data-table">
        <thead>
        <tr>
          <th>{{ tr('traces.table.name') }}</th>
          <th>{{ tr('traces.table.type') }}</th>
          <th>{{ tr('traces.table.filter') }}</th>
          <th>{{ tr('traces.table.status') }}</th>
          <th>{{ tr('traces.table.window') }}</th>
          <th>{{ tr('traces.table.entries') }}</th>
          <th>{{ tr('common.actions') }}</th>
        </tr>
        </thead>
        <tbody>
        <tr v-for="trace in traces.records" :key="trace.name">
          <td>
            <button type="button" class="link-btn mono-text" @click="openTraceViewer(trace.name)">{{ trace.name }}</button>
          </td>
          <td><span class="status-badge is-role-replicant">{{ traceTypeLabel(trace.type) }}</span></td>
          <td><span class="topic-badge">{{ trace.filter }}</span></td>
          <td>
            <span class="status-badge" :class="traceStatusClass(trace.status)">
              <span v-if="trace.status === 'running'" class="trace-live-dot"></span>
              {{ traceStatusLabel(trace.status) }}
            </span>
          </td>
          <td class="muted-cell">
            <div>{{ formatDateTime(trace.startAt) }}</div>
            <div>→ {{ formatDateTime(trace.endAt) }}</div>
          </td>
          <td class="mono-text">
            {{ formatNumber(trace.entryCount || 0) }}
            <span class="muted-cell">({{ formatBytes(trace.logSizeBytes || 0) }})</span>
          </td>
          <td>
            <div class="table-actions">
              <el-button type="primary" link @click="openTraceViewer(trace.name)">{{ tr('traces.action.view') }}</el-button>
              <el-button link @click="downloadTraceLogFile(trace.name)">{{ tr('traces.action.download') }}</el-button>
              <el-button v-if="trace.status === 'running' || trace.status === 'waiting'" type="warning" link @click="stopTraceTask(trace.name)">{{ tr('traces.action.stop') }}</el-button>
              <el-button type="danger" link @click="deleteTraceTask(trace.name)">{{ tr('common.delete') }}</el-button>
            </div>
          </td>
        </tr>
        <tr v-if="!traces.records || !traces.records.length">
          <td colspan="7" class="empty-cell">{{ tr('traces.empty') }}</td>
        </tr>
        </tbody>
      </table>
    </div>

    <el-dialog
      v-model="traceCreateDialog"
      :title="tr('traces.dialog.title')"
      width="520px"
      append-to-body
      destroy-on-close
    >
      <div class="form-stack">
        <label class="field">
          <span class="field-label">{{ tr('traces.field.name') }}</span>
          <el-input v-model="traceForm.name" :placeholder="tr('traces.placeholder.name')"/>
        </label>
        <div class="form-grid" style="grid-template-columns: repeat(2, minmax(0, 1fr));">
          <label class="field">
            <span class="field-label">{{ tr('traces.field.type') }}</span>
            <el-select v-model="traceForm.type">
              <el-option value="clientid" :label="tr('traces.type.clientid')"/>
              <el-option value="topic" :label="tr('traces.type.topic')"/>
              <el-option value="ip_address" :label="tr('traces.type.ip_address')"/>
              <el-option value="username" :label="tr('traces.type.username')"/>
            </el-select>
          </label>
          <label class="field">
            <span class="field-label">{{ tr('traces.field.payloadFormat') }}</span>
            <el-select v-model="traceForm.payloadFormat">
              <el-option value="text" :label="tr('traces.payload.text')"/>
              <el-option value="hex" :label="tr('traces.payload.hex')"/>
              <el-option value="hidden" :label="tr('traces.payload.hidden')"/>
            </el-select>
          </label>
        </div>
        <label class="field">
          <span class="field-label">{{ tr('traces.field.filter') }}</span>
          <el-input v-model="traceForm.filter" :placeholder="traceFilterPlaceholder(traceForm.type)"/>
          <span class="hint" v-if="traceForm.type === 'topic'">{{ tr('traces.hint.topicWildcard') }}</span>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('traces.field.duration') }}</span>
          <el-select v-model="traceForm.durationMinutes">
            <el-option :value="10" :label="tr('traces.duration.10m')"/>
            <el-option :value="30" :label="tr('traces.duration.30m')"/>
            <el-option :value="60" :label="tr('traces.duration.1h')"/>
            <el-option :value="360" :label="tr('traces.duration.6h')"/>
            <el-option :value="1440" :label="tr('traces.duration.24h')"/>
          </el-select>
        </label>
      </div>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="traceCreateDialog = false">{{ tr('common.cancel') }}</el-button>
          <el-button type="primary" @click="submitCreateTrace">{{ tr('common.create') }}</el-button>
        </div>
      </template>
    </el-dialog>
  </section>

  <section class="panel trace-viewer-panel" v-if="activeMenu==='traces' && activeTraceName">
    <div class="section-head trace-viewer-head">
      <div class="trace-viewer-title-row">
        <button class="btn secondary" @click="closeTraceViewer">{{ tr('common.back') }}</button>
        <div>
          <div class="trace-viewer-name-row">
            <h2 class="title mono-text">{{ activeTraceName }}</h2>
            <span v-if="activeTraceMeta" class="status-badge" :class="traceStatusClass(activeTraceMeta.status)">
              <span v-if="activeTraceMeta.status === 'running'" class="trace-live-dot"></span>
              {{ traceStatusLabel(activeTraceMeta.status) }}
            </span>
            <span v-if="activeTraceMeta" class="topic-badge">{{ traceTypeLabel(activeTraceMeta.type) }}: {{ activeTraceMeta.filter }}</span>
          </div>
          <div class="section-subtitle" v-if="activeTraceMeta">
            {{ tr('traces.viewer.meta', { count: activeTraceMeta.entryCount || 0, matched: activeTraceMeta.matchedCount || 0, dropped: activeTraceMeta.droppedCount || 0 }) }}
          </div>
        </div>
      </div>
      <div class="section-head-actions">
        <label class="trace-auto-switch">
          <span>{{ tr('traces.viewer.autoRefresh') }}</span>
          <el-switch :model-value="traceAutoRefresh" @change="toggleTraceAutoRefresh"/>
        </label>
        <el-button v-if="activeTraceMeta && activeTraceMeta.status === 'running'" type="warning" plain @click="stopTraceTask(activeTraceName)">{{ tr('traces.action.stop') }}</el-button>
        <el-button @click="downloadTraceLogFile(activeTraceName)">{{ tr('traces.action.download') }}</el-button>
        <el-button @click="clearActiveTraceLogs">{{ tr('traces.action.clear') }}</el-button>
        <el-button type="primary" @click="loadActiveTraceLogs">{{ tr('common.refresh') }}</el-button>
      </div>
    </div>

    <div class="toolbar trace-filter-bar">
      <el-select v-model="traceLogEventFilter" class="trace-event-select" @change="loadActiveTraceLogs">
        <el-option value="all" :label="tr('traces.event.all')"/>
        <el-option value="mqtt_connected" label="mqtt_connected"/>
        <el-option value="mqtt_connect_failed" label="mqtt_connect_failed"/>
        <el-option value="mqtt_disconnected" label="mqtt_disconnected"/>
        <el-option value="mqtt_subscribed" label="mqtt_subscribed"/>
        <el-option value="mqtt_subscribe_denied" label="mqtt_subscribe_denied"/>
        <el-option value="mqtt_unsubscribed" label="mqtt_unsubscribed"/>
        <el-option value="mqtt_publish_received" label="mqtt_publish_received"/>
        <el-option value="mqtt_publish_denied" label="mqtt_publish_denied"/>
        <el-option value="mqtt_message_delivered" label="mqtt_message_delivered"/>
        <el-option value="mqtt_will_published" label="mqtt_will_published"/>
      </el-select>
      <el-input v-model="traceLogSearch" class="trace-search-input" :placeholder="tr('traces.viewer.searchPlaceholder')" @keyup.enter="loadActiveTraceLogs" clearable @clear="loadActiveTraceLogs"/>
      <button class="btn" @click="loadActiveTraceLogs">{{ tr('clients.search.submit') }}</button>
      <span class="chip">{{ traceLogs.length }}</span>
    </div>

    <div class="trace-console" v-if="traceLogs.length">
      <div class="trace-line" v-for="(entry, idx) in traceLogs" :key="entry.timestampMs + '-' + entry.event + '-' + idx">
        <span class="trace-ts">{{ formatTraceTimestamp(entry.timestampMs) }}</span>
        <span class="trace-level" :class="'is-' + String(entry.level || 'info').toLowerCase()">{{ entry.level }}</span>
        <span class="trace-event">{{ entry.event }}</span>
        <span class="trace-kv" v-if="entry.clientId">client=<b>{{ entry.clientId }}</b></span>
        <span class="trace-kv" v-if="entry.clientIp">ip=<b>{{ entry.clientIp }}</b></span>
        <span class="trace-kv" v-if="entry.topic">topic=<b>{{ entry.topic }}</b></span>
        <span class="trace-kv" v-if="entry.topic">qos=<b>{{ entry.qos }}</b></span>
        <span class="trace-kv is-payload" v-if="entry.payloadPreview">payload={{ entry.payloadPreview }}</span>
        <span class="trace-kv is-detail" v-if="entry.detail">{{ entry.detail }}</span>
        <button type="button" class="trace-copy-btn" @click="copyTraceEntry(entry)" :title="tr('audit.action.copy')">{{ tr('audit.action.copy') }}</button>
      </div>
    </div>
    <div class="empty-state" v-else>{{ tr('traces.viewer.empty') }}</div>
  </section>
`;
