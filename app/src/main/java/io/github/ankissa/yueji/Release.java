package io.github.ankissa.yueji;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.net.SocketTimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Pinned release locations. Response bodies never supply arbitrary download URLs. */
final class Release {
    static final String PAGE = "https://github.com/ankissa/yueji-android/releases/";
    private static final String LATEST = "https://api.github.com/repos/ankissa/yueji-android/releases/latest";
    static final String GITEE_REPO = "lykeria/yueji-android";
    static final String GITEE_PAGE = "https://gitee.com/"+GITEE_REPO+"/releases/";
    static final String GITEE_LATEST = "https://gitee.com/api/v5/repos/"+GITEE_REPO+"/releases/latest";
    private static final Pattern INFO=Pattern.compile("(?m)^APK: ([1-9][0-9]{0,7})[ \\t]*\\r?\\nSHA256: ([a-f0-9]{64})[ \\t]*$");
    final String version, notes, digest;
    final boolean gitee;
    final long size;

    private Release(String version, String notes, String digest, long size, boolean gitee) {
        this.gitee=gitee;
        this.version = version;
        this.notes = notes.substring(0, Math.min(3000, notes.length()));
        this.digest = digest;
        this.size = size;
    }

    static String apkUrl(String v) {
        return PAGE+"download/v"+v+"/Yueji-"+v+".apk";
    }
    static String giteeUrl(String v) {
        return GITEE_PAGE+"download/v"+v+"/Yueji-"+v+".apk";
    }

    static Release parse(String json) throws Exception {
        return parse(json,false);
    }
    static Release parse(String json,boolean gitee) throws Exception {
        JSONObject release = new JSONObject(json);
        String tag = release.getString("tag_name");
        if ((gitee?release.optBoolean("draft"):release.getBoolean("draft")) || release.getBoolean("prerelease")
                || !tag.matches("v[0-9]{1,6}([.][0-9]{1,6}){2}")) throw new IOException();
        String v = tag.substring(1);
        String notes=release.optString("body","");
        JSONArray assets = release.getJSONArray("assets");
        for (int i=0; i<assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if(gitee){
                if(!giteeUrl(v).equals(asset.optString("browser_download_url"))
                        || !("Yueji-"+v+".apk").equals(asset.optString("name")))continue;
                // Gitee omits size and digest from the public asset list.
                Matcher m=INFO.matcher(notes);
                if(!m.find())throw new IOException();
                long bytes=Long.parseLong(m.group(1));
                String sha=m.group(2);
                if(bytes>32*1024*1024||m.find())throw new IOException();
                return new Release(v,m.replaceFirst("").trim(),sha,bytes,true);
            }
            String hash = asset.optString("digest");
            long size = asset.optLong("size");
            if (apkUrl(v).equals(asset.optString("browser_download_url"))
                    && "uploaded".equals(asset.optString("state")) && size>0 && size<=32*1024*1024
                    && hash.matches("sha256:[a-f0-9]{64}")) {
                return new Release(v, notes, hash.substring(7), size,false);
            }
        }
        throw new IOException();
    }

