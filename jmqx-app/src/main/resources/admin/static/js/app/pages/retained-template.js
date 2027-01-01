export const retainedPageTemplate = `
  <section class="panel" v-if="activeMenu==='retained'">
    <div class="section-head">
      <div>
        <h2 class="title">{{ tr('retained.title') }}</h2>
        <div class="section-subtitle">{{ retainedSummaryText }}</div>
      </div>
      <div class="section-head-actions">
        <button class="btn secondary" @click="loadRetainedMessages">{{ tr('common.refresh') }}</button>
      </div>
    </div>
    <div class="toolbar">
      <input v-model="retainedSearch.topic" :placeholder="tr('retained.search.topic')" @keyup.enter="loadRetainedMessages"/>
      <button class="btn" @click="loadRetainedMessages">{{ tr('clients.search.submit') }}</button>
      <button class="btn secondary" @click="resetRetainedSearch">{{ tr('clients.search.reset') }}</button>
    </div>
    <div class="table-scroll" tabindex="0" role="region" :aria-label="tr('retained.title')">
      <table class="data-table">
        <thead>
        <tr>
          <th>{{ tr('retained.table.topic') }}</th>
          <th>{{ tr('retained.table.qos') }}</th>
          <th>{{ tr('retained.table.size') }}</th>
          <th>{{ tr('retained.table.payload') }}</th>
          <th>{{ tr('retained.table.expires') }}</th>
          <th>{{ tr('common.actions') }}</th>
        </tr>
        </thead>
        <tbody>
        <tr v-for="msg in retained.records" :key="msg.topic">
          <td><span class="topic-badge">{{ msg.topic }}</span></td>
          <td>
            <el-tag :type="msg.qos === 2 ? 'warning' : (msg.qos === 1 ? 'success' : 'info')" size="small">
              QoS {{ msg.qos }}
            </el-tag>
          </td>
          <td class="mono-text">{{ formatBytes(msg.payloadSize) }}</td>
          <td><div class="payload-preview mono-text">{{ msg.payloadText || '-' }}</div></td>
          <td class="muted-cell">{{ msg.expireAtMs > 0 ? formatDateTime(msg.expireAtMs) : tr('retained.table.neverExpires') }}</td>
          <td>
            <div class="table-actions">
              <el-button type="primary" link @click="openRetainedDetail(msg)">{{ tr('retained.action.view') }}</el-button>
              <el-button type="danger" link @click="deleteRetainedMessage(msg.topic)">{{ tr('retained.action.delete') }}</el-button>
            </div>
          </td>
        </tr>
        <tr v-if="!retained.records || !retained.records.length">
          <td colspan="6" class="empty-cell">{{ tr('retained.empty') }}</td>
        </tr>
        </tbody>
      </table>
    </div>
    <el-dialog
      v-model="retainedDetailDialog"
      :title="tr('retained.dialog.title')"
      width="640px"
      append-to-body
      destroy-on-close
    >
      <div v-if="selectedRetained" class="retained-detail-body">
        <div class="retained-detail-meta">
          <span class="topic-badge">{{ selectedRetained.topic }}</span>
          <el-tag size="small" :type="selectedRetained.qos === 2 ? 'warning' : (selectedRetained.qos === 1 ? 'success' : 'info')">QoS {{ selectedRetained.qos }}</el-tag>
          <span class="muted-cell mono-text">{{ formatBytes(selectedRetained.payloadSize) }}</span>
        </div>
        <div v-if="selectedRetained.isBinary" class="inline-note">{{ tr('retained.dialog.binaryHint') }}</div>
        <div v-if="selectedRetained.truncated" class="inline-note">{{ tr('retained.dialog.truncatedHint') }}</div>
        <pre class="audit-json retained-json">{{ formatRetainedPayload(selectedRetained) }}</pre>
      </div>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="copyRetainedPayload(selectedRetained)">{{ tr('retained.action.copy') }}</el-button>
          <el-button type="primary" @click="retainedDetailDialog = false">{{ tr('common.back') }}</el-button>
        </div>
      </template>
    </el-dialog>
  </section>
`;
