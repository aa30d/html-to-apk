import { drawIcons } from "./icons";
import "./style.css";
import notices from "../THIRD_PARTY_NOTICES.txt?raw";
import { en, fa } from "./i18n";
import {
  Page,
  BuildOptions,
  metadata,
  palettes,
  escapeHtml as e,
  validateBuild,
  applyPolicy,
} from "./model";

declare global {
  interface Window {
    Folio?: { request(action: string, payload: string, id: string): void };
    folioResolve: (id: string, result: string, error?: string) => void;
  }
}
const native = !!window.Folio;
const pending = new Map<
  string,
  { resolve: (value: any) => void; reject: (error: Error) => void }
>();
window.folioResolve = (id, result, error) => {
  const p = pending.get(id);
  pending.delete(id);
  error ? p?.reject(new Error(error)) : p?.resolve(JSON.parse(result));
};
function bridge(action: string, payload: unknown = {}): Promise<any> {
  return new Promise((resolve, reject) => {
    const id = crypto.randomUUID();
    pending.set(id, { resolve, reject });
    window.Folio!.request(action, JSON.stringify(payload), id);
  });
}
let language =
  localStorage.getItem("folio-language") ||
  (navigator.language.startsWith("fa") ? "fa" : "en");
let t = language === "fa" ? fa : en;
let view = "library",
  filter = "all",
  query = "",
  sort = "recent",
  folder = "",
  folderMode = false;
let pages: Page[] = [];
let busy = false;
let modalCleanup: (() => void) | undefined;
let returnFocus: HTMLElement | undefined;
let iconData: string | undefined;
let draft: BuildOptions = {
  pageId: "",
  name: "",
  packageName: "com.example.myapp",
  versionName: "1.0",
  versionCode: 1,
  network: false,
};
const app = document.querySelector<HTMLDivElement>("#app")!;
const ic = (name: string, cls = "") =>
  `<i data-lucide="${name}" class="${cls}"></i>`;
