package io.github.ankissa.yueji;

import org.json.*;
import java.util.*;

public class AutoBookTest {
    static final long T=1800000000000L;
    static Payment parse(String src,String body,int i){
        Payment p=Payment.parse(src,body,T+i*1000L,"event"+i);
        assert p!=null : src+" "+body;
        return p;
    }
    static void total(AutoBook b,int count,long value)throws Exception {
        assert b.rows.length()==count:b.book;
        long sum=0;
        for(int i=0;i<count;i++) sum+=b.rows.getJSONObject(i).getLong("amount");
        assert sum==value:b.book;
    }
    static void pending(AutoBook b,int n)throws Exception {
        assert b.snapshot("").getJSONArray("pending").length()==n:b.book;
    }
    static void permute(List<Payment> list,int i)throws Exception {
        if(i<list.size()) {
            for(int k=i;k<list.size();k++) {
                Collections.swap(list,i,k); permute(list,i+1); Collections.swap(list,i,k);
            }
            return;
        }
        AutoBook b=new AutoBook("");
        int shows=0;
        for(Payment p:list) {
            ReceiptResult r=b.accept(p,T);
            if(r.delivery(true,true,shows>0)==ReceiptResult.Delivery.SHOW) shows++;
            b=new AutoBook(b.book.toString());
        }
        assert shows==1:shows;
        total(b,1,list.get(0).amount);
        pending(b,0);
        JSONObject meta=b.rows.getJSONObject(0).getJSONObject("auto");
        assert meta.getJSONArray("sources").length()==4 && !meta.getString("bank").isEmpty():b.book;
        for(Payment p:list) assert b.accept(p,T+2000).delivery(true,true,true)==ReceiptResult.Delivery.NONE;
        total(b,1,list.get(0).amount);
        pending(b,0);
    }
    public static void main(String[] args)throws Exception {
        alipayNotifications();
        extended();
        for(String src:new String[]{"ali","wx"}){
            for(String msg:new String[]{"已自动付款9.90元","已自动扣款9.90元","自动续费成功 9.90元","免密支付成功 ¥9.90",
                    "已成功代扣9.90元","自动扣费成功9.90元","自动付款成功 9.90元","您已通过免密支付9.90元",
                    "代扣成功 9.90元，余额110元","昨日23:58自动扣款成功9.90元 商户：测试会员"}){
                Payment p=parse(src,msg,1);
                assert p.reason.isEmpty() && p.amount==990 && p.type.equals("out"):msg;
                AutoBook saleBook=new AutoBook("");
                saleBook.accept(p,T);total(saleBook,1,990);pending(saleBook,0);
            }
            for(String msg:new String[]{"明日将自动扣款9.90元","自动扣费提醒：将在明天自动付款9.90元","自动续费已开通 9.90元",
                    "自动扣款失败9.90元","扣款未完成9.90元","下次扣款金额9.90元","自动扣款即将发生9.90元",
                    "待自动付款9.90元","自动续费处理中9.90元","签约成功，每月自动扣款9.90元"})
                assert Payment.parse(src,msg,T,"t")==null:msg;
        }
        for(String msg:new String[]{"昨日总支出 36.50元","昨天你共支出36.50元，查看详情","昨日已支付36.50元，共3笔",
                "昨日支付金额36.50元","支付宝昨日账单：总支出36.50元","每日总结\n支付成功 36.50元",
                "昨日你在支付宝支出了36.50元","昨天，您通过支付宝支付了36.50元","上周总支出 ¥25.50",
                "本月支出汇总 100元","周报\n已支付30元","昨天共消费9.90元","支付宝账单日报\n付款金额9.90元",
                "您的昨日消费小结\n支付金额9.90元","昨天有3笔付款，共支出90元","支付宝昨日收支\n支出36.50元"})
            assert Payment.parse("ali",msg,T,"t")==null:msg;
        System.out.println("PASS automatic payments, future charges, agreement notices and spending summaries");
        assert LedgerTransactions.demo().contains("4 条"):LedgerTransactions.demo();
        int price=10;
        for(String wallet:new String[]{"wx","ali"}) for(String bank:new String[]{"boc","cmb"}){
            price+=10;
            String channel=wallet.equals("wx")?"微信支付":"支付宝";
            String name=bank.equals("boc")?"中国银行":"招商银行";
            String debit=name+" 尾号1234 "+channel+" 消费人民币"+price+".00元，余额8965.09元";
            String sale="支付成功\n￥"+price+".00\n商户：瑞幸咖啡\n付款方式："+name+"储蓄卡(1234)";
            List<Payment> events=Arrays.asList(parse(wallet+"Page",sale,0),parse(wallet,sale,2),
                    parse(bank,debit,3),parse(bank+"Wx",debit,4));
            for(Payment p:events) assert p.amount==price*100:p.amount;
            permute(events,0);
        }
        System.out.println("PASS 96 wallet/page/bank/official permutations and replay");
        String sale="微信支付凭证\n商户：校园超市\n原价30.00元，优惠5元，实付25.00元";
        Payment a=parse("wx",sale,0);
        assert a.amount==2500 && a.merchant.equals("校园超市"):a.amount;
        assert parse("boc","您尾号1223的账户于12月11日18:23消费人民币1,252.08元，余额3,000.00元",1).amount==125208;
        assert parse("ali","支付成功\n¥20.50\n商家：商店",2).amount==2050;
        assert parse("wx","微信支付\n你向星光书店付款了12.50元",2).merchant.equals("星光书店");
        assert parse("wx","微信支付\n你向星光书店付款了12.50元",2).reason.isEmpty();
        for(String body:new String[]{"验证码 支付成功 20元","消费失败 32元","您有一条新消息","待支付 9元","支付成功 0元","请支付 22元"})
            assert Payment.parse("wx",body,T,"event")==null:body;
        assert Payment.source(Payment.WX,"张三").isEmpty();
        assert Payment.source(Payment.WX,"中国银行微银行").equals("bocWx");
        assert Payment.source(Payment.WX,"招商银行信用卡").equals("cmbWx");
        assert Payment.source("x","微信支付").isEmpty();
        AutoBook b=new AutoBook("");
        for(String body:new String[]{"退款成功20元","还款成功30元","红包到账18元","转账100元","收款成功5元","支付成功 ¥12.00 ¥33.00"})
            b.accept(parse("ali",body,body.hashCode()%100),T);
        total(b,0,0);pending(b,6);
        b=new AutoBook("");
        Payment official=parse("cmbWx","招商银行 尾号1234 微信支付 消费25元",1);
        b.accept(official,T);pending(b,1);total(b,0,0);
        b.accept(a,T);pending(b,0);total(b,1,2500);
        JSONObject row=b.rows.getJSONObject(0);
        assert row.getString("cat").equals("购物");
        String id=row.getString("uid");
        JSONObject edit=new JSONObject(row.toString()).put("amount",2400).put("cat","学习").put("note","文具");
        b.change(new JSONObject().put("op","save").put("id",id).put("row",edit),T);
        b=new AutoBook(b.book.toString());
        b.accept(parse("cmb","招商银行 尾号1234 微信支付 消费25元",4),T);
        total(b,1,2400);pending(b,0);
        assert b.rows.getJSONObject(0).getString("note").equals("文具");
        assert b.category("校园超市").equals("学习");
        b.change(new JSONObject().put("op","delete").put("id",id),T);
        b=new AutoBook(b.book.toString());
        b.accept(a,T);total(b,0,0);pending(b,0);
        b.change(new JSONObject().put("op","clear"),T);
        assert b.category("校园超市").equals("购物");
        b=new AutoBook("");
        for(int i=1;i<=2;i++) b.accept(parse("ali","支付成功10元 商户：超市 订单号：12345"+i,i),T);
        total(b,2,2000);pending(b,0);
        b.accept(parse("boc","支付宝 消费人民币10元",4),T);
        total(b,2,2000);pending(b,1);
        JSONObject review=b.snapshot("").getJSONArray("pending").getJSONObject(0);
        b.change(new JSONObject().put("op","merge").put("id",review.getString("uid"))
                .put("target",b.rows.getJSONObject(0).getString("uid")),T);
        total(b,2,2000);pending(b,0);
        b=new AutoBook("");
        b.accept(a,T);
        b.accept(parse("boc","尾号1234 消费25元",5),T);
        pending(b,1);total(b,1,2500);
        String pid=b.snapshot("").getJSONArray("pending").getJSONObject(0).getString("uid");
        b.change(new JSONObject().put("op","ignore").put("id",pid),T);
        b.accept(parse("boc","尾号1234 消费25元",5),T);
        total(b,1,2500);pending(b,0);
        b=new AutoBook("");
        b.accept(parse("ali","支付成功 26元 商户：超市 订单号：AB123456",0),T);
        b.accept(parse("ali","支付成功 26元 商户：超市 订单号：AB123456",1000),T+1000000);
        total(b,1,2600);pending(b,0);
        System.out.println("PASS amounts, filter, classification, edits, replay, deletion, separate orders, ambiguous merge, ignore");
        assert parse("cmb","尾号9876于12月14日20:12:30通过微信支付人民币25.00元，余额为人民币85.09元",1).amount==2500;
        assert parse("wx","支付成功 28元 商户：6225 7777 1234 1234",2).merchant.isEmpty();
        assert Payment.parse("ali","支付满30元领券",T,"a")==null;
        assert Payment.parse("ali","本月累计消费 500元",T,"b")==null;
        assert Payment.parse("wxPage","输入密码 支付成功 30元",T,"c")==null;
        b=new AutoBook("");
        b.accept(parse("wx","支付成功 28元 商户：超市 付款方式：招商银行 储蓄卡(2345)",0),T);
        b.accept(parse("cmb","尾号2345 微信支付 消费28元 商户：超市",300),T+300000);
        total(b,1,2800);pending(b,0);
        b.accept(parse("cmb","尾号8765 微信支付 消费28元 商户：超市",301),T+301000);
        total(b,2,5600);
        transactions();
        notifications();
    }