    private static HttpsURLConnection open(URL url) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection)url.openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent","Yueji-Android");
        c.setRequestProperty("Accept-Encoding","identity");
        return c;
    }

    interface Reader { String read(String endpoint) throws IOException; }
    static final class Checked {
        final String raw;
        final Release release;
        Checked(String raw,boolean gitee)throws Exception{
            this.raw=raw;
            release=parse(raw,gitee);
        }
    }
    private boolean olderThan(String other){
        if(other==null||!other.matches("[0-9]{1,6}([.][0-9]{1,6}){2}"))return false;
        String[] a=version.split("\\."),b=other.split("\\.");
        for(int i=0;i<3;i++){
            int delta=Integer.parseInt(a[i])-Integer.parseInt(b[i]);
            if(delta!=0)return delta<0;
        }
        return false;
    }
    static Checked fetch(Reader reader) throws Exception {
        return fetch(reader,"",null);
    }
    static Checked fetch(Reader reader,String installed,Release cached) throws Exception {
        // Do not replace a newer listing with an outdated one while the two hosts are syncing.
        try{
            Checked primary=new Checked(reader.read(GITEE_LATEST),true);
            if(!primary.release.olderThan(installed)&&(cached==null||!primary.release.olderThan(cached.version)))
                return primary;
        }catch(Exception unavailable){ /* Invalid or inaccessible listing. Try GitHub. */ }
        Checked fallback=new Checked(reader.read(LATEST),false);
        if(fallback.release.olderThan(installed)||cached!=null&&fallback.release.olderThan(cached.version))
            throw new IOException("Stale release listing");
        return fallback;
    }
    static String read(String endpoint) throws IOException {
        HttpsURLConnection c = open(new URL(endpoint));
        c.setConnectTimeout(4000);
        c.setReadTimeout(5000);
        c.setRequestProperty("Accept",LATEST.equals(endpoint)?"application/vnd.github+json":"application/json");
        try {
            if (c.getResponseCode()!=200) throw new IOException();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream stream = c.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n=stream.read(buffer))!=-1) {
                    if (out.size()+n>256*1024) throw new IOException();
                    out.write(buffer,0,n);
                }
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally { c.disconnect(); }
    }

    static boolean allowed(URL url) {
        return allowed(url,false);
    }
    static boolean allowed(URL url,boolean gitee) {
        String host = url.getHost();
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null
                && (url.getPort()==-1 || url.getPort()==443)
                && (gitee?("gitee.com".equals(host)||"foruda.gitee.com".equals(host)):
                    ("github.com".equals(host) || "release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host)));
    }

    interface Progress { void report(int percent) throws InterruptedIOException; }

    void download(File target, Progress progress) throws IOException {
        download(target,progress,this::transfer);
    }
    interface Transfer {void get(boolean domestic,File file,Progress progress) throws IOException;}
    static final class InvalidFile extends IOException {}
    void download(File target,Progress progress,Transfer transfer)throws IOException{
        // Each attempt overwrites the partial file. User cancellation never tries another host.
        boolean invalid=false;
        for(int i=0;i<2;i++){
            progress.report(0);
            try{
                transfer.get(i==0?gitee:!gitee,target,progress);
                if(matches(target))return;
                invalid=true;
            }catch(SocketTimeoutException timeout){
                // A network timeout, unlike explicit cancellation, allows failover.
            }catch(InterruptedIOException canceled){throw canceled;}
            catch(IOException unavailable){ /* Try the other official source. */ }
        }
        if(invalid)throw new InvalidFile();
        throw new IOException();
    }
    void transfer(boolean domestic,File target,Progress progress)throws IOException{
        URL url = new URL(domestic?giteeUrl(version):apkUrl(version));
        for (int redirects=0; redirects<=4 && allowed(url,domestic); redirects++) {
            progress.report(0);
            HttpsURLConnection c = open(url);
            try {
                int code = c.getResponseCode();
                if (code==301 || code==302 || code==303 || code==307 || code==308) {
                    String next=c.getHeaderField("Location");
                    if(next==null||next.isEmpty())throw new IOException();
                    url = new URL(url, next);
                    continue;
                }
                if (code!=200) throw new IOException();
                try (InputStream stream = c.getInputStream();
                     OutputStream out = new FileOutputStream(target)) {
                    copy(stream, out, progress);
                }
                return;
            } finally { c.disconnect(); }
        }
        throw new IOException();
    }

    void copy(InputStream in, OutputStream out, Progress progress) throws IOException {
        byte[] buffer = new byte[16384];
        int total=0, n;
        while ((n=in.read(buffer))!=-1) {
            total+=n;
            if (total>size) throw new IOException();
            out.write(buffer,0,n);
            progress.report((int)(total*100L/size));
        }
        if (total!=size) throw new IOException();
    }

    boolean matches(File apk) throws IOException {
        if (!apk.isFile() || apk.length()!=size) return false;
        MessageDigest sha;
        try{sha=MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
        try (InputStream in = new FileInputStream(apk)) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n=in.read(buffer))!=-1) sha.update(buffer,0,n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format("%02x", b & 255));
        return digest.contentEquals(hex);
    }
}