function refreshIcons() {
  drawIcons();
}
function persist() {
  if (!native) localStorage.setItem("folio-pages", JSON.stringify(pages));
}
function toast(message: string) {
  document.querySelector(".toast")?.remove();
  const node = document.createElement("div");
  node.className = "toast";
  node.setAttribute("role", "status");
  node.textContent = message;
  document.body.append(node);
  setTimeout(() => node.remove(), 5500);
}
function demoPage(
  title: string,
  description: string,
  symbol: string,
  color: string,
  index: number,
  folder: string,
): Page {
  return {
    id: `demo-${index}`,
    title,
    description,
    symbol,
    color,
    folder,
    path: `${folder}/${title.toLowerCase().replaceAll(" ", "-")}.html`,
    network: index === 3,
    cors: false,
    html: `<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1"><title>${title}</title><meta name="description" content="${description}"><style>body{font-family:system-ui,sans-serif;background:#f5f5ed;color:#283b2d;max-width:680px;margin:12vh auto;padding:32px}small{letter-spacing:3px}h1{font-size:clamp(36px,8vw,68px);letter-spacing:-3px}p{line-height:1.8;font-size:20px}button{border:0;background:#d4e8bb;padding:16px 24px;border-radius:28px;color:#283b2d;cursor:pointer}article{border-top:1px solid #c8d2c1;margin-top:50px;padding-top:24px}</style></head><body><small>A LITTLE FOLIO DEMO</small><h1>${title}</h1><p>${description}</p><button onclick="document.getElementById('note').hidden=false">A little reminder ↗</button><article id="note" hidden>Small things, made with care, can become something wonderful.</article></body></html>`,
  };
}
function seed() {
  const saved = localStorage.getItem("folio-pages");
  if (saved) {
    try {
      pages = JSON.parse(saved);
      return;
    } catch {
      /* recover invalid local state */
    }
  }
  pages = [
    demoPage(
      "A slower kind of Sunday",
      "A little journal for ordinary days and the good things in between.",
      "flower-2",
      "sage",
      0,
      "Personal",
    ),
    demoPage(
      "The recipe box",
      "Well-loved recipes, a pinch of this, and a little more of that.",
      "cooking-pot",
      "peach",
      1,
      "Everyday",
    ),
    demoPage(
      "Ideas, loosely collected",
      "A small space for big thoughts. And all the unfinished ones, too.",
      "lightbulb",
      "lavender",
      2,
      "Personal",
    ),
    demoPage(
      "Somewhere new",
      "Places to go, corners to turn, and a world worth wandering.",
      "compass",
      "blue",
      3,
      "Projects",
    ),
    demoPage(
      "One thing at a time",
      "Less noise. More focus. A tiny timer for your next good thing.",
      "timer",
      "yellow",
      4,
      "Everyday",
    ),
    demoPage(
      "Made of little moments",
      "A collection of photographs, memories, and things worth keeping.",
      "aperture",
      "pink",
      5,
      "Projects",
    ),
  ];
}
function navItem(key: string, icon: string, label: string) {
  return `<button class="nav-item ${view === key ? "active" : ""}" data-view="${key}">${ic(icon)}<span>${label}</span>${view === key ? '<span class="nav-dot"></span>' : ""}</button>`;
}
function render() {
  modalCleanup?.();
  modalCleanup = undefined;
  document.documentElement.lang = language;
  document.documentElement.dir = language === "fa" ? "rtl" : "ltr";
  app.innerHTML = `<aside class="sidebar"><a class="brand" href="#" aria-label="Folio home"><span class="brand-symbol">${ic("layers-2")}</span>folio<span class="brand-period">.</span></a><div class="workspace"><span class="workspace-avatar">${ic("sprout")}</span><div><strong>${t.workspaceName}</strong><span>${t.local}</span></div></div><nav aria-label="Main navigation">${navItem("library", "layout-grid", t.library)}${navItem("builder", "package-plus", t.builder)}<div class="nav-divider"></div>${navItem("settings", "sliders-horizontal", t.settings)}</nav><div class="sidebar-bottom"><div class="local-badge">${ic("shield-check")}<span>${t.privacy}</span></div><button class="language-toggle" data-action="language">${ic("languages")}<span>${language === "fa" ? "English" : "فارسی"}</span>${ic("arrow-up-right")}</button><p>FOLIO / 1.0.0 <span>♡</span></p></div></aside>
  <div class="main-shell"><header class="topbar"><div class="breadcrumb">${ic(view === "builder" ? "package-plus" : view === "settings" ? "sliders-horizontal" : "layout-grid")}<span>${t.workspace}</span><span class="crumb-slash">/</span><strong>${view === "builder" ? t.builder : view === "settings" ? t.settings : t.library}</strong></div><div class="top-actions"><span class="device-pill"><span></span>${native ? t.onDevice : t.preview}</span><button class="round-button" data-action="how" aria-label="${t.heroLink}">${ic("circle-help")}</button><span class="avatar">F</span></div></header>
  <main>${view === "library" ? library() : view === "builder" ? builder() : settings()}</main><footer><span>${ic("sprout")}${t.footer}</span><span>${ic("lock-keyhole")}${t.privacy}</span></footer></div><input type="file" id="folder-input" webkitdirectory multiple hidden><input type="file" id="html-input" accept=".html,.htm,text/html" hidden><input type="file" id="icon-input" accept="image/png,image/jpeg" hidden><div id="modal-root"></div>`;
  refreshIcons();
  bindInputs();
}
function library() {
  return `<section class="page-heading"><div><h1>${t.library}<span class="heading-dot">.</span></h1><p>${t.libraryDesc}</p></div><div class="heading-actions"><button class="button secondary" data-action="import-html">${ic("file-plus-2")}${t.importHtml}</button><button class="button primary" data-action="import-folder">${ic("folder-plus")}${t.importFolder}</button></div></section>
  <section class="hero"><div class="hero-content"><span class="eyebrow"><span></span>${t.eyebrow}</span><h2>${t.heroTitle.replace("\n", "<br>")}</h2><p>${t.heroText.replace("\n", "<br>")}</p><div class="hero-actions"><button class="button dark" data-view="builder">${t.heroCta}${ic("arrow-up-right")}</button><button class="text-button" data-action="how">${t.heroLink}${ic("arrow-right")}</button></div></div>${heroArt()}<div class="hero-caption">a little html. a lot of you. ${ic("sparkles")}</div></section>
  <div class="collection-heading"><div><h2>${t.recent}</h2><span class="count-badge">${pages.length}</span></div><button class="quiet-button folder-switch ${folderMode ? "selected" : ""}" data-action="folders">${ic(folderMode ? "layout-grid" : "folders")}${folderMode ? t.all : t.folderView}</button></div>
  <div class="collection-toolbar"><div class="filter-tabs" role="group" aria-label="${t.all}">${[
    ["all", "layout-grid", t.all],
    ["offline", "wifi-off", t.offline],
    ["connected", "globe-2", t.connected],
  ]
    .map(
      ([key, icon, text]) =>
        `<button class="filter ${filter === key ? "active" : ""}" data-filter="${key}">${ic(icon)}${text}${key === "all" ? `<span>${pages.length}</span>` : ""}</button>`,
    )
    .join(
      "",
    )}</div><div class="search-sort"><label class="search-box">${ic("search")}<input id="search" placeholder="${t.search}" value="${e(query)}" aria-label="${t.search}"><kbd>/</kbd></label><select id="sort" aria-label="${t.newest}"><option value="recent" ${sort === "recent" ? "selected" : ""}>${t.newest}</option><option value="az" ${sort === "az" ? "selected" : ""}>${t.az}</option></select></div></div>
  <div id="collection">${collection()}</div><div class="library-note">${ic("hard-drive")}<span>${pages.length} ${t.pages}<span class="note-dot">·</span>${new Set(pages.map((p) => p.folder)).size} ${t.folders}<span class="note-dot">·</span>${t.local}</span><span class="note-right">${ic("leaf")}${t.lightWeb}</span></div>`;
}
function heroArt() {
  return `<div class="hero-art" aria-hidden="true"><div class="orbit orbit-one"></div><div class="orbit orbit-two"></div><span class="art-spark spark-one">✦</span><span class="art-spark spark-two">✧</span><span class="art-dot"></span><div class="code-window"><div class="code-top"><b></b><b></b><b></b><span>index.html</span></div><div class="code-lines"><span>&lt;html&gt;</span><span> &lt;head&gt;</span><span>  &lt;title&gt;<em>My little world</em></span><span> &lt;/head&gt;</span><span> &lt;body&gt;</span><span>  <em>Something wonderful.</em></span><span> &lt;/body&gt;</span><span>&lt;/html&gt;</span></div></div><div class="art-arrow">${ic("arrow-up-right")}</div><div class="art-phone"><div class="phone-camera"></div><div class="mini-flower">${ic("flower-2")}</div><strong>Hello,<br>little world.</strong><span>A little idea, brought to life.</span><div class="mini-line"></div><div class="mini-line short"></div><div class="mini-button">Made by you ${ic("heart")}</div></div><span class="art-sticker">100% yours ${ic("check")}</span></div>`;
}
function collection() {
  let filtered = pages.filter(
    (p) =>
      (!query ||
        `${p.title} ${p.description}`
          .toLowerCase()
          .includes(query.toLowerCase())) &&
      (filter === "all" || (filter === "connected" ? p.network : !p.network)) &&
      (!folder || p.folder === folder),
  );
  if (sort === "az")
    filtered.sort((a, b) => a.title.localeCompare(b.title, language));
  if (!filtered.length)
    return `<div class="empty-state">${ic(pages.length ? "search-x" : "sprout")}<h3>${pages.length ? t.noMatches : t.noPages}</h3><p>${pages.length ? t.noMatchesDesc : t.noPagesDesc}</p>${!pages.length ? `<button class="button primary" data-action="import-folder">${ic("folder-plus")}${t.importFolder}</button>` : ""}</div>`;
  if (folderMode && !folder)
    return `<div class="folder-grid">${[...new Set(filtered.map((p) => p.folder))].map((f) => `<button class="folder-card" data-folder="${e(f)}">${ic("folder")}<strong>${e(f || "Imported")}</strong><span>${filtered.filter((p) => p.folder === f).length} ${t.pages}</span>${ic("arrow-up-right")}</button>`).join("")}</div>`;
  return `${folder ? `<button class="quiet-button back-folder" data-action="folder-back">${ic("arrow-left")}${t.collectionView}<span>/ ${e(folder)}</span></button>` : ""}<div class="page-grid">${filtered.map((p) => `<article class="page-card ${p.color}"><div class="card-top"><button class="page-emblem" data-open="${e(p.id)}" aria-label="${t.open}: ${e(p.title)}">${ic(p.symbol)}</button><button class="card-menu round-button" data-permissions="${e(p.id)}" aria-label="${t.pageSettings}: ${e(p.title)}">${ic("ellipsis")}</button></div><button class="card-main" data-open="${e(p.id)}"><h3>${e(p.title)}</h3><p>${e(p.description || (language === "fa" ? "جای ایدهٔ بعدی شما." : "A little space for your next idea."))}</p></button><div class="card-bottom"><span class="status ${p.network ? "online" : ""}">${ic(p.network ? "globe-2" : "wifi-off")}${p.network ? t.networkOn : t.networkOff}</span><button class="card-arrow" data-open="${e(p.id)}" aria-label="${t.open}">${ic("arrow-up-right")}</button></div></article>`).join("")}<button class="add-card" data-action="import-html"><span>${ic("plus")}</span><strong>${t.importHtml}</strong><small>${language === "fa" ? "جا برای ایدهٔ بعدی شما" : "Make room for your next idea"}</small></button></div>`;
}
function builder() {
  return `<section class="page-heading"><div><h1>${t.buildTitle}</h1><p>${t.buildDesc}</p></div><span class="small-flower">${ic("sparkles")}</span></section><div class="build-layout"><div class="build-form"><section class="form-panel"><div class="section-title"><span>01</span><div><h2>${t.source}</h2><p>${t.sourceHelp}</p></div></div><label class="field">${t.selected}<select id="build-source"><option value="">${t.choose}</option>${pages.map((p) => `<option value="${e(p.id)}" ${draft.pageId === p.id ? "selected" : ""}>${e(p.title)}</option>`).join("")}</select></label><button class="text-button" data-action="import-html">${ic("plus")}${t.importHtml}</button></section><section class="form-panel"><div class="section-title"><span>02</span><h2>${t.identity}</h2></div><div class="icon-picker"><button id="icon-preview" class="app-icon" data-action="icon">${iconData ? `<img src="${iconData}" alt="">` : ic("sprout")}</button><div><strong>${t.icon}</strong><p>${t.iconHint}</p><button class="text-button" data-action="icon">${t.chooseIcon}${ic("arrow-up-right")}</button></div></div><label class="field">${t.appName}<input id="build-name" maxlength="60" placeholder="My little app" value="${e(draft.name)}"></label><label class="field">${t.package}<input id="build-packageName" dir="ltr" spellcheck="false" value="${e(draft.packageName)}"><small>${language === "fa" ? "شناسهٔ یکتای برنامهٔ اندروید شما" : "A unique identity for your Android app."}</small></label><div class="field-row"><label class="field">${t.version}<input id="build-versionName" dir="ltr" value="${e(draft.versionName)}"></label><label class="field">${t.versionCode}<input id="build-versionCode" dir="ltr" type="number" min="1" max="2100000000" value="${draft.versionCode}"></label></div></section><section class="form-panel"><div class="section-title"><span>03</span><h2>${t.permissions}</h2></div><label class="toggle-row"><div><strong>${t.buildNetwork}</strong><p>${t.buildNetworkHelp}</p></div><input class="switch" type="checkbox" id="build-network" ${draft.network ? "checked" : ""}></label></section><div class="sign-note">${ic("shield-check")}<div><strong>${t.signTitle}</strong><p>${t.signText}</p></div></div><button class="button primary build-submit" data-action="build" ${busy ? "disabled" : ""}>${ic(busy ? "loader-circle" : "package-check")}${busy ? t.building : t.buildAction}${ic("arrow-right")}</button><p class="private-note">${ic("lock-keyhole")}${native ? t.ready : t.previewNote}</p></div><aside class="build-preview"><span class="eyebrow">${t.phoneLabel}</span><div class="preview-phone"><div class="phone-camera"></div><div class="preview-time">9:41 <span>▂▄▆ ▰</span></div><div class="preview-wallpaper"><div class="wallpaper-circle"></div><div class="preview-app-icon">${iconData ? `<img src="${iconData}" alt="">` : ic("sprout")}</div><span id="live-name">${e(draft.name || "My little app")}</span></div><div class="phone-dock">${ic("phone")}${ic("message-circle")}${ic("camera")}</div><div class="phone-bar"></div></div><h3>${t.previewTitle.replace("\n", "<br>")}</h3><p>HTML → APK → ♡</p></aside></div>`;
}
function settings() {
  return `<section class="page-heading"><div><h1>${t.settings}<span class="heading-dot">.</span></h1><p>${t.settingsDesc}</p></div></section><div class="settings-content"><section class="form-panel"><div class="section-title">${ic("languages")}<h2>${t.language}</h2></div><div class="language-options"><button class="language-card ${language === "en" ? "chosen" : ""}" data-lang="en"><strong>English</strong><span>Hello, little world.</span>${ic(language === "en" ? "circle-check" : "circle")}</button><button class="language-card ${language === "fa" ? "chosen" : ""}" data-lang="fa"><strong>فارسی</strong><span>سلام، دنیای کوچک.</span>${ic(language === "fa" ? "circle-check" : "circle")}</button></div></section><section class="form-panel"><div class="section-title">${ic("palette")}<h2>${t.appearance}</h2></div><p class="muted">${t.appearanceText}</p><label class="toggle-row"><strong>${t.deviceColors}</strong><input class="switch" type="checkbox" id="device-colors" ${localStorage.getItem("folio-dynamic") !== "false" ? "checked" : ""}></label><div class="color-swatches"><span></span><span></span><span></span><span></span><span></span></div></section><section class="form-panel"><div class="section-title">${ic("key-round")}<h2>${t.keyExport}</h2></div><p class="muted">${t.keyExportHelp}</p><div class="heading-actions"><button class="button secondary" data-action="export-key">${ic("download")}${t.keyExport}</button><button class="text-button" data-action="import-key">${ic("upload")}${t.keyImport}</button></div></section><section class="about-panel">${ic("sprout")}<h2>${t.about}</h2><p>${t.aboutText}</p><span>Folio 1.0.0 · CC0-1.0</span><button class="text-button" data-action="notices">${language === "fa" ? "مجوزهای وابستگی‌ها" : "Third-party notices"}${ic("arrow-up-right")}</button></section>${!native ? `<p class="preview-notice">${ic("info")}${t.previewNote}</p>` : ""}</div>`;
}
function bindInputs() {
  document.querySelector("#search")?.addEventListener("input", (ev) => {
    query = (ev.target as HTMLInputElement).value;
    document.querySelector("#collection")!.innerHTML = collection();
    refreshIcons();
  });
  document.querySelector("#sort")?.addEventListener("change", (ev) => {
    sort = (ev.target as HTMLSelectElement).value;
    render();
  });
  document
    .querySelector("#folder-input")
    ?.addEventListener("change", (ev) =>
      importFiles((ev.target as HTMLInputElement).files),
    );
  document
    .querySelector("#html-input")
    ?.addEventListener("change", (ev) =>
      importFiles((ev.target as HTMLInputElement).files),
    );
  document
    .querySelector("#icon-input")
    ?.addEventListener("change", async (ev) => {
      const file = (ev.target as HTMLInputElement).files?.[0];
      if (!file) return;
      try {
        if (file.size > 10 * 1024 * 1024)
          throw Error("Choose an image smaller than 10 MB.");
        const bitmap = await createImageBitmap(file);
        const c = document.createElement("canvas");
        c.width = c.height = 192;
        const ctx = c.getContext("2d")!;
        ctx.fillStyle = "#e1ebd2";
        ctx.fillRect(0, 0, 192, 192);
        const scale = Math.min(168 / bitmap.width, 168 / bitmap.height);
        const w = bitmap.width * scale,
          h = bitmap.height * scale;
        ctx.drawImage(bitmap, (192 - w) / 2, (192 - h) / 2, w, h);
        bitmap.close();
        iconData = c.toDataURL("image/png");
        render();
      } catch (err) {
        toast(String(err));
      }
    });
  document.querySelector("#build-source")?.addEventListener("change", (ev) => {
    const page = pages.find(
      (p) => p.id === (ev.target as HTMLSelectElement).value,
    );
    draft.pageId = page?.id || "";
    draft.name = page?.title || "";
    draft.network = !!page?.network;
    render();
  });
  for (const key of [
    "name",
    "packageName",
    "versionName",
    "versionCode",
  ] as const)
    document.querySelector(`#build-${key}`)?.addEventListener("input", (ev) => {
      const value = (ev.target as HTMLInputElement).value;
      if (key === "versionCode") draft.versionCode = Number(value);
      else draft[key] = value;
      const live = document.querySelector("#live-name");
      if (key === "name" && live) live.textContent = value || "My little app";
    });
  document.querySelector("#build-network")?.addEventListener("change", (ev) => {
    draft.network = (ev.target as HTMLInputElement).checked;
  });
  document
    .querySelector("#device-colors")
    ?.addEventListener("change", async (ev) => {
      const enabled = (ev.target as HTMLInputElement).checked;
      localStorage.setItem("folio-dynamic", String(enabled));
      if (native) {
        try {
          applyColors(await bridge("colors", { enabled }));
        } catch (err) {
          toast(String(err));
        }
      }
    });
}
function modal(content: string, wide = false) {
  modalCleanup?.();
  modalCleanup = undefined;
  returnFocus = document.activeElement as HTMLElement;
  document.querySelector("#modal-root")!.innerHTML =
    `<div class="modal-backdrop"><section class="modal ${wide ? "wide" : ""}" role="dialog" aria-modal="true" tabindex="-1"><button class="modal-close round-button" data-action="close" aria-label="${t.cancel}">${ic("x")}</button>${content}</section></div>`;
  refreshIcons();
  const dialog = document.querySelector<HTMLElement>(".modal");
  dialog?.setAttribute(
    "aria-label",
    dialog.querySelector("h2,strong")?.textContent || "Folio",
  );
  dialog?.focus();
}
function closeModal() {
  modalCleanup?.();
  modalCleanup = undefined;
  const root = document.querySelector("#modal-root");
  if (root) root.innerHTML = "";
  if (returnFocus?.isConnected) returnFocus.focus();
}
function how() {
  modal(
    `<div class="modal-illustration">${ic("sprout")}</div><h2>${t.howTitle}</h2><div class="how-steps">${[
      [t.how1, t.how1text],
      [t.how2, t.how2text],
      [t.how3, t.how3text],
    ]
      .map(
        ([a, b], i) =>
          `<div><span>0${i + 1}</span><section><h3>${a}</h3><p>${b}</p></section></div>`,
      )
      .join(
        "",
      )}</div><button class="button primary full" data-action="close">${t.understood}${ic("check")}</button>`,
  );
}
function permissions(id: string) {
  const page = pages.find((p) => p.id === id)!;
  modal(
    `<div class="modal-illustration ${page.color}">${ic(page.symbol)}</div><span class="eyebrow">${t.pageSettings}</span><h2>${e(page.title)}</h2><label class="toggle-row"><div><strong>${t.network}</strong><p>${t.networkHelp}</p></div><input class="switch" type="checkbox" id="page-network" ${page.network ? "checked" : ""}></label><label class="toggle-row"><div><strong>${t.cors}</strong><p>${t.corsHelp}</p></div><input class="switch" type="checkbox" id="page-cors" ${page.cors ? "checked" : ""}></label><div class="modal-links"><button class="text-button" data-build-page="${e(id)}">${ic("package-plus")}${t.build}</button><button class="text-button" data-shortcut="${e(id)}">${ic("smartphone")}${t.shortcut}</button></div><div class="modal-actions"><button class="text-button danger" data-remove="${e(id)}">${ic("trash-2")}${t.remove}</button><button class="button primary" data-save-page="${e(id)}">${t.save}${ic("check")}</button></div>`,
  );
  document.querySelector("#page-network")!.addEventListener("change", (ev) => {
    if (!(ev.target as HTMLInputElement).checked)
      (document.querySelector("#page-cors") as HTMLInputElement).checked =
        false;
  });
  document.querySelector("#page-cors")!.addEventListener("change", (ev) => {
    if ((ev.target as HTMLInputElement).checked)
      (document.querySelector("#page-network") as HTMLInputElement).checked =
        true;
  });
}
async function importFiles(files: FileList | null) {
  if (!files?.length) return;
  try {
    const all = [...files];
    const htmls = all.filter((f) => /\.html?$/i.test(f.name));
    if (!htmls.length)
      throw Error(
        language === "fa"
          ? "فایل HTML پیدا نشد."
          : "No HTML files found in this folder.",
      );
    if (all.reduce((s, f) => s + f.size, 0) > 30 * 1024 * 1024)
      throw Error(
        "Browser preview imports are limited to 30 MB. Use Android for larger projects.",
      );
    const root = crypto.randomUUID();
    const db = await openDb();
    await Promise.all(
      all.map((f) =>
        dbPut(db, {
          key: `${root}/${f.webkitRelativePath || f.name}`,
          blob: f,
        }),
      ),
    );
    const added = await Promise.all(
      htmls.map(async (f, i) => {
        const html = await f.text();
        const path = f.webkitRelativePath || f.name;
        return {
          id: crypto.randomUUID(),
          ...metadata(html, f.name),
          path,
          folder: path.includes("/")
            ? path.split("/").slice(0, -1).join("/")
            : "Imported",
          network: false,
          cors: false,
          symbol: ["code-2", "sprout", "notebook-pen"][i % 3],
          color: palettes[(pages.length + i) % palettes.length],
          root,
        } as Page & { root: string };
      }),
    );
    pages.unshift(...added);
    persist();
    if (view === "builder") {
      draft.pageId = added[0].id;
      draft.name = added[0].title;
    }
    render();
    toast(`${added.length} ${t.pages} · ${t.local}`);
  } catch (err) {
    toast(String(err));
  }
}
function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open("folio-files", 1);
    req.onupgradeneeded = () =>
      req.result.createObjectStore("files", { keyPath: "key" });
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}
function dbPut(db: IDBDatabase, value: unknown) {
  return new Promise<void>((resolve, reject) => {
    const tx = db.transaction("files", "readwrite");
    tx.objectStore("files").put(value);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}
async function openPage(id: string) {
  try {
    if (native) {
      await bridge("open", { id });
      return;
    }
    const p = pages.find((p) => p.id === id)!;
    let html = p.html || "";
    const urls: string[] = [];
    const root = (p as Page & { root?: string }).root;
    if (root) {
      const db = await openDb();
      const files: { key: string; blob: Blob }[] = await new Promise(
        (resolve, reject) => {
          const req = db.transaction("files").objectStore("files").getAll();
          req.onsuccess = () => resolve(req.result);
          req.onerror = () => reject(req.error);
        },
      );
      const map = new Map(
        files
          .filter((f) => f.key.startsWith(root + "/"))
          .map((f) => {
            const url = URL.createObjectURL(f.blob);
            urls.push(url);
            return [f.key.slice(root.length + 1), url];
          }),
      );
      html =
        (await files.find((f) => f.key === `${root}/${p.path}`)?.blob.text()) ||
        html;
      const doc = new DOMParser().parseFromString(html, "text/html");
      for (const el of doc.querySelectorAll("[src],link[href]"))
        for (const attr of ["src", "href"]) {
          const val = el.getAttribute(attr);
          if (!val || /^(?:[a-z]+:|\/\/|#)/i.test(val)) continue;
          const path = new URL(val, `https://local/${p.path}`).pathname.slice(
            1,
          );
          if (map.has(decodeURIComponent(path)))
            el.setAttribute(attr, map.get(decodeURIComponent(path))!);
        }
      html = "<!doctype html>" + doc.documentElement.outerHTML;
    }
    // Browser preview is deliberately sandboxed; native localhost offers full relative-file semantics.
    const allowed = p.network ? " https: http:" : "";
    const policy = `default-src 'none'; img-src data: blob:${allowed}; style-src 'unsafe-inline' blob:${allowed}; script-src 'unsafe-inline' blob:${allowed}; font-src data: blob:${allowed}; media-src blob: data:${allowed}; connect-src ${p.network ? "https: http:" : "'none'"}; frame-src 'none'; form-action 'none'; base-uri 'none'`;
    const parsed = new DOMParser().parseFromString(html, "text/html");
    const meta = parsed.createElement("meta");
    meta.httpEquiv = "Content-Security-Policy";
    meta.content = policy;
    parsed.head.prepend(meta);
    modal(
      `<div class="viewer-heading"><strong>${e(p.title)}</strong><span>${t.preview}</span></div><p class="viewer-note">${language === "fa" ? "پیش‌نمایش محدود مرورگر؛ برای سرور محلی کامل از برنامهٔ اندروید استفاده کنید." : "Sandboxed preview. Use Android for full localhost hosting, relative navigation, and CORS proxying."}</p><iframe title="${e(p.title)}" sandbox="allow-scripts" referrerpolicy="no-referrer"></iframe>`,
      true,
    );
    document.querySelector("iframe")!.srcdoc =
      "<!doctype html>" + parsed.documentElement.outerHTML;
    modalCleanup = () => urls.forEach((u) => URL.revokeObjectURL(u));
  } catch (err) {
    toast(String(err));
  }
}
function setLanguage(lang: string) {
  language = lang;
  t = lang === "fa" ? fa : en;
  localStorage.setItem("folio-language", lang);
  render();
}
function applyColors(colors: Record<string, string>) {
  for (const [key, value] of Object.entries(colors || {}))
    if (/^#[0-9a-f]{6}$/i.test(value))
      document.documentElement.style.setProperty(`--${key}`, value);
}
async function requestImport(type: string) {
  if (!native) {
    (
      document.querySelector(
        type === "folder" ? "#folder-input" : "#html-input",
      ) as HTMLInputElement
    ).click();
    return;
  }
  busy = true;
  try {
    const added = await bridge("import", { type });
    pages.unshift(...added);
    if (view === "builder" && added.length) {
      draft.pageId = added[0].id;
      draft.name = added[0].title;
    }
    render();
    if (added.length) toast(`${added.length} ${t.pages} · ${t.local}`);
  } catch (err) {
    toast(String(err));
  } finally {
    busy = false;
  }
}
async function keyAction(action: string) {
  if (!native) {
    toast(t.previewNote);
    return;
  }
  modal(
    `<div class="modal-illustration">${ic("key-round")}</div><h2>${action === "export-key" ? t.keyExport : t.keyImport}</h2><p class="muted">${t.keyExportHelp}</p><label class="field">${t.keyPassword}<input id="key-password" type="password" minlength="12" autocomplete="new-password"></label><button class="button primary full" id="key-confirm">${t.understood}</button>`,
  );
  document
    .querySelector("#key-confirm")!
    .addEventListener("click", async () => {
      const password = (
        document.querySelector("#key-password") as HTMLInputElement
      ).value;
      if (password.length < 12) {
        toast(t.keyPassword);
        return;
      }
      closeModal();
      try {
        await bridge(action, { password });
        toast(
          language === "fa" ? "انجام شد." : "Signing key operation completed.",
        );
      } catch (err) {
        toast(String(err));
      }
    });
}
document.addEventListener("click", async (ev) => {
  const el = (ev.target as HTMLElement).closest<HTMLElement>(
    "button,[data-view],.brand",
  );
  if (!el) return;
  try {
    if (el.matches(".brand")) {
      ev.preventDefault();
      view = "library";
      render();
      return;
    }
    if (el.dataset.view) {
      view = el.dataset.view;
      render();
      window.scrollTo(0, 0);
      return;
    }
    if (el.dataset.lang) {
      setLanguage(el.dataset.lang);
      return;
    }
    if (el.dataset.filter) {
      filter = el.dataset.filter;
      render();
      return;
    }
    if (el.dataset.folder !== undefined) {
      folder = el.dataset.folder;
      render();
      return;
    }
    if (el.dataset.open) {
      await openPage(el.dataset.open);
      return;
    }
    if (el.dataset.permissions) {
      permissions(el.dataset.permissions);
      return;
    }
    if (el.dataset.buildPage) {
      const p = pages.find((p) => p.id === el.dataset.buildPage)!;
      draft = { ...draft, pageId: p.id, name: p.title, network: p.network };
      view = "builder";
      render();
      return;
    }
    if (el.dataset.savePage) {
      const id = el.dataset.savePage;
      const network = (
        document.querySelector("#page-network") as HTMLInputElement
      ).checked;
      const cors = (document.querySelector("#page-cors") as HTMLInputElement)
        .checked;
      if (native) await bridge("policy", { id, network, cors });
      pages = pages.map((p) =>
        p.id === id ? applyPolicy({ ...p, cors }, "network", network) : p,
      );
      persist();
      render();
      toast(t.save);
      return;
    }
    if (el.dataset.remove) {
      if (!confirm(t.confirmRemove)) return;
      const id = el.dataset.remove;
      if (native) await bridge("remove", { id });
      const removed = pages.find((p) => p.id === id) as
        (Page & { root?: string }) | undefined;
      pages = pages.filter((p) => p.id !== id);
      persist();
      if (
        !native &&
        removed?.root &&
        !pages.some(
          (p) => (p as Page & { root?: string }).root === removed.root,
        )
      ) {
        const db = await openDb();
        await new Promise<void>((resolve, reject) => {
          const tx = db.transaction("files", "readwrite");
          const store = tx.objectStore("files");
          const req = store.openKeyCursor(
            IDBKeyRange.bound(removed.root + "/", removed.root + "/\uffff"),
          );
          req.onsuccess = () => {
            const cursor = req.result;
            if (cursor) {
              store.delete(cursor.primaryKey);
              cursor.continue();
            }
          };
          tx.oncomplete = () => resolve();
          tx.onerror = () => reject(tx.error);
        });
        db.close();
      }
      render();
      return;
    }
    if (el.dataset.shortcut) {
      if (native) {
        await bridge("shortcut", { id: el.dataset.shortcut });
        toast(
          language === "fa"
            ? "درخواست به لانچر ارسال شد."
            : "Shortcut request sent to your launcher.",
        );
      } else toast(t.previewNote);
      return;
    }
    switch (el.dataset.action) {
      case "language":
        setLanguage(language === "en" ? "fa" : "en");
        break;
      case "how":
        how();
        break;
      case "notices":
        modal(
          `<h2>${language === "fa" ? "مجوزهای وابستگی‌ها" : "Third-party notices"}</h2><pre class="legal-text">${e(notices)}</pre>`,
        );
        break;
      case "close":
        closeModal();
        break;
      case "folders":
        folderMode = !folderMode;
        folder = "";
        render();
        break;
      case "folder-back":
        folder = "";
        render();
        break;
      case "import-html":
        await requestImport("html");
        break;
      case "import-folder":
        await requestImport("folder");
        break;
      case "icon":
        (document.querySelector("#icon-input") as HTMLInputElement).click();
        break;
      case "export-key":
      case "import-key":
        await keyAction(el.dataset.action);
        break;
      case "build": {
        const error = validateBuild(draft);
        if (error) {
          toast(error);
          break;
        }
        if (!native) {
          toast(t.previewNote);
          break;
        }
        busy = true;
        render();
        try {
          await bridge("build", { ...draft, icon: iconData });
          toast(
            language === "fa"
              ? "APK امضا و ذخیره شد."
              : "Your signed APK has been saved.",
          );
        } finally {
          busy = false;
          render();
        }
        break;
      }
    }
  } catch (err) {
    toast(String(err));
  }
});
document.addEventListener("keydown", (ev) => {
  if (ev.key === "Escape") closeModal();
  if (
    ev.key === "/" &&
    !["INPUT", "TEXTAREA"].includes((ev.target as HTMLElement).tagName)
  ) {
    ev.preventDefault();
    document.querySelector<HTMLInputElement>("#search")?.focus();
  }
  if (ev.key === "Tab" && document.querySelector(".modal")) {
    const nodes = [
      ...document.querySelectorAll<HTMLElement>(
        ".modal button,.modal input,.modal iframe,.modal select",
      ),
    ].filter((n) => !n.hasAttribute("disabled"));
    if (!nodes.length) return;
    if (ev.shiftKey && document.activeElement === nodes[0]) {
      ev.preventDefault();
      nodes.at(-1)?.focus();
    } else if (!ev.shiftKey && document.activeElement === nodes.at(-1)) {
      ev.preventDefault();
      nodes[0].focus();
    }
  }
});
async function init() {
  if (native) {
    try {
      const result = await bridge("init");
      pages = result.pages;
      if (localStorage.getItem("folio-dynamic") !== "false")
        applyColors(result.colors);
    } catch (err) {
      toast(String(err));
    }
  } else seed();
  render();
}
init();
