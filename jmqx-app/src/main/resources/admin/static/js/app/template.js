import { overviewPageTemplate } from "./pages/overview-template.js";
import { clientsPageTemplate } from "./pages/clients-template.js";
import { subscriptionsPageTemplate } from "./pages/subscriptions-template.js";
import { retainedPageTemplate } from "./pages/retained-template.js";
import { blacklistPageTemplate } from "./pages/blacklist-template.js";
import { securityPageTemplate } from "./pages/security-template.js";
import { builtInUsersPageTemplate } from "./pages/built-in-users-template.js";
import { bridgePageTemplate } from "./pages/bridge-template.js";
import { rulesPageTemplate } from "./pages/rules-template.js";
import { websocketPageTemplate } from "./pages/websocket-template.js";
import { tracesPageTemplate } from "./pages/traces-template.js";
import { opsPageTemplate } from "./pages/ops-template.js";
import { auditPageTemplate } from "./pages/audit-template.js";

export const adminTemplate = `
      <div v-if="adminAuthRequired && !adminAuthenticated" class="admin-login-shell">
        <div class="login-split">
          <aside class="login-showcase">
            <div class="login-showcase-glow"></div>
            <div class="login-showcase-content">
              <div class="login-brand-row">
                <img class="login-showcase-logo" src="/admin/image/logo.png" alt="JMQX logo"/>
                <span class="brand-version-pill">v1.0</span>
              </div>
              <div class="login-showcase-badge">{{ tr('login.showcase.badge') }}</div>
              <h1 class="login-showcase-title">{{ tr('login.showcase.title') }}</h1>
              <p class="login-showcase-desc">{{ tr('login.showcase.desc') }}</p>
              <ul class="login-feature-list">
                <li>
                  <span class="login-feature-icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 12h4l3-7 4 14 3-7h4"/></svg>
                  </span>
                  <span>{{ tr('login.showcase.f1') }}</span>
                </li>
                <li>
                  <span class="login-feature-icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2 4 5v6c0 5 3.4 9.7 8 11 4.6-1.3 8-6 8-11V5l-8-3Z"/><path d="m9 12 2 2 4-4"/></svg>
                  </span>
                  <span>{{ tr('login.showcase.f2') }}</span>
                </li>
                <li>
                  <span class="login-feature-icon" aria-hidden="true">
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="4 17 10 11 4 5"/><line x1="12" y1="19" x2="20" y2="19"/></svg>
                  </span>
                  <span>{{ tr('login.showcase.f3') }}</span>
                </li>
              </ul>
            </div>
          </aside>

          <section class="login-form-panel">
            <div class="login-actions">
              <button
                type="button"
                class="icon-pill-btn"
                @click="toggleTheme"
                :title="theme === 'dark' ? tr('toolbar.themeLight') : tr('toolbar.themeDark')"
                :aria-label="theme === 'dark' ? tr('toolbar.themeLight') : tr('toolbar.themeDark')"
              >
                <svg v-if="theme === 'dark'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41"/></svg>
                <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>
              </button>
              <el-select :model-value="locale" size="small" class="locale-switch" @change="switchLocale">
                <el-option
                  v-for="localeOption in availableLocales"
                  :key="localeOption.value"
                  :value="localeOption.value"
                  :label="tr(localeOption.labelKey)"
                ></el-option>
              </el-select>
            </div>
            <div class="login-form-inner">
              <div class="eyebrow">{{ tr('app.brand.console') }}</div>
              <h2 class="hero-title">{{ tr('login.title') }}</h2>
              <p class="hero-desc">{{ tr('login.description') }}</p>
              <div v-if="error" class="error login-alert">{{ error }}</div>
              <div class="form-stack">
                <label class="field">
                  <span class="field-label">{{ tr('login.username') }}</span>
                  <el-input v-model="adminLoginForm.username" size="large" :placeholder="tr('login.username')" @keyup.enter="loginAdminPanel"/>
                </label>
                <label class="field">
                  <span class="field-label">{{ tr('login.password') }}</span>
                  <el-input v-model="adminLoginForm.password" size="large" type="password" show-password :placeholder="tr('login.password.placeholder')" @keyup.enter="loginAdminPanel"/>
                </label>
              </div>
              <el-button type="primary" size="large" class="login-submit-btn" @click="loginAdminPanel">{{ tr('login.submit') }}</el-button>
            </div>
          </section>
        </div>
      </div>

      <div v-else class="layout" :class="{ 'layout-collapsed': sidebarCollapsed }">
        <aside class="sidebar">
          <div class="sidebar-brand" @click="setMenu('overview')">
            <img class="sidebar-logo-img" src="/admin/image/logo.png" alt="JMQX"/>
            <div v-if="!sidebarCollapsed" class="sidebar-brand-text">
              <div class="sidebar-brand-title">JMQX <span class="brand-version-pill">v1.0</span></div>
              <div class="sidebar-brand-sub">{{ tr('app.brand.subtitle') }}</div>
            </div>
          </div>

          <nav class="sidebar-nav" :aria-label="tr('app.brand.console')">
            <div v-if="!sidebarCollapsed" class="menu-title">{{ tr('sidebar.section.monitoring') }}</div>
            <button class="menu-item" :class="{ active: activeMenu === 'overview' }" :title="tr('menu.overview')" @click="setMenu('overview')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.overview') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'clients' }" :title="tr('menu.clients')" @click="setMenu('clients')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="5" r="2.5"/><circle cx="5" cy="18" r="2.5"/><circle cx="19" cy="18" r="2.5"/><path d="M10.8 7.2 6.2 15.8M13.2 7.2l4.6 8.6M7.5 18h9"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.clients') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'subscriptions' }" :title="tr('menu.subscriptions')" @click="setMenu('subscriptions')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 6h16M4 12h10M4 18h7"/><circle cx="17.5" cy="15.5" r="3.5"/><path d="m20 18 2 2"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.subscriptions') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'retained' }" :title="tr('menu.retained')" @click="setMenu('retained')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 7h16v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7Z"/><path d="M9 11h6"/><path d="M3 3h18v4H3z"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.retained') }}</span>
            </button>

            <div v-if="!sidebarCollapsed" class="menu-title">{{ tr('sidebar.section.access') }}</div>
            <div v-else class="menu-divider"></div>
            <button class="menu-item" :class="{ active: activeMenu === 'auth' || activeMenu === 'built-in-users' }" :title="tr('menu.auth')" @click="setMenu('auth')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="11" width="18" height="10" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.auth') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'acl' }" :title="tr('menu.acl')" @click="setMenu('acl')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2 4 5v6c0 5 3.4 9.7 8 11 4.6-1.3 8-6 8-11V5l-8-3Z"/><path d="m9 12 2 2 4-4"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.acl') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'blacklist' }" :title="tr('menu.blacklist')" @click="setMenu('blacklist')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="m5.6 5.6 12.8 12.8"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.blacklist') }}</span>
            </button>

            <div v-if="!sidebarCollapsed" class="menu-title">{{ tr('sidebar.section.integration') }}</div>
            <div v-else class="menu-divider"></div>
            <button class="menu-item" :class="{ active: activeMenu === 'rules' }" :title="tr('menu.rules')" @click="setMenu('rules')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M13 2 3 14h8l-1 8 10-12h-8l1-8z"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.rules') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'bridge' }" :title="tr('menu.bridge')" @click="setMenu('bridge')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M4 16v-4a4 4 0 0 1 4-4h8a4 4 0 0 1 4 4v4"/><path d="M2 16h20"/><path d="M9 12h6"/><circle cx="6" cy="8" r="2"/><circle cx="18" cy="8" r="2"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.bridge') }}</span>
            </button>

            <div v-if="!sidebarCollapsed" class="menu-title">{{ tr('sidebar.section.diagnostics') }}</div>
            <div v-else class="menu-divider"></div>
            <button class="menu-item" :class="{ active: activeMenu === 'websocket' }" :title="tr('menu.websocket')" @click="setMenu('websocket')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><polyline points="4 17 10 11 4 5"/><line x1="12" y1="19" x2="20" y2="19"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.websocket') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'traces' }" :title="tr('menu.traces')" @click="setMenu('traces')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/><path d="M8 11h2l1.2-2.5L12.8 13 14 11h1"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.traces') }}</span>
            </button>

            <div v-if="!sidebarCollapsed" class="menu-title">{{ tr('sidebar.section.system') }}</div>
            <div v-else class="menu-divider"></div>
            <button class="menu-item" :class="{ active: activeMenu === 'ops' }" :title="tr('menu.ops')" @click="setMenu('ops')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="6" rx="1.5"/><rect x="3" y="14" width="18" height="6" rx="1.5"/><circle cx="7" cy="7" r="1"/><circle cx="7" cy="17" r="1"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.ops') }}</span>
            </button>
            <button class="menu-item" :class="{ active: activeMenu === 'audit' }" :title="tr('menu.audit')" @click="setMenu('audit')">
              <span class="menu-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/><line x1="8" y1="13" x2="16" y2="13"/><line x1="8" y1="17" x2="14" y2="17"/></svg></span>
              <span v-if="!sidebarCollapsed" class="menu-label">{{ tr('menu.audit') }}</span>
            </button>
          </nav>

          <div class="sidebar-footer">
            <button
              class="sidebar-toggle"
              type="button"
              @click="toggleSidebar"
              :title="sidebarCollapsed ? tr('sidebar.expand') : tr('sidebar.collapse')"
              :aria-label="sidebarCollapsed ? tr('sidebar.expand') : tr('sidebar.collapse')"
            >
              <svg v-if="sidebarCollapsed" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="9 18 15 12 9 6"/></svg>
              <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="15 18 9 12 15 6"/></svg>
              <span v-if="!sidebarCollapsed">{{ tr('sidebar.collapse') }}</span>
            </button>
          </div>
        </aside>

        <div class="main-wrapper">
          <header class="topbar">
            <div class="topbar-left">
              <div class="breadcrumb">
                <span class="breadcrumb-group">{{ activeMenuGroupLabel }}</span>
                <span class="breadcrumb-sep">/</span>
                <h1 class="breadcrumb-current">{{ activeMenuLabel }}</h1>
              </div>
              <span class="stream-pill" :title="tr('toolbar.streamStatus')">
                <span class="stream-dot" :class="mqttStatusDotClass"></span>
                <span>{{ mqttStatusLabel }}</span>
              </span>
            </div>

            <div class="topbar-right">
              <el-select
                class="topbar-cluster-select"
                size="small"
                :model-value="currentClusterId"
                :placeholder="tr('cluster.select.placeholder')"
                @change="switchCluster"
              >
                <el-option
                  v-for="cluster in clusters"
                  :key="cluster.clusterId"
                  :label="cluster.displayName ? cluster.displayName + ' (' + cluster.clusterId + ')' : cluster.clusterId"
                  :value="cluster.clusterId"
                />
              </el-select>

              <button
                type="button"
                class="icon-pill-btn"
                @click="toggleTheme"
                :title="theme === 'dark' ? tr('toolbar.themeLight') : tr('toolbar.themeDark')"
                :aria-label="theme === 'dark' ? tr('toolbar.themeLight') : tr('toolbar.themeDark')"
              >
                <svg v-if="theme === 'dark'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41"/></svg>
                <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>
              </button>

              <el-dropdown trigger="click" @command="handleLocaleCommand">
                <button type="button" class="icon-pill-btn" :title="tr('toolbar.language')" :aria-label="tr('toolbar.language')">
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M3.6 9h16.8M3.6 15h16.8M12 3a14.5 14.5 0 0 0 0 18M12 3a14.5 14.5 0 0 1 0 18"/></svg>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-for="localeOption in availableLocales"
                      :key="localeOption.value"
                      :command="localeOption.value"
                    >
                      {{ tr(localeOption.labelKey) }}
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>

              <el-dropdown trigger="click" @command="handleAdminMenuCommand">
                <button type="button" class="account-pill">
                  <span class="account-avatar">{{ adminAvatarInitial }}</span>
                  <span class="account-meta">
                    <span class="account-name">{{ adminSession.username || 'admin' }}</span>
                    <span class="account-role">{{ adminRoleLabel }}</span>
                  </span>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="change-password">{{ tr('account.changePassword') }}</el-dropdown-item>
                    <el-dropdown-item command="logout" divided>{{ tr('account.signOut') }}</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </header>

          <main class="content">
            <p class="page-lead" v-if="activeMenuDescription">{{ activeMenuDescription }}</p>

            <div v-if="message" class="success alert-dismissible">
              <span>{{ message }}</span>
              <button type="button" class="alert-close" @click="message = ''" aria-label="Close">×</button>
            </div>
            <div v-if="error" class="error alert-dismissible">
              <span>{{ error }}</span>
              <button type="button" class="alert-close" @click="error = ''" aria-label="Close">×</button>
            </div>

            <el-dialog
              v-model="adminDialogs.password"
              :title="tr('dialog.password.title')"
              width="460px"
              append-to-body
              destroy-on-close
            >
              <div class="form-stack">
                <label class="field">
                  <span class="field-label">{{ tr('dialog.password.current') }}</span>
                  <el-input v-model="adminPasswordForm.currentPassword" type="password" show-password :placeholder="tr('dialog.password.current.placeholder')"/>
                </label>
                <label class="field">
                  <span class="field-label">{{ tr('dialog.password.new') }}</span>
                  <el-input v-model="adminPasswordForm.newPassword" type="password" show-password :placeholder="tr('dialog.password.new.placeholder')"/>
                </label>
                <label class="field">
                  <span class="field-label">{{ tr('dialog.password.confirm') }}</span>
                  <el-input v-model="adminPasswordForm.confirmPassword" type="password" show-password :placeholder="tr('dialog.password.confirm.placeholder')"/>
                </label>
              </div>
              <template #footer>
                <div class="dialog-actions">
                  <el-button @click="closeAdminPasswordDialog">{{ tr('common.cancel') }}</el-button>
                  <el-button type="primary" @click="submitAdminPasswordChange">{{ tr('dialog.password.save') }}</el-button>
                </div>
              </template>
            </el-dialog>

            ${overviewPageTemplate}
            ${clientsPageTemplate}
            ${subscriptionsPageTemplate}
            ${retainedPageTemplate}
            ${blacklistPageTemplate}
            ${securityPageTemplate}
            ${builtInUsersPageTemplate}
            ${bridgePageTemplate}
            ${rulesPageTemplate}
            ${websocketPageTemplate}
            ${tracesPageTemplate}
            ${opsPageTemplate}
            ${auditPageTemplate}
          </main>
        </div>
      </div>
    `;
