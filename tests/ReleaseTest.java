package io.github.ankissa.yueji;

import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;

/** Run with assertions enabled. Pass a tag without 'v' to also check the public release. */
public final class ReleaseTest {
    interface Step { void run() throws Exception; }
    static void rejected(Step step) throws Exception {
        try { step.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("Rejected input accepted");
    }

    public static void main(String[] args) throws Exception {
        String hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        JSONObject asset = new JSONObject().put("browser_download_url",Release.apkUrl("1.3.0"))
                .put("size",3).put("state","uploaded").put("digest","sha256:"+hash);
        JSONObject meta = new JSONObject().put("tag_name","v1.3.0").put("draft",false)
                .put("prerelease",false).put("body","版本说明").append("assets",asset);
        String json = meta.toString();
        Release r = Release.parse(json);
        assert r.version.equals("1.3.0") && r.notes.equals("版本说明");
        rejected(() -> Release.parse(json.replace("v1.3.0","v1.3.0-beta")));
        rejected(() -> Release.parse(json.replace("false","true")));
        rejected(() -> Release.parse(json.replace(hash,"bad")));
        rejected(() -> Release.parse(json.replace("github.com","example.com")));
        rejected(() -> Release.parse(json.replace("uploaded","new")));
        assert Release.allowed(new URL("https://release-assets.githubusercontent.com/example"));
        for (String url : new String[]{"http://github.com/", "https://github.com.example.com/",
                "https://github.com:8888/", "https://user@github.com/"}) assert !Release.allowed(new URL(url));
        byte[] bytes = {97,98,99};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        rejected(() -> r.copy(new ByteArrayInputStream(new byte[2]), out, p -> {}));
        rejected(() -> r.copy(new ByteArrayInputStream(new byte[4]), out, p -> {}));
        rejected(() -> r.copy(new ByteArrayInputStream(bytes), out, p -> {throw new InterruptedIOException();}));
        File file = File.createTempFile("release-", ".apk");
        try {
            Files.write(file.toPath(),bytes);
            assert r.matches(file);
            Files.write(file.toPath(),new byte[3]);
            assert !r.matches(file);
            System.out.println("PASS release metadata, redirect hosts, truncation, limits, cancellation and SHA-256");
            if (args.length>0) {
                Release live = Release.parse(Release.fetch());
                assert live.version.equals(args[0]) : live.version;
                ArrayList<Integer> progress = new ArrayList<>();
                live.download(file,progress::add);
                assert progress.get(0)==0 && progress.get(progress.size()-1)==100;
                assert live.matches(file);
                System.out.println("PASS public APK "+live.version+" "+live.digest+" "+progress);
            }
        } finally { file.delete(); }
    }
}
