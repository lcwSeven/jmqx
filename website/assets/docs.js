// JMQX Official Documentation Portal — Bilingual Modular 6-Group / 18-Page Engine

const UI_I18N = {
  "en-US": {
    skip: "Skip to main content",
    navHome: "Home",
    navDocs: "Docs",
    searchPlaceholder: (n) => `Search ${n} guides & config...`,
    searchAria: "Search documentation",
    mobileMenu: "Menu",
    sidebarAria: "Documentation navigation",
    tocAria: "On This Page",
    tocTitle: "On This Page",
    pagerAria: "Chapter navigation",
    resourcesTitle: "Resources & Repo",
    resReleases: "GitHub Releases (download) ↗",
    resRepo: "GitHub Repository ↗",
    resHelm: "Official Helm Chart ↗",
    resSpiDemo: "SPI Plugin Demo ↗",
    resOpenApi: "OpenAPI 3.0.3 Spec ↗",
    resK8s: "Kubernetes Manifests ↗",
    resMonitoring: "Prometheus & Grafana ↗",
    resCi: "GitHub Actions CI ↗",
    resArchDev: "Architecture Internals (Dev) ↗",
    copy: "Copy",
    copied: "Copied",
    copyAnnounce: "Code copied to clipboard",
    linkCopied: "Section link copied",
    copyLinkAria: (heading) => `Copy link to ${heading}`,
    copyFailed: "Copy failed",
    prev: "← Previous",
    next: "Next →",
    viewSource: "View source on GitHub ↗",
    feedbackLabel: "Questions or feedback on this guide?",
    feedbackLink: "Open an issue on GitHub ↗",
    searchEmpty: (q) => `No docs found matching "${q}"`,
    titleSuffix: "JMQX Docs",
    langNext: "中文"
  },
  "zh-CN": {
    skip: "跳转到文档正文",
    navHome: "首页",
    navDocs: "文档",
    searchPlaceholder: (n) => `搜索 ${n} 篇文档 / 配置...`,
    searchAria: "搜索文档",
    mobileMenu: "目录",
    sidebarAria: "文档目录",
    tocAria: "本页目录",
    tocTitle: "本页目录",
    pagerAria: "章节翻页",
    resourcesTitle: "仓库与资源",
    resReleases: "GitHub Releases（下载）↗",
    resRepo: "GitHub 仓库 ↗",
    resHelm: "官方 Helm Chart ↗",
    resSpiDemo: "SPI 插件示例工程 ↗",
    resOpenApi: "OpenAPI 3.0.3 规范 ↗",
    resK8s: "Kubernetes 清单 ↗",
    resMonitoring: "Prometheus & Grafana ↗",
    resCi: "GitHub Actions CI ↗",
    resArchDev: "架构设计文档（开发者向）↗",
    copy: "复制",
    copied: "已复制",
    copyAnnounce: "代码已复制",
    linkCopied: "章节链接已复制",
    copyLinkAria: (heading) => `复制「${heading}」链接`,
    copyFailed: "复制失败",
    prev: "← 上一篇",
    next: "下一篇 →",
    viewSource: "在 GitHub 查看对应文件 ↗",
    feedbackLabel: "对本篇文档有疑问或改进建议？",
    feedbackLink: "在 GitHub 提交反馈 ↗",
    searchEmpty: (q) => `未找到与 “${q}” 匹配的文档`,
    titleSuffix: "JMQX 官方文档",
    langNext: "EN"
  }
};

function normalizeLangParam(val) {
  if (!val) return null;
  const lower = val.toLowerCase();
  if (lower === "zh" || lower === "zh-cn") return "zh-CN";
  if (lower === "en" || lower === "en-us") return "en-US";
  return null;
}

let currentLang = "en-US";
try {
  const queryLang = normalizeLangParam(new URLSearchParams(window.location.search).get("lang"));
  if (queryLang) {
    currentLang = queryLang;
    localStorage.setItem("jmqx-site-lang", queryLang);
  } else {
    const saved = localStorage.getItem("jmqx-site-lang");
    if (saved === "zh-CN" || saved === "en-US") currentLang = saved;
  }
} catch {}

const chapterCache = new Map();

