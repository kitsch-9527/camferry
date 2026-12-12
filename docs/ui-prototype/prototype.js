"use strict";

const icons = {
  camera: '<rect x="3" y="6" width="18" height="14" rx="3"/><path d="M8 6l1.5-2h5L16 6"/><circle cx="12" cy="13" r="3.5"/>',
  gallery: '<rect x="5" y="3" width="16" height="16" rx="2.5"/><path d="M2 7v13a2 2 0 002 2h13M5 15l4-4 4 4 3-3 5 5"/><circle cx="16" cy="8" r="1"/>',
  image: '<rect x="3" y="3" width="18" height="18" rx="3"/><circle cx="15.5" cy="8.5" r="1.5"/><path d="M3 16l5-5 5 5 2-2 6 5"/>',
  tasks: '<rect x="5" y="4" width="14" height="17" rx="2"/><path d="M9 4V3h6v3H9zM9 11l1 1 3-3m-4 7h6"/>',
  menu: '<circle cx="12" cy="5" r="1" fill="currentColor"/><circle cx="12" cy="12" r="1" fill="currentColor"/><circle cx="12" cy="19" r="1" fill="currentColor"/>',
  wifi: '<path d="M3 8a14 14 0 0118 0M6 11.5a9 9 0 0112 0m-9 3.5a4.5 4.5 0 016 0m-3 3.5h.01"/>',
  'wifi-off': '<path d="M3 8a14 14 0 012-1.4m3.7-1.3A14 14 0 0121 8M6 11.5l1-.7m5.4-1.5a9 9 0 015.6 2.2M9 15a4.5 4.5 0 014.2-.8m-1.2 4.3h.01M3 3l18 18"/>',
  'arrow-right': '<path d="M4 12h16m-6-6 6 6-6 6"/>',
  back: '<path d="M20 12H4m6-6-6 6 6 6"/>',
  chevron: '<path d="m9 6 6 6-6 6"/>',
  previous: '<path d="m15 6-6 6 6 6"/>',
  down: '<path d="m6 9 6 6 6-6"/>',
  up: '<path d="m6 15 6-6 6 6"/>',
  close: '<path d="m6 6 12 12m0-12L6 18"/>',
  check: '<path d="m4 12 5 5L20 6"/>',
  select: '<rect x="3.5" y="3.5" width="17" height="17" rx="3" stroke-dasharray="3 3"/><path d="m8 12 3 3 5-6"/>',
  all: '<rect x="6" y="6" width="15" height="15" rx="2"/><path d="M3 17V5a2 2 0 012-2h12m-6 10 2 2 4-4"/>',
  grid: '<rect x="4" y="4" width="6" height="6" rx="1"/><rect x="14" y="4" width="6" height="6" rx="1"/><rect x="4" y="14" width="6" height="6" rx="1"/><rect x="14" y="14" width="6" height="6" rx="1"/>',
  list: '<path d="M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01"/>',
  import: '<path d="M12 3v12m-5-5 5 5 5-5M4 16v3a2 2 0 002 2h12a2 2 0 002-2v-3"/>',
  refresh: '<path d="M20 10a8 8 0 10-1 7m1-12v5h-5"/>',
  moon: '<path d="M20.7 14A8.8 8.8 0 0110 3.3 9 9 0 1020.7 14Z"/>',
  zoom: '<circle cx="10" cy="10" r="6"/><path d="m15 15 5 5M7 10h6m-3-3v6"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M19 5l-1.5 1.5m-11 11L5 19"/>',
  sliders: '<path d="M4 6h5m4 0h7M4 12h9m4 0h3M4 18h2m4 0h10M9 4v4m4 2v4m-7 2v4"/>',
  alert: '<path d="M10 4a2 2 0 014 0l7 13a2 2 0 01-2 3H5a2 2 0 01-2-3zm2 5v4m0 3h.01"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  folder: '<path d="M3 6a2 2 0 012-2h5l2 3h7a2 2 0 012 2v9a2 2 0 01-2 2H5a2 2 0 01-2-2Z"/>',
  share: '<circle cx="18" cy="5" r="3"/><circle cx="6" cy="12" r="3"/><circle cx="18" cy="19" r="3"/><path d="m9 10 6-3m-6 7 6 3"/>',
  open: '<path d="M13 5h6v6m0-6-9 9m8 0v5H5V6h5"/>',
  help: '<circle cx="12" cy="12" r="9"/><path d="M9 9a3 3 0 016 0c0 2-3 2-3 4m0 3h.01"/>',
  settings: '<circle cx="12" cy="12" r="3"/><path d="m10 3-.5 2.5L7 7l-2.5-.7-2 3.4L4.5 12l-2 2.3 2 3.4L7 17l2.5 1.5.5 2.5h4l.5-2.5L17 17l2.5.7 2-3.4-2-2.3 2-2.3-2-3.4L17 7l-2.5-1.5L14 3z"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5m0-8h.01"/>',
  code: '<path d="m8 6-6 6 6 6m8-12 6 6-6 6m-3-14-2 16"/>',
  trash: '<path d="M3 6h18M9 6V3h6v3m4 0-1 15H6L5 6m5 4v7m4-7v7"/>'
};

