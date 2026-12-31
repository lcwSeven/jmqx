export const opsPageTemplate = `
  <section v-if="activeMenu==='ops'" class="ops-page">
    <div class="panel">
      <div class="panel-header">
        <div>
          <h2 class="panel-title">{{ tr('ops.status.title') }}</h2>
          <p class="panel-desc">{{ tr('ops.status.subtitle') }}</p>
        </div>
        <div class="panel-actions">
          <el-button @click="loadV2Ops">{{ tr('common.refresh') }}</el-button>
        </div>
      </div>
      <div class="metrics-grid">
        <div class="metric-card">
          <div class="metric-label">Node ID / Role</div>
          <div class="metric-value">{{ v2Status.nodeId || '-' }} / {{ v2Status.nodeRole || '-' }}</div>
        </div>
        <div class="metric-card">
          <div class="metric-label">Java</div>
          <div class="metric-value">{{ v2Status.javaVersion || '-' }}</div>
        </div>
        <div class="metric-card">
          <div class="metric-label">{{ tr('ops.status.connections') }}</div>
          <div class="metric-value">{{ v2Status.activeConnections || 0 }} / {{ v2Status.activeSessions || 0 }}</div>
        </div>
        <div class="metric-card">
          <div class="metric-label">{{ tr('ops.status.heap') }}</div>
          <div class="metric-value">{{ formatBytesMB(v2Status.heapUsedBytes) }} / {{ formatBytesMB(v2Status.heapMaxBytes) }}</div>
        </div>
        <div class="metric-card">
          <div class="metric-label">{{ tr('ops.status.rules') }}</div>
          <div class="metric-value">{{ v2Status.ruleCount || 0 }}</div>
        </div>
        <div class="metric-card">
          <div class="metric-label">{{ tr('ops.status.draining') }}</div>
          <div class="metric-value">
            <el-tag :type="v2Status.draining ? 'warning' : 'success'">
              {{ v2Status.draining ? tr('ops.drain.active') : tr('ops.drain.normal') }}
            </el-tag>
          </div>
        </div>
      </div>
    </div>

    <div class="panel" style="margin-top: 16px;">
      <div class="panel-header">
        <div>
          <h2 class="panel-title">{{ tr('ops.drain.title') }}</h2>
          <p class="panel-desc">{{ tr('ops.drain.subtitle') }}</p>
        </div>
        <div class="panel-actions" style="display:flex;gap:8px;align-items:center;">
          <el-input-number v-model="v2DrainRate" :min="1" :max="10000"/>
          <el-button type="warning" :disabled="Boolean(v2DrainStatus.draining)" @click="startV2Drain">
            {{ tr('ops.drain.start') }}
          </el-button>
        </div>
      </div>
      <div style="display:flex;gap:24px;flex-wrap:wrap;">
        <span>{{ tr('ops.drain.state') }}: <b>{{ v2DrainStatus.draining ? tr('ops.drain.active') : tr('ops.drain.normal') }}</b></span>
        <span>{{ tr('ops.drain.initial') }}: <b>{{ v2DrainStatus.initialSessions || 0 }}</b></span>
        <span>{{ tr('ops.drain.remaining') }}: <b>{{ v2DrainStatus.remainingSessions || 0 }}</b></span>
        <span>{{ tr('ops.drain.rate') }}: <b>{{ v2DrainStatus.ratePerSecond || v2DrainRate }} conn/s</b></span>
      </div>
    </div>

    <div class="panel" style="margin-top: 16px;">
      <div class="panel-header">
        <div>
          <h2 class="panel-title">{{ tr('ops.members.title') }}</h2>
          <p class="panel-desc">{{ tr('ops.members.subtitle') }}</p>
        </div>
      </div>
      <el-table :data="v2ClusterMembers" style="width: 100%" empty-text="-">
        <el-table-column prop="nodeId" label="Node ID" min-width="140"/>
        <el-table-column prop="role" label="Role" width="110"/>
        <el-table-column prop="messageEndpoint" label="Message Endpoint" min-width="180"/>
        <el-table-column prop="rpcEndpoint" label="RPC Endpoint" min-width="180"/>
        <el-table-column label="Draining" width="100">
          <template #default="{ row }">
            <el-tag :type="row.draining ? 'warning' : 'success'">{{ row.draining ? 'YES' : 'NO' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="Last Heartbeat" min-width="170">
          <template #default="{ row }">{{ formatEpochTime(row.lastHeartbeatMs) }}</template>
        </el-table-column>
        <el-table-column label="Lease Expires" min-width="170">
          <template #default="{ row }">{{ formatEpochTime(row.leaseExpireAtMs) }}</template>
        </el-table-column>
      </el-table>
    </div>
  </section>
`;
