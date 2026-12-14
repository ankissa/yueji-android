package io.github.ankissa.yueji;

import android.content.Context;
import android.net.Uri;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.*;
import java.time.LocalDate;
import java.util.*;
import org.json.*;

/** Ephemeral collection owned by one Activity. No content URI, PDF or row text is persisted. */
final class BillSession {
    final LocalDate from,until;
    final Set<String> selected=new LinkedHashSet<>();
    final List<Bill> bills=new ArrayList<>();
    volatile boolean canceled;
    boolean scanning,busy;
    int skipped;
    String status="请选择检测方式";
    Reconcile review;
    BillSession(JSONObject args)throws Exception{
        from=LocalDate.parse(args.getString("from"));until=LocalDate.parse(args.getString("until"));
        if(from.isAfter(until)||from.getYear()<1900||until.getYear()>2199)throw new IOException();
        JSONArray arr=args.getJSONArray("sources");
        for(int i=0;i<arr.length();i++){
            String k=arr.getString(i);
            if(!Bill.SOURCES.contains(k))throw new IOException();
            selected.add(k);
        }
        if(selected.isEmpty())throw new IOException();
    }
    JSONObject summary()throws JSONException{
        JSONObject counts=new JSONObject();
        for(Bill b:bills)counts.put(b.source,counts.optInt(b.source)+1);
        return new JSONObject().put("counts",counts).put("status",status).put("scanning",scanning).put("skipped",skipped);
    }
    private Statement parse(Context context,Uri uri)throws Exception{
        if(!"content".equals(uri.getScheme()))throw new IOException();
        byte[] bytes;
        try(InputStream in=context.getContentResolver().openInputStream(uri)){
            bytes=Statement.read(in,Statement.LIMIT);
        }
        if(bytes.length<5)throw new IOException();
        Statement st=new Statement(selected,bytes);
        if(new String(bytes,0,5,"US-ASCII").equals("%PDF-")){
            PDFBoxResourceLoader.init(context.getApplicationContext());
            try(PDDocument doc=PDDocument.load(bytes)){
                if(doc.isEncrypted()||doc.getNumberOfPages()>100||!doc.getCurrentAccessPermission().canExtractContent())
                    throw new IOException();
                PDFTextStripper reader=new PDFTextStripper();reader.setSortByPosition(true);
                StringBuilder text=new StringBuilder();
                for(int i=1;i<=doc.getNumberOfPages()&&!canceled;i++){
                    reader.setStartPage(i);reader.setEndPage(i);
                    text.append(reader.getText(doc)).append('\n');
                    if(text.length()>2000000)throw new IOException();
                }
                st.pdf(text.toString());
            }
        }else st.table(bytes);
        return st;
    }
    void files(Context context,List<Uri> uris){
        StringBuilder messages=new StringBuilder();
        for(int i=0;i<uris.size()&&!canceled;i++){
            messages.append("文件 ").append(i+1).append(" · ");
            try{
                Statement st=parse(context,uris.get(i));
                int n=0;
                for(Bill b:st.bills){
                    if(b.date.isBefore(from)||b.date.isAfter(until))continue;
                    if(bills.size()>=Statement.MAX){status="达到 5000 笔上限，部分未读取，请缩短时间范围";return;}
                    bills.add(b);n++;
                }
                skipped+=st.skipped;
                messages.append(n).append(" 笔");
            }catch(Exception|LinkageError e){
                String msg=e.getMessage();
                messages.append(e.getClass()==IOException.class&&msg!=null&&msg.matches("[\\p{IsHan} ，、A-Z]+")?
                    msg:"无法读取，请检查格式、大小或加密状态");
            }
            messages.append("\n");
        }
        status=messages.toString().trim();
    }
}
