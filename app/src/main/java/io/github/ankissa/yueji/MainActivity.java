package io.github.ankissa.yueji;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsetsController;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.graphics.Color;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.provider.Settings;
import java.util.Arrays;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int IMPORT = 1, EXPORT = 2, LIMIT = 8 * 1024 * 1024;
    private WebView web;
    private FrameLayout frame;
    private SharedPreferences preferences;
    private LedgerStore store;
    private final Runnable changed=()->runOnUiThread(()->{
        if(this.resumed && !isDestroyed()) web.evaluateJavascript("window.refreshAuto && refreshAuto()",null);
    });
    private byte[] pending;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final int ALLOW_INSTALL = 3;
    private final ExecutorService updates = Executors.newSingleThreadExecutor();
    private Release available;
    private volatile int generation;
    private boolean resumed;
    private static final int STATEMENTS=4;
    private static final int POST_ALERTS=5;
    private final java.util.Queue<String> receiptLinks=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private BillSession batch,picking;
    private String pickingSource;

    private void receiveLink(Intent intent) {
        String action=intent.getAction();
        if(ReceiptNotifications.HEALTH_ACTION.equals(action)){
            if((intent.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)==0)receiptLinks.offer("health");
            intent.setAction(Intent.ACTION_MAIN);
            return;
        }
        if(action==null || !action.startsWith(ReceiptNotifications.ACTION)
                || (intent.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0) return;
        String id=action.substring(ReceiptNotifications.ACTION.length());
        if(id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            receiptLinks.offer(id);
        intent.setAction(Intent.ACTION_MAIN);
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receiveLink(intent);
        setIntent(intent);
        changed.run();
    }
    private void alertSettings(boolean request) {
        try {
            store.notifications.channels();
            if(request && Build.VERSION.SDK_INT>=33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
                    (!preferences.getBoolean("postAsked",false) ||
                     shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS))) {
                preferences.edit().putBoolean("postAsked",true).apply();
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},POST_ALERTS);
            } else if(!request || !getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()) {
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
            }
        } catch(RuntimeException e) { message("请在系统设置中允许月记发送通知"); }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==POST_ALERTS) {
            if(results.length==0 || results[0]!=PackageManager.PERMISSION_GRANTED)
                message("未允许发送通知，自动记账仍可使用");
            changed.run();
        }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        receiveLink(getIntent());
        store=LedgerStore.get(this);
        preferences = getSharedPreferences("preferences", MODE_PRIVATE);
        frame = new FrameLayout(this);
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
        applyThemeColors();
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

    private boolean systemDark() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyThemeColors() {
        String mode = preferences.getString("theme", "system");
        boolean dark = "dark".equals(mode) || ("system".equals(mode) && systemDark());
        int background = dark ? Color.rgb(16,25,23) : Color.rgb(245,246,242);
        frame.setBackgroundColor(background);
        web.setBackgroundColor(background);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(dark ? Color.rgb(26,39,36) : Color.WHITE);
        if (Build.VERSION.SDK_INT >= 30) {
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 : mask, mask);
        } else {
            View decor = getWindow().getDecorView();
            int mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(dark ? flags & ~mask : flags | mask);
        }
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        applyThemeColors();
        web.evaluateJavascript("window.applyTheme && applyTheme()", null);
    }

    public final class Storage {
        private static final String FEEDBACK="leaf5565854@gmail.com";
        @JavascriptInterface public void feedback(String text){
            if(text==null||text.trim().isEmpty()||text.length()>1000)return;
            runOnUiThread(()->{
                String subject="月记意见反馈 "+version();
                Uri mail=Uri.parse("mailto:"+FEEDBACK+"?subject="+Uri.encode(subject)+"&body="+Uri.encode(text));
                try{
                    startActivity(new Intent(Intent.ACTION_SENDTO,mail)
                        .putExtra(Intent.EXTRA_SUBJECT,subject).putExtra(Intent.EXTRA_TEXT,text));
                }catch(RuntimeException e){message("未能打开邮箱，请复制地址后手动发送");}
            });
        }
        @JavascriptInterface public void copyFeedbackAddress(){
            runOnUiThread(()->{
                try{
                    getSystemService(android.content.ClipboardManager.class)
                        .setPrimaryClip(android.content.ClipData.newPlainText("月记反馈",FEEDBACK));
                    if(Build.VERSION.SDK_INT<33)message("邮箱地址已复制");
                }catch(RuntimeException e){message("请长按邮箱地址复制");}
            });
        }
        @JavascriptInterface public boolean isSystemDark() { return systemDark(); }
        @JavascriptInterface public String theme() { return preferences.getString("theme", "system"); }
        @JavascriptInterface public void setTheme(String mode) {
            if (!"system".equals(mode) && !"dark".equals(mode) && !"light".equals(mode)) return;
            preferences.edit().putString("theme", mode).apply();
            runOnUiThread(() -> { if (!isDestroyed()) applyThemeColors(); });
        }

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
        @JavascriptInterface public String read() { return store.snapshot(); }
        @JavascriptInterface public String change(String cmd,String revision) { return store.change(cmd,revision); }
        @JavascriptInterface public String autoStatus() { return store.status(); }
        @JavascriptInterface public String nextReceipt() { return receiptLinks.poll(); }
        @JavascriptInterface public void alertAccess(boolean request) {
            runOnUiThread(()->alertSettings(request));
        }
        @JavascriptInterface public void backgroundSettings() {
            runOnUiThread(()->{
                try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))); }
                catch(RuntimeException e) { message("请在系统设置中搜索月记"); }
            });
        }
        @JavascriptInterface public boolean autoOption(String key,boolean value) { return store.option(key,value); }
        @JavascriptInterface public String autoDemo() { return LedgerTransactions.demo(); }
        @JavascriptInterface public String billSources(){return preferences.getString("billSources","wx,ali,cmb,boc");}
        @JavascriptInterface public void bills(String raw){
            runOnUiThread(()->billCommand(raw));
        }
        @JavascriptInterface public void autoSettings(boolean pages) {
            runOnUiThread(()-> {
                try {
                    startActivity(new Intent(pages?Settings.ACTION_ACCESSIBILITY_SETTINGS:Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch(RuntimeException e) { message("请在系统设置中搜索通知使用权或无障碍"); }
            });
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
        @JavascriptInterface public void closeApp() {
            runOnUiThread(()->{if(!moveTaskToBack(true))finish();});
        }
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
            catch (Exception e) { return ""; }
        }
        @JavascriptInterface public void checkUpdate(boolean manual) {
            updates.execute(() -> {
                SharedPreferences prefs = getSharedPreferences("updates",MODE_PRIVATE);
                String day = LocalDate.now().toString();
                boolean fresh = manual || !day.equals(prefs.getString("checkedDay",""));
                Release result = null;
                boolean offline=false;
                try {
                    result=Release.parse(prefs.getString("metadata",""),prefs.getBoolean("gitee",false));
                }catch(Exception ignored){fresh=true;}
                if(fresh)try{
                    Release.Checked check=Release.fetch(Release::read,version(),result);
                    result=check.release;
                    prefs.edit().putString("checkedDay",day).putString("metadata",check.raw)
                            .putBoolean("gitee",result.gitee).apply();
                }catch(Exception unavailable){
                    offline=true;
                    prefs.edit().remove("checkedDay").apply();
                }
                Release release = result;
                boolean failed=offline, announce=fresh&&!offline;
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    available = release;
                    String args = release==null ? "''" : JSONObject.quote(release.version)+","
                            +JSONObject.quote(release.notes)+","+release.size+","+announce+","
                            +JSONObject.quote(release.gitee?"Gitee":"GitHub")+","+failed;
                    web.evaluateJavascript("updateChecked("+args+")",null);
                });
            });
        }
        @JavascriptInterface public void openRelease() {
            browseRelease(Release.PAGE);
        }
        @JavascriptInterface public void openGitee() {
            browseRelease(Release.GITEE_PAGE);
        }
        private void browseRelease(String page) {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(page+"latest"))); }
                catch (RuntimeException e) { message("无法打开发布页，请检查浏览器"); }
            });
        }
        @JavascriptInterface public void downloadUpdate(String version) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                Release release = available;
                if (release==null || !release.version.equals(version)) {
                    updateStatus("failed");
                    return;
                }
                int request = ++generation;
                updates.execute(() -> prepareUpdate(release, request));
            });
        }
        @JavascriptInterface public void cancelUpdate() {
            runOnUiThread(() -> generation++);
        }
        @JavascriptInterface public void authorizeUpdate() {
            runOnUiThread(() -> {
                try {
                    startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:"+getPackageName())), ALLOW_INSTALL);
                } catch (RuntimeException e) { updateStatus("blocked"); }
            });
        }
    }

    private void updateStatus(String state) {
        if (!isDestroyed()) web.evaluateJavascript("updateStatus("+JSONObject.quote(state)+")",null);
    }

    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28) {
            return info.signingInfo==null ? null : info.signingInfo.getApkContentsSigners();
        }
        return info.signatures;
    }

    private boolean validUpgrade(File apk, Release release) throws Exception {
        PackageManager pm = getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo installed = pm.getPackageInfo(getPackageName(),flags);
        PackageInfo candidate = pm.getPackageArchiveInfo(apk.getAbsolutePath(),flags);
        if (candidate==null || !getPackageName().equals(candidate.packageName)
                || !release.version.equals(candidate.versionName)) return false;
        boolean newer = Build.VERSION.SDK_INT >= 28
                ? candidate.getLongVersionCode()>installed.getLongVersionCode()
                : candidate.versionCode>installed.versionCode;
        Signature[] current = signers(installed);
        return newer && current!=null && current.length>0 && Arrays.equals(current,signers(candidate));
    }

    private void prepareUpdate(Release release, int request) {
        File apk = UpdateProvider.apk(this);
        File part = null;
        String failure = "failed";
        try {
            if (generation!=request) return;
            if (!release.matches(apk)) {
                part = File.createTempFile("yueji-", ".apk", getCacheDir());
                release.download(part, new Release.Progress() {
                    int last = -1;
                    public void report(int percent) throws InterruptedIOException {
                        if (generation!=request) throw new InterruptedIOException();
                        if (last==percent) return;
                        last = percent;
                        runOnUiThread(() -> {
                            if (generation==request) web.evaluateJavascript("updateProgress("+percent+")",null);
                        });
                    }
                });
            }
            runOnUiThread(() -> { if (generation==request) updateStatus("verifying"); });
            failure = "invalid";
            File candidate = part==null ? apk : part;
            if ((part!=null && !release.matches(part)) || !validUpgrade(candidate, release)) {
                throw new IOException();
            }
            if (generation!=request) return;
            failure = "failed";
            if (part!=null && !part.renameTo(apk)) throw new IOException();
            runOnUiThread(() -> {
                if (generation!=request || available!=release || isDestroyed()) return;
                try {
                    if (!getPackageManager().canRequestPackageInstalls()) {
                        updateStatus("permission");
                        return;
                    }
                    updateStatus("ready");
                    if (resumed && !isFinishing()) {
                        Intent install = new Intent(Intent.ACTION_VIEW)
                                .setDataAndType(UpdateProvider.URI,UpdateProvider.TYPE)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(install);
                    }
                } catch (RuntimeException e) { updateStatus("blocked"); }
            });
        } catch (Exception e) {
            String state = e instanceof Release.InvalidFile?"invalid":failure;
            runOnUiThread(() -> { if (generation==request) updateStatus(state); });
        } finally {
            if (part!=null) part.delete();
        }
    }

    private void reply(JSONObject result){
        if(!isDestroyed())web.evaluateJavascript("window.billResult("+JSONObject.quote(result.toString())+")",null);
    }
    private void billError(String msg){
        try{reply(new JSONObject().put("error",msg));}catch(Exception ignored){}
    }
    private void cancelBills(){
        if(batch==null)return;
        batch.canceled=true;
        if(batch.scanning&&store.scanner!=null)store.scanner.stop("已取消");
        batch=null;picking=null;
    }
    private void billCommand(String raw){
        if(isDestroyed())return;
        try{
            JSONObject cmd=new JSONObject(raw);
            String op=cmd.getString("op");
            if(op.equals("cancel")){cancelBills();return;}
            if(op.equals("begin")){
                cancelBills();batch=new BillSession(cmd);
                preferences.edit().putString("billSources",String.join(",",batch.selected)).apply();
            }
            BillSession s=batch;
            if(s==null){billError("检测已结束，请重新开始");return;}
            if(s.busy)return;
            if(s.scanning&&op.equals("stop")&&store.scanner!=null)store.scanner.stop("已停止，已读取的记录保留");
            if(!s.scanning){
                if(op.equals("scan")){
                    String source=cmd.getString("source");
                    if(!s.selected.contains(source)||store.scanner==null){billError("无障碍服务尚未连接，请检查状态或导入截图");return;}
                    s.review=null;store.scanner.start(s,source,cmd.optBoolean("swipe"));
                }else if(op.equals("files")||op.equals("images")){
                    pickingSource=op.equals("images")?cmd.getString("source"):null;
                    if(pickingSource!=null&&!s.selected.contains(pickingSource))throw new IOException();
                    s.review=null;picking=s;
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(pickingSource==null?"*/*":"image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),STATEMENTS);
                    return;
                }else if(op.equals("preview")||op.equals("confirm")){
                    s.busy=true;
                    io.execute(()->{
                        JSONObject result=new JSONObject();
                        try{
                            if(op.equals("confirm")){
                                Reconcile r=s.review;
                                if(r==null||!r.ticket.equals(cmd.getString("ticket"))||s.canceled)throw new IOException();
                                if(store.confirmPreview(r.book,r.revision))result.put("saved",true);
                                else result.put("stale",true);
                                s.review=null;
                            }else{
                                Reconcile r=new Reconcile(store.rawForPreview(),s.bills,cmd.getJSONObject("changes"));
                                s.review=r;
                                result.put("rows",r.preview).put("ticket",r.ticket);
                            }
                        }catch(Exception e){
                            try{result.put("error","核对或保存失败，请检查输入、存储空间和账本大小");}catch(Exception ignored){}
                        }
                        runOnUiThread(()->{
                            if(s!=batch)return;
                            s.busy=false;reply(result);
                            if(result.optBoolean("saved"))cancelBills();
                        });
                    });
                    return;
                }
            }
            reply(s.summary());
        }catch(Exception e){billError("无法开始检测，请检查日期、来源和系统文件选择器");}
    }
    private void readStatements(int result,Intent data){
        BillSession s=picking;picking=null;
        String source=pickingSource;pickingSource=null;
        if(s==null||s!=batch)return;
        java.util.List<Uri> uris=new java.util.ArrayList<>();
        if(result==RESULT_OK&&data!=null){
            android.content.ClipData clip=data.getClipData();
            if(clip!=null){
                if(clip.getItemCount()>12){billError("每次最多选择 12 个文件");return;}
                for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());
            }else if(data.getData()!=null)uris.add(data.getData());
        }
        s.busy=true;
        io.execute(()->{
            if(!uris.isEmpty()){
                if(source!=null)ScreenshotReader.read(getApplicationContext(),s,source,uris);
                else s.files(getApplicationContext(),uris);
            }else s.status="已取消选择，已有检测结果保留";
            runOnUiThread(()->{
                if(batch!=s)return;
                s.busy=false;
                try{reply(s.summary());}catch(Exception e){billError("读取失败，请重试");}
            });
        });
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
        if(request==STATEMENTS){readStatements(result,data);return;}
        if (request==ALLOW_INSTALL) {
            updateStatus(getPackageManager().canRequestPackageInstalls() ? "authorized" : "permission");
            return;
        }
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
        resumed = true;
        store.observer=changed;
        store.checkHealth();
        changed.run();
        if (web != null) web.evaluateJavascript("window.refreshDay && refreshDay()",null);
    }
    @Override protected void onPause() {
        resumed = false;
        if(store.observer==changed) store.observer=null;
        super.onPause();
    }
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.back ? back() : Ledger.closeApp()",null);
    }
    @Override protected void onDestroy() {
        cancelBills();
        generation++;
        updates.shutdownNow();
        io.shutdown();
        web.destroy();
        super.onDestroy();
    }
}
