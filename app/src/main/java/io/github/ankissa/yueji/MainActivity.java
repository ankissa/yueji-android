package io.github.ankissa.yueji;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.AtomicFile;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.graphics.Color;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int IMPORT = 1, EXPORT = 2, LIMIT = 8 * 1024 * 1024;
    private WebView web;
    private AtomicFile book;
    private byte[] pending;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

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
        io.shutdown();
        web.destroy();
        super.onDestroy();
    }
}
