export const auditPageTemplate = `
  <section class="panel" v-if="activeMenu==='audit'">
    <div class="section-head">
      <div>
        <h2 class="title">{{ tr('audit.title') }}</h2>
        <div class="section-subtitle">{{ auditSummaryText }}</div>
      </div>
      <div class="section-head-actions">
        <select v-model="auditFilter" class="audit-select">
          <option v-for="action in auditActions" :key="action" :value="action">
            {{ action === 'all' ? tr('audit.filter.all') : action }}
          </option>
        </select>
        <button class="btn secondary" @click="loadAuditLogs">{{ tr('audit.action.refresh') }}</button>
      </div>
    </div>
    <div class="audit-list" v-if="filteredAuditLogs && filteredAuditLogs.length">
      <article class="audit-card" v-for="entry in filteredAuditLogs" :key="entry.id">
        <div class="audit-card-head">
          <div>
            <div class="audit-action mono-text">{{ entry.action }}</div>
            <div class="audit-meta">{{ entry.source }} · {{ formatDateTime(entry.timestamp) }}</div>
          </div>
          <div class="audit-card-actions">
            <span class="status-badge is-up">{{ entry.clusterId }}</span>
            <button class="btn secondary audit-btn" @click="toggleAudit(entry.id)">
              {{ isAuditExpanded(entry.id) ? tr('audit.action.collapse') : tr('audit.action.expand') }}
            </button>
            <button class="btn secondary audit-btn" @click="copyAudit(entry)">{{ tr('audit.action.copy') }}</button>
          </div>
        </div>
        <div class="audit-grid" v-if="isAuditExpanded(entry.id)">
          <div>
            <div class="audit-label">{{ tr('audit.label.before') }}</div>
            <pre class="audit-json">{{ formatJsonPreview(entry.beforeJson) }}</pre>
          </div>
          <div>
            <div class="audit-label">{{ tr('audit.label.after') }}</div>
            <pre class="audit-json">{{ formatJsonPreview(entry.afterJson) }}</pre>
          </div>
        </div>
      </article>
    </div>
    <div class="empty-state" v-else>{{ tr('audit.empty') }}</div>
  </section>
`;
