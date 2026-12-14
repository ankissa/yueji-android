package io.github.ankissa.yueji;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Bounded, offline readers for personal statements. Never evaluate spreadsheet formulas. */
final class Statement {
    static final int LIMIT=8*1024*1024, MAX=5000;
    final List<Bill> bills=new ArrayList<>();
    int skipped;
    final Set<String> selected;
    final String digest;
    Statement(Set<String> sources,byte[] raw){
        selected=sources;
        digest=Payment.hash(Base64.getEncoder().encodeToString(raw));
    }
    static byte[] read(InputStream in,int limit) throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192]; int n;
        while((n=in.read(buf))!=-1){
            if(out.size()+n>limit) throw new IOException("文件或解压内容过大");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    void add(Bill b,int i) throws IOException{
        if(b==null)return;
        if(bills.size()>=MAX) throw new IOException("请缩小导出时间范围");
        b.proof=Payment.hash(digest+"|"+b.source+"|"+i);
        bills.add(b);
    }
    String source(String title,boolean pdf)throws IOException{
        String s="";
        Matcher brand=Pattern.compile(pdf?"招商银行|中国银行":"招商银行|中国银行|支付宝|微信").matcher(title);
        if(brand.find()){
            String name=brand.group();
            s=name.equals("招商银行")?"cmb":name.equals("中国银行")?"boc":name.equals("支付宝")?"ali":"wx";
        }
        if(s.isEmpty()&&selected.size()==1) s=selected.iterator().next();
        if(s.isEmpty()) throw new IOException("来源不明，请单选对应应用再导入");
        if(!selected.contains(s)||pdf&&!s.matches("cmb|boc")) throw new IOException("请勾选对应的账单来源");
        return s;
    }
    static List<List<String>> csv(byte[] bytes)throws IOException{
        String s;
        try{s=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();}
        catch(CharacterCodingException e){s=Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(bytes)).toString();}
        List<List<String>> rows=new ArrayList<>();
        List<String> row=new ArrayList<>();
        StringBuilder cell=new StringBuilder();boolean quote=false;
        for(int i=0;i<=s.length();i++){
            char c=i<s.length()?s.charAt(i):'\n';
            if(c=='"'&&(quote||cell.length()==0)){
                if(quote&&i+1<s.length()&&s.charAt(i+1)=='"'){cell.append('"');i++;}
                else quote=!quote;
            }else if(!quote&&(c==','||c=='\n')){
                row.add(cell.toString().trim());cell.setLength(0);
                if(c=='\n'){rows.add(row);row=new ArrayList<>();}
            }else cell.append(c);
            if(row.size()>128||cell.length()>8192||rows.size()>12000) throw new IOException("表格过大");
        }
        if(quote) throw new IOException("CSV 引号不完整");
        return rows;
    }
    static final class Sheet extends DefaultHandler{
        final List<String> strings=new ArrayList<>();
        final List<List<String>> rows=new ArrayList<>();
        final StringBuilder buf=new StringBuilder();
        List<String> row;
        int col,cells;
        boolean text,shared,formula;
        void parse(byte[] part)throws Exception{
            SAXParserFactory f=SAXParserFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://xml.org/sax/features/external-general-entities",false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
            String xml=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(part)).toString();
            if(xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY")||xml.contains("\0")) throw new IOException("XML 声明不支持");
            f.newSAXParser().parse(new InputSource(new StringReader(xml)),this);
        }
        @Override public void startElement(String uri,String n,String q,Attributes a)throws SAXException{
            if("row".equals(n)){
                if(rows.size()>12000) throw new SAXException();
                row=new ArrayList<>();
            }
            if("c".equals(n)){
                if(++cells>200000)throw new SAXException();
                shared="s".equals(a.getValue("t"));formula=false;
                col=0;String r=a.getValue("r");
                if(r!=null) for(char c:r.toCharArray()){
                    if(c<'A'||c>'Z') break;
                    col=col*26+c-'A'+1;
                    if(col>128)throw new SAXException();
                }
                buf.setLength(0);
            }
            if("si".equals(n))buf.setLength(0);
            if("f".equals(n))formula=true;
            text="v".equals(n)||"t".equals(n);
        }
        @Override public void characters(char[] c,int off,int len)throws SAXException{
            if(text)buf.append(c,off,len);
            if(buf.length()>8192)throw new SAXException();
        }
        @Override public void endElement(String uri,String n,String q)throws SAXException{
            text=false;
            if("si".equals(n)){
                if(strings.size()>100000)throw new SAXException();
                strings.add(buf.toString().trim());
            }
            if("c".equals(n)){
                String v=buf.toString().trim();
                while(row.size()<col-1)row.add("");
                if(row.size()>=128)throw new SAXException();
                row.add(formula?"":shared?strings.get(Integer.parseInt(v)):v);
            }
            if("row".equals(n))rows.add(row);
        }
    }
    static List<List<String>> xlsx(byte[] bytes)throws Exception{
        byte[] strings=null,sheet=null;
        int left=24*1024*1024,count=0;
        try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(bytes))){
            ZipEntry e;
            while((e=z.getNextEntry())!=null){
                if(++count>500)throw new IOException("压缩内容过多");
                byte[] part=read(z,left);left-=part.length;
                if(e.getName().equals("xl/sharedStrings.xml"))strings=part;
                if(e.getName().equals("xl/worksheets/sheet1.xml"))sheet=part;
            }
        }
        if(sheet==null)throw new IOException("请先解压，选择 XLSX 或 CSV");
        Sheet h=new Sheet();
        if(strings!=null)h.parse(strings);
        h.parse(sheet);
        return h.rows;
    }
    static String get(List<String> row,List<String> header,String regex){
        for(int i=0;i<header.size()&&i<row.size();i++)if(header.get(i).matches(regex)){
            String s=row.get(i).trim();
            if(!s.matches("|/|--?|无"))return s;
        }
        return "";
    }
    static String stamp(String s,String t){
        if(s.matches("\\d{5}(\\.\\d+)?")){
            long seconds=Math.round(Double.parseDouble(s)*86400);
            LocalDateTime dt=LocalDate.of(1899,12,30).atStartOfDay().plusSeconds(seconds);
            s=seconds%86400==0?dt.toLocalDate().toString():dt.toString();
        }
        if(t.matches("0\\.\\d+"))t=LocalTime.ofSecondOfDay(Math.round(Double.parseDouble(t)*86400)%86400).toString();
        if(t.matches("\\d{6}"))t=t.substring(0,2)+":"+t.substring(2,4)+":"+t.substring(4);
        return s+" "+t;
    }
    void table(byte[] bytes)throws Exception{
        List<List<String>> rows=bytes.length>=2&&bytes[0]=='P'&&bytes[1]=='K'?xlsx(bytes):csv(bytes);
        StringBuilder title=new StringBuilder();List<String> h=null;
        String src="";
        for(int i=0;i<rows.size();i++){
            List<String> row=rows.get(i);
            if(h==null){
                if(i>80)break;
                String line=String.join("",row);
                if(Payment.has(line,"日期|时间|交易日")&&Payment.has(line,"金额|发生额|支出额")){
                    h=new ArrayList<>();
                    for(String c:row)h.add(c.replaceAll("[\\s\\uFEFF（(元)）￥¥]",""));
                    if(h.contains("交易单号")&&h.contains("商品"))title.append("微信");
                    if(h.contains("交易分类")&&h.contains("交易订单号"))title.append("支付宝");
                    src=source(title.toString(),false);
                }else title.append(line);
                continue;
            }
            if(row.size()<2||String.join("",row).trim().isEmpty())continue;
            String d=get(row,h,"日期|记账日期|交易日期|交易日|入账日期|交易日期时间|交易时间戳|记帐日期|交易年月日");
            String t=get(row,h,"交易时间|时间|付款时间|支付时间|交易创建时间");
            if(d.isEmpty()){d=t;t="";}
            String pay=get(row,h,"支出金额|支出额|借方发生额|借方金额|支出|交易支出金额");
            String in=get(row,h,"收入金额|收入|贷方发生额|贷方金额");
            String price=get(row,h,"交易金额|金额|发生额|记账金额|人民币金额|交易发生额|收支金额");
            String dir=get(row,h,"收/支|收支|收支类型|收支方向|借贷标志|借贷方向|收支标志");
            try{
                if(!pay.isEmpty()&&Bill.cents(pay)>0){price=pay;dir="支出";}
                else if(!in.isEmpty()&&Bill.cents(in)>0){price=in;dir="收入";}
                String currency=get(row,h,"币种|交易币种|货币");
                if(!currency.isEmpty()&&!currency.matches("人民币.*|RMB|CNY|156")){skipped++;continue;}
                String merchant=get(row,h,"交易对方|对方户名|对方名称|对方账户名称|对方账号与户名|商户名称|商户|收款方|交易对手名称|交易对手|交易对手户名|对手户名|交易对方名称");
                String type=get(row,h,"交易类型|交易分类|交易摘要|摘要|交易名称|业务摘要|交易渠道");
                String detail=get(row,h,"商品|商品说明|商品名称|用途|交易备注|附言|交易附言");
                String memo=get(row,h,"备注|转账备注|附加信息");
                if(merchant.isEmpty()&&Payment.has(type,"微信|财付通|支付宝"))merchant=type;
                String route=get(row,h,"支付方式|收/付款方式|付款方式|交易方式|渠道|资金渠道");
                String state=get(row,h,"交易状态|当前状态|状态");
                String id=get(row,h,"交易单号|交易订单号|交易号|交易流水号|流水号|订单号");
                String extra=type.matches("商户消费|消费|快捷支付|支出|付款")||type.equals(merchant)?"":type;
                add(Bill.parse(src,stamp(d,t),price,dir+" "+type,merchant,(detail+" "+memo+" "+extra).trim(),route,state,id),i);
            }catch(RuntimeException e){skipped++;}
        }
        if(h==null)throw new IOException("未找到交易时间及金额表头");
    }
    // Bank statements: only accept dated lines with an explicit signed movement followed by balance.
    void pdf(String text)throws IOException{
        String s=Payment.normalize(text).replace('−','-');
        String src=source(s.substring(0,Math.min(400,s.length())).replace(" ",""),true);
        String money="(?:\\d{1,3}(?:,\\d{3})+|\\d+)\\.\\d{2}";
        Pattern pair=Pattern.compile("(?<![\\d,.])([+-]?\\s*"+money+")\\s+[-+]?"+money+"(?!\\d)");
        int count=0;
        for(String line:s.split("\\r?\\n")){
            Matcher d=Bill.DATE.matcher(line);
            if(!d.find()||d.start()>10)continue;
            Matcher m=pair.matcher(line);
            if(!m.find()||Payment.has(line,"美元|港币|日元|欧元|USD|HKD|EUR|JPY")){skipped++;continue;}
            if(m.start()<d.end()){skipped++;continue;}
            String before=line.substring(d.end(),m.start()).trim();
            String after=line.substring(m.end()).trim();
            String memo=before.replaceAll("人民币|RMB|CNY|现钞|现汇|\\d+:\\d+(:\\d+)?","").trim();
            String merchant=after.replaceFirst("^(?:快捷支付|银联消费|消费|转账汇款|网上支付|快捷扣款)\\s+","").trim();
            try{
                String price=m.group(1).trim();
                if(!price.startsWith("-")&&!price.startsWith("+"))price="+"+price;
                add(Bill.parse(src,d.group()+" "+before,price,"",merchant,memo,line,"",""),++count);
            }catch(RuntimeException e){skipped++;}
        }
        if(count==0)throw new IOException("无法提取流水，请用表格或文字型银行 PDF");
    }
}
