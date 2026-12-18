// M Power POS — برنامج الكمبيوتر (Electron)
// البرنامج نفسه بيتحمّل من GitHub Pages (أي index.html جديد بيوصل لوحده)،
// والداتا متخزنة جوه البرنامج — مسح المتصفح مالوش علاقة بيها.
const { app, BrowserWindow, shell, dialog, ipcMain, session, Menu, clipboard } = require('electron');
const path = require('path');
const fs = require('fs');

const APP_URL = 'https://mpowersoftware20-dotcom.github.io/mpower-pos-pc/';
const HOST = 'mpowersoftware20-dotcom.github.io';
const APP_PATH = '/mpower-pos-pc/';
const KEEP = 30;              // عدد النسخ الاحتياطية اللي بتتحفظ
const HOURLY = 60 * 60 * 1000;

let win = null, quitting = false, backingUp = false;

if (!app.requestSingleInstanceLock()) { app.quit(); }
app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });

const isApp = u => { try { const x = new URL(u); return x.host === HOST && x.pathname.startsWith(APP_PATH); } catch (e) { return false; } };

// ---------------- النسخ الاحتياطي ----------------
function bkDir() {
  const d = path.join(app.getPath('documents'), 'M Power Backups');
  fs.mkdirSync(d, { recursive: true });
  return d;
}
function stamp() {
  const t = new Date(), p = n => String(n).padStart(2, '0');
  return `${t.getFullYear()}-${p(t.getMonth() + 1)}-${p(t.getDate())}_${p(t.getHours())}-${p(t.getMinutes())}`;
}
async function backup() {
  if (!win || win.isDestroyed() || backingUp) return false;
  backingUp = true;
  try {
    const j = await Promise.race([
      win.webContents.executeJavaScript('window.mpDeskBackup?window.mpDeskBackup():null', true),
      new Promise(r => setTimeout(() => r(null), 8000))
    ]);
    if (!j) return false;
    const d = bkDir();
    fs.writeFileSync(path.join(d, `mpower-${stamp()}.json`), j);
    const all = fs.readdirSync(d).filter(f => /^mpower-.*\.json$/.test(f))
      .map(f => ({ f, t: fs.statSync(path.join(d, f)).mtimeMs })).sort((a, b) => b.t - a.t);
    for (const x of all.slice(KEEP)) { try { fs.unlinkSync(path.join(d, x.f)); } catch (e) { } }
    return true;
  } catch (e) { return false; } finally { backingUp = false; }
}
ipcMain.handle('bk-now', () => backup());
ipcMain.handle('bk-open', () => shell.openPath(bkDir()));
ipcMain.handle('bk-dir', () => bkDir());
ipcMain.handle('app-ver', () => app.getVersion());
ipcMain.handle('upd-check', () => checkUpdates(true));
// نقل الدخول من المتصفح: الكود اللي المتصفح نسخه
ipcMain.handle('clip-get', () => { const t = clipboard.readText() || ''; return t.startsWith('MPWR:') ? t : ''; });
ipcMain.handle('clip-clear', () => { if ((clipboard.readText() || '').startsWith('MPWR:')) clipboard.writeText(''); });

// ---------------- اختيار جهاز USB / بلوتوث ----------------
async function pick(title, list, label) {
  if (!list.length) return '';
  if (list.length === 1) return list[0];
  const r = await dialog.showMessageBox(win, { type: 'question', title, message: title, buttons: list.map(label).concat(['إلغاء']), cancelId: list.length });
  return r.response < list.length ? list[r.response] : '';
}

