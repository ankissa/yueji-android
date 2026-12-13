package io.github.ankissa.yueji;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;

/** Only accept an uploaded APK for a stable tag in the official repository. */
final class Release {
    static final String PAGE = "https://github.com/ankissa/yueji-android/releases/";
    private static final String LATEST = "https://api.github.com/repos/ankissa/yueji-android/releases/latest";
    final String version, notes, digest;
    final long size;

    private Release(String version, String notes, String digest, long size) {
        this.version = version;
        this.notes = notes.substring(0, Math.min(3000, notes.length()));
        this.digest = digest;
        this.size = size;
    }

    static String apkUrl(String v) {
        return PAGE+"download/v"+v+"/Yueji-"+v+".apk";
    }

    static Release parse(String json) throws Exception {
        JSONObject release = new JSONObject(json);
        String tag = release.getString("tag_name");
        if (release.getBoolean("draft") || release.getBoolean("prerelease")
                || !tag.matches("v[0-9]{1,6}([.][0-9]{1,6}){2}")) throw new IOException();
        String v = tag.substring(1);
        JSONArray assets = release.getJSONArray("assets");
        for (int i=0; i<assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String hash = asset.optString("digest");
            long size = asset.optLong("size");
            if (apkUrl(v).equals(asset.optString("browser_download_url"))
                    && "uploaded".equals(asset.optString("state")) && size>0 && size<=32*1024*1024
                    && hash.matches("sha256:[a-f0-9]{64}")) {
                return new Release(v, release.optString("body",""), hash.substring(7), size);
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

    static String fetch() throws IOException {
        HttpsURLConnection c = open(new URL(LATEST));
        c.setRequestProperty("Accept","application/vnd.github+json");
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
        String host = url.getHost();
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null
                && (url.getPort()==-1 || url.getPort()==443)
                && ("github.com".equals(host) || "release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host));
    }

    interface Progress { void report(int percent) throws InterruptedIOException; }

    void download(File target, Progress progress) throws IOException {
        URL url = new URL(apkUrl(version));
        for (int redirects=0; redirects<=4 && allowed(url); redirects++) {
            progress.report(0);
            HttpsURLConnection c = open(url);
            try {
                int code = c.getResponseCode();
                if (code==301 || code==302 || code==303 || code==307 || code==308) {
                    url = new URL(url, c.getHeaderField("Location"));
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

    boolean matches(File apk) throws Exception {
        if (!apk.isFile() || apk.length()!=size) return false;
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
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