const icon = name => '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + icons[name] + '</svg>';
const $ = id => document.getElementById(id);
const attr = value => String(value).replace(/[&<>"']/g, token => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[token]);
const image = p => '<span class="image" style="--x:' + p.x + '%;--y:' + p.y + '%"></span>';
const iconButton = (name, label, action, disabled = false) => '<button type="button" class="icon-button" data-action="' + action + '" aria-label="' + label + '" title="' + label + '"' + (disabled ? ' disabled' : '') + '>' + icon(name) + '</button>';
const btn = (label, action, style = "", name = "", disabled = false) => '<button type="button" class="' + (style === "text" ? "text-button" : "btn " + style) + '" data-action="' + action + '"' + (disabled ? ' disabled' : '') + '>' + (name ? icon(name) : '') + label + '</button>';
const row = (name, label, detail, action) => '<button type="button" class="list-row" data-action="' + action + '"><span class="row-glyph">' + icon(name) + '</span><span><b>' + label + '</b><small>' + detail + '</small></span>' + icon("chevron") + '</button>';
const banner = (title, detail, actions = "", error = false) => '<div class="banner' + (error ? ' error' : '') + '"><strong>' + title + '</strong><p>' + detail + '</p>' + actions + '</div>';
const section = title => '<h2 class="section-title">' + title + '</h2>';
const content = html => '<div class="content">' + html + '</div>';
const empty = (name, title, detail, actions = "") => content('<div class="empty"><span class="device-glyph">' + icon(name) + '</span><h1>' + title + '</h1><p>' + detail + '</p>' + actions + '</div>');
const formats = { jpg: "JPG", raw: "RAW", both: "JPG + RAW" };
const photoData = [
  ["山间站台的红色列车", ["jpg", "raw"]], ["木门和浅色外墙", ["jpg", "raw"]],
  ["落日下的云海与山峰", ["jpg"]], ["长满苔藓的林间小径", ["jpg", "raw"]],
  ["溪畔的橙色枫叶", ["jpg", "raw"]], ["沙丘和海岸", ["jpg"]],
  ["雨巷中的撑伞行人", ["jpg", "raw"]], ["木屋亮着灯的窗户", ["jpg", "raw"]],
  ["傍晚湖畔的富士山", []]
];
const photos = Array.from({length: 18}, (_, id) => {
  const tile = id % 9;
  return { id, name: "P" + (103248 - id), alt: photoData[tile][0], available: photoData[tile][1],
    day: id < 9 ? "12 月 6 日" : "12 月 5 日", x: tile % 3 * 50, y: Math.floor(tile / 3) * 50 };
});
const scenes = [
  ["connected", "camera", "已连接相机"], ["weak-preview", "image", "弱网照片预览"],
  ["download-notice", "import", "下载进度通知"], ["offline", "wifi", "首次连接"],
  ["playback", "image", "相机未进入回放"], ["lost", "wifi-off", "选片时断线"],
  ["permission", "folder", "保存权限待授权"], ["space", "alert", "手机空间不足"],
  ["partial", "tasks", "导入部分失败"], ["empty", "gallery", "相机相册为空"]
];
const featureLinks = [
  ["updates", "info", "应用更新", "检查、下载与安装"],
  ["devices", "code", "插件管理", "安装、启用与更新"],
  ["storage", "folder", "文件路径设置", "JPG 和 RAW 保存位置"],
  ["logs", "help", "日志脱敏导出", "预览、复制与保存"]
];
const primary = { camera: "相机", gallery: "已导入", tasks: "任务" };
const secondary = {
  settings: "设置", storage: "导入与存储", devices: "设备与插件", advanced: "连接设置",
  updates: "应用更新", logs: "连接诊断", "log-preview": "脱敏日志预览", "task-detail": "任务详情"
};
const initialSettings = () => ({
  defaultFormat: "jpg", rawPath: "", ip: "", official: true, adapter: true, auto: true, channel: "稳定版",
  repo: "kitsch-9527/camferry", version: "0.4.0", lastCheck: "", update: "idle",
  adapterVersion: 1, pluginCatalog: "idle", updatePercent: 0
});
function freshState() {
  return {
    tab: "camera", source: "lumix", stack: [], connection: "connected", scenario: "connected", selected: new Set(),
    selecting: false, cameraFilter: "all", galleryFilter: "all", cameraList: false, galleryList: false,
    scroll: { camera: 0, gallery: 0, tasks: 0 }, visibleCount: 9, viewer: null, previewFormat: "jpg",
    weakPreview: false, simulatePreviewFailure: false,
    hiddenRecords: new Set(), files: new Map([[1, new Set(["jpg"])], [4, new Set(["jpg", "raw"])], [7, new Set(["jpg"])]]),
    tasks: [], nextTask: 1, detail: null, sheet: null, sheetPhotoIds: [], format: "jpg", shadeOpen: false,
    access: "ok", settings: initialSettings(), recording: false, log: [], theme: "light"
  };
}
let state = freshState();
let connectTimer;
let taskTimer;
let downloadTimer;
let checkTimer;
let noticeTimer;
let dialogTrigger;
const V = $("view");

function savedFor(p) { return state.files.get(p.id) || new Set(); }
function availableLabel(values) { return values.length ? values.map(type => formats[type]).join(" + ") : "无可用原件"; }
function cameraPhotos() { return state.source === "demo" ? photos.slice(9) : photos; }
function sourceName() { return state.source === "demo" ? "演示适配器" : "LUMIX GX85"; }
function visiblePhotos(local) {
  if (local) return photos.filter(p => state.files.has(p.id) && (state.galleryFilter === "all" || savedFor(p).has(state.galleryFilter)));
  if (state.scenario === "empty") return [];
  return cameraPhotos().slice(0, state.visibleCount).filter(p => state.cameraFilter === "all" || (state.cameraFilter === "available" ? p.available.length : !p.available.length));
}
function chips(local) {
  const values = local ? [["all", "全部"], ["jpg", "JPG"], ["raw", "RAW"]] : [["all", "全部"], ["available", "可导入"], ["unsupported", "不可导入"]];
  const selected = local ? state.galleryFilter : state.cameraFilter;
  return '<div class="chips" role="group" aria-label="筛选照片">' + values.map(([key, label]) =>
    '<button type="button" class="chip" aria-pressed="' + (selected === key) + '" data-action="filter:' + key + '"><span>' +
    (selected === key ? icon("check") : '') + label + '</span></button>').join("") + '</div>';
}
function photoTile(p, local, list) {
  const selected = state.selected.has(p.id);
  const saved = state.hiddenRecords.has(p.id) && !local ? new Set() : savedFor(p);
  const selectable = !local && state.selecting;
  const label = availableLabel(local ? [...saved] : p.available);
  const caption = p.name + " " + p.alt + "，" + label + (!local && saved.size ? "，已导入 " + availableLabel([...saved]) : "");
  return '<button type="button" class="photo" data-photo="' + p.id + '" data-action="photo:' + p.id + '" aria-label="' + caption + '"' +
    (selectable ? ' aria-pressed="' + selected + '"' : '') + (selectable && !p.available.length ? ' disabled' : '') + '>' +
    image(p) + (list ? '<span class="meta"><b>' + p.name + '</b><small>' + label +
      (!local && saved.size ? ' · 已导入' : '') + '</small></span>' : '<span class="format-badge">' + label + '</span>' +
      (!local && saved.size ? '<span class="saved-badge">' + icon("check") + '已导入</span>' : '')) +
    (selectable && p.available.length ? '<span class="select-mark">' + icon("check") + '</span>' : '') + '</button>';
}
function gallery(local) {
  const items = visiblePhotos(local);
  const list = local ? state.galleryList : state.cameraList;
  let html = "";
  for (const day of new Set(items.map(p => p.day))) {
    const group = items.filter(p => p.day === day);
    html += '<h2 class="group-heading">' + day + '<span>· ' + group.length + ' 张</span></h2>' +
      '<div class="photo-' + (list ? 'list' : 'grid') + '">' + group.map(p => photoTile(p, local, list)).join("") + '</div>';
  }
  if (!items.length) html += '<p class="settings-copy">当前筛选条件下暂无照片。</p>';
  if (!local && state.scenario !== "empty" && state.visibleCount < cameraPhotos().length) {
    html += '<div class="pagination"><small>已加载 ' + state.visibleCount + ' / ' + cameraPhotos().length + ' 张</small>' +
      btn("加载更早的照片", "load-more", "text", "down", state.connection !== "connected") + '</div>';
  }
  return html;
}
function camera() {
  if (state.connection === "offline") {
    return empty("camera", "连接你的相机", "开启相机的 Wi-Fi，把手机连到相机热点，即可浏览和导入照片。",
      btn("连接相机", "connect-help", "", "wifi") + btn("设备与协议", "push:devices", "text"));
  }
  if (state.connection === "detecting") return empty("wifi", "正在查找相机", "正在通过相机 Wi-Fi 查找可用设备。", btn("取消", "disconnect", "text"));
  if (state.connection === "approve") return empty("camera", "在相机上确认连接", "请在 LUMIX GX85 上按 MENU/SET 允许访问。确认后继续查看相册。", btn("已在相机确认", "connect-complete") + btn("取消", "disconnect", "text"));
  if (state.connection === "playback") {
    return empty("image", "请切换相机到回放", "按下相机上的回放键，再重新加载照片。", btn("重新加载", "connect-complete", "", "refresh") + btn("连接诊断", "push:logs", "text"));
  }
  if (state.connection === "failed") {
    return empty("wifi-off", "找不到相机", "确认相机已开启 Wi-Fi，且手机已连上相机热点。", btn("重新连接", "connect-help", "", "wifi") + btn("连接诊断", "push:logs", "text"));
  }
  const lost = state.connection === "lost";
  const noPhotos = state.scenario === "empty";
  const device = '<button type="button" class="device-card" data-action="device"><span class="device-glyph">' + icon("camera") +
    '</span><span class="device-label"><strong>' + sourceName() + '</strong><small><span class="dot"></span>' +
    (lost ? "相机已断开" : "Wi-Fi 已连接") + (state.source === "demo" ? ' · 示例协议' : ' · DMC-GX85') + '</small></span>' + icon("chevron") + '</button>';
  return content((lost ? banner("相机连接已中断", "已加载的照片和选中项仍可查看。", btn("重新连接", "reconnect", "text", "wifi") + btn("诊断", "push:logs", "text")) : '') +
    (state.selecting ? '' : device) + '<div class="title-line"><div><h1>相机相册</h1><p>' + (noPhotos ? 0 : cameraPhotos().length) +
    ' 张照片</p></div><div class="title-actions">' + iconButton(state.cameraList ? "grid" : "list", state.cameraList ? "切换到宫格" : "切换到列表", "layout") +
    (!state.selecting ? iconButton("select", "选择照片", "select", lost || noPhotos) : '') + '</div></div>' + (noPhotos ? '<div class="empty"><span class="device-glyph">' + icon("image") + '</span><h1>相机里还没有照片</h1><p>拍摄完成后，重新加载相机相册。</p>' + btn("重新加载", "refresh-view", "text", "refresh") + '</div>' : chips(false) + gallery(false)));
}
function localGallery() {
  if (!state.files.size) return empty("gallery", "还没有已导入的照片", "从相机导入后，你可以在这里离线查看。", btn("前往相机", "route:camera", "", "camera"));
  return content('<div class="title-line"><div><h1>手机相册</h1><p>' + state.files.size + ' 张照片 · 可离线查看</p></div><div class="title-actions">' +
    iconButton(state.galleryList ? "grid" : "list", state.galleryList ? "切换到宫格" : "切换到列表", "layout") +
    iconButton("refresh", "刷新已导入相册", "refresh-gallery") + '</div></div>' + chips(true) + gallery(true));
}

const taskLabels = { queued: "排队中", active: "导入中", complete: "已完成", partial: "部分失败", failed: "导入失败", cancelled: "已取消" };
const busy = task => task.status === "active" || task.status === "queued";
const failed = task => task.jobs.filter(job => job.status === "failed");
const imported = task => task.jobs.filter(job => job.status === "saved").length;
function notificationItems() {
  const ongoing = state.tasks.filter(busy);
  const latestResult = state.tasks.find(task => !busy(task));
  const relatedTasks = latestResult ? [...ongoing, latestResult] : ongoing;
  const items = relatedTasks.map(task => {
    const saved = imported(task);
    const total = task.jobs.length;
    const errors = failed(task).length;
    const meta = task.status === "queued" ? total + " 个文件 · 等待导入" :
      task.status === "active" ? "已保存 " + saved + " / " + total + " 个文件" + (errors ? " · 失败 " + errors : "") :
      "已保存 " + saved + " 个文件" + (errors ? " · " + errors + " 个失败" : "");
    return {
      key: "task-" + task.id + "-" + task.status,
      active: busy(task),
      title: task.status === "active" ? "正在导入 " + task.photoCount + " 张照片" :
        task.status === "complete" ? "照片导入完成" : "照片导入 · " + taskLabels[task.status],
      meta, percent: task.status === "active" ? Math.min(99, Math.round((saved + errors) / total * 100)) : null,
      open: "notification-task:" + task.id,
      actions: busy(task) ? btn("取消导入", "notification-cancel:" + task.id, "text") :
        errors ? btn("重试失败项", "retry-task:" + task.id, "text") : ""
    };
  });
  const update = state.settings.update;
  if (["downloading", "ready", "error"].includes(update)) {
    items.unshift({
      key: "update-" + update,
      title: update === "downloading" ? "正在下载应用更新" : update === "ready" ? "更新包已下载" : "更新下载失败",
      meta: update === "ready" ? "CamFerry 0.5.0 · 点按继续安装" :
        update === "error" ? "CamFerry 0.5.0 · 点击打开更新页" : "CamFerry 0.5.0",
      active: update === "downloading",
      percent: update === "downloading" ? state.settings.updatePercent : null,
      open: "notification-update",
      actions: update === "error" ? btn("重新下载", "download-update", "text") : ""
    });
  }
  return items;
}
function systemNote(item) {
  return '<article class="system-note"><button type="button" class="system-note-main" data-action="' + item.open + '">' +
    '<span class="system-note-icon">' + icon(item.active ? "import" : "info") + '</span>' +
    '<span class="system-note-copy"><small>CamFerry</small><strong>' + item.title + '</strong></span>' +
    '<span class="system-note-percent"></span><span class="system-note-meta"></span>' +
    (item.percent !== null ? '<progress class="progress system-note-progress" max="100" aria-label="' + item.title + '的进度"></progress>' : '') +
    '</button>' + (item.actions ? '<div class="system-note-actions">' + item.actions + '</div>' : '') + '</article>';
}
function paintSystemNotices() {
  const list = notificationItems();
  const marker = $("status-downloads");
  const active = list.some(item => item.active);
  const markerKind = active ? "import" : list.length ? "info" : "";
  if (marker.dataset.kind !== markerKind) {
    marker.dataset.kind = markerKind;
    marker.innerHTML = markerKind ? icon(markerKind) : "";
  }
  if (!state.shadeOpen) return;
  const panel = $("shade-notifications");
  const signature = list.map(item => item.key + ":" + item.title).join("|");
  if (panel.dataset.signature !== signature) {
    const action = document.activeElement?.dataset.action;
    panel.dataset.signature = signature;
    panel.innerHTML = list.length ? list.map(systemNote).join("") : '<p class="shade-empty">暂无通知</p>';
    if (action) panel.querySelector('[data-action="' + CSS.escape(action) + '"]')?.focus({preventScroll: true});
  }
  Array.from(panel.querySelectorAll(".system-note")).forEach((card, index) => {
    const item = list[index];
    card.querySelector(".system-note-meta").textContent = item.meta;
    const progress = card.querySelector("progress");
    if (progress) {
      card.querySelector(".system-note-percent").textContent = item.percent + "%";
      progress.value = item.percent;
    }
  });
}
function setShade(open, restoreFocus = true) {
  if (state.shadeOpen === open) return;
  if (open) closeSheet();
  state.shadeOpen = open;
  const shade = $("shade");
  const trigger = document.querySelector(".system-shade-trigger");
  shade.hidden = !open;
  trigger.setAttribute("aria-expanded", String(open));
  Array.from($("app").children).forEach(child => {
    if (child !== shade) child.inert = open;
  });
  if (open) {
    paintSystemNotices();
    $("shade-title").focus({preventScroll: true});
  } else if (restoreFocus) trigger.focus({preventScroll: true});
}
function taskActions(task, details = false) {
  let actions = details ? '' : btn("任务详情", "task:" + task.id, "text");
  if (busy(task)) actions += btn("取消导入", "cancel-task:" + task.id, "text");
  if (failed(task).length && !busy(task)) actions += btn("重试失败项", "retry-task:" + task.id, "tonal", "refresh");
  if (task.status === "complete") actions += btn("查看已导入", "route:gallery", "text");
  return actions;
}
function taskCard(task, details = false) {
  const count = imported(task);
  return '<article class="task-card"><div class="task-head"><span class="row-glyph">' + icon(task.status === "complete" ? "check" : "import") +
    '</span><div><h2>导入 ' + task.photoCount + ' 张照片</h2><p>' + formats[task.format] + ' · ' + task.jobs.length + ' 个文件</p></div><span class="state-tag' +
    (failed(task).length ? ' error' : '') + '">' + taskLabels[task.status] + '</span></div>' +
    (task.status === "active" ? '<progress class="progress" value="' + count + '" max="' + task.jobs.length + '" aria-label="已保存文件"></progress>' : '') +
    '<p>已保存 ' + count + ' / ' + task.jobs.length + ' 个文件' + (failed(task).length ? ' · ' + failed(task).length + ' 个失败' : '') +
    '</p><div class="task-action">' + taskActions(task, details) + '</div></article>';
}
function tasks() {
  if (state.tasks.length === 0) return empty("tasks", "暂无导入任务", "选好照片并开始导入后，可在这里查看进度和结果。", btn("前往相机", "route:camera", "", "camera"));
  const current = state.tasks.filter(busy);
  const ended = state.tasks.filter(t => !busy(t));
  return content((current.length ? section("正在进行") + current.map(taskCard).join("") : '') +
    (ended.length ? section("最近任务") + ended.map(taskCard).join("") : ''));
}
function taskDetail() {
  const task = state.tasks.find(t => t.id === state.detail);
  if (!task) return empty("tasks", "任务不可用", "返回任务列表查看当前导入记录。");
  const states = { saved: "已保存", waiting: "等待导入", failed: "连接中断 · 导入失败", cancelled: "已取消" };
  return content(taskCard(task, true) + section("文件明细") + task.jobs.map(job =>
    '<div class="form-line"><span>' + photos[job.photo].name + (job.type === "jpg" ? ".JPG" : ".RW2") + '</span><span>' + states[job.status] + '</span></div>').join(""));
}
function radioFormats(name, current, disabled = []) {
  return '<fieldset class="format-options"><legend>文件格式</legend>' + Object.entries(formats).map(([key, nameText]) =>
    '<label class="format-option"><input type="radio" name="' + name + '" value="' + key + '"' +
    (current === key ? ' checked' : '') + (disabled.includes(key) ? ' disabled' : '') + '>' + nameText + '</label>').join("") + '</fieldset>';
}
function rawPath() { return attr(state.settings.rawPath || "Pictures/GX85Sync（必要时回退到 Download/GX85Sync）"); }
function destination(name, label, detail, other) {
  return '<div class="destination"><div class="task-head"><span class="row-glyph">' + icon(name) +
    '</span><div><h2>' + label + '</h2><p>' + detail + '</p></div></div>' + other + '</div>';
}
function settingsView(page) {
  const s = state.settings;
  if (page === "settings") {
    return content(section("设备") + row("camera", "设备与插件", "LUMIX GX85 · 管理协议适配器", "push:devices") +
      row("wifi", "连接设置", "相机 IP 和访问模式", "push:advanced") +
      section("存储与外观") + row("folder", "导入与存储", formats[s.defaultFormat] + " · 管理保存位置", "push:storage") +
      row(state.theme === "light" ? "moon" : "sun", "外观", state.theme === "light" ? "浅色" : "深色", "theme") +
      section("帮助与关于") + row("info", "应用更新", "CamFerry " + s.version, "push:updates") +
      row("help", "连接诊断与脱敏日志", "记录、预览和导出", "push:logs") +
      row("sliders", "演示场景", "切换连接和导入状态", "scenarios"));
  }
  if (page === "storage") {
    return content(section("保存位置") +
      destination("gallery", "JPG · 系统相册", "Pictures/GX85Sync", '<p class="settings-copy">导入的 JPG 会出现在手机的系统相册。</p>') +
      destination("folder", "RAW · " + (s.rawPath ? "自选目录" : "默认目录"), rawPath(),
        '<div class="task-action">' + (s.rawPath ? btn("恢复默认目录", "confirm-raw-reset", "text") : '') +
        btn("选择目录", "raw-folder", "tonal", "folder") + '</div>') +
      section("默认导入格式") + '<div class="settings-box">' + radioFormats("default-format", s.defaultFormat) + '</div>' +
      section("导入记录") + '<p class="settings-copy">清除后，相机相册会重新计算已导入标记。手机中保存的文件仍可查看。</p>' +
      btn("清除导入记录", "clear-records", "outline", "trash"));
  }
  if (page === "advanced") {
    return content('<form id="connection-form"><label class="field">相机 IP <input name="ip" inputmode="decimal" placeholder="自动发现" value="' + attr(s.ip) + '"></label>' +
      '<label class="form-line">官方 App 访问模式（accctrl）<input type="checkbox" name="official"' + (s.official ? " checked" : "") + '></label>' +
      '<p class="settings-copy">自动发现失败时可指定 IP。启用官方模式后，会在支持的相机上申请访问权限。</p>' +
      '<div class="task-action">' + btn("恢复默认", "connection-reset", "text") + '<button type="submit" class="btn">保存设置</button></div></form>' +
      section("当前会话") + btn("释放相机访问", "disconnect-confirm", "outline", "wifi-off"));
  }
  if (page === "devices") {
    const installed = s.adapter !== null;
    const catalog = s.pluginCatalog === "ready" ? row("import", "演示适配器 · 构建 2",
      !installed ? "可安装 · JPG / RAW" : s.adapterVersion < 2 ? "有更新 · 当前构建 " + s.adapterVersion : "已安装 · 最新构建", "plugin-release") : "";
    return content('<div class="feature-summary"><div class="task-head"><span class="row-glyph">' + icon("code") +
      '</span><div><h2>相机协议插件</h2><p>' + (installed ? "1 个已装插件" : "暂无已装插件") +
      ' · 1 个内置协议</p></div></div>' + btn("选择本地 APK", "local-apk", "tonal", "open") + '</div>' +
      section("已安装插件") + (installed ? row("code", "演示适配器", "构建 " + s.adapterVersion +
        " · " + (s.adapter ? "已启用" : "已停用"), "adapter-manage") : '<p class="settings-copy">可从插件目录获取，或选择手机中的 APK。</p>') +
      section("插件目录") + catalog + btn(s.pluginCatalog === "ready" ? "刷新插件目录" : "检查插件与更新", "check-plugins", "text", "refresh") +
      section("内置协议") + row("camera", "LUMIX Image App", "Panasonic LUMIX DMC-GX85 · JPG / RW2", "adapter-info"));
  }
  if (page === "updates") {
    const buttons = { error: banner("更新包下载失败", "检查网络连接后重试。", btn("重新下载", "download-update", "text", "refresh"), true), idle: btn("检查更新", "check-update", "", "refresh"),
      checking: '<progress class="progress" aria-label="正在检查更新"></progress><p class="settings-copy" role="status">正在检查更新…</p>',
      available: banner("发现新版本 0.5.0", "可先查看版本变更和安装要求。", btn("查看更新说明", "release", "text", "info")),
      downloading: '<progress id="update-progress" class="progress" max="100" value="' + s.updatePercent + '" aria-label="正在下载更新"></progress>' +
        '<p class="settings-copy">正在下载更新包 · <span id="update-percent">' + s.updatePercent + '%</span></p>' + btn("模拟网络中断", "update-error", "text"),
      ready: btn("继续安装", "install-update", "", "open"), installed: btn("检查更新", "check-update", "", "refresh") };
    return content('<div class="feature-summary"><div class="task-head"><img class="brand-mark" src="../frame-import-icon-concept.png" alt=""><div><h2>CamFerry ' + s.version +
      '</h2><p>' + (s.lastCheck ? "上次检查 · " + attr(s.lastCheck) : "尚未检查更新") + '</p></div></div>' + buttons[s.update] + '</div>' +
      section("更新偏好") + '<label class="form-line">自动检查更新<input type="checkbox" name="auto-update"' + (s.auto ? " checked" : "") + '></label>' +
      '<label class="field">更新通道<select name="release-channel">' +
      ["稳定版", "预览版"].map(channel => '<option' + (channel === s.channel ? ' selected' : '') + '>' + channel + '</option>').join("") +
      '</select></label><form id="repo-form"><label class="field">更新来源（GitHub 用户名/仓库名）<input name="repo" placeholder="owner/repository" value="' + attr(s.repo) +
      '"></label><button type="submit" class="btn outline">保存更新来源</button></form>' +
      '<div class="feature-demo">' + btn("体验下载失败", "demo-update-error", "text", "alert") + '</div>');
  }
  if (page === "logs") {
    return content(state.connection === "lost" || state.connection === "failed" ? banner("最近错误：连接中断", "阶段 · 相机 Wi-Fi / 目录读取", "", true) : '') +
      content('<div class="feature-summary"><div class="task-head"><span class="row-glyph">' + icon("help") +
        '</span><div><h2>' + (state.recording ? "正在记录" : "连接日志") + '</h2><p>' + state.log.length +
        ' 条记录</p></div></div><p class="settings-copy">记录一次连接问题，再预览包含哪些信息。复制和保存使用同一份脱敏内容。</p>' +
        btn(state.recording ? "停止记录" : "开始记录", "record", "", state.recording ? "check" : "clock") + '</div>' +
        row("list", "预览并导出脱敏日志", state.log.length ? "核对脱敏结果" : "记录一次问题或加载示例日志", "push:log-preview") +
        (!state.log.length ? btn("加载示例日志", "sample-log", "tonal", "code") : ""));
  }
  const { text, fields, hiddenCount } = state.logPreview || redactedLog();
  return content((hiddenCount ? banner("已隐藏 " + hiddenCount + " 处信息", fields.join("、") + "已替换为占位符。") :
    '<p class="settings-copy">' + (text ? "当前记录没有标记为敏感的字段。" : "暂无日志。") + '</p>') +
    '<pre class="log-output">' + attr(text || "暂无诊断记录。") + '</pre><div class="task-action">' +
    btn("清空", "clear-log", "text", "trash", !text) + btn("复制脱敏日志", "copy-log", "text", "", !text) +
    btn("导出脱敏日志", "save-log", "tonal", "import", !text) + btn("报告问题", "report", "text", "help") + '</div>');
}

function viewer() {
  const { id, local } = state.viewer;
  const p = photos[id];
  const items = visiblePhotos(local);
  const position = items.findIndex(item => id === item.id);
  const count = !local && state.cameraFilter === "all" ? cameraPhotos().length : items.length;
  const formatsHere = local ? [...savedFor(p)] : p.available;
  const stripStart = Math.max(0, Math.min(position - 2, items.length - 5));
  const strip = local ? "" : '<div class="filmstrip" aria-label="相邻照片">' + items.slice(stripStart, stripStart + 5).map(item =>
    '<button type="button" class="film-frame" data-action="viewer-photo:' + item.id + '" aria-label="查看 ' + item.name +
    (state.selected.has(item.id) ? '，已选中' : '') + '"' + (id === item.id ? ' aria-current="true"' : '') + '>' + image(item) +
    (state.selected.has(item.id) ? '<span class="film-check">' + icon("check") + '</span>' : '') + '</button>').join("") + '</div>';
  const importedFormats = !local && !state.hiddenRecords.has(id) && savedFor(p).size ? ' · 已导入 ' + availableLabel([...savedFor(p)]) : "";
  return '<div class="viewer"><div class="viewer-image" role="img" aria-label="' + p.alt + '"><div class="preview-layers">' +
    image(p) + '<span class="preview-detail" aria-hidden="true"></span></div></div>' +
    '<div class="preview-quality"><span id="preview-status" role="status"></span><span id="preview-action"></span></div>' +
    '<div class="viewer-controls">' + iconButton("previous", "上一张", "viewer-step:-1", position <= 0) +
    '<div><p class="photo-position">' + (position + 1) + ' / ' + count + ' · ' + p.day + '</p><p>' +
    (formatsHere.length ? (local ? formats[state.previewFormat] + ' · ' : '') + availableLabel(formatsHere) + importedFormats : '相机仅提供缩略图') +
    '</p></div>' + iconButton("chevron", "下一张", "viewer-step:1", position >= items.length - 1 && (local || !canLoadMore())) +
    '</div>' + strip + '</div>';
}
function toolbar(page) {
  const cameraBrand = page === "camera" && !state.selecting;
  let title = cameraBrand ? '<img class="brand-mark" src="../frame-import-icon-concept.png" alt=""><h2>CamFerry</h2>' : '<h2>' + (secondary[page] || primary[page]) + '</h2>';
  let back = secondary[page] ? iconButton("back", "返回", "back") : "";
  let actions = secondary[page] ? "" : iconButton("menu", "更多选项", "menu");
  if (state.viewer) {
    title = '<h2>' + photos[state.viewer.id].name + '<small>' + (state.viewer.local ? '手机相册' : '相机相册') + '</small></h2>';
    back = iconButton("back", "关闭照片预览", "back");
    actions = iconButton("zoom", "放大或还原照片", "zoom-photo");
  } else if (page === "camera" && state.selecting) {
    title = '<h2>已选择 ' + state.selected.size + ' 张</h2>';
    back = iconButton("close", "退出多选", "end-selection");
    actions = iconButton("image", "预览已选照片", "view-selection", !state.selected.size) +
      iconButton("all", "全选当前已加载的可导入照片", "select-all");
  }
  return '<header class="topbar' + (back ? ' has-back' : '') + (page === "camera" && state.selecting && !state.viewer ? ' selection' : '') + '">' + back + title + actions + '</header>';
}
function bottom(page) {
  if (state.viewer) {
    const {id, local} = state.viewer;
    if (local) {
      const swap = savedFor(photos[id]).size > 1 ? btn(state.previewFormat === "jpg" ? "切换 RAW" : "切换 JPG", "swap-format", "text") : "";
      return '<div class="action-dock">' + swap + iconButton("open", "在系统查看器打开", "open-photo") + btn("分享", "share-photo", "", "share") + '</div>';
    }
    const selected = state.selected.has(id);
    const count = state.selected.size;
    const toggle = '<button type="button" class="btn outline preview-select" aria-pressed="' + selected +
      '" data-action="preview-select"' + (!photos[id].available.length ? ' disabled' : '') + '>' + icon(selected ? "check" : "select") +
      (selected ? "已选择" : "选择此张") + '</button>';
    return '<div class="action-dock">' + toggle + btn(count ? "导入 " + count + " 张" : "导入此张",
      count ? "import-selection" : "import-single", "", "import", state.connection !== "connected" || !count && !photos[id].available.length) + '</div>';
  }
  if (page === "camera" && state.selecting) {
    return '<div class="action-dock">' + btn("清空", "clear-selection", "text", "", !state.selected.size) +
      btn("导入 " + state.selected.size + " 张", "import-selection", "", "import", !state.selected.size || state.connection !== "connected") + '</div>';
  }
  if (secondary[page]) return "";
  return '<nav class="app-nav" aria-label="应用主导航">' + Object.entries(primary).map(([id, title]) =>
    '<button type="button" data-action="route:' + id + '"' + (id === page ? ' aria-current="page"' : '') + '><span class="nav-icon">' + icon(id === "camera" ? "camera" : id) +
    '</span>' + title + '</button>').join("") + '</nav>';
}
function pageName() { return state.stack.at(-1) || state.tab; }
function render({ scroll, focus = false } = {}) {
  const page = pageName();
  const top = scroll ?? V.scrollTop;
  const active = document.activeElement;
  const action = active?.dataset.action;
  $("app").dataset.theme = state.theme;
  $("toolbar").innerHTML = toolbar(page);
  V.setAttribute("aria-label", state.viewer ? "照片预览" : (primary[page] || secondary[page]));
  const nextZoomPhoto = state.viewer ? state.viewer.id : null;
  if (zoomPhoto !== nextZoomPhoto) {
    zoom = 1;
    photoX = photoY = 0;
    lastTap = null;
    zoomPhoto = nextZoomPhoto;
  }
  photoPointers.clear();
  V.innerHTML = state.viewer ? viewer() : page === "camera" ? camera() : page === "gallery" ? localGallery() :
    page === "tasks" ? tasks() : page === "task-detail" ? taskDetail() : settingsView(page);
  $("app-bottom").innerHTML = bottom(page);
  if (state.viewer) moveImage(V.querySelector(".viewer-image"), zoom, photoX, photoY);
  updatePreview();
  paintSystemNotices();
  V.scrollTop = top;
  document.querySelectorAll(".flow").forEach(b => b.classList.toggle("active", b.dataset.step === state.tab));
  $("scenes").innerHTML = scenarioButtons(false);
  $("feature-links").innerHTML = featureLinks.map(([id, name, label, detail]) =>
    '<button type="button" class="feature-link" data-action="feature:' + id + '"' +
    (page === id || id === "logs" && page === "log-preview" ? ' aria-current="page"' : '') +
    '><span>' + icon(name) + '</span><span><strong>' + label + '</strong><small>' + detail + '</small></span>' + icon("chevron") + '</button>').join("");
  const theme = document.querySelector(".theme-button");
  theme.innerHTML = icon(state.theme === "light" ? "moon" : "sun");
  theme.setAttribute("aria-label", state.theme === "light" ? "切换深色主题" : "切换浅色主题");
  if (focus) V.focus({preventScroll: true});
  else if (action && !document.contains(active) && !$("sheet").open) {
    document.querySelector('[data-action="' + CSS.escape(action) + '"]')?.focus({preventScroll: true});
  }
}
function scenarioButtons(inside) {
  return scenes.map(([key, name, label]) => inside
    ? row(name, label, state.scenario === key ? "当前演示" : "切换到此状态", "scene:" + key)
    : '<button type="button" class="scene" data-action="scene:' + key + '" aria-pressed="' + (state.scenario === key) + '">' + icon(name) + label + '</button>').join("");
}
const previewCache = new Map();
const previewCacheLimit = 6;
let currentPreview;
let adjacentPreview;
let adjacentTimer;

function previewKey(id) { return id % photoData.length; }
function storePreview(key, photo) {
  previewCache.delete(key);
  previewCache.set(key, photo);
  if (previewCache.size > previewCacheLimit) previewCache.delete(previewCache.keys().next().value);
}
function stopPreviewLoad(job) {
  if (!job) return;
  clearTimeout(job.delay);
  job.image.onload = job.image.onerror = null;
  job.image.removeAttribute("src");
}
function stopAdjacentPreview() {
  clearTimeout(adjacentTimer);
  stopPreviewLoad(adjacentPreview);
  adjacentPreview = null;
}
function resetPreviewRequests() {
  stopPreviewLoad(currentPreview);
  currentPreview = null;
  stopAdjacentPreview();
}
function previewFeedback(message, button = "") {
  const status = $("preview-status");
  if (status) status.textContent = message;
  const actions = $("preview-action");
  if (actions) actions.innerHTML = button;
}
function showDetail(photo) {
  const layer = V.querySelector(".preview-detail");
  if (!layer) return;
  layer.replaceChildren(photo);
  layer.dataset.ready = "true";
  previewFeedback("清晰预览");
}
function makePreviewJob(key) {
  const image = new Image();
  image.alt = "";
  image.decoding = "async";
  return { key, image, delay: null };
}
function requestPhoto(job, success, failure) {
  job.image.onload = () => job.image.decode().then(success, failure);
  job.image.onerror = failure;
  job.image.src = "preview/" + job.key + ".webp";
}
function scheduleAdjacentPreview() {
  clearTimeout(adjacentTimer);
  if (!state.viewer || state.weakPreview || state.tasks.some(busy) || (!state.viewer.local && state.connection !== "connected")) return;
  const items = visiblePhotos(state.viewer.local);
  const next = items[items.findIndex(p => p.id === state.viewer.id) + 1];
  if (!next || (!state.viewer.local && !next.available.length)) return;
  const key = previewKey(next.id);
  if (previewCache.has(key) || adjacentPreview?.key === key) return;
  stopAdjacentPreview();
  adjacentTimer = setTimeout(() => {
    const job = makePreviewJob(key);
    adjacentPreview = job;
    job.image.fetchPriority = "low";
    requestPhoto(job, () => {
      if (adjacentPreview !== job) return;
      adjacentPreview = null;
      storePreview(key, job.image);
      if (state.viewer && previewKey(state.viewer.id) === key) {
        showDetail(job.image);
        scheduleAdjacentPreview();
      }
    }, () => {
      if (adjacentPreview !== job) return;
      adjacentPreview = null;
      if (state.viewer && previewKey(state.viewer.id) === key) updatePreview();
    });
  }, 180);
}
function updatePreview() {
  if (!state.viewer) return resetPreviewRequests();
  const { id, local } = state.viewer;
  const key = previewKey(id);
  const photo = photos[id];
  clearTimeout(adjacentTimer);
  if (adjacentPreview && adjacentPreview.key !== key) stopAdjacentPreview();
  if (currentPreview && currentPreview.id !== id) {
    stopPreviewLoad(currentPreview);
    currentPreview = null;
  }
  if (!local && !photo.available.length) return previewFeedback("仅有缩略图");
  if (previewCache.has(key)) {
    const cached = previewCache.get(key);
    storePreview(key, cached);
    showDetail(cached);
    return scheduleAdjacentPreview();
  }
  if (!local && state.connection !== "connected") {
    return previewFeedback("相机已断开，正在显示缩略图", btn("重新连接", "reconnect", "text"));
  }
  if (state.viewer.failedPreview) return previewFeedback("清晰图加载失败，仍可查看缩略图", btn("重试", "retry-preview", "text", "refresh"));
  previewFeedback(state.weakPreview && !local ? "弱网演示 · 正在加载清晰图" : "正在加载清晰图");
  if (currentPreview || adjacentPreview?.key === key) {
    if (adjacentPreview?.key === key) adjacentPreview.image.fetchPriority = "high";
    return;
  }
  const job = makePreviewJob(key);
  job.id = id;
  currentPreview = job;
  job.image.fetchPriority = "high";
  const fail = () => {
    if (currentPreview !== job) return;
    currentPreview = null;
    state.viewer.failedPreview = true;
    updatePreview();
  };
  const load = () => {
    if (!local && state.simulatePreviewFailure && id === 1) {
      state.simulatePreviewFailure = false;
      return fail();
    }
    requestPhoto(job, () => {
      if (currentPreview !== job) return;
      currentPreview = null;
      storePreview(key, job.image);
      showDetail(job.image);
      scheduleAdjacentPreview();
    }, fail);
  };
  if (!local && state.weakPreview) job.delay = setTimeout(load, id === 1 && state.simulatePreviewFailure ? 1200 : 2200);
  else load();
}
function clearNotice() {
  clearTimeout(noticeTimer);
  $("notification").textContent = "";
}
function notice(message) {
  clearNotice();
  $("notification").textContent = message;
  noticeTimer = setTimeout(clearNotice, 3500);
}
const redactionLabels = { ip: "IP 地址", ssid: "Wi-Fi 名称", device: "设备标识", path: "文件路径" };
function log(message, sensitive = {}) {
  if (state.recording) state.log.push({ time: new Date().toLocaleTimeString("zh-CN", {hour12: false}), message, sensitive });
}
function redactedLog() {
  const fields = new Set();
  let hiddenCount = 0;
  const lines = state.log.map(entry => {
    const details = Object.keys(entry.sensitive).map(key => {
      const label = redactionLabels[key] || "私密字段";
      fields.add(label);
      hiddenCount++;
      return label + "=[已隐藏]";
    });
    return entry.time + "  " + [entry.message, ...details].join("  ");
  });
  return { text: lines.join("\n"), fields: [...fields], hiddenCount };
}
function jobsFor(ids, format) {
  const expected = format === "both" ? ["jpg", "raw"] : [format];
  const jobs = ids.flatMap(id => expected.filter(type => photos[id].available.includes(type))
    .map(type => ({ photo: id, type, status: "waiting" })));
  return { jobs, skipped: ids.length * expected.length - jobs.length };
}
function importSheet() {
  const ids = state.sheetPhotoIds;
  const { jobs, skipped } = jobsFor(ids, state.format);
  const blocked = state.access === "space";
  const permission = state.access === "permission";
  const disabled = Object.keys(formats).filter(key => !jobsFor(ids, key).jobs.length);
  const existing = jobs.filter(job => !state.hiddenRecords.has(job.photo) && savedFor(photos[job.photo]).has(job.type)).length;
  return '<p>已选择 ' + ids.length + ' 张 · 预计保存 ' + jobs.length + ' 个文件。</p>' +
    radioFormats("import-format", state.format, disabled) + '<div class="path"><b>保存位置</b>' +
    (state.format !== "raw" ? 'JPG · Pictures/GX85Sync' + (state.format === "both" ? '<br>' : '') : '') +
    (state.format !== "jpg" ? 'RAW · ' + rawPath() + '<br>' + btn("更改 RAW 目录", "raw-folder", "text", "folder") : '') + '</div>' +
    (skipped ? banner("将跳过 " + skipped + " 个文件", "部分照片缺少所选格式的原件。") : '') +
    (existing ? '<p class="import-note">' + existing + ' 个文件已导入。本次重新下载后更新导入记录。</p>' : '') +
    (blocked ? banner("手机空间不足", "释放存储空间后重新检查。", btn("模拟释放空间", "resolve-space", "text"), true) : '') +
    (permission ? banner("需要存储权限", "允许后可将文件保存到手机共享存储。") : '') +
    '<div class="sheet-footer">' + btn("取消", "close-sheet", "text") +
    btn(permission ? "授权并继续" : "导入 " + jobs.length + " 个文件", permission ? "authorize-storage" : "start-import", "", "import", blocked || !jobs.length) + '</div>';
}
const sheetTitles = {
  menu: "更多选项", scenarios: "演示场景", device: "相机连接", "connect-help": "连接相机",
  wifi: "选择 Wi-Fi 网络", import: "确认导入", "raw-folder": "选择 RAW 保存目录",
  "clear-records": "清除导入记录？", "disconnect-confirm": "释放相机访问？",
  "adapter-info": "LUMIX Image App", "adapter-manage": "演示适配器", "local-apk": "从文件安装",
  "plugin-release": "插件版本详情", "plugin-install": "确认安装插件", "remove-adapter": "移除插件？",
  "confirm-raw-reset": "恢复默认 RAW 目录？",
  release: "CamFerry 0.5.0", "install-update": "系统安装器", report: "报告问题",
  "share-photo": "分享照片", "open-photo": "打开照片", "clear-log": "清空日志？",
  "cancel-task": "取消这次导入？", "authorize-storage": "允许存储访问？"
};
function sheetContent(kind) {
  switch (kind) {
    case "menu": return row("refresh", "重新加载", "刷新当前列表", "refresh-view") +
      row("settings", "设置", "连接、存储和外观", "push:settings") +
      featureLinks.map(([id, name, label, detail]) => row(name, label, detail, "feature:" + id)).join("") +
      row("sliders", "演示场景", "查看连接和导入状态", "scenarios");
    case "scenarios": return scenarioButtons(true) + btn("重置演示", "reset", "text", "refresh");
    case "device": return row("camera", sourceName(), state.source === "demo" ? "示例协议 · JPG / RAW" : "DMC-GX85 · JPG / RW2", "push:devices") +
      row("refresh", "刷新相册", "重新读取相机目录", "refresh-view") +
      row("wifi-off", "断开相机", "释放当前连接", "disconnect-confirm");
    case "connect-help": return '<p>在相机上打开 Wi-Fi 功能，然后在手机上连接相机热点。</p><div class="sheet-footer">' +
      btn("已连接，查找相机", "detect", "tonal") + btn("打开 Wi-Fi 设置", "wifi", "", "wifi") + '</div>';
    case "wifi": return '<p>系统 Wi-Fi 页面示意</p>' + row("wifi", "GX85-1A29", "相机热点", "detect") +
      row("wifi", "其他网络", "演示找不到相机的状态", "connect-failed");
    case "import": return importSheet();
    case "authorize-storage": return '<p>在旧版 Android 上，将 JPG 保存到系统相册需要存储权限。</p><div class="sheet-footer">' +
      btn("暂不允许", "back-to-import", "text") + btn("允许", "grant") + '</div>';
    case "raw-folder": {
      const locations = [["DCIM/RAW", "相机原片"], ["Pictures/RAW", "图片目录"], ["Download/RAW", "下载目录"]];
      return '<p>Android 文件夹选择器示意 · 内部共享存储</p><form id="folder-form"><div class="folder-selection" role="group" aria-label="可选目录">' +
        locations.map(([path, detail]) => '<button type="button" class="list-row" data-action="pick-folder:' + path +
          '" aria-pressed="' + (state.settings.rawPath === path) + '"><span class="row-glyph">' + icon("folder") +
          '</span><span><b>' + path + '</b><small>' + detail + '</small></span></button>').join("") +
        '</div><label class="field">目录路径<input name="folder" required placeholder="DCIM/RAW" value="' +
        attr(state.settings.rawPath) + '"></label><div class="sheet-footer">' + btn("取消", "close-sheet", "text") +
        '<button type="submit" class="btn">使用此文件夹</button></div></form>';
    }
    case "confirm-raw-reset": return '<p>今后导入的 RAW 将保存到默认目录。已保存的文件会留在原位置。</p><div class="sheet-footer">' +
      btn("取消", "close-sheet", "text") + btn("恢复默认", "raw-reset") + '</div>';
    case "clear-records": return '<p>相机相册将清除已导入标记。手机中的 JPG 和 RAW 文件会保留。</p><div class="sheet-footer">' +
      btn("取消", "close-sheet", "text") + btn("清除记录", "confirm-clear-records") + '</div>';
    case "disconnect-confirm": return '<p>释放后可继续查看已导入照片。再次导入需要重新连接相机。</p><div class="sheet-footer">' +
      btn("取消", "close-sheet", "text") + btn("断开相机", "disconnect") + '</div>';
    case "adapter-info": return '<p>内置协议 · 已验证机型 Panasonic LUMIX DMC-GX85，固件 1.30。</p><p>可提供相机照片目录、JPG 和 RW2 原件。</p><div class="sheet-footer">' + btn("连接此设备", "source:lumix") + '</div>';
    case "adapter-manage": return '<div class="path"><b>构建 ' + state.settings.adapterVersion + ' · ' +
      (state.settings.adapter ? '已启用' : '已停用') + '</b>包名 · dev.camferry.plugin.demo<br>能力 · 浏览照片、导入 JPG / RAW</div><div class="sheet-footer">' +
      btn("移除插件", "remove-adapter", "text", "trash") + btn(state.settings.adapter ? "停用" : "启用", "toggle-adapter", "tonal") + (state.settings.adapter ? btn("连接", "source:demo") : "") + '</div>';
    case "remove-adapter": return '<p>移除后将无法通过此协议连接。此前导入的照片仍在手机中。</p><div class="sheet-footer">' +
      btn("取消", "adapter-manage", "text") + btn("确认移除", "confirm-remove-adapter") + '</div>';
    case "local-apk": return '<p>模拟系统文件选择器和安装确认。</p>' + row("folder", "camferry-demo.apk", "示例协议组件", "stage-apk");
    case "plugin-release": {
      const current = state.settings.adapter !== null && state.settings.adapterVersion >= 2;
      return '<p>演示适配器 · 构建 2</p><p>更新相机目录读取和错误反馈。来源 · ' +
        attr(state.settings.repo || "组件目录") + '</p><div class="sheet-footer">' +
        btn(current ? "已是最新构建" : state.settings.adapter === null ? "准备安装" : "准备更新", "stage-plugin-release", "", "import", current) + '</div>';
    }
    case "plugin-install": return '<p>演示适配器 · 构建 ' + state.stagedPlugin + '</p><p>继续后交给 Android 系统安装器确认。</p><div class="sheet-footer">' +
      btn("取消", "close-sheet", "text") + btn("继续安装", "install-adapter", "", "open") + '</div>';
    case "release": return '<p>示例版本 · 需要 Android 8.0 或更新版本</p><p>重新设计相机相册、批量导入与失败重试。</p><div class="sheet-footer">' + btn("下载更新", "download-update", "", "import") + '</div>';
    case "install-update": return '<p>CamFerry 0.5.0 已下载。继续后由 Android 系统安装。</p><div class="sheet-footer">' + btn("模拟安装完成", "finish-update") + '</div>';
    case "cancel-task": return '<p>已保存的文件会留在手机上，余下文件停止导入。</p><div class="sheet-footer">' +
      btn("继续导入", "close-sheet", "text") + btn("取消导入", "confirm-cancel") + '</div>';
    case "clear-log": return '<p>清空当前记录中的诊断信息。</p><div class="sheet-footer">' +
      btn("保留", "close-sheet", "text") + btn("清空日志", "confirm-clear-log") + '</div>';
    case "report": return '<p>先导出已预览的脱敏日志，再随问题说明提交。示例日志不会自动上传。</p><div class="sheet-footer">' + btn("导出脱敏日志", "save-log", "tonal") + '</div>';
    case "share-photo": return '<p>Android 分享面板示意 · ' + photos[state.viewer.id].name + ' · ' + formats[state.previewFormat] + '</p>' +
      row("share", "分享到其他应用", "通过 Android 分享面板选择应用", "system-share");
    case "open-photo": return '<p>Android 应用选择器示意 · ' + formats[state.previewFormat] + '</p>' +
      row("open", "在系统查看器打开", "使用手机上支持此格式的应用", "system-open");
    default: return "";
  }
}
function positionSheet() {
  const rect = $("app").getBoundingClientRect();
  const dialog = $("sheet");
  dialog.style.setProperty("--sheet-left", (rect.left + $("app").clientLeft) + "px");
  dialog.style.setProperty("--sheet-width", $("app").clientWidth + "px");
  dialog.style.setProperty("--sheet-bottom", Math.max(0, innerHeight - rect.bottom + $("app").clientTop) + "px");
  dialog.style.setProperty("--sheet-max", Math.min(innerHeight - 24, $("app").clientHeight * .92) + "px");
}
function openSheet(kind) {
  const dialog = $("sheet");
  if (!dialog.open) dialogTrigger = document.activeElement;
  state.sheet = kind;
  const title = sheetTitles[kind] || "安装协议组件";
  dialog.setAttribute("aria-labelledby", "sheet-title");
  dialog.innerHTML = '<div class="sheet-body"><div class="sheet-grip" aria-hidden="true"></div><div class="sheet-title"><h2 id="sheet-title" tabindex="-1">' +
    title + '</h2>' + iconButton("close", "关闭面板", "close-sheet") + '</div>' + sheetContent(kind) + '</div>';
  positionSheet();
  if (!dialog.open) dialog.showModal();
  $("sheet-title").focus({preventScroll: true});
}
function closeSheet() {
  const dialog = $("sheet");
  if (dialog.open) {
    dialog.close();
    dialog.replaceChildren();
  }
  state.sheet = null;
  if (dialogTrigger?.isConnected) dialogTrigger.focus({preventScroll: true});
  dialogTrigger = null;
}
function route(tab) {
  setShade(false, false);
  closeSheet();
  clearNotice();
  if (!state.stack.length && !state.viewer) state.scroll[state.tab] = V.scrollTop;
  state.tab = tab;
  state.stack = [];
  state.viewer = null;
  render({scroll: state.scroll[tab], focus: true});
}
function push(page) {
  closeSheet();
  clearNotice();
  if (!state.stack.length && !state.viewer) state.scroll[state.tab] = V.scrollTop;
  state.stack.push(page);
  if (page === "log-preview") state.logPreview = redactedLog();
  render({scroll: 0, focus: true});
}
function feature(page) {
  setShade(false, false);
  closeSheet();
  clearNotice();
  if (!state.stack.length && !state.viewer) state.scroll[state.tab] = V.scrollTop;
  state.viewer = null;
  state.stack = ["settings", page];
  render({scroll: 0, focus: true});
}
function back() {
  if (state.shadeOpen) return setShade(false);
  if (state.sheet) return closeSheet();
  clearNotice();
  if (state.viewer) {
    const scroll = state.viewer.scroll;
    const id = state.viewer.id;
    state.viewer = null;
    render({scroll});
    V.querySelector('[data-photo="' + id + '"]')?.focus({preventScroll: true});
    return;
  }
  if (state.stack.length) {
    state.stack.pop();
    render({scroll: state.stack.length ? 0 : state.scroll[state.tab], focus: true});
  } else if (state.selecting) {
    state.selecting = false;
    state.selected.clear();
    render();
  }
}
function choosePhoto(id) {
  if (state.selecting && state.tab === "camera") {
    if (!photos[id].available.length) return;
    if (state.selected.has(id)) state.selected.delete(id);
    else state.selected.add(id);
    render();
    return;
  }
  return openPreview(id, state.tab === "gallery");
}
function openPreview(id, local = false) {
  state.viewer = { id, local, scroll: V.scrollTop };
  state.previewFormat = local && !savedFor(photos[id]).has("jpg") ? "raw" : "jpg";
  render({scroll: 0, focus: true});
}
function switchPreview(id) {
  if (id === state.viewer.id) return;
  state.viewer.id = id;
  state.viewer.failedPreview = false;
  state.previewFormat = state.viewer.local && !savedFor(photos[id]).has("jpg") ? "raw" : "jpg";
  render();
}
function beginImport(ids) {
  if (!ids.length || state.connection !== "connected") return;
  state.sheetPhotoIds = ids;
  state.format = state.settings.defaultFormat;
  if (!jobsFor(ids, state.format).jobs.length) state.format = jobsFor(ids, "jpg").jobs.length ? "jpg" : "raw";
  openSheet("import");
}

function saveJob(job) {
  if (!state.files.has(job.photo)) state.files.set(job.photo, new Set());
  state.hiddenRecords.delete(job.photo);
  savedFor(photos[job.photo]).add(job.type);
  job.status = "saved";
}
function playQueue() {
  if (taskTimer) return;
  let task = state.tasks.find(t => t.status === "active");
  if (!task) task = state.tasks.filter(t => t.status === "queued").at(-1);
  if (!task) return;
  task.status = "active";
  if (pageName() === "tasks" || pageName() === "task-detail") render();
  taskTimer = setTimeout(function tick() {
    taskTimer = null;
    if (task.status !== "active") return playQueue();
    const job = task.jobs.find(item => item.status === "waiting");
    if (!job) return;
    if (state.connection !== "connected") job.status = "failed";
    else saveJob(job);
    if (!task.jobs.some(item => item.status === "waiting")) {
      task.status = failed(task).length ? imported(task) ? "partial" : "failed" : "complete";
      log("导入任务 #" + task.id + " · " + taskLabels[task.status]);
      notice(task.status === "complete" ? "已保存 " + imported(task) + " 个文件" : taskLabels[task.status] + " · 可在任务页重试");
    }
    if (!state.sheet && !state.viewer && (pageName() === "task-detail" || primary[pageName()])) render();
    else paintSystemNotices();
    playQueue();
  }, 760);
}
function startImport() {
  if (state.access !== "ok" || state.connection !== "connected") return;
  const { jobs } = jobsFor(state.sheetPhotoIds, state.format);
  if (!jobs.length) return;
  state.tasks.unshift({ id: state.nextTask++, photoCount: new Set(jobs.map(job => job.photo)).size,
    jobs, status: "queued", format: state.format });
  state.selected.clear();
  state.selecting = false;
  route("tasks");
  playQueue();
}
function reset() {
  setShade(false, false);
  closeSheet();
  clearTimeout(connectTimer);
  clearTimeout(taskTimer);
  clearInterval(downloadTimer);
  clearTimeout(checkTimer);
  clearNotice();
  resetPreviewRequests();
  previewCache.clear();
  taskTimer = null;
  state = freshState();
}
function scene(key) {
  const theme = state.theme;
  reset();
  state.theme = theme;
  state.scenario = key;
  if (key === "download-notice") {
    const { jobs } = jobsFor([0, 1, 2, 3, 4, 5, 6, 7], "both");
    jobs.slice(0, 4).forEach(saveJob);
    state.tasks.push({ id: state.nextTask++, photoCount: 8, jobs, status: "queued", format: "both" });
    state.tab = "tasks";
    render({scroll: 0});
    playQueue();
    return setShade(true);
  }
  if (key === "weak-preview") {
    state.weakPreview = true;
    state.simulatePreviewFailure = true;
    return openPreview(0);
  }
  if (key === "lost") {
    state.connection = "lost";
    state.selecting = true;
    state.selected = new Set([0, 2, 3]);
  } else if (key === "offline") {
    state.connection = "offline";
    state.files.clear();
  } else if (key === "playback") state.connection = "playback";
  else if (key === "permission" || key === "space") {
    state.selecting = true;
    state.selected = new Set([0, 1, 2]);
    state.access = key;
  } else if (key === "partial") {
    const { jobs } = jobsFor([0, 1, 2], "both");
    jobs.forEach((job, i) => i < 3 ? saveJob(job) : job.status = "failed");
    state.tasks.push({ id: state.nextTask++, photoCount: 3, jobs, status: "partial", format: "both" });
    state.tab = "tasks";
  }
  render({scroll: 0, focus: true});
  if (key === "permission" || key === "space") beginImport([...state.selected]);
}

function canLoadMore() {
  return state.connection === "connected" && state.visibleCount < cameraPhotos().length;
}
function appendCameraPage() {
  state.visibleCount = Math.min(cameraPhotos().length, state.visibleCount + 9);
}
function loadMore() {
  if (!canLoadMore()) return;
  appendCameraPage();
  render();
}
V.addEventListener("scroll", () => {
  if (pageName() !== "camera" || state.viewer || state.sheet) return;
  if (V.scrollTop > 0 && V.scrollHeight - V.clientHeight - V.scrollTop < 56) loadMore();
}, { passive: true });

function refreshGallery() {
  notice("已刷新相册");
  log("刷新照片目录");
  render();
}
function finishConnection() {
  clearTimeout(connectTimer);
  closeSheet();
  state.connection = "connected";
  state.scenario = "connected";
  log("会话已连接 GX85");
  render();
  notice("已连接 " + sourceName());
}

function startUpdateDownload() {
  clearInterval(downloadTimer);
  closeSheet();
  state.settings.update = "downloading";
  state.settings.updatePercent = 0;
  render();
  downloadTimer = setInterval(() => {
    const settings = state.settings;
    settings.updatePercent = Math.min(100, settings.updatePercent + 9);
    if (settings.updatePercent === 100) {
      clearInterval(downloadTimer);
      settings.update = "ready";
      if (pageName() === "updates") render();
      else paintSystemNotices();
      notice("更新包已下载，可继续安装");
      return;
    }
    if ($("update-progress")) $("update-progress").value = settings.updatePercent;
    if ($("update-percent")) $("update-percent").textContent = settings.updatePercent + "%";
    paintSystemNotices();
  }, 320);
}
function openNotifiedTask(id) {
  route("tasks");
  state.detail = Number(id);
  push("task-detail");
}
function action(command) {
  const [name, value] = command.split(":");
  switch (name) {
    case "route": return route(value);
    case "push": return push(value);
    case "feature": return feature(value);
    case "scene": return scene(value);
    case "demo-camera": return state.connection === "connected" ? route("camera") : scene("connected");
    case "reset": reset(); return render({scroll: 0, focus: true});
    case "back": return back();
    case "open-shade": return setShade(true);
    case "close-shade": return setShade(false);
    case "notification-task": return openNotifiedTask(value);
    case "notification-cancel":
      openNotifiedTask(value);
      return action("cancel-task:" + value);
    case "notification-update":
      feature("updates");
      if (state.settings.update === "ready") openSheet("install-update");
      return;
    case "close-sheet":
      if (state.sheet === "raw-folder" && state.returnToImport) {
        state.returnToImport = false;
        return openSheet("import");
      }
      return closeSheet();
    case "theme":
      closeSheet();
      state.theme = state.theme === "light" ? "dark" : "light";
      return render();
    case "detect":
      closeSheet();
      clearTimeout(connectTimer);
      state.connection = "detecting";
      log("开始发现相机", state.settings.ip ? { ip: state.settings.ip } : {});
      render({scroll: 0});
      connectTimer = setTimeout(() => {
        if (!state.settings.official) return finishConnection();
        state.connection = "approve";
        render({scroll: 0});
      }, 700);
      return;
    case "connect-failed":
      closeSheet();
      state.connection = "failed";
      log("未发现相机 Wi-Fi");
      return render({scroll: 0});
    case "reconnect":
    case "connect-complete": return finishConnection();
    case "disconnect":
      clearTimeout(connectTimer);
      closeSheet();
      state.connection = "offline";
      state.selected.clear();
      state.selecting = false;
      log("已释放相机会话");
      return route("camera");
    case "select":
      state.selecting = true;
      return render();
    case "select-all":
      visiblePhotos(false).filter(p => p.available.length).forEach(p => state.selected.add(p.id));
      return render();
    case "clear-selection": state.selected.clear(); return render();
    case "end-selection": return back();
    case "photo": return choosePhoto(Number(value));
    case "view-selection": {
      const first = visiblePhotos(false).find(p => state.selected.has(p.id));
      if (first) return openPreview(first.id);
      const selected = cameraPhotos().find(p => state.selected.has(p.id));
      if (!selected) return;
      state.cameraFilter = "all";
      return openPreview(selected.id);
    }
    case "viewer-photo": return switchPreview(Number(value));
    case "viewer-step": {
      const items = visiblePhotos(state.viewer.local);
      const target = items.findIndex(p => p.id === state.viewer.id) + Number(value);
      if (items[target]) return switchPreview(items[target].id);
      if (value !== "1" || state.viewer.local || !canLoadMore()) return;
      appendCameraPage();
      const next = visiblePhotos(false)[target];
      return next ? switchPreview(next.id) : render();
    }
    case "preview-select": {
      const { id } = state.viewer;
      if (state.selected.has(id)) state.selected.delete(id);
      else state.selected.add(id);
      state.selecting = state.selected.size > 0;
      return render();
    }
    case "retry-preview":
      state.viewer.failedPreview = false;
      return updatePreview();
    case "zoom-photo": return toggleZoom();
    case "swap-format":
      state.previewFormat = state.previewFormat === "jpg" ? "raw" : "jpg";
      return render();
    case "system-open":
    case "system-share":
      closeSheet();
      return notice(name === "system-open" ? "已演示打开系统查看器" : "已演示交给系统分享面板");
    case "layout":
      if (state.tab === "gallery") state.galleryList = !state.galleryList;
      else state.cameraList = !state.cameraList;
      return render();
    case "filter":
      if (state.tab === "gallery") state.galleryFilter = value;
      else state.cameraFilter = value;
      return render({scroll: 0});
    case "load-more": return loadMore();
    case "refresh-gallery": return refreshGallery();
    case "refresh-view":
      closeSheet();
      if (state.tab === "camera" && state.connection !== "connected") return openSheet("connect-help");
      return refreshGallery();
    case "import-selection": return beginImport([...state.selected]);
    case "import-single": return beginImport([state.viewer.id]);
    case "start-import": return startImport();
    case "resolve-space":
      state.access = "ok";
      return openSheet("import");
    case "back-to-import": return openSheet("import");
    case "grant":
      state.access = "ok";
      return openSheet("import");
    case "task":
      state.detail = Number(value);
      return push("task-detail");
    case "cancel-task":
      state.cancelId = Number(value);
      return openSheet("cancel-task");
    case "confirm-cancel": {
      const task = state.tasks.find(t => t.id === state.cancelId);
      closeSheet();
      if (!task || !busy(task)) return;
      if (task.status === "active") {
        clearTimeout(taskTimer);
        taskTimer = null;
      }
      task.jobs.filter(job => job.status === "waiting").forEach(job => job.status = "cancelled");
      task.status = "cancelled";
      playQueue();
      return render();
    }
    case "retry-task": {
      const task = state.tasks.find(t => t.id === Number(value));
      if (state.connection !== "connected") return notice("请先重新连接相机，再重试失败项。");
      failed(task).forEach(job => job.status = "waiting");
      task.status = "queued";
      playQueue();
      return render();
    }
    case "raw-folder":
      state.returnToImport = state.sheet === "import";
      return openSheet("raw-folder");
    case "pick-folder": {
      const form = $("folder-form");
      form.elements.folder.value = value;
      form.querySelectorAll("[aria-pressed]").forEach(b => b.setAttribute("aria-pressed", String(b.dataset.action === command)));
      return;
    }
    case "raw-reset":
      state.settings.rawPath = "";
      closeSheet();
      notice("已恢复默认目录");
      return render();
    case "confirm-clear-records":
      state.hiddenRecords = new Set(state.files.keys());
      closeSheet();
      render();
      return notice("已清除导入记录");
    case "connection-reset":
      state.settings.ip = "";
      state.settings.official = true;
      return render();
    case "source":
      state.source = value;
      state.selected.clear();
      state.selecting = false;
      state.visibleCount = 9;
      state.cameraFilter = "all";
      state.connection = value === "demo" ? "connected" : "offline";
      state.scenario = state.connection;
      state.scroll.camera = 0;
      route("camera");
      return render({scroll: 0});
    case "toggle-adapter":
      state.settings.adapter = !state.settings.adapter;
      closeSheet();
      if (!state.settings.adapter && state.source === "demo") {
        state.connection = "offline";
        state.source = "lumix";
      }
      return render();
    case "confirm-remove-adapter":
      state.settings.adapter = null;
      closeSheet();
      if (state.source === "demo") {
        state.connection = "offline";
        state.source = "lumix";
      }
      notice("已移除演示适配器");
      return render();
    case "check-plugins":
      state.settings.pluginCatalog = "ready";
      return render();
    case "stage-apk":
    case "stage-plugin-release":
      state.stagedPlugin = name === "stage-apk" ? 1 : 2;
      if (state.settings.adapter !== null && state.settings.adapterVersion > state.stagedPlugin) {
        closeSheet();
        return notice("已安装更新的插件版本。");
      }
      return openSheet("plugin-install");
    case "install-adapter":
      if (state.settings.adapter === null) state.settings.adapter = true;
      state.settings.adapterVersion = state.stagedPlugin;
      closeSheet();
      notice("已模拟安装协议组件");
      return render();
    case "check-update":
      clearTimeout(checkTimer);
      state.settings.update = "checking";
      checkTimer = setTimeout(() => {
        state.settings.update = state.settings.version === "0.5.0" ? "installed" : "available";
        state.settings.lastCheck = "刚刚";
        if (pageName() === "updates") render();
        notice(state.settings.update === "available" ? "发现示例更新 0.5.0" : "当前版本已是最新");
      }, 550);
      return render();
    case "download-update": return startUpdateDownload();
    case "demo-update-error":
      clearTimeout(checkTimer);
    case "update-error":
      clearInterval(downloadTimer);
      state.settings.update = "error";
      return render();
    case "finish-update":
      closeSheet();
      state.settings.version = "0.5.0";
      state.settings.update = "installed";
      return render();
    case "record":
      if (state.recording) log("停止记录");
      state.recording = !state.recording;
      if (state.recording) log("开始记录 · " + state.connection);
      return render();
    case "sample-log":
      state.log.push(
        { time: "09:41:01", message: "开始查找相机 · Wi-Fi 可用", sensitive: { ssid: "GX85-1A29", ip: "192.168.54.1" } },
        { time: "09:41:02", message: "设备已发现 · LUMIX GX85", sensitive: { device: "demo-camera-1A29" } },
        { time: "09:41:05", message: "读取相机目录失败 · 网络超时", sensitive: {} },
        { time: "09:41:10", message: "检查 RAW 目标目录 · 可写", sensitive: { path: "/storage/emulated/0/DCIM/RAW" } }
      );
      return push("log-preview");
    case "confirm-clear-log":
      state.log = [];
      state.logPreview = redactedLog();
      closeSheet();
      return render();
    case "copy-log":
      if (navigator.clipboard) navigator.clipboard.writeText(state.logPreview.text).then(() => notice("脱敏日志已复制"), () => notice("无法访问剪贴板，可导出日志。"));
      else notice("当前浏览器限制剪贴板访问，可保存日志。");
      return;
    case "save-log": {
      const { text } = state.logPreview || redactedLog();
      if (!text) return notice("暂无日志可导出");
      closeSheet();
      const url = URL.createObjectURL(new Blob([text], { type: "text/plain;charset=utf-8" }));
      const link = document.createElement("a");
      link.href = url;
      link.download = "camferry-redacted.log";
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      return notice("已导出脱敏日志");
    }
    default:
      if (sheetTitles[name]) return openSheet(name);
  }
}

let zoom = 1;
let zoomPhoto;
let photoX = 0;
let photoY = 0;
const photoPointers = new Map();
let pinchDistance = 0;
let swipeOrigin;
let lastTap;
function moveImage(viewport, scale, dx, dy) {
  zoom = Math.min(5, Math.max(1, scale));
  const limit = viewport.clientWidth * (zoom - 1) / 2;
  photoX = Math.max(-limit, Math.min(limit, dx));
  photoY = Math.max(-limit, Math.min(limit, dy));
  viewport.firstElementChild.style.transform = 'translate(' + photoX + 'px,' + photoY + 'px) scale(' + zoom + ')';
}
function toggleZoom() {
  const viewport = V.querySelector(".viewer-image");
  if (viewport) moveImage(viewport, zoom > 1 ? 1 : 2.5, 0, 0);
}
function pinchLength() {
  const [a, b] = photoPointers.values();
  return Math.hypot(a.x - b.x, a.y - b.y);
}
V.addEventListener("pointerdown", event => {
  const viewport = event.target.closest(".viewer-image");
  if (!viewport) return;
  const point = { x: event.clientX, y: event.clientY };
  viewport.setPointerCapture(event.pointerId);
  photoPointers.set(event.pointerId, point);
  if (photoPointers.size === 1) swipeOrigin = point;
  if (photoPointers.size === 2) {
    pinchDistance = pinchLength();
    swipeOrigin = null;
  }
});
V.addEventListener("pointermove", event => {
  const previous = photoPointers.get(event.pointerId);
  const viewport = event.target.closest(".viewer-image");
  if (!previous || !viewport) return;
  photoPointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
  if (photoPointers.size === 2) {
    const distance = pinchLength();
    if (pinchDistance) moveImage(viewport, zoom * distance / pinchDistance, photoX, photoY);
    pinchDistance = distance;
  } else if (zoom > 1) {
    moveImage(viewport, zoom, photoX + event.clientX - previous.x, photoY + event.clientY - previous.y);
  }
});
V.addEventListener("pointerup", event => {
  if (!photoPointers.delete(event.pointerId)) return;
  if (photoPointers.size || !swipeOrigin) return;
  const dx = event.clientX - swipeOrigin.x;
  const dy = event.clientY - swipeOrigin.y;
  if (zoom === 1 && Math.abs(dx) > 38 && Math.abs(dx) > Math.abs(dy)) {
    lastTap = null;
    return action("viewer-step:" + (dx < 0 ? 1 : -1));
  }
  if (Math.hypot(dx, dy) < 8) {
    const now = performance.now();
    if (lastTap && now - lastTap < 300) {
      lastTap = null;
      toggleZoom();
    } else lastTap = now;
  }
});
V.addEventListener("pointercancel", event => {
  photoPointers.delete(event.pointerId);
  swipeOrigin = null;
});
let pressTimer;
let pressStart;
let suppressedClick = null;
V.addEventListener("pointerdown", event => {
  const tile = event.target.closest("[data-photo]");
  if (!tile || state.tab !== "camera" || state.selecting || state.connection !== "connected" || !photos[tile.dataset.photo].available.length) return;
  pressStart = [event.clientX, event.clientY];
  pressTimer = setTimeout(() => {
    suppressedClick = Number(tile.dataset.photo);
    state.selecting = true;
    state.selected.add(suppressedClick);
    render();
    setTimeout(() => suppressedClick = null, 500);
  }, 460);
});
V.addEventListener("pointermove", event => {
  if (pressStart && Math.hypot(event.clientX - pressStart[0], event.clientY - pressStart[1]) > 9) clearTimeout(pressTimer);
});
for (const type of ["pointerup", "pointercancel", "pointerleave"]) V.addEventListener(type, () => {
  clearTimeout(pressTimer);
  pressStart = null;
});
V.addEventListener("contextmenu", event => {
  if (event.target.closest("[data-photo]") && state.tab === "camera") event.preventDefault();
});
document.addEventListener("click", event => {
  const control = event.target.closest("[data-action]");
  if (!control || control.disabled) return;
  if (suppressedClick !== null && control.dataset.action === "photo:" + suppressedClick) {
    suppressedClick = null;
    return;
  }
  action(control.dataset.action);
});
document.addEventListener("change", event => {
  const input = event.target;
  if (input.name === "import-format") {
    state.format = input.value;
    openSheet("import");
    $("sheet").querySelector('input[name="import-format"]:checked')?.focus({preventScroll: true});
  }
  if (input.name === "default-format") state.settings.defaultFormat = input.value;
  if (input.name === "release-channel") state.settings.channel = input.value;
  if (input.name === "auto-update") state.settings.auto = input.checked;
});
document.addEventListener("submit", event => {
  event.preventDefault();
  const form = event.target;
  if (form.id === "connection-form") {
    state.settings.ip = form.elements.ip.value.trim();
    state.settings.official = form.elements.official.checked;
    notice("连接设置已保存");
  }
  if (form.id === "repo-form") {
    state.settings.repo = form.elements.repo.value.trim();
    notice("更新来源已保存");
  }
  if (form.id === "folder-form") {
    const folder = form.elements.folder.value.trim();
    if (!folder) return;
    state.settings.rawPath = folder;
    log("已更改 RAW 保存目录", { path: folder });
    if (state.returnToImport) {
      state.returnToImport = false;
      return openSheet("import");
    }
    closeSheet();
    render();
    notice("RAW 保存目录已更新");
  }
});
window.addEventListener("resize", positionSheet);
window.addEventListener("scroll", positionSheet, { passive: true });
$("sheet").addEventListener("cancel", event => { event.preventDefault(); action("close-sheet"); });
$("sheet").addEventListener("click", event => { if (event.target === $("sheet")) action("close-sheet"); });
function shadeGesture(element, direction, command) {
  let start;
  element.addEventListener("pointerdown", event => {
    if (!event.isPrimary) return;
    start = { id: event.pointerId, x: event.clientX, y: event.clientY };
    event.target.setPointerCapture(event.pointerId);
  });
  element.addEventListener("pointerup", event => {
    if (start?.id !== event.pointerId) return;
    const distance = event.clientY - start.y;
    if (distance * direction > 36 && Math.abs(event.clientX - start.x) < Math.abs(distance)) action(command);
    start = null;
  });
  element.addEventListener("pointercancel", () => { start = null; });
}
shadeGesture($("system-bar"), 1, "open-shade");
shadeGesture($("shade-handle"), -1, "close-shade");
shadeGesture(document.querySelector(".shade-gesture"), -1, "close-shade");
document.addEventListener("keydown", event => {
  if (state.shadeOpen) {
    if (event.key === "Escape") setShade(false);
    if (event.key === "Tab") {
      const buttons = Array.from($("shade").querySelectorAll("button:not(:disabled)"));
      const active = buttons.indexOf(document.activeElement);
      if (active < 0 || (!event.shiftKey && active === buttons.length - 1) || (event.shiftKey && active === 0)) {
        event.preventDefault();
        buttons[event.shiftKey ? buttons.length - 1 : 0]?.focus();
      }
    }
    return;
  }
  if (event.key === "Escape" && !state.sheet) back();
  if (!state.sheet && state.viewer && ["ArrowLeft", "ArrowRight"].includes(event.key)) {
    event.preventDefault();
    action("viewer-step:" + (event.key === "ArrowLeft" ? -1 : 1));
  }
});
document.querySelectorAll("[data-icon]").forEach(node => node.innerHTML = icon(node.dataset.icon));
render({scroll: 0});