function createWindow() {
  const ses = session.fromPartition('persist:mpower');
  ses.setPermissionRequestHandler((wc, perm, cb) => cb(true));
  ses.setPermissionCheckHandler(() => true);
  ses.setDevicePermissionHandler(() => true);
  ses.on('select-usb-device', async (e, details, cb) => {
    e.preventDefault();
    const d = await pick('اختار الطابعة (USB)', details.deviceList, x => x.productName || ('USB ' + x.vendorId));
    cb(d ? d.deviceId : '');
  });
  ses.on('will-download', (e, item) => {
    const f = path.join(app.getPath('downloads'), item.getFilename());
    item.setSavePath(f);
    item.once('done', (ev, state) => { if (state === 'completed') shell.showItemInFolder(f); });
  });

  win = new BrowserWindow({
    width: 1366, height: 860, minWidth: 900, minHeight: 600, show: false,
    title: 'M Power POS', icon: path.join(__dirname, 'build', 'icon.png'), autoHideMenuBar: true,
    backgroundColor: '#0f2a4d',
    webPreferences: { preload: path.join(__dirname, 'preload.js'), partition: 'persist:mpower', contextIsolation: true, spellcheck: false }
  });
  Menu.setApplicationMenu(null);
  win.webContents.setUserAgent(win.webContents.getUserAgent() + ' MPowerDesk/' + app.getVersion());
  win.once('ready-to-show', () => { win.maximize(); win.show(); });

  // بلوتوث (Web Bluetooth)
  let btList = [], btCb = null, btT = null;
  win.webContents.on('select-bluetooth-device', (e, list, cb) => {
    e.preventDefault(); btList = list; btCb = cb;
    clearTimeout(btT);
    btT = setTimeout(async () => {
      const c = btCb; btCb = null;
      const d = await pick('اختار طابعة البلوتوث', btList.filter(x => x.deviceName), x => x.deviceName);
      if (c) c(d ? d.deviceId : '');
    }, 3500);
  });

  // اللينكات الخارجية (واتساب وغيره) تفتح بره
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('blob:') || url === 'about:blank') return { action: 'allow', overrideBrowserWindowOptions: { autoHideMenuBar: true, icon: path.join(__dirname, 'build', 'icon.png') } };
    if (isApp(url)) { win.loadURL(url); return { action: 'deny' }; }
    shell.openExternal(url); return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (e, url) => { if (!isApp(url) && !url.startsWith('blob:')) { e.preventDefault(); shell.openExternal(url); } });

  // نسخ / لصق بالكليك اليمين
  win.webContents.on('context-menu', (e, p) => {
    const t = [];
    if (p.isEditable) t.push({ role: 'cut', label: 'قص' }, { role: 'copy', label: 'نسخ' }, { role: 'paste', label: 'لصق' }, { type: 'separator' }, { role: 'selectAll', label: 'تحديد الكل' });
    else if (p.selectionText) t.push({ role: 'copy', label: 'نسخ' });
    if (t.length) Menu.buildFromTemplate(t).popup();
  });

  // F5 تحديث · F11 ملء الشاشة · Ctrl+Shift+I للمطوّر
  win.webContents.on('before-input-event', (e, i) => {
    if (i.type !== 'keyDown') return;
    if (i.key === 'F5') { win.webContents.reload(); e.preventDefault(); }
    else if (i.key === 'F11') { win.setFullScreen(!win.isFullScreen()); e.preventDefault(); }
    else if (i.control && i.shift && i.key.toLowerCase() === 'i') { win.webContents.toggleDevTools(); e.preventDefault(); }
  });

  win.webContents.on('did-fail-load', (e, code, desc, url, main) => {
    if (main && code !== -3) win.loadFile(path.join(__dirname, 'offline.html'));
  });

  // نسخة احتياطية قبل القفل
  win.on('close', async e => {
    if (quitting) return;
    e.preventDefault();
    try { await win.webContents.executeJavaScript("try{toast('⏳ بحفظ نسخة احتياطية قبل القفل...',8000)}catch(e){}", true); } catch (x) { }
    await backup();
    quitting = true;
    win.close();
  });

  win.loadURL(APP_URL);
}

// ---------------- التحديث التلقائي للبرنامج نفسه ----------------
let updater = null;
function checkUpdates(manual) {
  if (!updater) return false;
  updater.checkForUpdates().catch(() => { if (manual) dialog.showMessageBox(win, { message: 'مقدرتش أشيّك على التحديث — اتأكد من النت' }); });
  return true;
}
function setupUpdates() {
  if (!app.isPackaged) return;
  try { updater = require('electron-updater').autoUpdater; } catch (e) { return; }
  if (parseInt(process.versions.electron, 10) <= 22) updater.channel = 'win7';
  updater.autoDownload = true;
  updater.autoInstallOnAppQuit = true;
  updater.on('update-downloaded', async () => {
    const r = await dialog.showMessageBox(win, {
      type: 'info', title: 'تحديث M Power POS', message: '🆕 تحديث جديد للبرنامج جاهز',
      detail: 'دوس «إعادة تشغيل» والبرنامج هيقفل ويفتح بالنسخة الجديدة في ثواني — بياناتك زي ما هي.',
      buttons: ['إعادة تشغيل دلوقتي', 'بعدين'], defaultId: 0, cancelId: 1
    });
    if (r.response === 0) { await backup(); quitting = true; updater.quitAndInstall(true, true); }
  });
  checkUpdates(false);
  setInterval(() => checkUpdates(false), 6 * HOURLY);
}

app.whenReady().then(() => {
  createWindow();
  setupUpdates();
  setInterval(() => backup(), HOURLY);
});
app.on('window-all-closed', () => app.quit());
