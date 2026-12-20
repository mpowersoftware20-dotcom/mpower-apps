package com.mpowersoftware.pos;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * M Power POS — غلاف أندرويد.
 * البرنامج نفسه بيتحمّل من GitHub Pages (فأي index.html جديد بيوصل لوحده)،
 * والداتا متخزنة جوه التطبيق (مالهاش علاقة بكروم).
 */
public class MainActivity extends Activity {

    static final String APP_URL = "https://mpowersoftware20-dotcom.github.io/mpower-pos/";
    static final String HOST = "mpowersoftware20-dotcom.github.io";
    static final String APP_PATH = "/mpower-pos/";
    static final String REL = "https://github.com/mpowersoftware20-dotcom/mpower-apps/releases/latest/download/";
    static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    static final int RQ_FILE = 11, RQ_CAM = 12, RQ_GEO = 13, RQ_BT = 14, RQ_STORE = 15;

    WebView web;
    ValueCallback<Uri[]> fileCb;
    PermissionRequest pendingPerm;
    GeolocationPermissions.Callback geoCb;
    String geoOrigin;
    boolean pendingUpdate = false;
    final Map<String, BluetoothSocket> socks = new HashMap<>();
    final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setAllowFileAccess(false);
        s.setGeolocationEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " MPowerApp/" + BuildConfig.VERSION_CODE);
        CookieManager.getInstance().setAcceptCookie(true);

        web.addJavascriptInterface(new Bridge(), "MPN");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url != null && url.startsWith("http")) openExternal(url);
        });

        web.loadUrl(APP_URL);
        ui.postDelayed(() -> checkUpdate(false), 5000);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (pendingUpdate && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
            pendingUpdate = false;
            downloadUpdate();
        }
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        synchronized (socks) {
            for (String a : socks.keySet().toArray(new String[0])) closeSock(a);
        }
        super.onDestroy();
    }

    // ---------------- أدوات ----------------
    boolean has(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    void toast(String m) {
        ui.post(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show());
    }

    static String safe(String n) {
        String r = (n == null ? "file" : n).replaceAll("[\\\\/:*?\"<>|]+", "_").trim();
        return r.isEmpty() ? "file" : r;
    }

    void cb(String id, boolean ok, String msg) {
        ui.post(() -> web.evaluateJavascript("window.__mpnCb&&window.__mpnCb(" + JSONObject.quote(id) + "," + ok + "," + JSONObject.quote(msg == null ? "" : msg) + ")", null));
    }

    boolean isApp(Uri u) {
        String sc = u.getScheme(), h = u.getHost(), p = u.getPath();
        return ("https".equals(sc) || "http".equals(sc)) && HOST.equals(h) && p != null && p.startsWith(APP_PATH);
    }

    /** true = اتعاملنا معاه بره البرنامج */
    boolean handleUrl(Uri u) {
        String sc = u.getScheme();
        if (sc == null) return false;
        if (isApp(u)) return false;
        if ("about".equals(sc) || "data".equals(sc) || "javascript".equals(sc)) return false;
        if ("blob".equals(sc)) return true;
        openExternal(u.toString());
        return true;
    }

    void openExternal(String url) {
        try {
            if (url.startsWith("intent:")) {
                Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                try {
                    startActivity(i);
                } catch (Exception e) {
                    String fb = i.getStringExtra("browser_fallback_url");
                    if (fb != null) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fb)));
                    else toast("التطبيق ده مش متسطّب على الموبايل");
                }
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("مفيش تطبيق يفتح اللينك ده");
        }
    }

    void showOffline() {
        String html = "<html dir='rtl'><meta name='viewport' content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;text-align:center;padding:60px 24px;background:#eef2f7;color:#0f2a4d'>"
                + "<div style='font-size:60px'>📶</div><h2>مفيش إنترنت</h2><p style='line-height:1.8;color:#5b6b80'>أول مرة التطبيق محتاج إنترنت عشان يحمّل البرنامج.<br>بعد كده بيشتغل من غير نت.</p>"
                + "<button onclick=\"location.replace('" + APP_URL + "')\" style='background:#f28c28;color:#fff;border:0;border-radius:12px;padding:14px 28px;font-size:17px;font-weight:bold'>🔄 حاول تاني</button></body></html>";
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    // ---------------- WebView ----------------
    class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            return handleUrl(r.getUrl());
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame() && isApp(r.getUrl())) showOffline();
        }
    }

    class Chrome extends WebChromeClient {
        @Override
        public void onPermissionRequest(PermissionRequest r) {
            ui.post(() -> {
                boolean cam = false, mic = false;
                for (String res : r.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) cam = true;
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res)) mic = true;
                }
                if (!cam && !mic) { r.deny(); return; }
                java.util.List<String> need = new java.util.ArrayList<>();
                if (cam && !has(Manifest.permission.CAMERA)) need.add(Manifest.permission.CAMERA);
                if (mic && !has(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO);
                if (need.isEmpty()) r.grant(r.getResources());
                else { pendingPerm = r; requestPermissions(need.toArray(new String[0]), RQ_CAM); }
            });
        }

        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback c) {
            if (has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                c.invoke(origin, true, false);
            } else {
                geoCb = c; geoOrigin = origin;
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, RQ_GEO);
            }
        }

        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> c, FileChooserParams p) {
            if (fileCb != null) fileCb.onReceiveValue(null);
            fileCb = c;
            try {
                Intent i = p.createIntent();
                if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(Intent.createChooser(i, "اختار ملف"), RQ_FILE);
                return true;
            } catch (Exception e) {
                fileCb = null;
                return false;
            }
        }

        @Override
        public boolean onCreateWindow(WebView v, boolean dialog, boolean user, Message msg) {
            WebView tmp = new WebView(MainActivity.this);
            tmp.setWebViewClient(new WebViewClient() {
                boolean done = false;
                void take(String url) {
                    if (done || url == null || url.equals("about:blank")) return;
                    done = true;
                    Uri u = Uri.parse(url);
                    if (!handleUrl(u)) web.loadUrl(url);
                    ui.post(tmp::destroy);
                }
                @Override
                public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) {
                    take(r.getUrl().toString());
                    return true;
                }
                @Override
                public void onPageStarted(WebView w, String url, Bitmap f) {
                    take(url);
                }
            });
            ((WebView.WebViewTransport) msg.obj).setWebView(tmp);
            msg.sendToTarget();
            return true;
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == RQ_FILE && fileCb != null) {
            Uri[] r = null;
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    ClipData cd = data.getClipData();
                    r = new Uri[cd.getItemCount()];
                    for (int i = 0; i < cd.getItemCount(); i++) r[i] = cd.getItemAt(i).getUri();
                } else if (data.getData() != null) {
                    r = new Uri[]{data.getData()};
                }
            }
            fileCb.onReceiveValue(r);
            fileCb = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (req == RQ_CAM && pendingPerm != null) {
            java.util.List<String> g = new java.util.ArrayList<>();
            for (String res : pendingPerm.getResources()) {
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res) && has(Manifest.permission.CAMERA)) g.add(res);
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res) && has(Manifest.permission.RECORD_AUDIO)) g.add(res);
            }
            if (!g.isEmpty()) pendingPerm.grant(g.toArray(new String[0]));
            else pendingPerm.deny();
            pendingPerm = null;
        } else if (req == RQ_GEO && geoCb != null) {
            geoCb.invoke(geoOrigin, ok, false);
            geoCb = null;
        } else if (req == RQ_BT && ok) {
            toast("✅ تمام — دوس اختيار الطابعة تاني");
        } else if (req == RQ_STORE && ok) {
            toast("✅ تمام — دوس تنزيل تاني");
        }
    }

    // ---------------- بلوتوث (طابعات SPP) ----------------
    void closeSock(String addr) {
        BluetoothSocket s = socks.remove(addr);
        if (s != null) try { s.close(); } catch (Exception ignored) { }
    }

    @SuppressWarnings({"MissingPermission", "deprecation"})
    void writeBt(String addr, byte[] data) throws Exception {
        synchronized (socks) {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) throw new IOException("no bt");
            for (int attempt = 0; attempt < 2; attempt++) {
                BluetoothSocket s = socks.get(addr);
                try {
                    if (s == null || !s.isConnected()) {
                        try { a.cancelDiscovery(); } catch (Exception ignored) { }
                        BluetoothDevice d = a.getRemoteDevice(addr);
                        s = d.createRfcommSocketToServiceRecord(SPP);
                        try {
                            s.connect();
                        } catch (IOException ce) {
                            try { s.close(); } catch (Exception ignored) { }
                            s = d.createInsecureRfcommSocketToServiceRecord(SPP);
                            s.connect();
                        }
                        socks.put(addr, s);
                    }
                    OutputStream os = s.getOutputStream();
                    for (int i = 0; i < data.length; i += 1024) {
                        os.write(data, i, Math.min(1024, data.length - i));
                        os.flush();
                        Thread.sleep(6);
                    }
                    return;
                } catch (IOException e) {
                    closeSock(addr);
                    if (attempt == 1) throw e;
                }
            }
        }
    }

    // ---------------- الجسر مع البرنامج (window.MPN) ----------------
    class Bridge {
        // نقل الدخول من المتصفح: يقرا الكود اللي المتصفح نسخه
        @JavascriptInterface
        public String clip() {
            final String[] out = {""};
            final java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                        CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                        if (t != null && t.toString().startsWith("MPWR:")) out[0] = t.toString();
                    }
                } catch (Exception ignored) { }
                l.countDown();
            });
            try { l.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return out[0];
        }

        @JavascriptInterface
        public void clipClear() {
            runOnUiThread(() -> {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("", ""));
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public String info() {
            return "{\"ver\":" + BuildConfig.VERSION_CODE + ",\"name\":" + JSONObject.quote(BuildConfig.VERSION_NAME) + "}";
        }

        @JavascriptInterface
        @SuppressWarnings({"MissingPermission", "deprecation"})
        public String btList() {
            try {
                if (Build.VERSION.SDK_INT >= 31 && !has(Manifest.permission.BLUETOOTH_CONNECT)) {
                    ui.post(() -> requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, RQ_BT));
                    return "{\"error\":\"perm\"}";
                }
                BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                if (a == null) return "[]";
                if (!a.isEnabled()) return "{\"error\":\"off\"}";
                JSONArray arr = new JSONArray();
                for (BluetoothDevice d : a.getBondedDevices()) {
                    JSONObject o = new JSONObject();
                    o.put("name", d.getName() == null ? "" : d.getName());
                    o.put("addr", d.getAddress());
                    arr.put(o);
                }
                return arr.toString();
            } catch (SecurityException e) {
                return "{\"error\":\"perm\"}";
            } catch (Exception e) {
                return "[]";
            }
        }

        @JavascriptInterface
        public void btWrite(String id, String addr, String b64) {
            new Thread(() -> {
                try {
                    writeBt(addr, Base64.decode(b64, Base64.DEFAULT));
                    cb(id, true, "ok");
                } catch (Exception e) {
                    synchronized (socks) { closeSock(addr); }
                    cb(id, false, "الطابعة مش بترد — اتأكد إنها شغالة وقريبة ومتقرنة بالموبايل");
                }
            }).start();
        }

        @JavascriptInterface
        public void saveFile(String id, String name, String mime, String b64) {
            if (Build.VERSION.SDK_INT < 29 && !has(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                ui.post(() -> requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, RQ_STORE));
                cb(id, false, "اسمح للتطبيق بالتخزين ودوس تاني");
                return;
            }
            new Thread(() -> {
                try {
                    byte[] data = Base64.decode(b64, Base64.DEFAULT);
                    String fn = safe(name);
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fn);
                        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
                        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/M Power");
                        Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                        if (u == null) throw new IOException("insert");
                        try (OutputStream os = getContentResolver().openOutputStream(u)) {
                            if (os == null) throw new IOException("open");
                            os.write(data);
                        }
                    } else {
                        @SuppressWarnings("deprecation")
                        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "M Power");
                        //noinspection ResultOfMethodCallIgnored
                        dir.mkdirs();
                        try (FileOutputStream f = new FileOutputStream(new File(dir, fn))) { f.write(data); }
                    }
                    cb(id, true, fn);
                } catch (Exception e) {
                    cb(id, false, "مقدرتش أحفظ الملف");
                }
            }).start();
        }

        @JavascriptInterface
        public void share(String id, String name, String mime, String b64, String text) {
            ui.post(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    if (name != null && !name.isEmpty()) {
                        File dir = new File(getCacheDir(), "share");
                        //noinspection ResultOfMethodCallIgnored
                        dir.mkdirs();
                        File f = new File(dir, safe(name));
                        try (FileOutputStream o = new FileOutputStream(f)) { o.write(Base64.decode(b64, Base64.DEFAULT)); }
                        Uri u = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f);
                        i.setType(mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
                        i.putExtra(Intent.EXTRA_STREAM, u);
                        i.setClipData(ClipData.newRawUri("", u));
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } else {
                        i.setType("text/plain");
                    }
                    if (text != null && !text.isEmpty()) i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, "إرسال"));
                    cb(id, true, "");
                } catch (Exception e) {
                    cb(id, false, "مقدرتش أبعت الملف");
                }
            });
        }

        @JavascriptInterface
        public void print() {
            ui.post(() -> {
                try {
                    PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                    PrintDocumentAdapter ad = web.createPrintDocumentAdapter("M Power POS");
                    pm.print("M Power POS", ad, new PrintAttributes.Builder().build());
                } catch (Exception e) {
                    toast("الطباعة مش متاحة على الموبايل ده");
                }
            });
        }

        @JavascriptInterface
        public void checkUpdate() {
            ui.post(() -> MainActivity.this.checkUpdate(true));
        }
    }

    // ---------------- تحديث التطبيق نفسه ----------------
    static String httpGet(String u) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Cache-Control", "no-cache");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    void checkUpdate(boolean manual) {
        new Thread(() -> {
            try {
                JSONObject o = new JSONObject(httpGet(REL + "version.json?t=" + System.currentTimeMillis()));
                int v = o.optInt("apk", 0);
                if (v > BuildConfig.VERSION_CODE) ui.post(() -> askUpdate(o.optString("notes", "")));
                else if (manual) toast("✅ عندك أحدث نسخة من التطبيق");
            } catch (Exception e) {
                if (manual) toast("مقدرتش أشيّك على التحديث — اتأكد من النت");
            }
        }).start();
    }

    void askUpdate(String notes) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("🆕 فيه تحديث لتطبيق M Power")
                .setMessage("نسخة جديدة من التطبيق جاهزة — بياناتك هتفضل زي ما هي." + (notes.isEmpty() ? "" : "\n\n" + notes))
                .setPositiveButton("تحديث", (d, w) -> downloadUpdate())
                .setNegativeButton("بعدين", null)
                .show();
    }

    @SuppressWarnings("deprecation")
    void downloadUpdate() {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                    .setTitle("خطوة واحدة")
                    .setMessage("فعّل «السماح من هذا المصدر» للتطبيق، وارجع — التحديث هيكمّل لوحده.")
                    .setPositiveButton("تمام", (d, w) -> {
                        pendingUpdate = true;
                        startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                    })
                    .setNegativeButton("إلغاء", null)
                    .show();
            return;
        }
        ProgressDialog pd = new ProgressDialog(this);
        pd.setMessage("⏳ بنزّل التحديث...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "apk");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File f = new File(dir, "update.apk");
                HttpURLConnection c = (HttpURLConnection) new URL(REL + "MPowerPOS.apk").openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                int total = c.getContentLength();
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[16384];
                    int n, got = 0;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        if (total > 0) {
                            final int p = (int) (got * 100L / total);
                            ui.post(() -> pd.setProgress(p));
                        }
                    }
                } finally {
                    c.disconnect();
                }
                ui.post(() -> {
                    pd.dismiss();
                    Uri u = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(u, "application/vnd.android.package-archive");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                });
            } catch (Exception e) {
                ui.post(pd::dismiss);
                toast("مقدرتش أنزّل التحديث — اتأكد من النت وجرّب تاني");
            }
        }).start();
    }
}
