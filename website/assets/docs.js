// JMQX v2 Official Documentation Portal — Modular 6-Group / 16-Page Engine
import { START_CHAPTERS } from "./docs/chapters-start.js";
import { PROTOCOL_CHAPTERS } from "./docs/chapters-protocol.js";
import { SECURITY_CHAPTERS } from "./docs/chapters-security.js";
import { RULES_CHAPTERS } from "./docs/chapters-rules.js";
import { OPS_CHAPTERS } from "./docs/chapters-ops.js";
import { TUNING_CHAPTERS } from "./docs/chapters-tuning.js";

const ALL_CHAPTERS = [
  ...START_CHAPTERS,
  ...PROTOCOL_CHAPTERS,
  ...SECURITY_CHAPTERS,
  ...RULES_CHAPTERS,
  ...OPS_CHAPTERS,
  ...TUNING_CHAPTERS
];

const sidebar = document.getElementById("docs-sidebar");
const articleRoot = document.getElementById("doc-article-root");
const sourceBar = document.getElementById("doc-source-bar");
const tocList = document.getElementById("doc-toc");
const pagerContainer = document.getElementById("doc-pager");
const mobileCurrent = document.getElementById("docs-mobile-current");
const sidebarTrigger = document.getElementById("sidebar-trigger");
const sidebarBackdrop = document.getElementById("docs-sidebar-backdrop");
const announcer = document.getElementById("live-announcer");

let tocObserver = null;
const sectionToChapter = new Map();
const searchIndex = [];

function announce(text) {
  if (!announcer) return;
  announcer.textContent = "";
  requestAnimationFrame(() => {
    announcer.textContent = text;
  });
}

// 1. Build Search Index & Section Anchor Lookup across ALL 16 chapters
const tempDiv = document.createElement("div");
ALL_CHAPTERS.forEach((ch) => {
  sectionToChapter.set(ch.id, ch.id);
  tempDiv.innerHTML = ch.html;
  const plainFull = `${ch.title} ${ch.lead} ${tempDiv.textContent || ""}`.toLowerCase();
  searchIndex.push({
    chapterId: ch.id,
    chapterTitle: ch.title,
    anchorId: ch.id,
    heading: ch.title,
    group: ch.group,
    text: plainFull
  });

  tempDiv.querySelectorAll("h2[id], h3[id]").forEach((h) => {
    sectionToChapter.set(h.id, ch.id);
    const parts = [h.textContent || ""];
    let sib = h.nextElementSibling;
    while (sib && !["H2", "H3"].includes(sib.tagName)) {
      parts.push(sib.textContent || "");
      sib = sib.nextElementSibling;
    }
    searchIndex.push({
      chapterId: ch.id,
      chapterTitle: ch.title,
      anchorId: h.id,
      heading: (h.textContent || "").trim(),
      group: ch.group,
      text: parts.join(" ").toLowerCase()
    });
  });
});