async function loadChaptersForLang(lang) {
  if (chapterCache.has(lang)) return chapterCache.get(lang);
  const base = lang === "zh-CN" ? "./docs" : "./docs/en";
  const [startMod, protocolMod, securityMod, rulesMod, opsMod, tuningMod] = await Promise.all([
    import(`${base}/chapters-start.js`),
    import(`${base}/chapters-protocol.js`),
    import(`${base}/chapters-security.js`),
    import(`${base}/chapters-rules.js`),
    import(`${base}/chapters-ops.js`),
    import(`${base}/chapters-tuning.js`)
  ]);
  const chapters = [
    ...startMod.START_CHAPTERS,
    ...protocolMod.PROTOCOL_CHAPTERS,
    ...securityMod.SECURITY_CHAPTERS,
    ...rulesMod.RULES_CHAPTERS,
    ...opsMod.OPS_CHAPTERS,
    ...tuningMod.TUNING_CHAPTERS
  ];
  chapterCache.set(lang, chapters);
  return chapters;
}

const sidebar = document.getElementById("docs-sidebar");
const articleRoot = document.getElementById("doc-article-root");
const sourceBar = document.getElementById("doc-source-bar");
const tocList = document.getElementById("doc-toc");
const pagerContainer = document.getElementById("doc-pager");
const tocAside = document.querySelector(".docs-toc");
const mobileCurrent = document.getElementById("docs-mobile-current");
const sidebarTrigger = document.getElementById("sidebar-trigger");
const sidebarBackdrop = document.getElementById("docs-sidebar-backdrop");
const searchInput = document.getElementById("doc-search-input");
const searchResults = document.getElementById("doc-search-results");
const langLabel = document.getElementById("lang-label");
const announcer = document.getElementById("live-announcer");

let allChapters = [];
let sidebarLinks = [];
let sectionToChapter = new Map();
let searchIndex = [];
let tocObserver = null;
let renderedChapterId = null;
let searchHighlightIndex = -1;
let currentSearchMatches = [];

function t() {
  return UI_I18N[currentLang] || UI_I18N["en-US"];
}

function announce(text) {
  if (!announcer) return;
  announcer.textContent = "";
  requestAnimationFrame(() => {
    announcer.textContent = text;
  });
}

// 1. Build Search Index & Section Anchor Lookup across ALL chapters
function rebuildIndex() {
  sectionToChapter = new Map();
  searchIndex = [];
  const tempDiv = document.createElement("div");

  allChapters.forEach((ch) => {
    sectionToChapter.set(ch.id, ch.id);
    tempDiv.innerHTML = ch.html;
    const rawFull = `${ch.title} ${ch.lead} ${tempDiv.textContent || ""}`.replace(/\s+/g, " ").trim();
    searchIndex.push({
      chapterId: ch.id,
      chapterTitle: ch.title,
      anchorId: ch.id,
      heading: ch.title,
      group: ch.group,
      rawText: rawFull,
      text: rawFull.toLowerCase()
    });

    tempDiv.querySelectorAll("h2[id], h3[id]").forEach((h) => {
      sectionToChapter.set(h.id, ch.id);
      const parts = [];
      let sib = h.nextElementSibling;
      while (sib && !["H2", "H3"].includes(sib.tagName)) {
        parts.push(sib.textContent || "");
        sib = sib.nextElementSibling;
      }
      const rawBody = parts.join(" ").replace(/\s+/g, " ").trim();
      const rawCombined = `${h.textContent || ""} ${rawBody}`.trim();
      searchIndex.push({
        chapterId: ch.id,
        chapterTitle: ch.title,
        anchorId: h.id,
        heading: (h.textContent || "").trim(),
        group: ch.group,
        rawText: rawBody || rawCombined,
        text: rawCombined.toLowerCase()
      });
    });
  });
}

