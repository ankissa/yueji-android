package io.github.ankissa.yueji;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.*;
import java.nio.file.*;
import java.util.List;

/** The only files written by this reader are the two bundled language models. */
final class ScreenshotReader {
    private static synchronized File models(Context context)throws IOException{
        File root=new File(context.getNoBackupFilesDir(),"ocr-4.1.0");
        File dir=new File(root,"tessdata");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        for(String language:new String[]{"chi_sim","eng"}){
            File model=new File(dir,language+".traineddata");
            if(model.isFile())continue;
            File tmp=new File(dir,language+".part");
            try(InputStream in=context.getAssets().open("tessdata/"+model.getName())){
                Files.copy(in,tmp.toPath(),StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp.toPath(),model.toPath(),StandardCopyOption.ATOMIC_MOVE);
            }
        }
        return root;
    }
    private static Bitmap decode(Context context,Uri uri)throws IOException{
        if(uri==null||!"content".equals(uri.getScheme()))throw new IOException();
        byte[] bytes;
        try(InputStream in=context.getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException();
            bytes=Statement.read(in,16*1024*1024);
        }
        BitmapFactory.Options opt=new BitmapFactory.Options();
        opt.inJustDecodeBounds=true;
        opt.inSampleSize=1;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,opt);
        int w=opt.outWidth,h=opt.outHeight;
        if(w<200||h<100||w>8192||h>24000||(long)w*h>48000000L)throw new IOException();
        while(w/opt.inSampleSize>1800||h/opt.inSampleSize>5200||(long)w*h/opt.inSampleSize/opt.inSampleSize>5000000)
            opt.inSampleSize*=2;
        opt.inJustDecodeBounds=false;
        opt.inPreferredConfig=Bitmap.Config.ARGB_8888;
        opt.inMutable=true;
        Bitmap image=BitmapFactory.decodeByteArray(bytes,0,bytes.length,opt);
        if(image==null)throw new IOException();
        // Increase contrast on muted date labels and invert dark mode before segmentation.
        int dark=0;
        for(int y=1;y<20;y++)for(int x=1;x<20;x++)
            if(Color.green(image.getPixel(x*image.getWidth()/20,y*image.getHeight()/20))<112)dark++;
        int[] row=new int[image.getWidth()];
        for(int y=0;y<image.getHeight();y++){
            image.getPixels(row,0,row.length,0,y,row.length,1);
            for(int x=0;x<row.length;x++){
                int p=row[x],v=(Color.red(p)+2*Color.green(p)+Color.blue(p))/4;
                if(dark>180)v=255-v;
                v=Math.max(0,Math.min(255,2*v-195));
                row[x]=Color.rgb(v,v,v);
            }
            image.setPixels(row,0,row.length,0,y,row.length,1);
        }
        return image;
    }
    static void read(Context context,BillSession session,String source,List<Uri> images){
        StringBuilder status=new StringBuilder();
        TessBaseAPI api=null;
        try{
            File root=models(context);
            api=new TessBaseAPI();
            if(!api.init(root.getAbsolutePath(),"chi_sim+eng",TessBaseAPI.OEM_LSTM_ONLY))throw new IOException();
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK);
            for(int i=0;i<images.size()&&!session.canceled;i++){
                status.append("截图 ").append(i+1).append(" · ");
                Bitmap bitmap=null;
                try{
                    bitmap=decode(context,images.get(i));
                    if(session.canceled)return;
                    api.setImage(bitmap);
                    ScreenshotRows result=new ScreenshotRows(source,api.getUTF8Text(),session.from,session.until);
                    session.skipped+=result.skipped;
                    int n=0;
                    for(Bill bill:result.bills){
                        if(session.bills.size()>=Statement.MAX){session.status="达到 5000 笔上限，请缩短时间范围";return;}
                        session.bills.add(bill);n++;
                    }
                    status.append(n).append(" 笔\n");
                }catch(Exception e){status.append("无法读取，请换用清晰的账单截图\n");}
                finally{
                    if(bitmap!=null)bitmap.recycle();
                    api.clear();
                }
            }
            session.status=status+"请对照原图核对日期、金额和笔数。漏识别时可裁剪重试或导入账单文件。";
        }catch(Exception|LinkageError|OutOfMemoryError e){
            session.status=status+"截图识别中断，请检查剩余空间、裁剪长图或导入账单文件。";
        }finally{if(api!=null)api.recycle();}
    }
}