// 2. Render Collapsible Left Sidebar Groups
const sidebarLinks = [];
function buildSidebar() {
  if (!sidebar) return;
  sidebar.innerHTML = "";
  const groups = new Map();
  ALL_CHAPTERS.forEach((ch) => {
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
    <summary class="sidebar-group-title">仓库与资源</summary>
    <ul class="sidebar-list">
      <li><a href="https://github.com/lcwSeven/jmqx/blob/master/docs/10-v2-architecture-design.md" target="_blank" rel="noreferrer noopener">v2 架构白皮书 ↗</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/k8s" target="_blank" rel="noreferrer noopener">Kubernetes 清单 ↗</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/monitoring" target="_blank" rel="noreferrer noopener">Prometheus &amp; Grafana ↗</a></li>
      <li><a href="https://github.com/lcwSeven/jmqx/blob/master/.github/workflows/ci.yml" target="_blank" rel="noreferrer noopener">GitHub Actions CI ↗</a></li>
    </ul>
  `;
  sidebar.appendChild(extra);
}
buildSidebar();

// 3. Theme Toggle (two-state dark/light/system)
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

window.addEventListener("storage", (e) => {
  if (e.key === "color-scheme") setColorSchemeMeta(e.newValue);
});

// 4. Mobile Drawer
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

// 5. Render Chapter, Right TOC, Copy Buttons & Prev/Next Pager
function bindCopyButtons(root) {
  root.querySelectorAll("[data-copy]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const code = btn.closest(".code-block")?.querySelector("code");
      if (!code) return;
      try {
        await navigator.clipboard.writeText(code.textContent);
        btn.textContent = "已复制";
        announce("代码已复制");
        setTimeout(() => { btn.textContent = "复制"; }, 1500);
      } catch {
        announce("复制失败");
      }
    });
  });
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
    a.textContent = h.textContent;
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
  pagerContainer.innerHTML = "";
  const prev = activeIndex > 0 ? ALL_CHAPTERS[activeIndex - 1] : null;
  const next = activeIndex < ALL_CHAPTERS.length - 1 ? ALL_CHAPTERS[activeIndex + 1] : null;

  if (prev) {
    const a = document.createElement("a");
    a.className = "pager-link";
    a.href = `#${prev.id}`;
    a.innerHTML = `<span class="pager-label">← 上一篇</span><span class="pager-title">${prev.title}</span>`;
    pagerContainer.appendChild(a);
  } else {
    pagerContainer.appendChild(document.createElement("div"));
  }
  if (next) {
    const a = document.createElement("a");
    a.className = "pager-link next";
    a.href = `#${next.id}`;
    a.innerHTML = `<span class="pager-label">下一篇 →</span><span class="pager-title">${next.title}</span>`;
    pagerContainer.appendChild(a);
  }
}

let renderedChapterId = null;

function activateHash(hash, shouldScroll = true) {
  const clean = (hash || "#quickstart").replace(/^#/, "");
  const chapterId = sectionToChapter.get(clean) || ALL_CHAPTERS[0].id;
  const chapterIdx = ALL_CHAPTERS.findIndex((c) => c.id === chapterId);
  const chapter = ALL_CHAPTERS[chapterIdx];

  if (renderedChapterId !== chapter.id && articleRoot) {
    renderedChapterId = chapter.id;
    articleRoot.innerHTML = `
      <div class="doc-breadcrumb">${chapter.breadcrumb}</div>
      <h1>${chapter.title}</h1>
      <p class="doc-lead">${chapter.lead}</p>
      ${chapter.html}
    `;
    bindCopyButtons(articleRoot);
    buildToc();
    buildPager(chapterIdx);
    if (sourceBar && chapter.source) {
      const ghUrl = `https://github.com/lcwSeven/jmqx/blob/master/${chapter.source}`;
      sourceBar.innerHTML = `<span>对应源码：<code>${chapter.source}</code></span><a href="${ghUrl}" target="_blank" rel="noreferrer noopener">在 GitHub 查看源码 ↗</a>`;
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
  document.title = `${chapter.title} — JMQX v2 官方文档`;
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

window.addEventListener("hashchange", () => activateHash(window.location.hash, true));
activateHash(window.location.hash, Boolean(window.location.hash));

// 6. Full-Text Instant Search across all 16 pages
const searchInput = document.getElementById("doc-search-input");
const searchResults = document.getElementById("doc-search-results");

function hideSearchResults() {
  if (searchResults) searchResults.hidden = true;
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

  searchResults.innerHTML = "";
  if (!matches.length) {
    const empty = document.createElement("div");
    empty.className = "search-result-empty";
    empty.textContent = `未找到与 “${query}” 匹配的文档`;
    searchResults.appendChild(empty);
  } else {
    matches.forEach((m) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "search-result-item";
      const title = document.createElement("span");
      title.className = "search-result-title";
      title.textContent = m.heading;
      const meta = document.createElement("span");
      meta.className = "search-result-meta";
      meta.textContent = `${m.group} · ${m.chapterTitle} #${m.anchorId}`;
      btn.append(title, meta);
      btn.addEventListener("click", () => {
        window.location.hash = `#${m.anchorId}`;
        hideSearchResults();
        searchInput?.blur();
      });
      searchResults.appendChild(btn);
    });
  }
  searchResults.hidden = false;
}

searchInput?.addEventListener("input", () => renderSearch(searchInput.value));
searchInput?.addEventListener("focus", () => {
  if (searchInput.value.trim()) renderSearch(searchInput.value);
});
document.addEventListener("click", (e) => {
  if (!e.target.closest(".doc-search-wrap")) hideSearchResults();
});
document.addEventListener("keydown", (e) => {
  if (e.key === "/" && !["INPUT", "TEXTAREA"].includes(document.activeElement?.tagName)) {
    e.preventDefault();
    searchInput?.focus();
  }
});