// 2. Render Collapsible Left Sidebar Groups
function buildSidebar() {
  if (!sidebar) return;
  const dict = t();
  sidebar.innerHTML = "";
  sidebarLinks = [];

  const groups = new Map();
  allChapters.forEach((ch) => {
    if (!groups.has(ch.group)) groups.set(ch.group, []);
    groups.get(ch.group).push(ch);
  });

  groups.forEach((items, groupName) => {
    const details = document.createElement("details");
    details.className = "sidebar-group";
    details.open = true;

    const summary = document.createElement("summary");
    summary.className = "sidebar-group-title";
    summary.textContent = groupName;
    details.appendChild(summary);

    const ul = document.createElement("ul");
    ul.className = "sidebar-list";
    items.forEach((ch) => {
      const li = document.createElement("li");
      const a = document.createElement("a");
      a.href = `#${ch.id}`;
      a.setAttribute("data-chapter", ch.id);
      a.textContent = ch.title;
      li.appendChild(a);
      ul.appendChild(li);
      sidebarLinks.push(a);
    });
    details.appendChild(ul);
    sidebar.appendChild(details);
  });

  const extra = document.createElement("details");
  extra.className = "sidebar-group";
  extra.open = true;
  extra.innerHTML = `
    <summary class="sidebar-group-title">${dict.resourcesTitle}</summary>
    <ul class="sidebar-list">
      <li><a href="https://github.com/lcwSeven/jmqx/releases" target="_blank" rel="noreferrer noopener">${dict.resReleases}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx" target="_blank" rel="noreferrer noopener">${dict.resRepo}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/helm/jmqx" target="_blank" rel="noreferrer noopener">${dict.resHelm}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo" target="_blank" rel="noreferrer noopener">${dict.resSpiDemo}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/blob/master/docs/openapi.yaml" target="_blank" rel="noreferrer noopener">${dict.resOpenApi}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/k8s" target="_blank" rel="noreferrer noopener">${dict.resK8s}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/monitoring" target="_blank" rel="noreferrer noopener">${dict.resMonitoring}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/blob/master/.github/workflows/ci.yml" target="_blank" rel="noreferrer noopener">${dict.resCi}</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/blob/master/docs/10-architecture-design.md" target="_blank" rel="noreferrer noopener">${dict.resArchDev}</a></li>
    </ul>
  `;
  sidebar.appendChild(extra);
}

// 3. Apply Static UI Chrome Labels
function applyStaticChrome() {
  const dict = t();
  document.documentElement.lang = currentLang === "zh-CN" ? "zh-CN" : "en";
  document.querySelectorAll("[data-doc-i18n]").forEach((el) => {
    const key = el.getAttribute("data-doc-i18n");
    if (typeof dict[key] === "string") el.textContent = dict[key];
  });
  if (searchInput) {
    const count = allChapters.length || 18;
    searchInput.placeholder = typeof dict.searchPlaceholder === "function" ? dict.searchPlaceholder(count) : dict.searchPlaceholder;
    searchInput.setAttribute("aria-label", dict.searchAria);
  }
  if (sidebar) sidebar.setAttribute("aria-label", dict.sidebarAria);
  if (tocAside) tocAside.setAttribute("aria-label", dict.tocAria);
  if (pagerContainer) pagerContainer.setAttribute("aria-label", dict.pagerAria);
  if (langLabel) langLabel.textContent = dict.langNext;
}

// 4. Theme Toggle (two-state dark/light/system)
const colorSchemeMeta = document.querySelector('meta[name="color-scheme"]');
const osDarkQuery = window.matchMedia("(prefers-color-scheme: dark)");

function getRenderedScheme() {
  const val = colorSchemeMeta?.content;
  if (val === "dark" || val === "light") return val;
  return osDarkQuery.matches ? "dark" : "light";
}

function setColorSchemeMeta(stored) {
  if (!colorSchemeMeta) return;
  colorSchemeMeta.content = stored === "dark" || stored === "light" ? stored : "light dark";
}

document.getElementById("theme-toggle")?.addEventListener("click", () => {
  const target = getRenderedScheme() === "dark" ? "light" : "dark";
  const osScheme = osDarkQuery.matches ? "dark" : "light";
  try {
    if (target === osScheme) {
      localStorage.removeItem("color-scheme");
      setColorSchemeMeta(null);
    } else {
      localStorage.setItem("color-scheme", target);
      setColorSchemeMeta(target);
    }
  } catch {
    setColorSchemeMeta(target === osScheme ? null : target);
  }
});

// 5. Mobile Drawer
function setSidebarOpen(open) {
  if (!sidebar) return;
  sidebar.classList.toggle("is-open", open);
  if (sidebarBackdrop) sidebarBackdrop.hidden = !open;
  if (sidebarTrigger) sidebarTrigger.setAttribute("aria-expanded", String(open));
}

