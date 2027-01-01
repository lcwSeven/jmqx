export const overviewPageTemplate = `
  <section class="overview-page" v-if="activeMenu==='overview'">
    <div class="kpi-grid-4">
      <article class="kpi-card">
        <div class="kpi-card-top">
          <span class="kpi-label">{{ tr('overview.kpi.connections') }}</span>
          <span class="kpi-icon kpi-icon-emerald" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="5" r="2.5"/><circle cx="5" cy="18" r="2.5"/><circle cx="19" cy="18" r="2.5"/><path d="M10.8 7.2 6.2 15.8M13.2 7.2l4.6 8.6M7.5 18h9"/></svg>
          </span>
        </div>
        <div class="kpi-value">{{ formatNumber(overview.totalConnections || v2Status.activeConnections || 0) }}</div>
        <div class="kpi-meta">
          <span>{{ tr('overview.kpi.sessions') }}: <strong>{{ formatNumber(v2Status.activeSessions || 0) }}</strong></span>
          <span class="kpi-meta-sep">·</span>
          <span>{{ tr('overview.uptime') }}: <strong>{{ formatUptime(v2Status.uptimeMs) }}</strong></span>
        </div>
      </article>

      <article class="kpi-card kpi-card-click" @click="setMenu('subscriptions')">
        <div class="kpi-card-top">
          <span class="kpi-label">{{ tr('overview.kpi.subscriptions') }}</span>
          <span class="kpi-icon kpi-icon-blue" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 6h16M4 12h10M4 18h7"/><circle cx="17.5" cy="15.5" r="3.5"/><path d="m20 18 2 2"/></svg>
          </span>
        </div>
        <div class="kpi-value">{{ formatNumber(v2Status.activeSubscriptions || 0) }}</div>
        <div class="kpi-meta">
          <span>{{ tr('overview.kpi.retained') }}: <strong>{{ formatNumber(v2Status.retainedCount || 0) }}</strong></span>
        </div>
      </article>

      <article class="kpi-card">
        <div class="kpi-card-top">
          <span class="kpi-label">{{ tr('overview.kpi.trafficRate') }}</span>
          <span class="kpi-icon kpi-icon-amber" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M3 12h4l3-7 4 14 3-7h4"/></svg>
          </span>
        </div>
        <div class="kpi-value kpi-value-pair">
          <span class="is-in">{{ formatRate(overviewLatestRates.inboundBps) }}</span>
          <span class="kpi-slash">/</span>
          <span class="is-out">{{ formatRate(overviewLatestRates.outboundBps) }}</span>
        </div>
        <div class="kpi-meta">
          <span>{{ tr('overview.kpi.trafficTotal') }}: <strong>{{ formatBytes(overview.totalInboundBytes || v2Status.inboundBytes || 0) }}</strong> / <strong>{{ formatBytes(overview.totalOutboundBytes || v2Status.outboundBytes || 0) }}</strong></span>
        </div>
      </article>

      <article class="kpi-card kpi-card-click" @click="setMenu('rules')">
        <div class="kpi-card-top">
          <span class="kpi-label">{{ tr('overview.kpi.rulesSecurity') }}</span>
          <span class="kpi-icon kpi-icon-violet" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2 4 5v6c0 5 3.4 9.7 8 11 4.6-1.3 8-6 8-11V5l-8-3Z"/><path d="m9 12 2 2 4-4"/></svg>
          </span>
        </div>
        <div class="kpi-value">{{ formatNumber(v2Status.ruleCount || 0) }} <span class="kpi-unit">{{ tr('overview.kpi.activeRules') }}</span></div>
        <div class="kpi-meta">
          <span>{{ tr('overview.kpi.denies') }}: <strong>{{ formatNumber(overview.totalConnectAuthFailure || 0) }}</strong> / <strong>{{ formatNumber(overview.totalPublishAclDeny || 0) }}</strong></span>
        </div>
      </article>
    </div>

    <div class="charts-grid-2">
      <article class="panel chart-card">
        <div class="chart-card-head">
          <div>
            <h2 class="chart-title">{{ tr('overview.chart.connSubTitle') }}</h2>
            <div class="chart-legend">
              <span class="legend-item"><i class="legend-dot is-emerald"></i>{{ tr('overview.chart.connections') }} <strong>{{ formatNumber(overview.totalConnections || v2Status.activeConnections || 0) }}</strong></span>
              <span class="legend-item"><i class="legend-dot is-blue"></i>{{ tr('overview.chart.subscriptions') }} <strong>{{ formatNumber(v2Status.activeSubscriptions || 0) }}</strong></span>
            </div>
          </div>
          <span class="chart-peak">Peak: {{ formatNumber(overviewConnChartData.maxLabel) }}</span>
        </div>
        <div class="chart-body" v-if="overviewConnChartData.hasData">
          <svg class="trend-svg" viewBox="0 0 520 160" preserveAspectRatio="none" role="img" :aria-label="tr('overview.chart.connSubTitle')">
            <defs>
              <linearGradient id="jmqxGradEmerald" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="#00b173" stop-opacity="0.28"/>
                <stop offset="100%" stop-color="#00b173" stop-opacity="0.0"/>
              </linearGradient>
              <linearGradient id="jmqxGradBlue" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="#3b82f6" stop-opacity="0.22"/>
                <stop offset="100%" stop-color="#3b82f6" stop-opacity="0.0"/>
              </linearGradient>
            </defs>
            <line x1="12" y1="14" x2="508" y2="14" class="chart-grid-line"/>
            <line x1="12" y1="80" x2="508" y2="80" class="chart-grid-line"/>
            <line x1="12" y1="146" x2="508" y2="146" class="chart-grid-line"/>
            <polygon v-if="overviewConnChartData.areaB" :points="overviewConnChartData.areaB" fill="url(#jmqxGradBlue)"/>
            <polyline :points="overviewConnChartData.lineB" fill="none" stroke="#3b82f6" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>
            <polygon v-if="overviewConnChartData.areaA" :points="overviewConnChartData.areaA" fill="url(#jmqxGradEmerald)"/>
            <polyline :points="overviewConnChartData.lineA" fill="none" stroke="#00b173" stroke-width="2.4" stroke-linejoin="round" stroke-linecap="round"/>
            <circle v-for="(d, i) in overviewConnChartData.dotsB" :key="'cb'+i" :cx="d.x" :cy="d.y" r="3.2" fill="#3b82f6"/>
            <circle v-for="(d, i) in overviewConnChartData.dotsA" :key="'ca'+i" :cx="d.x" :cy="d.y" r="3.5" fill="#00b173"/>
          </svg>
          <div class="chart-axis-labels">
            <span>{{ overviewConnChartData.firstLabel }}</span>
            <span>{{ overviewConnChartData.lastLabel }}</span>
          </div>
        </div>
        <div class="chart-empty" v-else>{{ tr('overview.chart.waiting') }}</div>
      </article>

      <article class="panel chart-card">
        <div class="chart-card-head">
          <div>
            <h2 class="chart-title">{{ tr('overview.chart.trafficTitle') }}</h2>
            <div class="chart-legend">
              <span class="legend-item"><i class="legend-dot is-emerald"></i>{{ tr('overview.chart.inbound') }} <strong>{{ formatRate(overviewLatestRates.inboundBps) }}</strong></span>
              <span class="legend-item"><i class="legend-dot is-amber"></i>{{ tr('overview.chart.outbound') }} <strong>{{ formatRate(overviewLatestRates.outboundBps) }}</strong></span>
            </div>
          </div>
          <span class="chart-peak">Peak: {{ formatRate(overviewTrafficChartData.maxLabel) }}</span>
        </div>
        <div class="chart-body" v-if="overviewTrafficChartData.hasData">
          <svg class="trend-svg" viewBox="0 0 520 160" preserveAspectRatio="none" role="img" :aria-label="tr('overview.chart.trafficTitle')">
            <defs>
              <linearGradient id="jmqxGradAmber" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="#f59e0b" stop-opacity="0.22"/>
                <stop offset="100%" stop-color="#f59e0b" stop-opacity="0.0"/>
              </linearGradient>
            </defs>
            <line x1="12" y1="14" x2="508" y2="14" class="chart-grid-line"/>
            <line x1="12" y1="80" x2="508" y2="80" class="chart-grid-line"/>
            <line x1="12" y1="146" x2="508" y2="146" class="chart-grid-line"/>
            <polygon v-if="overviewTrafficChartData.areaB" :points="overviewTrafficChartData.areaB" fill="url(#jmqxGradAmber)"/>
            <polyline :points="overviewTrafficChartData.lineB" fill="none" stroke="#f59e0b" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>
            <polygon v-if="overviewTrafficChartData.areaA" :points="overviewTrafficChartData.areaA" fill="url(#jmqxGradEmerald)"/>
            <polyline :points="overviewTrafficChartData.lineA" fill="none" stroke="#00b173" stroke-width="2.4" stroke-linejoin="round" stroke-linecap="round"/>
            <circle v-for="(d, i) in overviewTrafficChartData.dotsB" :key="'tb'+i" :cx="d.x" :cy="d.y" r="3.2" fill="#f59e0b"/>
            <circle v-for="(d, i) in overviewTrafficChartData.dotsA" :key="'ta'+i" :cx="d.x" :cy="d.y" r="3.5" fill="#00b173"/>
          </svg>
          <div class="chart-axis-labels">
            <span>{{ overviewTrafficChartData.firstLabel }}</span>
            <span>{{ overviewTrafficChartData.lastLabel }}</span>
          </div>
        </div>
        <div class="chart-empty" v-else>{{ tr('overview.chart.waiting') }}</div>
      </article>
    </div>

    <section class="panel overview-matrix-panel">
      <div class="section-head">
        <div>
          <h2 class="title">{{ tr('overview.section.matrix') }}</h2>
          <div class="section-subtitle">{{ tr('overview.subtitle') }}</div>
        </div>
        <div class="section-head-actions">
          <button class="btn secondary" @click="setMenu('ops')">{{ tr('overview.openOps') }}</button>
          <button class="btn" @click="refreshOverview">{{ tr('overview.refresh') }}</button>
        </div>
      </div>
      <div class="table-scroll" tabindex="0" role="region" :aria-label="tr('overview.section.matrix')">
        <table class="data-table overview-table">
          <thead>
          <tr>
            <th>{{ tr('overview.table.nodeId') }}</th>
            <th>{{ tr('overview.table.role') }}</th>
            <th>{{ tr('overview.table.nodeIp') }}</th>
            <th>{{ tr('overview.table.connections') }}</th>
            <th>{{ tr('overview.table.inbound') }}</th>
            <th>{{ tr('overview.table.outbound') }}</th>
            <th>{{ tr('overview.table.auth') }}</th>
            <th>{{ tr('overview.table.acl') }}</th>
            <th>{{ tr('overview.table.maxLatency') }}</th>
            <th>{{ tr('overview.table.lastReportTime') }}</th>
          </tr>
          </thead>
          <tbody>
          <tr v-for="node in overview.nodes" :key="node.nodeId">
            <td>
              <div class="overview-node-cell">
                <strong class="mono-text">{{ node.nodeId }}</strong>
                <span class="status-badge" :class="nodeHealthClass(node)">{{ nodeHealthLabel(node) }}</span>
              </div>
            </td>
            <td><span class="status-badge" :class="nodeRoleClass(node.role)">{{ node.role || '-' }}</span></td>
            <td class="mono-text">{{ node.nodeIp }}</td>
            <td>{{ formatNumber(node.connectedClients) }}</td>
            <td>{{ formatBytes(node.inboundBytes) }}</td>
            <td>{{ formatBytes(node.outboundBytes) }}</td>
            <td>{{ formatNumber(node.connectAuthFailure) }} / {{ formatNumber(node.connectAuthError) }}</td>
            <td>{{ formatNumber(node.publishAclDeny) }} / {{ formatNumber(node.publishAclError) }}</td>
            <td>{{ formatLatencyMs(node.connectAuthMaxMs) }} / {{ formatLatencyMs(node.publishAclMaxMs) }}</td>
            <td class="muted-cell">{{ formatDateTime(node.lastReportTime) }}</td>
          </tr>
          <tr v-if="!overview.nodes || !overview.nodes.length">
            <td colspan="10" class="empty-cell">{{ tr('overview.section.empty') }}</td>
          </tr>
          </tbody>
        </table>
      </div>
    </section>
  </section>
`;
