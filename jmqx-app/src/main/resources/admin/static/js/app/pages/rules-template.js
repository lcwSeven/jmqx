export const rulesPageTemplate = `
  <section v-if="activeMenu==='rules'" class="panel">
    <div class="panel-header">
      <div>
        <h2 class="panel-title">{{ tr('rules.title') }}</h2>
        <p class="panel-desc">{{ tr('rules.subtitle') }}</p>
      </div>
      <div class="panel-actions">
        <el-button @click="loadV2Rules">{{ tr('common.refresh') }}</el-button>
        <el-button type="primary" @click="openCreateV2RuleDialog">{{ tr('rules.action.create') }}</el-button>
      </div>
    </div>

    <el-table :data="v2Rules" style="width: 100%" empty-text="-">
      <el-table-column prop="id" :label="tr('rules.field.id')" min-width="140"/>
      <el-table-column prop="sql" :label="tr('rules.field.sql')" min-width="260" show-overflow-tooltip/>
      <el-table-column :label="tr('rules.field.enabled')" width="100">
        <template #default="{ row }">
          <el-tag :type="row.enabled ? 'success' : 'info'">
            {{ row.enabled ? tr('status.enabled') : tr('status.disabled') }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="tr('rules.field.metrics')" min-width="180">
        <template #default="{ row }">
          <span>eval: {{ row.metrics?.evaluated || 0 }} / match: {{ row.metrics?.matched || 0 }} / fail: {{ row.metrics?.failed || 0 }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tr('rules.field.sinks')" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">
          <span>{{ formatRuleSinks(row.sinks) }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="tr('common.actions')" width="110" fixed="right">
        <template #default="{ row }">
          <el-button type="danger" size="small" plain @click="removeV2Rule(row.id)">{{ tr('common.delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      v-model="v2RuleDialog"
      :title="tr('rules.dialog.title')"
      width="620px"
      append-to-body
      destroy-on-close
    >
      <div class="form-stack">
        <label class="field">
          <span class="field-label">{{ tr('rules.field.id') }}</span>
          <el-input v-model="v2RuleForm.id" placeholder="high_temp_alert"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('rules.field.sql') }}</span>
          <el-input v-model="v2RuleForm.sql" type="textarea" :rows="3"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('rules.field.enabled') }}</span>
          <el-switch v-model="v2RuleForm.enabled"/>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('rules.field.sinkType') }}</span>
          <el-select v-model="v2RuleForm.sinkType">
            <el-option value="republish" label="republish"/>
            <el-option value="webhook" label="webhook"/>
            <el-option value="kafka" label="kafka"/>
            <el-option value="jdbc" label="jdbc"/>
            <el-option value="log" label="log"/>
          </el-select>
        </label>
        <label class="field">
          <span class="field-label">{{ tr('rules.field.sinkId') }}</span>
          <el-input v-model="v2RuleForm.sinkId"/>
        </label>

        <template v-if="v2RuleForm.sinkType==='republish'">
          <label class="field">
            <span class="field-label">{{ tr('rules.field.targetTopic') }}</span>
            <el-input v-model="v2RuleForm.topic"/>
          </label>
          <label class="field">
            <span class="field-label">QoS</span>
            <el-input-number v-model="v2RuleForm.qos" :min="0" :max="2"/>
          </label>
          <label class="field">
            <span class="field-label">Retain</span>
            <el-switch v-model="v2RuleForm.retain"/>
          </label>
        </template>

        <template v-if="v2RuleForm.sinkType==='webhook'">
          <label class="field">
            <span class="field-label">URL</span>
            <el-input v-model="v2RuleForm.url"/>
          </label>
          <label class="field">
            <span class="field-label">{{ tr('rules.field.timeoutMs') }}</span>
            <el-input-number v-model="v2RuleForm.timeoutMs" :min="200" :max="60000"/>
          </label>
        </template>

        <template v-if="v2RuleForm.sinkType==='kafka'">
          <label class="field">
            <span class="field-label">Bootstrap Servers</span>
            <el-input v-model="v2RuleForm.bootstrapServers"/>
          </label>
          <label class="field">
            <span class="field-label">{{ tr('rules.field.targetTopic') }}</span>
            <el-input v-model="v2RuleForm.topic"/>
          </label>
          <label class="field">
            <span class="field-label">Key Field</span>
            <el-input v-model="v2RuleForm.keyField"/>
          </label>
        </template>

        <template v-if="v2RuleForm.sinkType==='jdbc'">
          <label class="field">
            <span class="field-label">JDBC URL</span>
            <el-input v-model="v2RuleForm.jdbcUrl"/>
          </label>
          <label class="field">
            <span class="field-label">{{ tr('common.username') }}</span>
            <el-input v-model="v2RuleForm.username"/>
          </label>
          <label class="field">
            <span class="field-label">{{ tr('common.password') }}</span>
            <el-input v-model="v2RuleForm.password" type="password" show-password/>
          </label>
          <label class="field">
            <span class="field-label">Insert SQL</span>
            <el-input v-model="v2RuleForm.insertSql"/>
          </label>
          <label class="field">
            <span class="field-label">Param Fields</span>
            <el-input v-model="v2RuleForm.paramFieldsText" placeholder="clientid, temp, _json"/>
          </label>
          <label class="field">
            <span class="field-label">Max Pool Size</span>
            <el-input-number v-model="v2RuleForm.maxPoolSize" :min="1" :max="32"/>
          </label>
        </template>
      </div>
      <template #footer>
        <div class="dialog-actions">
          <el-button @click="closeV2RuleDialog">{{ tr('common.cancel') }}</el-button>
          <el-button type="primary" @click="submitV2Rule">{{ tr('common.save') }}</el-button>
        </div>
      </template>
    </el-dialog>
  </section>
`;
