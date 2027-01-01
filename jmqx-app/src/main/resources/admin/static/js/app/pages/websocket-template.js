export const websocketPageTemplate = `
  <section class="ws-page" v-if="activeMenu==='websocket'">
    <div class="panel ws-conn-panel">
      <div class="section-head">
        <div class="ws-conn-head">
          <h2 class="title">{{ tr('websocket.connection.title') }}</h2>
          <span class="stream-pill">
            <span class="stream-dot" :class="wsTool.status === 'connected' ? 'is-online' : (wsTool.status === 'connecting' ? 'is-warn' : 'is-offline')"></span>
            {{ tr('websocket.status.' + (wsTool.status || 'disconnected')) }}
          </span>
        </div>
        <div class="section-head-actions">
          <el-button v-if="wsTool.status !== 'connected'" type="primary" :loading="wsTool.status === 'connecting'" @click="connectWsTool">
            {{ tr('websocket.connect') }}
          </el-button>
          <el-button v-else type="danger" plain @click="disconnectWsTool">
            {{ tr('websocket.disconnect') }}
          </el-button>
        </div>
      </div>

      <div class="ws-conn-grid">
        <label class="field">
          <span class="field-label">{{ tr('websocket.protocol') }}</span>
          <el-select v-model="wsTool.protocol" :disabled="wsTool.status === 'connected'">
            <el-option value="ws" label="ws://"/>
            <el-option value="wss" label="wss://"/>
          </el-select>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.host') }}</span>
          <el-input v-model="wsTool.host" :disabled="wsTool.status === 'connected'"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.port') }}</span>
          <el-input-number v-model="wsTool.port" :min="1" :max="65535" :disabled="wsTool.status === 'connected'" style="width:100%"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.path') }}</span>
          <el-input v-model="wsTool.path" :disabled="wsTool.status === 'connected'"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.clientId') }}</span>
          <div class="ws-clientid-row">
            <el-input v-model="wsTool.clientId" :disabled="wsTool.status === 'connected'"/>
            <el-button :disabled="wsTool.status === 'connected'" @click="regenerateWsClientId">{{ tr('websocket.randomClientId') }}</el-button>
          </div>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.version') }}</span>
          <el-select v-model="wsTool.protocolVersion" :disabled="wsTool.status === 'connected'">
            <el-option :value="5" label="MQTT 5.0"/>
            <el-option :value="4" label="MQTT 3.1.1"/>
          </el-select>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.username') }}</span>
          <el-input v-model="wsTool.username" :disabled="wsTool.status === 'connected'"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.password') }}</span>
          <el-input v-model="wsTool.password" type="password" show-password :disabled="wsTool.status === 'connected'"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('websocket.keepalive') }}</span>
          <el-input-number v-model="wsTool.keepalive" :min="5" :max="3600" :disabled="wsTool.status === 'connected'" style="width:100%"/>
        </label>
        <div class="field ws-switch-field">
          <span class="field-label">{{ tr('websocket.clean') }}</span>
          <el-switch v-model="wsTool.clean" :disabled="wsTool.status === 'connected'"/>
        </div>
      </div>
    </div>

    <div class="ws-workbench">
      <div class="ws-left-col">
        <div class="panel">
          <div class="section-head">
            <h2 class="title">{{ tr('websocket.sub.title') }}</h2>
          </div>
          <div class="ws-sub-row">
            <el-input v-model="wsTool.subTopic" :placeholder="tr('websocket.sub.topic')" @keyup.enter="subscribeWsToolTopic"/>
            <el-select v-model="wsTool.subQos">
              <el-option :value="0" label="QoS 0"/>
              <el-option :value="1" label="QoS 1"/>
              <el-option :value="2" label="QoS 2"/>
            </el-select>
            <el-button type="primary" :disabled="wsTool.status !== 'connected'" @click="subscribeWsToolTopic">
              {{ tr('websocket.sub.button') }}
            </el-button>
          </div>
          <div class="chips ws-sub-chips" v-if="wsTool.subscriptions.length">
            <el-tag
              v-for="sub in wsTool.subscriptions"
              :key="sub.topic"
              closable
              type="success"
              @close="unsubscribeWsToolTopic(sub.topic)"
            >
              <span class="mono-text">{{ sub.topic }}</span> · QoS {{ sub.qos }}
            </el-tag>
          </div>
          <div class="muted-cell ws-empty-inline" v-else>{{ tr('websocket.sub.empty') }}</div>
        </div>

        <div class="panel">
          <div class="section-head">
            <h2 class="title">{{ tr('websocket.pub.title') }}</h2>
            <el-button size="small" @click="formatWsToolPayload">{{ tr('websocket.pub.formatJson') }}</el-button>
          </div>
          <div class="ws-pub-grid">
            <label class="field">
              <span class="field-label">{{ tr('websocket.pub.topic') }}</span>
              <el-input v-model="wsTool.pubTopic" placeholder="testtopic/hello"/>
            </label>
            <label class="field ws-pub-qos-field">
              <span class="field-label">QoS</span>
              <el-select v-model="wsTool.pubQos">
                <el-option :value="0" label="QoS 0"/>
                <el-option :value="1" label="QoS 1"/>
                <el-option :value="2" label="QoS 2"/>
              </el-select>
            </label>
            <div class="field ws-switch-field" style="max-width: 84px">
              <span class="field-label">{{ tr('websocket.pub.retain') }}</span>
              <el-switch v-model="wsTool.pubRetain"/>
            </div>
          </div>
          <label class="field" style="margin-top: 12px">
            <span class="field-label">{{ tr('websocket.pub.payload') }}</span>
            <el-input v-model="wsTool.pubPayload" type="textarea" :rows="6" class="mono-textarea"/>
          </label>
          <div class="ws-pub-actions">
            <el-button type="primary" :disabled="wsTool.status !== 'connected'" @click="publishWsToolMessage">
              {{ tr('websocket.pub.send') }}
            </el-button>
          </div>
        </div>
      </div>

      <div class="panel ws-msg-panel">
        <div class="section-head">
          <div class="ws-conn-head">
            <h2 class="title">{{ tr('websocket.msg.title') }}</h2>
            <span class="chip">{{ filteredWsToolMessages.length }}</span>
          </div>
          <div class="section-head-actions">
            <el-radio-group v-model="wsTool.messageFilter" size="small">
              <el-radio-button value="all">{{ tr('websocket.msg.filterAll') }}</el-radio-button>
              <el-radio-button value="in">{{ tr('websocket.msg.filterIn') }}</el-radio-button>
              <el-radio-button value="out">{{ tr('websocket.msg.filterOut') }}</el-radio-button>
            </el-radio-group>
            <el-button size="small" @click="clearWsToolMessages">{{ tr('websocket.msg.clear') }}</el-button>
          </div>
        </div>
        <div class="ws-msg-stream" v-if="filteredWsToolMessages.length">
          <article class="ws-msg-card" :class="msg.direction === 'in' ? 'is-in' : 'is-out'" v-for="msg in filteredWsToolMessages" :key="msg.id">
            <div class="ws-msg-head">
              <div class="ws-msg-meta">
                <span class="status-badge" :class="msg.direction === 'in' ? 'is-up' : 'is-role-replicant'">
                  {{ msg.direction === 'in' ? tr('websocket.msg.in') : tr('websocket.msg.out') }}
                </span>
                <span class="topic-badge">{{ msg.topic }}</span>
                <el-tag size="small" type="info">QoS {{ msg.qos }}</el-tag>
                <el-tag v-if="msg.retain" size="small" type="warning">Retain</el-tag>
              </div>
              <div class="ws-msg-actions">
                <span class="muted-cell mono-text">{{ formatDateTime(msg.timestamp) }}</span>
                <el-button size="small" link @click="copyWsMessagePayload(msg)">{{ tr('audit.action.copy') }}</el-button>
              </div>
            </div>
            <pre class="ws-msg-payload mono-text">{{ msg.payload }}</pre>
          </article>
        </div>
        <div class="empty-state" v-else>{{ tr('websocket.msg.empty') }}</div>
      </div>
    </div>
  </section>
`;