sidebarTrigger?.addEventListener("click", () => setSidebarOpen(!sidebar?.classList.contains("is-open")));
sidebarBackdrop?.addEventListener("click", () => setSidebarOpen(false));
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") {
    setSidebarOpen(false);
    hideSearchResults();
  }
});

// 6. Render Chapter, Right TOC, Copy Buttons & Prev/Next Pager
function bindCopyButtons(root) {
  root.querySelectorAll("[data-copy]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const code = btn.closest(".code-block")?.querySelector("code");
      if (!code) return;
      const dict = t();
      try {
        await navigator.clipboard.writeText(code.textContent);
        btn.textContent = dict.copied;
        announce(dict.copyAnnounce);
        setTimeout(() => { btn.textContent = t().copy; }, 1500);
      } catch {
        announce(dict.copyFailed);
      }
    });
  });
}

function bindHeadingAnchors(root) {
  const dict = t();
  root.querySelectorAll("h2[id], h3[id]").forEach((heading) => {
    if (heading.querySelector(".heading-anchor")) return;
    const label = (heading.textContent || "").trim();
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "heading-anchor";
    btn.textContent = "#";
    btn.setAttribute("aria-label", dict.copyLinkAria(label));
    btn.addEventListener("click", async () => {
      const url = `${window.location.origin}${window.location.pathname}#${heading.id}`;
      try {
        await navigator.clipboard.writeText(url);
        btn.classList.add("is-copied");
        announce(t().linkCopied);
        setTimeout(() => btn.classList.remove("is-copied"), 1200);
      } catch {
        announce(t().copyFailed);
      }
    });
    heading.appendChild(btn);
  });
}

