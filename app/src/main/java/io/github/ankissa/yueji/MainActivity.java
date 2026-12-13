package io.github.ankissa.yueji;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.util.AtomicFile;
import android.view.HapticFeedbackConstants;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.graphics.Color;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;

public final class MainActivity extends Activity {
    private static final int IMPORT = 1, EXPORT = 2, LIMIT = 8 * 1024 * 1024;
    private WebView web;
    private AtomicFile book;
    private byte[] pending;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final String RELEASES = "https://github.com/ankissa/yueji-android/releases/";
    private static final String LATEST = "https://api.github.com/repos/ankissa/yueji-android/releases/latest";
    private final ExecutorService updates = Executors.newSingleThreadExecutor();
    private volatile String available = "";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        book = new AtomicFile(new File(getFilesDir(), "ledger.json"));
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.rgb(245,246,242));
        web = new WebView(this);
        frame.addView(web);
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            frame.setOnApplyWindowInsetsListener((v,insets) -> {
                android.graphics.Insets pad = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                v.setPadding(pad.left,pad.top,pad.right,pad.bottom);
                return insets;
            });
        }
        setContentView(frame);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) { return true; }
        });
        web.addJavascriptInterface(new Storage(), "Ledger");
        web.loadUrl("file:///android_asset/index.html");
    }

    public final class Storage {
        private final SharedPreferences preferences = getSharedPreferences("preferences", MODE_PRIVATE);

        @JavascriptInterface public boolean hapticsEnabled() {
            return preferences.getBoolean("haptics", true);
        }
        @JavascriptInterface public void setHapticsEnabled(boolean enabled) {
            preferences.edit().putBoolean("haptics", enabled).apply();
        }
        @JavascriptInterface public void haptic(String type) {
            final int effect;
            if ("key".equals(type)) effect = HapticFeedbackConstants.KEYBOARD_TAP;
            else if ("select".equals(type)) effect = Build.VERSION.SDK_INT >= 34
                    ? HapticFeedbackConstants.SEGMENT_TICK : HapticFeedbackConstants.VIRTUAL_KEY;
            else if ("confirm".equals(type)) effect = Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY;
            else return;
            runOnUiThread(() -> {
                if (!isDestroyed() && web.hasWindowFocus() && hapticsEnabled()) {
                    web.performHapticFeedback(effect);
                }
            });
        }
        @JavascriptInterface public synchronized String read() {
            try { return new String(book.readFully(), StandardCharsets.UTF_8); }
            catch (FileNotFoundException e) { return book.getBaseFile().exists() ? "error" : ""; }
            catch (IOException e) { return "error"; }
        }
        @JavascriptInterface public synchronized boolean write(String value) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > LIMIT) return false;
            FileOutputStream stream = null;
            try {
                stream = book.startWrite();
                stream.write(bytes);
                book.finishWrite(stream);
                return true;
            } catch (IOException e) {
                if (stream != null) book.failWrite(stream);
                return false;
            }
        }
        @JavascriptInterface public void backup(String content, boolean csv) {
            runOnUiThread(() -> {
                pending = content.getBytes(StandardCharsets.UTF_8);
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(csv ? "text/csv" : "application/json")
                        .putExtra(Intent.EXTRA_TITLE, "Yueji-" + java.time.LocalDate.now() + (csv ? ".csv" : ".json"));
                open(i, EXPORT);
            });
        }
        @JavascriptInterface public void restore() {
            runOnUiThread(() -> open(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT));
        }
        @JavascriptInterface public void closeApp() { runOnUiThread(() -> finish()); }
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
            catch (Exception e) { return ""; }
        }
        @JavascriptInterface public void checkUpdate(boolean manual) {
            updates.execute(() -> {
                SharedPreferences prefs = getSharedPreferences("updates",MODE_PRIVATE);
                String day = LocalDate.now().toString();
                if (manual || !day.equals(prefs.getString("day",""))) {
                    // Count attempts even when offline. A manual retry is always allowed.
                    prefs.edit().putString("day",day).remove("release").apply();
                    try {
                        available = latestVersion();
                        prefs.edit().putString("release",available).apply();
                    } catch (Exception e) { available = ""; }
                } else {
                    available = prefs.getString("release","");
                }
                String result = JSONObject.quote(available);
                runOnUiThread(() -> {
                    if (!isDestroyed()) web.evaluateJavascript("updateChecked("+result+")",null);
                });
            });
        }
        @JavascriptInterface public void openRelease(boolean download) {
            String v = available;
            String url = download && validVersion(v) ? apkUrl(v) : RELEASES+"latest";
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))); }
                catch (RuntimeException e) { message("无法打开下载链接，请检查浏览器"); }
            });
        }
    }

    private static boolean validVersion(String v) {
        return v.matches("[0-9]{1,6}([.][0-9]{1,6}){2}");
    }
    private static String apkUrl(String v) {
        return RELEASES+"download/v"+v+"/Yueji-"+v+".apk";
    }
    private static String latestVersion() throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection)new URL(LATEST).openConnection();
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(8000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent","Yueji-Android");
        connection.setRequestProperty("Accept","application/vnd.github+json");
        try {
            if (connection.getResponseCode()!=200) throw new IOException();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n=stream.read(buffer))!=-1) {
                    if (out.size()+n>256*1024) throw new IOException();
                    out.write(buffer,0,n);
                }
            }
            JSONObject release = new JSONObject(out.toString("UTF-8"));
            String tag = release.getString("tag_name");
            if (release.getBoolean("draft") || release.getBoolean("prerelease")
                    || !tag.startsWith("v") || !validVersion(tag.substring(1))) throw new IOException();
            String v = tag.substring(1);
            JSONArray assets = release.getJSONArray("assets");
            for (int i=0; i<assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                if (apkUrl(v).equals(asset.optString("browser_download_url"))
                        && "uploaded".equals(asset.optString("state")) && asset.optLong("size")>0) return v;
            }
            throw new IOException();
        } finally {
            connection.disconnect();
        }
    }

    private void open(Intent i,int code) {
        try { startActivityForResult(i,code); }
        catch (RuntimeException e) { pending=null; message("无法打开系统文件选择器"); }
    }
    private void message(String s) {
        runOnUiThread(() -> Toast.makeText(this,s,Toast.LENGTH_SHORT).show());
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        final byte[] bytes = pending;
        pending = null;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (!"content".equals(data.getData().getScheme())) { message("文件来源无效"); return; }
        io.execute(() -> {
            try {
                if (request == EXPORT) {
                    if (bytes == null) { message("请重新导出"); return; }
                    try (OutputStream stream = getContentResolver().openOutputStream(data.getData(),"wt")) {
                        stream.write(bytes);
                    }
                    message("已导出");
                } else if (request == IMPORT) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    try (InputStream stream = getContentResolver().openInputStream(data.getData())) {
                        byte[] buffer = new byte[8192];
                        int size;
                        while ((size = stream.read(buffer)) != -1) {
                            if (out.size()+size > LIMIT) { message("备份超过 8 MB"); return; }
                            out.write(buffer,0,size);
                        }
                    }
                    String quoted = JSONObject.quote(out.toString("UTF-8"));
                    runOnUiThread(() -> { if (!isDestroyed()) web.evaluateJavascript("restoreBook("+quoted+")",null); });
                }
            } catch (Exception e) { message("文件操作失败，请检查文件和存储空间"); }
        });
    }
    @Override protected void onResume() {
        super.onResume();
        if (web != null) web.evaluateJavascript("window.refreshDay && refreshDay()",null);
    }
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.back ? back() : Ledger.closeApp()",null);
    }
    @Override protected void onDestroy() {
        updates.shutdownNow();
        io.shutdown();
        web.destroy();
        super.onDestroy();
    }
}