    static void skipped(CaptureRules.Notice notice,String expected){
        List<String> log=new ArrayList<>();
        notice.process("ali",T,"demo",p->{throw new AssertionError("unexpected ledger write: "+p.amount);},log::add);
        assert log.equals(Collections.singletonList(expected)):log;
    }
    static void alipayNotifications() throws Exception {
        String summary="已跳过收支汇总",ad="已跳过营销广告";
        String card="昨日卡账单已出，其中支付宝交易共计9.99元";
        String offer="碰一下支付最高6元红包限量发放";
        String call="周末到店碰一下支付立减，赶快来抢吧～";
        skipped(CaptureRules.capture("银行卡支出提醒","",null,card,"","",""),summary);
        skipped(CaptureRules.capture(offer,"",null,call,"","",""),ad);
        skipped(CaptureRules.capture("支付宝","支付成功99元",null,"昨日支付金额99元","","",""),summary);
        for(String msg:new String[]{"银行卡账单已出，交易共计￥9.99","支付宝交易共计9.99元","消费合计9.99元",
                "昨日卡账单已出，其中支付宝交易共计9.99\n元","昨日信用卡账单，支付金额9.99元"}){
            skipped(CaptureRules.capture("银行卡支出提醒","",null,msg,"","",""),summary);
            assert Payment.parse("ali",msg,T,"demo")==null:msg;
        }
        for(String msg:new String[]{"到店支付最高立减10元","到店立减6元","最高可得6元红包","优惠活动：支付6元",
                "支付成功后可领6元红包","限量发放 6 元红包","赶快来抢吧，支付金额6元"}){
            skipped(CaptureRules.capture("支付宝","",null,msg,"","",""),ad);
            assert Payment.parse("ali",msg,T,"demo")==null:msg;
        }
        // Each alternate field must veto even when the selected body looks like a payment.
        for(String marker:new String[]{card,offer}){
            String label=marker.equals(card)?summary:ad;
            String text="支付金额9.99元 商户：示例商店";
            skipped(CaptureRules.capture(marker,text,null,"","","",""),label);
            skipped(CaptureRules.capture("支付宝",text,null,marker,"","",""),label);
            skipped(CaptureRules.capture("支付宝",text,null,"",marker,"",""),label);
            skipped(CaptureRules.capture("支付宝",marker,null,text,"","",""),label);
            skipped(CaptureRules.capture("支付宝",text,null,"","",marker,""),label);
            skipped(CaptureRules.capture("支付宝",text,null,"","","",marker),label);
            skipped(CaptureRules.capture("支付宝",text,new String[]{marker},"","","",""),label);
            skipped(CaptureRules.capture("支付宝","",new String[]{marker,text},"","","",""),label);
        }
        for(String weak:new String[]{"支付 6元","支出6元","支付宝红包 6元","支付金额6元","银行卡支出提醒\n支付宝交易9.99元"})
            assert Payment.parse("ali",weak,T,"demo")==null:weak;
        String[] valid={"碰一下支付成功，实付6元","原价20元，优惠6元，实付14元，支付成功",
            "自动扣款成功9.99元","昨日23:58自动扣款成功9.99元","红包到账6元",
            "到店支付立减6元，支付成功，实付14元","交易成功，消费合计9.99元",
            "支付成功，优惠活动已减6元，实付14元","支付成功9元，商户：校园广告打印店"};
        long[] amounts={600,1400,999,999,600,1400,999,1400,900};
        for(int i=0;i<valid.length;i++){
            List<Payment> received=new ArrayList<>();
            CaptureRules.capture("支付宝","",null,valid[i],"","","").process("ali",T,"demo",
                received::add,reason->{throw new AssertionError(reason);});
            assert received.size()==1:valid[i];
            Payment payment=received.get(0);
            assert payment.amount==amounts[i]:valid[i];
            payment.applyTransferSetting(true);
            AutoBook book=new AutoBook("");
            ReceiptResult r=book.accept(payment,T);
            boolean review=valid[i].startsWith("红包到账");
            assert r.pending==review:valid[i];
            total(book,review?0:1,review?0:amounts[i]);pending(book,review?1:0);
        }
        System.out.println("PASS Alipay card summaries, ads, diagnostic-only skips, alternate fields, real payments and red packet review");
    }
    static void extended() throws Exception {
        String lines=CaptureRules.notification("支付宝","",new String[]{"商户：视频会员","9.90元","支付方式：花呗"},"查看详情","已自动付款");
        Payment charge=parse("ali",lines,1);
        assert charge.amount==990&&charge.funding.equals("花呗")&&charge.reason.isEmpty();
        assert CaptureRules.notification("支付宝","",new String[]{"已自动付款9元","已自动付款9元"},"","").isEmpty();
        assert CaptureRules.notification("支付宝","已支付99元",null,"昨日总支出99元","").isEmpty();
        assert Payment.parse("ali",CaptureRules.notification("支付宝","已支付99元",null,"","每日总结"),T,"x")==null;
        assert parse("ali",CaptureRules.notification("支付宝","已自动扣款9元",null,"已自动扣款",""),1).amount==900;
        for(String text:new String[]{"昨日支付宝支付 30元","昨日你共计2笔支出，支付金额30元","已关闭自动付款9元",
                "自动续费开通成功9元","将在明天自动扣款9元","已取消自动付款9元","未能成功代扣9元"})
            assert Payment.parse("ali",text,T,"a")==null:text;
        for(String text:new String[]{"支付中 ¥8","待支付 ¥8","确认付款 ¥8","¥8 校园超市","支付成功\n待付款 ¥8"})
            assert Payment.parse("wxPage",text,T,"a")==null:text;
        assert CaptureRules.window(true,"com.tencent.mm.WalletPayResultUI")==CaptureRules.Window.PAYMENT;
        assert CaptureRules.window(false,"com.alipay.MspContainerActivity")==CaptureRules.Window.PAYMENT;
        assert CaptureRules.window(true,"dialog.k2")==CaptureRules.Window.NEUTRAL;
        for(String c:new String[]{"ChatUI","LauncherUI","BaseScanUI","WebView","LoginUI","PaymentHistoryUI"})
            assert CaptureRules.window(true,c)==CaptureRules.Window.CLOSE;
        assert CaptureRules.issue(true,true,false,"disabled").isEmpty();
        assert CaptureRules.issue(false,false,true,"disabled").isEmpty();
        assert CaptureRules.issue(true,true,true,"unknown").isEmpty();
        assert CaptureRules.issue(true,true,true,"disabled").contains("无障碍");
        assert CaptureRules.issue(true,false,false,"disabled").contains("通知");
        assert Payment.source(Payment.WX,"微信收款助手").equals("wx");
        assert parse("wx","收款成功 ¥20.00",1).transfer;
        assert !parse("wx","对方收款成功 ¥20.00",1).transfer;
        AutoBook b=new AutoBook("");
        b.accept(charge,T);b.accept(parse("boc","支付宝 消费9.90元 商户：视频会员",2),T);
        total(b,1,990);pending(b,0);
        assert b.rows.getJSONObject(0).getJSONObject("auto").getString("funding").equals("花呗");
        Payment credit=parse("wx","收到来自小林的转账 20元，已存入零钱",2);
        assert credit.transfer&&credit.merchant.equals("小林")&&credit.type.equals("in");
        credit.applyTransferSetting(false);
        b=new AutoBook("");b.accept(credit,T);total(b,0,0);pending(b,1);
        credit.applyTransferSetting(true);
        b=new AutoBook("");ReceiptResult receipt=b.accept(credit,T);
        assert receipt.summary().contains("+¥20.00")&&receipt.income;
        JSONObject row=b.rows.getJSONObject(0);
        assert row.getString("kind").equals("in");
        b.change(new JSONObject().put("op","save").put("id",row.getString("uid"))
            .put("row",new JSONObject(row.toString()).put("cat","生活费")),T);
        assert b.memory.getString("收款 · 小林").equals("生活费");
        Payment debit=parse("wx","已转账给 小林 ¥20.00 对方已收款",3);
        assert debit.transfer&&debit.merchant.equals("小林")&&debit.type.equals("out");
        debit.applyTransferSetting(true);
        assert b.accept(debit,T).summary().contains("−¥20.00");
        assert b.rows.getJSONObject(1).getString("cat").equals("其他");
        Payment next=parse("wx","收到来自小林的转账 30元，已存入零钱",4);
        next.applyTransferSetting(true);b.accept(next,T);
        assert b.rows.getJSONObject(2).getString("cat").equals("生活费");
        total(b,3,7000);pending(b,0);
        for(String text:new String[]{"对方已收款 20元","转账成功 ¥20 待对方收款","已转账给自己 20元","收到来自小林的转账20元 待领取",
                "退款已存入零钱 20元","已转账给小林20元 你已收款","已转账给小林 20美元","转账到账20元 30元"}){
            Payment ambiguous=Payment.parse("wx",text,T,"x");
            if(ambiguous==null)continue;
            ambiguous.applyTransferSetting(true);
            assert !ambiguous.reason.isEmpty():text;
        }
        System.out.println("PASS rich notifications, page gates, permission checks, funding, transfers, income signs and directional memory");
    }
    static void notifications() throws Exception {
        class Store extends LedgerTransactions {
            String raw="";
            boolean fail,enabled=true;
            final List<ReceiptResult> events=new ArrayList<>();
            boolean allowed(String source) {return enabled;}
            String readFile(){return raw;}
            void writeFile(byte[] bytes)throws java.io.IOException{
                if(fail) throw new java.io.IOException("full");
                raw=new String(bytes,"UTF-8");
            }
            void afterReceipt(ReceiptResult r){
                assert raw.contains(r.uid);
                events.add(r);
                if(events.size()==2) throw new SecurityException("permission revoked");
            }
        }
        Store s=new Store();
        Payment first=parse("cmbWx","招商银行 尾号1234 微信支付 消费25元",1);
        s.enabled=false;
        assert s.record(first).isEmpty();
        s.enabled=true;s.fail=true;
        try {s.record(first);throw new AssertionError();} catch(java.io.IOException expected) {}
        assert s.events.isEmpty();
        s.fail=false;
        assert s.record(first).equals("待确认");
        ReceiptResult pending=s.events.get(0);
        assert pending.pending && pending.title().equals("待确认");
        assert !pending.summary().contains("1234") && pending.summary().contains("¥25.00");
        assert pending.delivery(true,false,false)==ReceiptResult.Delivery.NONE;
        assert pending.delivery(false,true,false)==ReceiptResult.Delivery.SHOW;
        assert s.record(first).isEmpty() && s.events.size()==1;
        assert s.record(parse("wx","微信支付凭证\n商户：瑞幸咖啡\n实付25.00元",2)).equals("自动入账");
        ReceiptResult posted=s.events.get(1);
        assert posted.uid.equals(pending.uid) && !posted.pending && posted.title().equals("已记录");
        assert posted.event==ReceiptResult.Event.PROMOTED;
        assert posted.summary().equals("瑞幸咖啡　−¥25.00") && posted.detail().equals("餐饮 · 微信支付");
        assert posted.delivery(true,true,true)==ReceiptResult.Delivery.UPDATE;
        assert posted.delivery(false,true,true)==ReceiptResult.Delivery.CANCEL;
        assert posted.delivery(true,true,false)==ReceiptResult.Delivery.NONE;
        assert posted.delivery(true,false,false)==ReceiptResult.Delivery.SHOW;
        total(new AutoBook(s.raw),1,2500);
        s.record(parse("cmb","招商银行 尾号1234 微信支付 消费25元",4));
        ReceiptResult enriched=s.events.get(2);
        assert enriched.uid.equals(posted.uid) && enriched.event==ReceiptResult.Event.ENRICHED;
        assert enriched.delivery(true,true,false)==ReceiptResult.Delivery.NONE;
        assert enriched.delivery(true,true,true)==ReceiptResult.Delivery.UPDATE;
        for(int i=1;i<=2;i++) s.record(parse("ali","支付成功10元 商户：超市 订单号：12345"+i,i));
        assert !s.events.get(3).uid.equals(s.events.get(4).uid);
        for(ReceiptResult r:s.events.subList(3,5)){
            assert r.delivery(true,false,false)==ReceiptResult.Delivery.SHOW;
            assert r.delivery(false,true,false)==ReceiptResult.Delivery.NONE;
        }
        String rev=new JSONObject(s.snapshot()).getString("revision");
        assert s.change(new JSONObject().put("op","delete").put("id",posted.uid).toString(),rev).equals("ok");
        assert s.events.size()==5;
        System.out.println("PASS notification identity, permission failure, persistence, promotion, dismissal, switches and distinct orders");
    }

