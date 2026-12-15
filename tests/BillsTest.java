package io.github.ankissa.yueji;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

public class BillsTest{
    static Set<String> sources=new LinkedHashSet<>(Bill.SOURCES);
    static String day="2026-12-13";
    static Bill line(String source,String time,String id){
        return Bill.parse(source,day+" "+time,"-15.00","支出","学校食堂","","微信支付 招商银行","支付成功",id);
    }
    static Reconcile run(String raw,Bill... lines)throws Exception{
        return new Reconcile(raw,Arrays.asList(lines),new JSONObject());
    }
    static void check(Reconcile r,int count,int pending)throws Exception{
        assert r.book.rows.length()==count:r.preview;
        assert r.book.snapshot("").getJSONArray("pending").length()==pending:r.preview;
    }
    static byte[] xlsx(String sheet,String strings)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(bytes)){
            z.putNextEntry(new ZipEntry("xl/sharedStrings.xml"));
            z.write(strings.getBytes("UTF-8"));
            z.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            z.write(sheet.getBytes("UTF-8"));
        }
        return bytes.toByteArray();
    }
    static void inputs()throws Exception{
        for(String k:Bill.SOURCES){
            String csv=Bill.label(k)+"交易明细\r\n交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,备注\r\n"+
              "2026-12-13 12:30:00,商户消费,学校食堂,\"套餐,餐饮\",支出,￥15.00,招商银行,支付成功,202612123456,午饭\r\n"+
              "2026-12-13 12:30,商户消费,学校食堂,套餐,支出,15.00,招行,支付失败,0123456,\r\n"+
              "2026-12-13 12:30,转账,同学,/,收入,15.00,招行,交易成功,0123457,\r\n"+
              "2026-13-13,商户消费,学校食堂,套餐,支出,15.00,招行,支付成功,0123456,\r\n";
            for(String charset:new String[]{"UTF-8","GB18030"}){
                byte[] bytes=csv.getBytes(charset);
                Statement st=new Statement(sources,bytes);st.table(bytes);
                assert st.skipped==1:st.skipped;
                assert st.bills.size()==1:st.bills.size();
                Bill b=st.bills.get(0);
                assert b.source.equals(k)&&b.clock.getMinute()==30&&b.amount==1500&&b.note.contains("套餐,餐饮");
                assert b.order.equals(Payment.hash("202612123456"));
                check(run("",b,b),1,0);
            }
        }
        byte[] sheet=xlsx("<worksheet><sheetData><row><c t='s'><v>0</v></c></row>"+
            "<row><c t='s'><v>1</v></c><c t='s'><v>2</v></c><c t='s'><v>3</v></c><c t='s'><v>4</v></c></row>"+
            "<row><c><v>46369.5</v></c><c t='inlineStr'><is><t>文具店</t></is></c><c t='s'><v>5</v></c><c><v>8.10</v></c></row></sheetData></worksheet>",
            "<sst><si><t>微信支付</t></si><si><t>交易时间</t></si><si><t>交易对方</t></si><si><t>收/支</t></si><si><t>金额（元）</t></si><si><t>支出</t></si></sst>");
        Statement x=new Statement(sources,sheet);x.table(sheet);
        assert x.bills.size()==1&&x.bills.get(0).amount==810&&x.bills.get(0).clock.getHour()==12;
        for(String bank:new String[]{"招商银行","中国银行"}){
            Statement pdf=new Statement(sources,sheet);
            pdf.pdf(bank+"交易流水\n2026-12-13 CNY -15.00 1,235.00 快捷支付 微信支付－学校食堂\n2026/12/13 人民币 1,000.00 2,235.00 工资\n");
            assert pdf.bills.size()==1:pdf.bills.size();
            Bill b=pdf.bills.get(0);
            assert b.clock==null&&b.merchant.equals("学校食堂")&&b.amount==1500:b.key();
            Bill wallet=line("wx","12:30","");wallet.bank=bank;
            check(run("",wallet,b),1,1);
        }
        for(byte[] bad:new byte[][]{"无效表格".getBytes(),"PK...".getBytes(),xlsx("<!DOCTYPE x><x/>","<sst/>")}){
            try{new Statement(sources,bad).table(bad);throw new AssertionError();}catch(Exception expected){}
        }
        try{new Statement(sources,sheet).pdf("招商银行");throw new AssertionError();}catch(IOException expected){}
        try{Statement.read(new ByteArrayInputStream(sheet),3);throw new AssertionError();}catch(IOException expected){}
        assert Bill.parse("wx",day,"20","收入","工资","","","","")==null;
        assert Bill.parse("wx",day,"20","支出","同学","转账 房租","","","").reason.isEmpty();
        assert !Bill.parse("wx",day,"20","支出","同学","转账","","","").reason.isEmpty();
        for(String type:new String[]{"本人互转","还款","充值","提现","退款"})
            assert !Bill.parse("cmb",day,"20","支出","本人",type,"","","").reason.isEmpty();
        assert !Bill.clean("银行卡 6222 2222 2222 2222").contains("2222");
        System.out.println("PASS statements, charsets, XLSX, extracted PDF text, malformed files and transfer policy");
    }
    static void pages(){
        layout();
        List<String> items=Arrays.asList("学校食堂 12月13日 12:30 -15.00","文具店 12月13日 09:15 -¥8.10","工资 12月10日 10:00 +80.00");
        LocalDate d=LocalDate.parse(day);
        BillPage p=new BillPage("wx",items,"2026年12月",d.minusDays(7),d);
        assert p.rows.size()==2:p.keys;
        assert p.rows.get(0).merchant.equals("学校食堂"):p.rows.get(0).key();
        assert p.overlap(p.keys)==2;
        BillPage more=new BillPage("wx",Arrays.asList(items.get(1),"超市 12月05日 08:20 -6.00","已到底"),"2026年12月",d.minusDays(7),d);
        assert more.overlap(p.keys)==1&&more.end&&more.older;
        assert BillPage.blocked("请输入交易密码");
        System.out.println("PASS page overlap, end, date range and excluded content");
    }
    static void layout(){
        LocalDate d=LocalDate.parse(day);
        BillLayout wx=new BillLayout();
        wx.web=true;
        wx.inspect("筛选交易 按钮");
        wx.inspect("查找交易");
        wx.inspect("收支统计");
        String month="2026年12月 支出￥350.20 收入￥100.00";
        wx.inspect(month);
        assert wx.recognized("wx")&&wx.swipeSafe();
        wx.visible.add(new BillLayout.Label(month,0,175,215));
        // WebView order may differ from visual order. Synthetic data only.
        wx.visible.add(new BillLayout.Label("12月13日 11:23",60,268,288));
        wx.visible.add(new BillLayout.Label("－18.30",420,250,273));
        wx.visible.add(new BillLayout.Label("模拟餐厅",60,235,259));
        wx.visible.add(new BillLayout.Label("群收款-来自测试",60,335,359));
        wx.visible.add(new BillLayout.Label("+8.00",420,350,373));
        wx.visible.add(new BillLayout.Label("12月12日 10:23",60,368,388));
        wx.visible.add(new BillLayout.Label("模拟便利店",60,435,459));
        wx.visible.add(new BillLayout.Label("−",415,450,473));
        wx.visible.add(new BillLayout.Label("6.00",440,450,473));
        wx.visible.add(new BillLayout.Label("12月12日 10:01",60,468,488));
        wx.visible.add(new BillLayout.Label("转账-转给测试，-30.80，12月11日 19:00",0,500,590));
        wx.visible.add(new BillLayout.Label("2026年11月 支出¥23.00 收入¥80.00",0,600,635));
        wx.visible.add(new BillLayout.Label("模拟商户\n-8.90\n11月30日 19:00",0,646,722));
        List<String> lines=wx.lines();
        BillLayout.Turns turns=new BillLayout.Turns();
        assert turns.observe(lines)&&turns.ready();
        turns.requested(1);
        assert !turns.observe(lines)&&!turns.ready();
        assert !turns.observe(lines)&&turns.ready()&&turns.attempt==1;
        turns.requestedSwipe();
        assert !turns.observe(lines)&&!turns.ready()&&turns.swiped;
        assert turns.observe(lines.subList(1,lines.size()))&&turns.ready()&&!turns.swiped&&turns.attempt==0;
        turns.manual=true;
        assert turns.observe(lines)&&!turns.ready();
        turns.resume();assert turns.ready();
        System.out.println("PASS unchanged page, delayed movement, swipe retry guard, manual mode and resume");
        BillPage p=new BillPage("wx",lines,wx.heading,d.withDayOfMonth(1),d);
        assert p.rows.size()==3&&p.older&&p.datedCount==5:lines;
        assert p.rows.get(0).amount==1830&&p.rows.get(0).merchant.equals("模拟餐厅"):p.rows.get(0).key();
        assert p.rows.get(1).amount==600&&p.rows.get(1).clock.equals(LocalTime.of(10,1)):p.rows.get(1).key();
        assert p.rows.get(2).amount==3080&&p.rows.get(2).merchant.equals("转账-转给测试"):p.rows.get(2).key();
        BillLayout chat=new BillLayout();
        chat.inspect("账单");assert !chat.recognized("wx")&&!chat.swipeSafe();
        wx.inspect("输入支付密码");assert !wx.recognized("wx")&&!wx.swipeSafe();
        BillPage boundary=new BillPage("wx",Arrays.asList("2025年12月 支出¥60.00 收入¥0.00","测试店 -6.00 12月31日 22:10"),"",d.minusYears(1),d);
        assert boundary.rows.get(0).date.equals(LocalDate.of(2025,12,31));
        BillPage income=new BillPage("wx",Arrays.asList("模拟收入 12月12日 12:01 +10.00"),"2026年12月",d.minusDays(2),d);
        assert income.dated&&income.rows.isEmpty();
        System.out.println("PASS WeChat split fields, grouped text, signs, headers, income-only and protected screens");
    }
    static void match()throws Exception{
        for(String w:new String[]{"wx","ali"})for(String bank:new String[]{"cmb","boc"}){
            Bill a=line(w,"12:30:00","WX001"),b=line(bank,"12:31","BANK001");
            a.bank=Bill.label(bank);b.channel=Bill.label(w);
            Reconcile r=run("",b,a);
            check(r,1,0);
            assert r.book.rows.getJSONObject(0).getJSONObject("auto").getJSONArray("sources").length()==2;
            assert r.book.rows.getJSONObject(0).getString("cat").equals("餐饮");
            r.book.prune(System.currentTimeMillis()+2*AutoBook.DAY);
            assert r.book.groups.length()==0;
            check(run(r.book.book.toString(),a,b),1,0);
        }
        Bill a=line("wx","12:30","WX001"),bank=line("cmb","12:31","CMB001");
        check(run("",a,line("wx","12:31","WX002"),bank),2,1);
        check(run("",a,line("wx","12:30","")),1,1);
        check(run("",a,line("wx","18:30","")),2,0);
        Bill conflict=line("wx","12:30","WX001");conflict.amount=111;
        check(run("",a,conflict),1,1);
        Bill cross=line("cmb","00:00:10","CMB002");cross.date=cross.date.withDayOfMonth(1).plusMonths(1);
        Bill late=line("wx","23:59:50","WX002");late.date=cross.date.minusDays(1);
        check(run("",cross,late),1,0);
        String raw="{\"version\":1,\"budgets\":{},\"rows\":[{\"kind\":\"out\",\"date\":\"2026-12-13\",\"amount\":1500,\"cat\":\"教育\",\"note\":\"自己改的\"}]}";
        Reconcile r=run(raw,a);check(r,1,1);
        JSONObject pending=r.book.snapshot("").getJSONArray("pending").getJSONObject(0);
        r.book.change(new JSONObject().put("op","merge").put("id",pending.getString("uid")).put("target","legacy-0"),System.currentTimeMillis());
        check(r,1,0);
        assert r.book.rows.getJSONObject(0).getString("note").equals("自己改的");
        check(run(r.book.book.toString(),a),1,0);
        JSONObject edits=new JSONObject().put("0",new JSONObject().put("off",true));
        check(new Reconcile("",Arrays.asList(a,bank),edits),1,0);
        edits.put("1",new JSONObject().put("amount",880).put("date",day).put("note","课本").put("cat","学习"));
        Reconcile e=new Reconcile("",Arrays.asList(a,bank),edits);
        assert e.book.rows.getJSONObject(0).getLong("amount")==880;
        assert !e.book.snapshot("").toString().contains("proofs");
        AutoBook old=new AutoBook("");
        old.memory.put("学校食堂","生活");
        old.accept(Payment.parse("wx","支付成功 15元 商户：学校食堂 订单号：WX001",a.time(),"1"),a.time());
        old.prune(a.time()+AutoBook.DAY*2);
        check(run(old.book.toString(),a),1,0);
        assert run(old.book.toString(),a).book.rows.getJSONObject(0).getString("cat").equals("生活");
        Bill refund=Bill.parse("cmb",day,"+19.99","","退款","","","","");
        assert refund.kind.equals("in");
        Reconcile sp=run("",refund);
        check(sp,0,1);
        String uid=sp.book.groups.getJSONObject(0).getString("uid");
        sp.book.change(new JSONObject().put("op","ignore").put("id",uid),System.currentTimeMillis());
        check(sp,0,0);
        Bill transfer=Bill.parse("wx",day,"-25.00","","转账","","","","");
        transfer.proof="synthetic";
        Reconcile waiting=run("",transfer);
        check(run(waiting.book.book.toString(),transfer),0,1);
        uid=waiting.book.groups.getJSONObject(0).getString("uid");
        JSONObject row=new JSONObject().put("date",day).put("amount",2500).put("kind","out").put("cat","餐饮").put("note","晚饭");
        waiting.book.change(new JSONObject().put("op","save").put("pending",true).put("id",uid).put("row",row),System.currentTimeMillis());
        check(run(waiting.book.book.toString(),transfer),1,0);
        assert !waiting.book.snapshot("").toString().contains("synthetic");
        System.out.println("PASS pairing, ambiguity, rollover, manual link, edit, order history, replay and redaction");
    }
    static void atomic()throws Exception{
        class Store extends LedgerTransactions{
            String raw="";boolean fail;
            boolean allowed(String s){return true;}
            String readFile(){return raw;}
            void writeFile(byte[] bytes)throws IOException{if(fail)throw new IOException();raw=new String(bytes,"UTF-8");}
        }
        Store s=new Store();
        Reconcile r=run(s.rawForPreview(),line("wx","12:30","WX001"));
        assert s.raw.isEmpty();
        s.change("{\"op\":\"clear\"}","initial");
        assert !s.confirmPreview(r.book,r.revision);
        String before=s.raw;
        r=run(s.rawForPreview(),line("wx","12:30","WX001"));
        s.fail=true;
        try{s.confirmPreview(r.book,r.revision);throw new AssertionError();}catch(IOException expected){}
        assert before.equals(s.raw);
        s.fail=false;assert s.confirmPreview(r.book,r.revision);assert !s.confirmPreview(r.book,r.revision);
        System.out.println("PASS dry run, stale preview, failed write and double confirm");
    }
    static void screenshots()throws Exception{
        LocalDate from=LocalDate.parse("2026-12-01"),until=LocalDate.parse("2026-12-15");
        String text="2026 年 12 月\n支出 ¥236.88 收入 ¥480.00\n校园 食堂    -38.00\n12月15日 12:30\n"+
            "便利店 −19.98\n12 月 14 日 12:30\n工资收入 +480.00\n12月13日 12:30\n"+
            "12月12日 12:30 地铁乘车 -2.00\n错误日期 -12.50\n12118 12:30\n"+
            "2026-12-30 商户 -66.90\n2026-12-13 交易失败 -3.00\n余额 -999.00\n12月10日 12:31\n"+
            "12月10日 12:30 验证码 123456 -15.00\n12月12日 15:30 超市 －￥1,234.56\n";
        for(String src:Bill.SOURCES){
            ScreenshotRows result=new ScreenshotRows(src,text,from,until);
            assert result.bills.size()==4:run("",result.bills.toArray(new Bill[0])).preview;
            Bill b=result.bills.get(0);
            assert b.screenshot&&b.source.equals(src)&&b.date.equals(until)&&b.amount==3800&&b.note.equals("校园食堂"):b.key();
            assert b.clock.equals(LocalTime.of(12,30)):b.key();
            assert result.bills.get(3).amount==123456;
            assert result.skipped>0;
            Reconcile r=run("",b,b);
            check(r,1,1);
            assert r.preview.getJSONObject(1).getBoolean("screenshot");
            assert r.preview.getJSONObject(1).getString("state").equals("maybe");
            assert !r.book.snapshot("").toString().contains("验证码");
        }
        Bill bank=line("cmb","12:30","");bank.screenshot=true;
        check(run("",line("wx","12:30",""),bank),1,1);
        Bill wallet=line("wx","12:30","");wallet.screenshot=true;
        check(run("",wallet,line("cmb","12:30","")),1,1);
        assert new ScreenshotRows("wx","商店 -12.34\n商户 -4.00 -5.00\n12月14日 12:30",from,until).bills.isEmpty();
        System.out.println("PASS screenshot parsing, bounds, omitted fields and ambiguous matches");
    }
    public static void main(String[] args)throws Exception{inputs();pages();match();atomic();screenshots();}
}