function resolveGithubSourceUrl(source) {
  if (!source || typeof source !== "string") return null;
  const candidate = source.split("·")[0].trim();
  if (!/^(docs|deploy|jmqx-|examples)\//.test(candidate) || candidate.includes(" ")) return null;
  const isDir = candidate.endsWith("/");
  return `https://github.com/lcwSeven/jmqx/${isDir ? "tree" : "blob"}/master/${candidate}`;
}

function buildToc() {
  if (!tocList || !articleRoot) return;
  if (tocObserver) {
    tocObserver.disconnect();
    tocObserver = null;
  }
  tocList.innerHTML = "";
  const headings = Array.from(articleRoot.querySelectorAll("h2[id], h3[id]"));
  if (!headings.length) return;

  const linkMap = new Map();
  headings.forEach((h) => {
    const li = document.createElement("li");
    const a = document.createElement("a");
    a.href = `#${h.id}`;
    a.textContent = Array.from(h.childNodes)
      .filter((n) => !(n.nodeType === 1 && n.classList.contains("heading-anchor")))
      .map((n) => n.textContent || "")
      .join("")
      .trim();
    if (h.tagName === "H3") a.classList.add("is-sub");
    li.appendChild(a);
    tocList.appendChild(li);
    linkMap.set(h.id, a);
  });

  if ("IntersectionObserver" in window) {
    tocObserver = new IntersectionObserver((entries) => {
      const visible = entries.find((e) => e.isIntersecting);
      if (!visible) return;
      linkMap.forEach((a) => a.classList.remove("is-active"));
      linkMap.get(visible.target.id)?.classList.add("is-active");
    }, { rootMargin: "-15% 0px -70% 0px", threshold: 0.1 });
    headings.forEach((h) => tocObserver.observe(h));
  }
}

function buildPager(activeIndex) {
  if (!pagerContainer) return;
  const dict = t();
  pagerContainer.innerHTML = "";
  const prev = activeIndex > 0 ? allChapters[activeIndex - 1] : null;
  const next = activeIndex < allChapters.length - 1 ? allChapters[activeIndex + 1] : null;

  if (prev) {
    const a = document.createElement("a");
    a.className = "pager-link";
    a.href = `#${prev.id}`;
    a.innerHTML = `<span class="pager-label">${dict.prev}</span><span class="pager-title">${prev.title}</span>`;
    pagerContainer.appendChild(a);
  } else {
    pagerContainer.appendChild(document.createElement("div"));
  }
  if (next) {
    const a = document.createElement("a");
    a.className = "pager-link next";
    a.href = `#${next.id}`;
    a.innerHTML = `<span class="pager-label">${dict.next}</span><span class="pager-title">${next.title}</span>`;
    pagerContainer.appendChild(a);
  }
}

function activateHash(hash, shouldScroll = true) {
  if (!allChapters.length) return;
  const dict = t();
  const clean = (hash || "#quickstart").replace(/^#/, "");
  const chapterId = sectionToChapter.get(clean) || allChapters[0].id;
  const chapterIdx = allChapters.findIndex((c) => c.id === chapterId);
  const chapter = allChapters[chapterIdx];

  if (renderedChapterId !== chapter.id && articleRoot) {
    renderedChapterId = chapter.id;
    articleRoot.innerHTML = `
      <div class="doc-breadcrumb">${chapter.breadcrumb}</div>
      <h1>${chapter.title}</h1>
      <p class="doc-lead">${chapter.lead}</p>
      ${chapter.html}
    `;
    bindCopyButtons(articleRoot);
    bindHeadingAnchors(articleRoot);
    buildToc();
    buildPager(chapterIdx);
    if (sourceBar) {
      const ghUrl = resolveGithubSourceUrl(chapter.source);
      const sourceLink = ghUrl
        ? `<a href="${ghUrl}" target="_blank" rel="noreferrer noopener">${dict.viewSource}</a>`
        : "";
      sourceBar.innerHTML = `<span>${dict.feedbackLabel} <a href="https://github.com/lcwSeven/jmqx/issues" target="_blank" rel="noreferrer noopener">${dict.feedbackLink}</a></span>${sourceLink}`;
    }
  }

  sidebarLinks.forEach((link) => {
    const match = link.getAttribute("data-chapter") === chapter.id;
    if (match) {
      link.setAttribute("aria-current", "page");
      const group = link.closest("details.sidebar-group");
      if (group) group.open = true;
    } else {
      link.removeAttribute("aria-current");
    }
  });

  if (mobileCurrent) mobileCurrent.textContent = chapter.title;
  document.title = `${chapter.title} — ${dict.titleSuffix}`;
  setSidebarOpen(false);

  if (shouldScroll) {
    if (clean !== chapter.id) {
      const anchor = document.getElementById(clean);
      if (anchor) {
        requestAnimationFrame(() => anchor.scrollIntoView({ behavior: "smooth", block: "start" }));
        return;
      }
    }
    window.scrollTo({ top: 0, behavior: "auto" });
  }
}

// 7. Full-Text Instant Search across all chapters (with snippets & keyboard navigation)
function hideSearchResults() {
  if (searchResults) searchResults.hidden = true;
  searchHighlightIndex = -1;
  currentSearchMatches = [];
}

function updateSearchHighlight() {
  if (!searchResults) return;
  const items = Array.from(searchResults.querySelectorAll(".search-result-item"));
  items.forEach((item, idx) => {
    const active = idx === searchHighlightIndex;
    item.classList.toggle("is-highlighted", active);
    item.setAttribute("aria-selected", String(active));
    if (active) item.scrollIntoView({ block: "nearest" });
  });
}

function buildSnippet(rawText, query) {
  if (!rawText) return "";
  const lower = rawText.toLowerCase();
  const pos = lower.indexOf(query);
  if (pos < 0) return rawText.slice(0, 96) + (rawText.length > 96 ? "…" : "");
  const start = Math.max(0, pos - 28);
  const end = Math.min(rawText.length, pos + query.length + 68);
  return `${start > 0 ? "…" : ""}${rawText.slice(start, end)}${end < rawText.length ? "…" : ""}`;
}

function navigateToSearchMatch(match) {
  if (!match) return;
  window.location.hash = `#${match.anchorId}`;
  hideSearchResults();
  searchInput?.blur();
}

function renderSearch(query) {
  if (!searchResults) return;
  const q = query.trim().toLowerCase();
  if (!q) {
    hideSearchResults();
    return;
  }
  const matches = searchIndex
    .filter((entry) => entry.heading.toLowerCase().includes(q) || entry.text.includes(q))
    .sort((a, b) => Number(b.heading.toLowerCase().includes(q)) - Number(a.heading.toLowerCase().includes(q)))
    .slice(0, 12);

  currentSearchMatches = matches;
  searchHighlightIndex = matches.length ? 0 : -1;
  searchResults.innerHTML = "";
  if (!matches.length) {
    const empty = document.createElement("div");
    empty.className = "search-result-empty";
    empty.textContent = t().searchEmpty(query);
    searchResults.appendChild(empty);
  } else {
    matches.forEach((m, idx) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "search-result-item";
      const title = document.createElement("span");
      title.className = "search-result-title";
      title.textContent = m.heading;
      const meta = document.createElement("span");
      meta.className = "search-result-meta";
      meta.textContent = `${m.group} · ${m.chapterTitle} #${m.anchorId}`;
      const snippet = document.createElement("span");
      snippet.className = "search-result-snippet";
      snippet.textContent = buildSnippet(m.rawText, q);
      btn.append(title, meta, snippet);
      btn.addEventListener("mouseenter", () => {
        searchHighlightIndex = idx;
        updateSearchHighlight();
      });
      btn.addEventListener("click", () => navigateToSearchMatch(m));
      searchResults.appendChild(btn);
    });
    updateSearchHighlight();
  }
  searchResults.hidden = false;
}

// 8. Language Switcher (persists across index.html and docs.html)
async function setLanguage(lang, { persist = true, scrollOnLoad = false } = {}) {
  const targetLang = lang === "zh-CN" ? "zh-CN" : "en-US";
  currentLang = targetLang;
  if (persist) {
    try { localStorage.setItem("jmqx-site-lang", targetLang); } catch {}
  }
  allChapters = await loadChaptersForLang(targetLang);
  applyStaticChrome();
  rebuildIndex();
  buildSidebar();
  renderedChapterId = null;
  activateHash(window.location.hash, scrollOnLoad);
  if (searchInput && searchResults && !searchResults.hidden && searchInput.value.trim()) {
    renderSearch(searchInput.value);
  }
}

document.getElementById("lang-toggle")?.addEventListener("click", () => {
  const next = currentLang === "en-US" ? "zh-CN" : "en-US";
  setLanguage(next, { persist: true, scrollOnLoad: false });
});

window.addEventListener("storage", (e) => {
  if (e.key === "color-scheme") setColorSchemeMeta(e.newValue);
  if (e.key === "jmqx-site-lang" && (e.newValue === "zh-CN" || e.newValue === "en-US")) {
    setLanguage(e.newValue, { persist: false, scrollOnLoad: false });
  }
});

window.addEventListener("hashchange", () => activateHash(window.location.hash, true));

searchInput?.addEventListener("input", () => renderSearch(searchInput.value));
searchInput?.addEventListener("focus", () => {
  if (searchInput.value.trim()) renderSearch(searchInput.value);
});
searchInput?.addEventListener("keydown", (e) => {
  if (e.key === "ArrowDown" && currentSearchMatches.length) {
    e.preventDefault();
    searchHighlightIndex = (searchHighlightIndex + 1) % currentSearchMatches.length;
    updateSearchHighlight();
  } else if (e.key === "ArrowUp" && currentSearchMatches.length) {
    e.preventDefault();
    searchHighlightIndex = (searchHighlightIndex - 1 + currentSearchMatches.length) % currentSearchMatches.length;
    updateSearchHighlight();
  } else if (e.key === "Enter" && currentSearchMatches.length) {
    e.preventDefault();
    if (e.isComposing || e.keyCode === 229) return;
    navigateToSearchMatch(currentSearchMatches[Math.max(0, searchHighlightIndex)]);
  }
});
document.addEventListener("click", (e) => {
  if (!e.target.closest(".doc-search-wrap")) hideSearchResults();
});
document.addEventListener("keydown", (e) => {
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
    e.preventDefault();
    searchInput?.focus();
    searchInput?.select();
    return;
  }
  if (e.key === "/" && !["INPUT", "TEXTAREA"].includes(document.activeElement?.tagName)) {
    e.preventDefault();
    searchInput?.focus();
  }
});

// Boot
setLanguage(currentLang, { persist: false, scrollOnLoad: Boolean(window.location.hash) });