    static void transactions()throws Exception {
        class Store extends LedgerTransactions {
            boolean fail;
            String raw="{\"version\":1,\"budgets\":{\"2026-12\":3000},\"rows\":[{\"date\":\"2026-12-01\",\"cat\":\"交通\",\"note\":\"\",\"amount\":100,\"kind\":\"out\"}]}";
            boolean allowed(String s){return true;}
            String readFile(){return raw;}
            void writeFile(byte[] bytes)throws java.io.IOException {
                if(fail) throw new java.io.IOException("full");
                raw=new String(bytes,"UTF-8");
            }
        }
        Store store=new Store();
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(6);
        try {
            List<java.util.concurrent.Future<String>> work=new ArrayList<>();
            for(int i=0;i<30;i++){
                final int n=i%10;
                work.add(pool.submit(()->store.record(parse("wx","支付成功 11元 订单号：A12345"+n,n))));
            }
            for(java.util.concurrent.Future<String> f:work) f.get();
        } finally {pool.shutdownNow();}
        AutoBook book=new AutoBook(store.raw);
        total(book,11,11100);pending(book,0);
        assert store.change("{\"op\":\"delete\",\"id\":\"legacy-0\"}","initial").equals("stale");
        JSONObject snap=new JSONObject(store.snapshot());
        assert !snap.has("_local") && snap.getJSONObject("budgets").getInt("2026-12")==3000;
        String rev=snap.getString("revision");
        String before=store.raw;
        store.fail=true;
        assert store.change("{\"op\":\"clear\"}",rev).equals("error");
        assert before.equals(store.raw);
        store.fail=false;
        assert store.change("{\"op\":\"delete\",\"id\":\"legacy-0\"}",rev).equals("ok");
        total(new AutoBook(store.raw),10,11000);
        String restore=new JSONObject().put("op","restore").put("data",snap).toString();
        assert store.change(restore,rev).equals("stale");
        assert store.change(restore,new JSONObject(store.snapshot()).getString("revision")).equals("ok");
        total(new AutoBook(store.raw),11,11100);
        System.out.println("PASS legacy, demo, delayed receipts, concurrent submissions, stale revisions, storage failure and restore");
    }
}
