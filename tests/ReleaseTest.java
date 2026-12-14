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
        String domestic = new JSONObject().put("tag_name","v1.3.0").put("prerelease",false)
            .put("body","版本说明\r\n\r\nAPK: 3\r\nSHA256: "+hash)
            .append("assets",new JSONObject().put("name","Yueji-1.3.0.apk")
                .put("browser_download_url",Release.giteeUrl("1.3.0"))).toString();
        Release local=Release.parse(domestic,true);
        assert local.gitee&&local.size==3&&local.notes.equals("版本说明")&&local.digest.equals(hash);
        rejected(()->Release.parse(domestic.replace("APK: 3","APK: 33554433"),true));
        rejected(()->Release.parse(domestic.replace("SHA256: ",""),true));
        rejected(()->Release.parse(domestic.replace("gitee.com","gitee.com.fake"),true));
        rejected(()->Release.parse(domestic.replace("false","true"),true));
        assert Release.allowed(new URL("https://foruda.gitee.com/assets"),true);
        for(String url:new String[]{"http://gitee.com/x","https://gitee.com.fake/x","https://user@foruda.gitee.com/x",
            "https://foruda.gitee.com:8443/x","https://github.com/x"})assert !Release.allowed(new URL(url),true);
        ArrayList<String> requests=new ArrayList<>();
        assert Release.fetch(endpoint->{requests.add(endpoint);return domestic;}).release.gitee;
        assert requests.size()==1&&requests.get(0).equals(Release.GITEE_LATEST);
        assert !Release.fetch(endpoint->{if(endpoint.equals(Release.GITEE_LATEST))throw new IOException("403");return json;}).release.gitee;
        assert !Release.fetch(endpoint->endpoint.equals(Release.GITEE_LATEST)?"<html>Login</html>":json).release.gitee;
        rejected(()->Release.fetch(endpoint->{throw new IOException("offline");}));
        Release.Reader lag=endpoint->endpoint.equals(Release.GITEE_LATEST)?domestic.replace("1.3.0","1.2.9"):json;
        assert !Release.fetch(lag,"1.2.8",r).release.gitee;
        assert !Release.fetch(lag,"1.3.0",null).release.gitee;
        rejected(()->Release.fetch(lag,"1.10.0",null));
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
            ArrayList<Boolean> routes=new ArrayList<>();
            local.download(file,p->{},(cn,f,p)->{
                routes.add(cn);
                Files.write(f.toPath(),cn?new byte[3]:bytes);
            });
            assert routes.equals(java.util.Arrays.asList(true,false)) && local.matches(file);
            routes.clear();
            r.download(file,p->{},(cn,f,p)->{
                routes.add(cn);
                if(!cn)throw new java.net.SocketTimeoutException();
                Files.write(f.toPath(),bytes);
            });
            assert routes.equals(java.util.Arrays.asList(false,true)) && r.matches(file);
            routes.clear();
            rejected(()->local.download(file,p->{},(cn,f,p)->{
                routes.add(cn);throw new InterruptedIOException("cancel");
            }));
            assert routes.size()==1;
            rejected(()->local.download(file,p->{},(cn,f,p)->Files.write(f.toPath(),new byte[3])));
            System.out.println("PASS Gitee priority, listing failure, digest mismatch, timeout recovery and cancellation");
            System.out.println("PASS release metadata, redirect hosts, truncation, limits, cancellation and SHA-256");
            if (args.length>0) {
                Release live = Release.fetch(Release::read).release;
                if(args.length>1)assert live.gitee==args[1].equals("gitee");
                assert live.version.equals(args[0]) : live.version;
                ArrayList<Integer> progress = new ArrayList<>();
                if(args.length>1)live.transfer(live.gitee,file,progress::add);
                else live.download(file,progress::add);
                assert progress.get(0)==0 && progress.get(progress.size()-1)==100;
                assert live.matches(file);
                System.out.println("PASS public APK "+live.version+" "+live.digest+" "+progress);
            }
        } finally { file.delete(); }
    }
}
