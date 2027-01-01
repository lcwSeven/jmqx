export const subscriptionsPageTemplate = `
  <section class="panel" v-if="activeMenu==='subscriptions'">
    <div class="section-head">
      <div>
        <h2 class="title">{{ tr('subscriptions.title') }}</h2>
        <div class="section-subtitle">{{ subscriptionsSummaryText }}</div>
      </div>
      <div class="section-head-actions">
        <button class="btn secondary" @click="loadSubscriptions">{{ tr('common.refresh') }}</button>
      </div>
    </div>
    <div class="toolbar">
      <input v-model="subscriptionSearch.clientId" :placeholder="tr('subscriptions.search.clientId')" @keyup.enter="loadSubscriptions"/>
      <input v-model="subscriptionSearch.topic" :placeholder="tr('subscriptions.search.topic')" @keyup.enter="loadSubscriptions"/>
      <button class="btn" @click="loadSubscriptions">{{ tr('clients.search.submit') }}</button>
      <button class="btn secondary" @click="resetSubscriptionSearch">{{ tr('clients.search.reset') }}</button>
    </div>
    <div class="table-scroll" tabindex="0" role="region" :aria-label="tr('subscriptions.title')">
      <table class="data-table">
        <thead>
        <tr>
          <th>{{ tr('subscriptions.table.clientId') }}</th>
          <th>{{ tr('subscriptions.table.username') }}</th>
          <th>{{ tr('subscriptions.table.topic') }}</th>
          <th>{{ tr('subscriptions.table.qos') }}</th>
          <th>{{ tr('subscriptions.table.group') }}</th>
          <th>{{ tr('subscriptions.table.node') }}</th>
          <th>{{ tr('subscriptions.table.protocol') }}</th>
        </tr>
        </thead>
        <tbody>
        <tr v-for="(sub, idx) in subscriptions.records" :key="sub.clientId + '|' + sub.topic + '|' + idx">
          <td>
            <button class="link-btn mono-text" type="button" @click="inspectSubscribedClient(sub.clientId)">{{ sub.clientId }}</button>
          </td>
          <td>{{ sub.username || '-' }}</td>
          <td><span class="topic-badge">{{ sub.topic }}</span></td>
          <td>
            <el-tag :type="sub.qos === 2 ? 'warning' : (sub.qos === 1 ? 'success' : 'info')" size="small">
              QoS {{ sub.qos }}
            </el-tag>
          </td>
          <td>
            <span v-if="sub.sharedGroup" class="status-badge is-role-core">$share/{{ sub.sharedGroup }}</span>
            <span v-else class="muted-cell">-</span>
          </td>
          <td class="mono-text">{{ sub.nodeId }}</td>
          <td><span class="status-badge is-idle">{{ sub.protocolVersion || 'MQTT_3_1_1' }}</span></td>
        </tr>
        <tr v-if="!subscriptions.records || !subscriptions.records.length">
          <td colspan="7" class="empty-cell">{{ tr('subscriptions.empty') }}</td>
        </tr>
        </tbody>
      </table>
    </div>
  </section>
`;
