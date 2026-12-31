// JMQX v2 Official Documentation Portal — Client-side routing, TOC scroll-spy, instant search & copy

const chapters = Array.from(document.querySelectorAll(".doc-chapter"));
const sidebarLinks = Array.from(document.querySelectorAll(".docs-sidebar a[data-chapter]"));
const tocList = document.getElementById("doc-toc");
const pagerContainer = document.getElementById("doc-pager");
const mobileCurrent = document.getElementById("docs-mobile-current");
const sidebar = document.getElementById("docs-sidebar");
const sidebarTrigger = document.getElementById("sidebar-trigger");
const sidebarBackdrop = document.getElementById("docs-sidebar-backdrop");
const announcer = document.getElementById("live-announcer");

let tocObserver = null;

function announce(text) {
  if (!announcer) return;
  announcer.textContent = "";
  requestAnimationFrame(() => {
    announcer.textContent = text;
  });
}

// 1. Theme toggle (same two-state spec as index.html)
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
  const current = getRenderedScheme();
  const target = current === "dark" ? "light" : "dark";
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

// 2. Mobile Sidebar Drawer
function setSidebarOpen(open) {
  if (!sidebar) return;
  sidebar.classList.toggle("is-open", open);
  if (sidebarBackdrop) sidebarBackdrop.hidden = !open;
  if (sidebarTrigger) sidebarTrigger.setAttribute("aria-expanded", String(open));
}

sidebarTrigger?.addEventListener("click", () => {
  setSidebarOpen(!sidebar?.classList.contains("is-open"));
});
sidebarBackdrop?.addEventListener("click", () => setSidebarOpen(false));
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") {
    setSidebarOpen(false);
    hideSearchResults();
  }
});

// 3. Chapter Routing + Right-Hand TOC + Prev/Next Pager
const chapterOrder = chapters.map((el) => ({
  id: el.id,
  title: el.getAttribute("data-title") || el.querySelector("h1")?.textContent || el.id,
  el
}));

function buildToc(chapterEl) {
  if (!tocList) return;
  if (tocObserver) {
    tocObserver.disconnect();
    tocObserver = null;
  }
  tocList.innerHTML = "";
  const headings = Array.from(chapterEl.querySelectorAll("h2[id], h3[id]"));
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
  const prev = activeIndex > 0 ? chapterOrder[activeIndex - 1] : null;
  const next = activeIndex < chapterOrder.length - 1 ? chapterOrder[activeIndex + 1] : null;

  if (prev) {
    const a = document.createElement("a");
    a.className = "pager-link";
    a.href = `#${prev.id}`;
    a.innerHTML = `<span class="pager-label">← 上一章</span><span class="pager-title">${prev.title}</span>`;
    pagerContainer.appendChild(a);
  } else {
    pagerContainer.appendChild(document.createElement("div"));
  }
  if (next) {
    const a = document.createElement("a");
    a.className = "pager-link next";
    a.href = `#${next.id}`;
    a.innerHTML = `<span class="pager-label">下一章 →</span><span class="pager-title">${next.title}</span>`;
    pagerContainer.appendChild(a);
  }
}

function resolveTarget(hash) {
  const clean = (hash || "#quickstart").replace(/^#/, "");
  if (!clean) return { chapter: chapterOrder[0], anchor: null };
  const exactChapter = chapterOrder.find((c) => c.id === clean);
  if (exactChapter) return { chapter: exactChapter, anchor: null };
  const el = document.getElementById(clean);
  if (el) {
    const parentChapter = el.closest(".doc-chapter");
    const found = chapterOrder.find((c) => c.el === parentChapter);
    if (found) return { chapter: found, anchor: el };
  }
  return { chapter: chapterOrder[0], anchor: null };
}

function activateHash(hash, shouldScroll = true) {
  const { chapter, anchor } = resolveTarget(hash);
  if (!chapter) return;

  const activeIdx = chapterOrder.indexOf(chapter);
  chapterOrder.forEach((c) => c.el.classList.toggle("is-active", c === chapter));
  sidebarLinks.forEach((link) => {
    const isMatch = link.getAttribute("data-chapter") === chapter.id;
    if (isMatch) link.setAttribute("aria-current", "page");
    else link.removeAttribute("aria-current");
  });
  if (mobileCurrent) mobileCurrent.textContent = chapter.title;
  document.title = `${chapter.title} — JMQX v2 官方文档`;

  buildToc(chapter.el);
  buildPager(activeIdx);
  setSidebarOpen(false);

  if (shouldScroll) {
    if (anchor) {
      requestAnimationFrame(() => anchor.scrollIntoView({ behavior: "smooth", block: "start" }));
    } else {
      window.scrollTo({ top: 0, behavior: "auto" });
    }
  }
}

window.addEventListener("hashchange", () => activateHash(window.location.hash, true));
activateHash(window.location.hash, Boolean(window.location.hash));

// 4. Instant Client-Side Search across Chapters, Headings & Content
const searchInput = document.getElementById("doc-search-input");
const searchResults = document.getElementById("doc-search-results");

const searchIndex = [];
chapterOrder.forEach((ch) => {
  searchIndex.push({
    chapterId: ch.id,
    chapterTitle: ch.title,
    anchorId: ch.id,
    heading: ch.title,
    text: (ch.el.textContent || "").toLowerCase()
  });
  ch.el.querySelectorAll("h2[id], h3[id]").forEach((h) => {
    const sectionText = [];
    let sib = h.nextElementSibling;
    while (sib && !["H2", "H3"].includes(sib.tagName)) {
      sectionText.push(sib.textContent || "");
      sib = sib.nextElementSibling;
    }
    searchIndex.push({
      chapterId: ch.id,
      chapterTitle: ch.title,
      anchorId: h.id,
      heading: h.textContent.trim(),
      text: `${h.textContent} ${sectionText.join(" ")}`.toLowerCase()
    });
  });
});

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
    .slice(0, 10);

  searchResults.innerHTML = "";
  if (!matches.length) {
    searchResults.innerHTML = `<div class="search-result-empty">未找到与 “${query.replace(/</g, "&lt;")}” 匹配的文档</div>`;
  } else {
    matches.forEach((m) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "search-result-item";
      btn.innerHTML = `<span class="search-result-title"></span><span class="search-result-meta"></span>`;
      btn.querySelector(".search-result-title").textContent = m.heading;
      btn.querySelector(".search-result-meta").textContent = `${m.chapterTitle} · #${m.anchorId}`;
      btn.addEventListener("click", () => {
        window.location.hash = `#${m.anchorId}`;
        hideSearchResults();
        searchInput.blur();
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

// 5. Copy-to-clipboard for all doc code blocks
document.querySelectorAll("[data-copy]").forEach((btn) => {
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
