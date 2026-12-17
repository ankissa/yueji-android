package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/** Loaded only on Android 11+. One system request, no retries, gallery or files of captures. */
final class WechatCapture {
    interface Callback {
        boolean current();
        void done(String code,ProbeResult result);
    }
    private static ProbeResult failure(String message){
        return ProbeResult.failure("微信 OCR 未完成","微信 · 本机 OCR",message);
    }
    static void request(ProbeService service,int window,Executor worker,BooleanSupplier active,Callback callback){
        try {
            AccessibilityServiceInfo info=service.getServiceInfo();
            if(info==null || (info.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT)==0){
                callback.done("S0",failure("请在系统无障碍设置中重新开启测试服务，确认截屏能力生效。"));return;
            }
            AccessibilityService.TakeScreenshotCallback listener=new AccessibilityService.TakeScreenshotCallback(){
                @Override public void onFailure(int error){
                    String reason;
                    switch(error){
                        case AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW:
                            reason="页面受系统保护，不能截屏。请改用手动记账。";break;
                        case AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT:
                            reason="触发过快，请稍等几秒再试。";break;
                        case AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS:
                            reason="请检查系统无障碍授权，升级后可重新开启测试服务。";break;
                        case AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW:
                        case AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY:
                            reason="当前窗口已失效，请全屏打开目标页后再试。";break;
                        default:reason="系统未能获取画面，本次已停止。";
                    }
                    callback.done("S"+error,failure(reason));
                }
                @Override public void onSuccess(AccessibilityService.ScreenshotResult result){
                    HardwareBuffer buffer=result.getHardwareBuffer();
                    boolean handedOff=false;
                    try{
                        if(!callback.current()){callback.done("W0",ProbeResult.lost());return;}
                        worker.execute(()->{
                            if(!active.getAsBoolean()){buffer.close();return;}
                            Outcome outcome=recognize(service,result,buffer,active);
                            service.getMainExecutor().execute(()->callback.done(outcome.code,outcome.result));
                        });
                        handedOff=true;
                        ProbeService.toast(service,"微信 · 正在本机识别，请保持页面不动");
                    }catch(RuntimeException e){
                        if(!handedOff)callback.done("S8",failure("无法启动识别，已释放本次画面。"));
                    }finally{if(!handedOff)buffer.close();}
                }
            };
            if(Build.VERSION.SDK_INT>=34)service.takeScreenshotOfWindow(window,service.getMainExecutor(),listener);
            else service.takeScreenshot(Display.DEFAULT_DISPLAY,service.getMainExecutor(),listener);
        }catch(RuntimeException e){callback.done("S9",failure("系统未允许截屏，请检查测试服务的无障碍授权。"));}
    }
    private static final class Outcome {
        final String code;
        final ProbeResult result;
        Outcome(String code,ProbeResult result){this.code=code;this.result=result;}
    }
    private static Outcome recognize(Context c,AccessibilityService.ScreenshotResult result,
                                     HardwareBuffer buffer,BooleanSupplier active){
        int[] pixels=null;
        TessBaseAPI api=null;
        try{
            int w,h;
            try(HardwareBuffer owned=buffer){
                w=owned.getWidth();h=owned.getHeight();
                if(w<320 || h<w || (long)w*h>6500000L)return new Outcome("O1",failure("请使用常规分辨率、竖屏全屏页面。"));
                Bitmap hardware=Bitmap.wrapHardwareBuffer(owned,result.getColorSpace());
                if(hardware==null)return new Outcome("S8",failure("无法读取系统图像缓冲。"));
                Bitmap copy=null;
                try{
                    copy=hardware.copy(Bitmap.Config.ARGB_8888,false);
                    pixels=new int[w*h];
                    copy.getPixels(pixels,0,w,0,0,w,h);
                }finally{
                    if(copy!=null)copy.recycle();
                    hardware.recycle();
                }
            }
            if(!active.getAsBoolean())return new Outcome("W0",ProbeResult.lost());
            File root=models(c);
            api=new TessBaseAPI();
            if(!api.init(root.getAbsolutePath(),"chi_sim+eng",TessBaseAPI.OEM_LSTM_ONLY))throw new IOException();
            TessBaseAPI engine=api;
            WechatOcr ocr=new WechatOcr(pixels,w,h,(data,width,height,mode,numeric)->{
                if(!active.getAsBoolean())return "";
                try{
                    engine.setVariable("tessedit_char_whitelist",numeric?"0123456789.,-+¥￥":"");
                    engine.setPageSegMode(mode);
                    engine.setImage(data,width,height,1,width);
                    return engine.getUTF8Text();
                }finally{engine.clear();}
            });
            ProbeResult value=ocr.run();
            return new Outcome(ocr.code,value);
        }catch(IOException|RuntimeException|LinkageError|OutOfMemoryError e){
            return new Outcome("O8",failure("本机识别引擎或图像处理失败，请检查存储空间并反馈诊断。"));
        }finally{
            if(pixels!=null)Arrays.fill(pixels,0);
            if(api!=null)api.recycle();
        }
    }
    // Only the two packaged models are extracted, in app-private storage.
    private static synchronized File models(Context c)throws IOException{
        File root=new File(c.getNoBackupFilesDir(),"ocr-4.1.0");
        File dir=new File(root,"tessdata");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        for(String language:new String[]{"chi_sim","eng"}){
            File model=new File(dir,language+".traineddata");
            if(model.isFile())continue;
            File tmp=new File(dir,language+".part");
            try(InputStream in=c.getAssets().open("tessdata/"+model.getName())){
                Files.copy(in,tmp.toPath(),StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp.toPath(),model.toPath(),StandardCopyOption.ATOMIC_MOVE);
            }
        }
        return root;
    }
}
