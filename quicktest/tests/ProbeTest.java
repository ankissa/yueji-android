package io.github.ankissa.yueji;

public final class ProbeTest {
    static int count;
    static void check(boolean value,String name){
        if(!value)throw new AssertionError(name);
        count++;
    }
    static void reject(String text,String status){
        ProbeResult r=ProbeResult.parse("微信支付",text);
        check(r.status.equals(status) && r.cents==0 && r.merchant.isEmpty(),status+" got "+r.status);
    }
    // Synthetic values only; test both individual accessibility nodes and grouped labels.
    static ProbeResult page(String channel,boolean enabled,String labels){
        PaymentView view=new PaymentView(channel,enabled);
        for(String line:labels.split("\\|"))view.accept(line,null,null,false);
        return view.result();
    }
    static void card(PaymentView view,PaymentView.Box box,String... parts){
        for(String part:parts)view.accept(part,box,box,false);
    }
    static void paint(int[] pixels,int left,int top,int right,int bottom,int color){
        for(int y=top;y<bottom;y++)java.util.Arrays.fill(pixels,y*400+left,y*400+right,color);
    }
    // Synthetic layouts. Stub only the OCR engine, keeping region selection and parsing intact.
    static ProbeResult scan(int[] pixels,String... replies){
        int[] i={0};
        java.util.List<byte[]> crops=new java.util.ArrayList<>();
        WechatOcr ocr=new WechatOcr(pixels,400,880,(data,width,height,mode,numeric)->{
            crops.add(data);
            if(data.length!=width*height || i[0]>=replies.length)throw new AssertionError("unexpected crop");
            return replies[i[0]++];
        });
        ProbeResult result=ocr.run();
        check(i[0]==replies.length,"expected crop count");
        for(byte[] crop:crops)check(java.util.Arrays.equals(crop,new byte[crop.length]),"crop erased");
        return result;
    }
    static void ocr(){
        int[] pixels=new int[400*880];
        int dark=0xff181818,orange=0xffaa7738;
        java.util.Arrays.fill(pixels,dark);
        check(scan(pixels).cents==0,"empty frame");
        paint(pixels,120,300,280,330,0xffffffff);
        check(scan(pixels,"支付成功\n商户名称：校园食堂","¥6.50").merchant.equals("校园食堂"),"OCR shop");
        check(scan(pixels,"支付成功\n商户名称\n校园超市","¥6.50").merchant.equals("校园超市"),"split OCR merchant");
        check(scan(pixels,"支付成功\n商户名称","¥6.50").merchant.isEmpty(),"empty label");
        check(scan(pixels,"支付成功\n备注：校园食堂","¥6.50").merchant.isEmpty(),"ignore memo");
        check(scan(pixels,"支付成功\n商户：甲店\n商户：乙店","¥6.50").merchant.isEmpty(),"ambiguous shops");
        check(scan(pixels,"支付成功\n商户：账户123456","¥6.50").merchant.isEmpty(),"sensitive shop");
        String sent="测试甲已收款\n转账时间 2025年1月2日 12:34:56\n收款时间 2025年1月2日 12:35:00";
        ProbeResult transfer=scan(pixels,sent,"￥12.30");
        java.time.LocalDateTime now=java.time.LocalDateTime.of(2026,3,1,15,42);
        Draft debit=new Draft(transfer,now);
        check(debit.when.equals("2025-01-02 12:34:56") && debit.direction.equals(Draft.OUT) &&
            !debit.approximate && debit.channel.equals("微信") && debit.valid(),"OCR debit draft");
        check(transfer.cents==1230 && transfer.merchant.equals("测试甲") &&
            transfer.detail.contains("12:34:56") && !transfer.detail.contains("12:35:00"),"transfer OCR");
        check(scan(pixels,"转账-转给测试乙\n当前状态 对方已收钱","−1,200.50").cents==120050,"debit bill");
        String received="你已收款，资金已存入零钱\n转账时间 2025年1月2日 12:34:56\n收款时间 2025年1月2日 12:35:00";
        ProbeResult income=scan(pixels,received,"¥12.30");
        Draft receivedDraft=new Draft(income,now);
        check(receivedDraft.when.equals("2025-01-02 12:35:00") && receivedDraft.direction.equals(Draft.IN)
            && !receivedDraft.approximate && receivedDraft.valid(),"OCR credit draft");
        check(income.cents==1230 && income.status.equals(ProbeResult.RECEIVED) &&
            income.detail.contains("12:35:00") && !income.detail.contains("12:34:56"),"receipt time for income");
        String credit="转账-来自测试甲\n当前状态 已存入零钱\n转账时间 2025年1月2日 12:34:56\n收款时间 ”2025年1月2日 12:35:00";
        // A taller, narrow highlight in the avatar must not become the main amount.
        paint(pixels,182,132,218,169,0xffffffff);
        ProbeResult bill=scan(pixels,credit,"＋12.30");
        check(bill.status.equals(ProbeResult.RECEIVED) && bill.cents==1230 && bill.detail.contains("12:35:00"),"signed credit");
        WechatOcr avatar=new WechatOcr(pixels,400,880,(data,w,h,mode,numeric)->{
            if(numeric)check(h<65,"selected price line below avatar");
            return numeric?"+12.30":credit;
        });
        check(avatar.run().cents==1230,"credit below avatar");
        check(scan(pixels,credit,"-12.30").cents==0,"negative credit blocked");
        check(scan(pixels,credit,"+-12.30").cents==0,"mixed signs blocked");
        check(scan(pixels,"转账-来自甲\n转账时间\n待收款","+12.30").cents==0,"unaccepted transfer");
        check(scan(pixels,"转账时间\n收款时间\n已收款","¥12.30").cents==0,"missing recipient");
        check(scan(pixels,received+"\n对方已收钱","¥12.30").cents==0,"contradictory roles");
        check(scan(pixels,received+"\n已退回").cents==0,"reversed receipt");
        check(scan(pixels,sent+"\n已退回").cents==0,"returned transfer");
        check(scan(pixels,"验证码\n支付成功").cents==0,"sensitive content");
        for(String invalid:new String[]{"1230","1.00\n2.00","+1.00","0.00","1,22.00","1.001"})
            check(scan(pixels,sent,invalid).cents==0,"ambiguous price");
        paint(pixels,0,0,400,120,0xffdf5342);
        check(scan(pixels,"1个红包共2.30元\n2.30元").cents==230,"packet total only");
        check(scan(pixels,"2个红包共2.30元").cents==0,"group packet");
        java.util.Arrays.fill(pixels,dark);
        paint(pixels,64,600,312,698,orange);
        check(scan(pixels).cents==0,"left receipt only");
        paint(pixels,84,380,336,478,orange);
        check(scan(pixels,"转账","已被接收","¥8.88").cents==888,"right card with left receipt");
        check(scan(pixels,"转账","待对方收款","¥2.34").cents==234,"sent pending");
        java.util.Arrays.fill(pixels,dark);
        paint(pixels,64,180,312,278,orange);
        paint(pixels,84,380,336,478,orange);
        ProbeResult receipt=scan(pixels,"转账","已收款","¥8.88");
        Draft chat=new Draft(receipt,now);
        check(chat.chatEstimate() && !chat.hasTransferTime(),"OCR chat provenance");
        check(receivedDraft.hasTransferTime() && debit.hasTransferTime() && new Draft(bill,now).hasTransferTime(),
            "OCR transfer and bill timestamps");
        check(chat.approximate && chat.direction.equals(Draft.IN) && chat.when.equals("2026-03-01 15:42:00"),"chat fallback");
        check(chat.similar(receivedDraft.when,false,1500) && receivedDraft.similar(chat.when,true,1500),"chat vs detail");
        check(!chat.similar(receivedDraft.when,false,600001),"expire weak hints");
        check(receivedDraft.similar(new Draft(bill,now).when,false,9000000),"bill vs detail");
        check(!receivedDraft.similar(debit.when,false,1),"distinct exact times");
        check(receipt.cents==888 && receipt.status.equals(ProbeResult.RECEIVED),"right receipt with left original");
        check(scan(pixels,"转账","未收款").cents==0,"not accepted");
        check(scan(pixels,"转账","已退回").cents==0,"returned card");
        paint(pixels,84,180,336,278,orange);
        check(scan(pixels,"微信红包","已被领完").cents==0,"never reuse older card for packet");
    }
    static void transactions(){
        String wx="微信支付",ali="支付宝";
        String time="2025年3月2日 09:05:08", collected="2025年3月2日 09:06:20";
        PaymentView.Box right=new PaymentView.Box(215,510,835,620);
        PaymentView.Box left=new PaymentView.Box(160,740,780,850);
        PaymentView.Box top=new PaymentView.Box(212,220,832,330);
        check(right.bubble() && right.outgoing() && left.incoming(),"relative position");
        PaymentView view=new PaymentView(wx,true);
        view.accept("测试甲",new PaymentView.Box(430,55,570,98),null,false);
        view.input();
        card(view,top,"已被领完","微信红包");
        card(view,right,"￥2.30","已被接收","转账");
        card(view,left,"￥2.30","已收款","转账");
        ProbeResult fromChat=view.result();
        check(fromChat.cents==230 && fromChat.channel.equals("微信聊天") &&
            fromChat.merchant.equals("测试甲") && fromChat.status.contains("已被接收"),"outgoing plus receipt");
        String detail="返回|测试甲已收款|¥|2.30|转账时间|"+time+"|收款时间|"+collected+"|账单详情";
        ProbeResult fromDetail=page(wx,true,detail);
        java.time.LocalDateTime savedAt=java.time.LocalDateTime.of(2026,3,1,15,42);
        Draft original=new Draft(fromChat,savedAt), correction=new Draft(fromDetail,savedAt);
        check(original.chatEstimate() && !original.hasTransferTime(),"text chat provenance");
        check(correction.hasTransferTime() && !correction.chatEstimate(),"text transfer provenance");
        check(original.direction.equals(correction.direction) && correction.when.equals("2025-03-02 09:05:08"),
            "old outgoing transfer uses sent time");
        check(correction.similar(original.when,true,600000L) && !correction.similar(original.when,true,600001L)
            && !correction.similar(original.when,true,-1L),"check elapsed save age");
        original.category="礼物";original.note="保留这条备注";
        check(original.chatEstimate(),"category and note edits allowed");
        original.approximate=false;
        check(!original.chatEstimate() && !original.hasTransferTime(),"manual time not replaced");
        correction.cents++;
        check(!correction.hasTransferTime(),"edited price");
        correction.cents--;
        correction.direction=Draft.IN;
        check(!correction.hasTransferTime(),"edited direction");
        correction.direction=Draft.OUT;
        correction.channel="支付宝";
        check(!correction.hasTransferTime(),"edited channel");
        correction.channel="微信";correction.when="2025-01-01 12:00:00";
        check(!correction.hasTransferTime(),"edited detail time");
        for(String bad:new String[]{"","2025年2月29日 08:00:00","2025-01-01 08:00"}){
            Draft missing=new Draft(new ProbeResult("转出","微信转账详情","",200,"",ProbeResult.Kind.SENT,bad),savedAt);
            check(missing.approximate && !missing.chatEstimate() && !missing.hasTransferTime(),"invalid time not a chat");
        }
        check(fromDetail.cents==fromChat.cents && fromDetail.merchant.equals(fromChat.merchant) &&
            fromDetail.channel.equals("微信转账详情"),"two views of the same transfer");
        check(fromDetail.detail.contains("09:05:08") && !fromDetail.detail.contains("09:06:20"),"not receipt time");
        ProbeResult red=page(wx,true,"测试的红包|祝福语|1个红包共2.30元|测试乙|08:22|2.30元");
        check(red.cents==230 && red.channel.equals("微信红包") && red.status.contains("方向待核对"),"distinct equal envelope");
        check(page(wx,true,"3个红包共20.00元|5.00元").cents==0,"group envelope");
        check(page(wx,true,"1个红包共3.00元|已退回").cents==0,"refunded envelope");
        check(page(wx,true,"已被领完|微信红包").status.contains("封面"),"no amount on cover");
        String wxBill="关闭|转账-转给测试乙|−48.00|当前状态|对方已收钱|转账说明|微信转账|转账时间|"+time+
            "|收款时间|"+collected+"|支付方式|测试银行卡(0000)|转账单号|0000000000000|账单服务";
        ProbeResult w=page(wx,true,wxBill);
        check(w.cents==4800 && w.channel.equals("微信账单详情") && w.merchant.equals("测试乙") &&
            w.detail.contains("09:05:08") && !w.detail.contains("0000"),"separate wx bill");
        String aliBill="账单详情|示例平台|-12.40|交易成功|查看关联记录|支付时间|2025-03-01 12:34:56|付款方式|测试卡|商品说明|午餐|领取积分";
        ProbeResult a=page(ali,true,aliBill);
        check(a.cents==1240 && a.merchant.equals("示例平台") && a.detail.contains("2025-03-01 12:34:56"),"alipay signed bill");
        check(page(ali,true,aliBill.replace("-12.40","+12.40")).cents==0,"income not expense");
        check(page(ali,true,aliBill.replace("交易成功","交易关闭")).cents==0,"closed bill");
        check(page(wx,true,wxBill.replace("对方已收钱","已退回")).cents==0,"returned bill");
        ProbeResult incoming=page(wx,true,detail.replace("测试甲已收款","你已收款，资金已存入零钱"));
        check(incoming.cents==230 && incoming.status.equals(ProbeResult.RECEIVED) &&
            incoming.detail.contains("09:06:20") && incoming.merchant.isEmpty(),"incoming detail");
        String credit=wxBill.replace("转给测试乙","来自测试乙").replace("−48.00","+|48.00").replace("对方已收钱","已存入零钱");
        check(page(wx,true,credit).status.equals(ProbeResult.RECEIVED) && page(wx,true,credit).cents==4800,"split plus bill");
        check(page(wx,true,credit.replace("已存入零钱","待收款")).cents==0,"pending credit");
        check(page(wx,true,credit.replace("已存入零钱","已退回")).cents==0,"reversed credit");
        check(page(wx,true,credit.replace("+|","-")).cents==0,"conflict in credit");
        check(page(wx,true,wxBill.replace("−","+")).cents==0,"conflict in debit");
        check(page(wx,true,detail.replace(time,"2025年2月31日 08:12:01")).cents==0,"invalid time");
        check(page(wx,false,detail).cents==0 && page(ali,false,aliBill).cents==0,"opt-in");
        check(page(wx,true,"微信支付|支付成功|¥8.80|商户：模拟咖啡").cents==880,"previous payment");
        check(page(wx,false,"微信支付|支付成功|¥8.80|商户：模拟咖啡").cents==880,"default unchanged");
        view=new PaymentView(wx,true);
        card(view,left,"¥8.00","已收款","转账");
        check(view.result().cents==0,"left receipt alone");
        view=new PaymentView(wx,true);
        card(view,top,"¥12.00","已被接收","转账");
        card(view,left,"¥8.00","已被接收","转账");
        card(view,right,"¥8.00","已收款","转账");
        check(view.result().cents==800 && view.result().status.equals(ProbeResult.RECEIVED),"receipt instead of prior expense");
        card(view,right,"已被接收");
        check(view.result().cents==0,"conflicting status in one card");
        view=new PaymentView(wx,true);
        card(view,right,"转账 ¥25.00 已被接收");
        check(view.result().cents==0,"ordinary chat text");
        view=new PaymentView(wx,true);
        view.accept("微信转账，¥36.00，已被接收",right,right,true);
        check(view.result().cents==3600,"grouped description");
        view=new PaymentView(wx,true);
        card(view,right,"¥8.00","待对方收款","转账");
        card(view,top,"¥9.00","已被接收","转账");
        check(view.result().cents==800 && view.result().status.contains("待对方"),"latest by y, pending");
        card(view,right,"已退还");
        check(view.result().cents==0,"newer refund blocks stale candidate");
        view=new PaymentView(wx,true);
        card(view,right,"¥8.00","¥4.50","已被接收","转账");
        check(view.result().cents==0,"ambiguous amount");
        view=new PaymentView(wx,true);
        card(view,new PaymentView.Box(190,300,810,420),"¥22.00","已被接收","转账");
        check(view.result().cents==0,"unknown side");
        check(page(wx,true,"测试甲|¥4.20|已被接收|转账").cents==0,"no card grouping");
        view=new PaymentView(wx,true);
        card(view,top,"¥","12.30","已被接收","转账");
        card(view,right,"¥","12.30","待对方收款","转账");
        check(view.result().cents==1230 && view.result().detail.contains("多张") &&
            view.result().status.contains("待对方"),"equal transfers stay separate");
        view=new PaymentView(wx,true);
        card(view,top,"¥12.30","已被接收","转账");
        card(view,right,"已被领完","微信红包");
        check(view.result().cents==0,"newer cover blocks older transfer");
        check(page(wx,true,"微信红包|测试的红包|1个红包|共|2.30|元|2.30元").cents==230,"split packet");
        check(page(ali,true,aliBill.replace("-12.40","−|¥|12.40")).cents==1240,"split sign");
        check(page(wx,true,wxBill.replace("当前状态|对方已收钱","当前状态：对方已收款")).merchant.equals("测试乙"),"payee retained");
        check(page(wx,true,"模拟|支付密码|¥22.00").cents==0,"password guard");
    }
    static void headerAmounts(){
        String channel="支付宝";
        String prefix="账单详情|模拟商户|",suffix="|交易成功|支付时间|2025-01-03 09:01:59|付款方式|示例银行卡";
        String[] variants={"−|12|.40","-|12|.|40","-|1|2|.|4|0","﹣12.4 元","－|￥|12.40",
            "支出12.40元","负12.40","金额：-12.40元","¥-12.40","−\u200b12.40","— 12．40"};
        for(String s:variants){
            ProbeResult r=page(channel,true,prefix+s+suffix);
            check(r.cents==1240 && r.status.endsWith("支出"),"header variant "+s+" -> "+r.status+" "+r.cents);
        }
        check(page(channel,true,prefix+"-12.40|-12.40"+suffix).cents==1240,"duplicate spoken labels");
        check(page(channel,true,prefix+"-12.40|-16.00"+suffix).cents==0,"conflicting header");
        check(page(channel,true,prefix+"+12.40"+suffix).cents==0,"positive blocked");
        check(page(channel,true,prefix+"支出12.40元|退款成功"+suffix).cents==0,"refund blocked");
        check(page(channel,true,prefix+"-12.40,交易成功|支付时间|2025-01-03 09:01:59").cents==1240,"combined status");
        check(page(channel,true,prefix+"12.40"+suffix).status.contains("方向待核对"),"unsigned uncertain");
        check(page(channel,true,prefix+"-12.40"+suffix+"|奖励|99.00元").cents==1240,"ignore reward");
        check(page(channel,true,prefix+"商品说明|订单号00000000"+suffix+"|余额|50.00元").cents==0,"no header");
        check(page(channel,true,prefix+"-|12|40"+suffix).cents==0,"no guessed cents");
        check(page(channel,true,prefix+"-1,234.50"+suffix).cents==123450,"grouped amount");
        PaymentView v=new PaymentView(channel,true);
        for(String s:(prefix+"交易成功|支付时间|2025-01-03 09:01:59").split("\\|"))v.accept(s,null,null,false);
        v.accept("-12.40",new PaymentView.Box(300,230,700,280),null,false);
        check(v.result().cents==1240,"out of order top");
        v.accept("-99.00",new PaymentView.Box(300,800,700,850),null,false);
        check(v.result().cents==1240,"unrelated lower value");
        check(!v.amountSummary().contains("12.40") && !v.amountSummary().contains("模拟商户"),"diagnostic privacy");
        v=new PaymentView(channel,true);
        for(String s:prefix.split("\\|"))v.accept(s,null,null,false);
        v.altAmount("支出12.40元",null);
        for(String s:suffix.split("\\|"))v.accept(s,null,null,false);
        check(v.result().cents==1240,"amount in description");
        check(!new PaymentView("微信支付",true).seen(),"empty wx window");
    }
    static void review(){
        java.time.LocalDateTime now=java.time.LocalDateTime.of(2026,3,1,15,42);
        String wx="微信支付",key="无障碍快捷方式";
        check(PaymentView.canCapture(wx,key,30,true),"opted in");
        check(PaymentView.canCapture(wx,"控制中心",35,true),"tile");
        check(!PaymentView.canCapture(wx,"手势入口",35,true),"untrusted launcher");
        check(!PaymentView.canCapture(wx,key,29,true),"old OS");
        check(!PaymentView.canCapture(wx,key,35,false),"no consent");
        check(!PaymentView.canCapture("支付宝",key,35,true),"no Alipay capture");
        check(!PaymentView.canCapture("模拟付款",key,35,true),"no demo capture");
        PaymentView p=new PaymentView(wx,true);
        check(p.needsImage(p.result()),"single empty node");
        p.accept("支付成功",null,null,false);
        check(p.needsImage(p.result()),"missing price");
        p.accept("¥5.50",null,null,false);
        check(p.result().cents==550 && !p.needsImage(p.result()),"text wins");
        p.accept("付款码",null,null,false);
        check(!p.needsImage(p.result()),"never retry sensitive page");
        for(String s:new String[]{"验证码","密码","已退款","交易关闭","已退回","确认支付"})
            check(PaymentView.sensitive(s),"stop on "+s);
        PaymentView input=new PaymentView(wx,true);input.input();
        check(!input.needsImage(input.result()),"blank input screen");
        for(String s:new String[]{"转账方向需核对","转账状态冲突","红包封面不含金额","交易状态需核对",ProbeResult.UNSAFE}){
            PaymentView v=new PaymentView(wx,true);
            check(!v.needsImage(ProbeResult.failure(s,wx,"")),"preserve stop");
        }
        Draft packet=new Draft(page(wx,true,"测试的红包|1个红包共1.20元"),now);
        check(!packet.chatEstimate() && !packet.hasTransferTime(),"packet outside correction");
        check(packet.direction.isEmpty() && !packet.valid() && packet.category.equals("红包"),"choose direction");
        packet.direction=Draft.IN;
        check(packet.valid(),"confirmed direction");
        Draft ali=new Draft(page("支付宝",true,"账单详情|测试商店|-5.50|交易成功|支付时间|2026-03-01 04:05:06"),now);
        check(ali.valid() && !ali.approximate && ali.when.equals("2026-03-01 04:05:06")
            && ali.direction.equals(Draft.OUT) && ali.channel.equals("支付宝"),"alipay bill");
        Draft unsigned=new Draft(page("支付宝",true,"账单详情|测试商店|5.50|交易成功|支付时间|2026-03-01 04:05:06"),now);
        check(!unsigned.valid() && unsigned.direction.isEmpty(),"unsigned must choose");
        try{
            new Draft(new ProbeResult("pending",wx,"",250,"",ProbeResult.Kind.PENDING,""),now);
            check(false,"pending accepted");
        }catch(IllegalArgumentException expected){check(true,"pending rejected");}
        for(String s:new String[]{"-1.00","+3","1.231","0","","12.3.4","100000000","30,000","1e2","NaN"})
            check(Draft.parseMoney(s)==0,"invalid money");
        check(Draft.parseMoney("0.01")==1 && Draft.parseMoney("100")==10000 && Draft.parseMoney("1.2")==120,"exact cents");
        check(!Draft.validTime("2026-02-29 18:42:00") && !Draft.validTime("2026-06-21 24:00:00"),"strict date");
        check(!Draft.validTime("2026-06-21 12:00") && Draft.validTime("2024-02-29 19:45:02"),"seconds required");
    }
    static void classification(){
        java.time.LocalDateTime now=java.time.LocalDateTime.of(2026,3,1,15,42);
        for(String[] pair:new String[][]{{"瑞幸咖啡","餐饮"},{"校园超市","购物"},{"地铁","交通"},
                {"书店","学习"},{"淘宝闪购","餐饮"},{"药房","医疗"},{"影院","娱乐"},{"物业","住房"},{"测试甲","其他"}}){
            Draft d=new Draft(new ProbeResult("","支付宝","",150,pair[0]),now);
            check(d.category.equals(pair[1]) && !d.remember(),"shop rule "+pair[1]);
        }
        Draft a=new Draft(new ProbeResult("","微信支付","",150,"Coffee 咖啡"),now);
        Draft b=new Draft(new ProbeResult("","微信支付","",150,"COFFEE  咖啡"),now);
        Draft c=new Draft(new ProbeResult("","微信支付","",150,"甲店"),now);
        check(!a.differentShop(b.shopKey()) && a.differentShop(c.shopKey()),"same price different shops");
        check(!a.differentShop(null) && !a.differentShop(""),"legacy and anonymous still reviewed");
        String key=a.shopKey();
        a.note="购物";a.recommend("下午茶");
        check(a.category.equals("下午茶") && key.equals(a.shopKey()) && !a.remember(),"memory overrides rule");
        a.choose("早餐");a.recommend("旧分类");
        check(a.remember() && a.category.equals("早餐"),"manual correction wins");
        a.channel="支付宝";
        check(!a.remember() && a.shopKey().isEmpty(),"channel correction never trains another wallet");
        b.direction=Draft.IN;b.recommend(null);
        check(b.category.equals("其他"),"no expense rule on income");
        for(String s:new String[]{"","尾号1234","微信支付","商户","12345678","用户*","交易成功"}){
            Draft d=new Draft(new ProbeResult("","支付宝","",150,s),now);
            d.choose("交通");
            check(!d.remember() && d.shopKey().isEmpty(),"unknown shop");
        }
        Draft chat=new Draft(new ProbeResult("","微信聊天","",150,"咖啡店",ProbeResult.Kind.CHAT_SENT,""),now);
        check(chat.category.equals("转账") && chat.shopKey().isEmpty(),"never learn chat titles");
    }
    public static void main(String[] args){
        classification();
        review();
        headerAmounts();
        transactions();
        ocr();
        check(ProbeResult.plausibleStart("返回\n微信支付\n"),"wallet toolbar");
        check(ProbeResult.plausibleStart("月记模拟付款页\n支付成功\n¥16.80"),"sample header");
        check(!ProbeResult.plausibleStart("微信\n聊天记录"),"skip non-receipt text");
        check(!ProbeResult.plausibleStart("消息\n支付成功\n¥9.90"),"ignore message content");
        check(ProbeResult.channel(Payment.WX,false).equals("微信支付"),"wx");
        check(ProbeResult.channel(Payment.ALI,false).equals("支付宝"),"ali");
        check(ProbeResult.channel(ProbeResult.SELF,false).isEmpty(),"guide excluded");
        check(ProbeResult.channel("com.example",true).isEmpty(),"unrelated apps excluded");
        check(ProbeResult.channel(Payment.BOC,true).isEmpty(),"bank excluded");
        ProbeResult demo=ProbeResult.parse(ProbeResult.channel(ProbeResult.SELF,true),
            "月记模拟付款页\n支付成功\n¥16.80\n商户：瑞幸咖啡\n付款方式：模拟钱包\n保持此页打开\n下拉控制中心，点「月记识别」。也可使用已配置的手势或无障碍按钮。\n下方按钮可单独验证页面读取，帮助判断快捷入口是否正常。\n直接测试页面读取\n切换模拟商户\n返回测试设置\n本页仅为演示，没有发生真实交易。");
        check(demo.amount().equals("¥ 16.80") && demo.merchant.equals("瑞幸咖啡"),"sample");
        ProbeResult market=ProbeResult.parse("模拟付款","月记模拟付款页\n支付成功\n¥16.80\n商户：校园超市\n付款方式：模拟钱包\n切换模拟商户");
        check(market.cents==demo.cents && market.merchant.equals("校园超市"),"same price sample switch");
        ProbeResult ali=ProbeResult.parse("支付宝","支付宝\n付款成功\n原价￥22.80\n优惠6.00元\n实付：16.80元\n收款方：校园超市");
        check(ali.cents==1680 && ali.merchant.equals("校园超市"),"actual amount");
        ProbeResult wx=ProbeResult.parse("微信支付","返回\n微信支付\n支付成功\n￥\n28.00\n商户名称\n校园食堂");
        check(wx.cents==2800 && wx.merchant.equals("校园食堂"),"split amount and name");
        check(ProbeResult.parse("微信支付","支付成功\n瑞幸咖啡\n1.00").merchant.equals("瑞幸咖啡"),"bare name");
        check(ProbeResult.parse("支付宝","交易成功\n¥1,234.50\n余额￥180.00").cents==123450,"balance");
        check(ProbeResult.parse("微信支付","支付成功\n¥8.00\n商户：12345678901").merchant.isEmpty(),"sensitive merchant");
        check(ProbeResult.parse("","付款成功\n¥12").status.equals(ProbeResult.LOST),"no window");
        check(ProbeResult.parse("模拟付款","付款成功\n¥12").status.equals(ProbeResult.WRONG),"no demo marker");
        reject("",ProbeResult.EMPTY);
        reject("微信\n某某说支付成功\n¥12.00",ProbeResult.WRONG);
        reject("支付成功\n¥20.00\n¥12.00",ProbeResult.AMOUNT);
        reject("支付成功\n¥0.00",ProbeResult.AMOUNT);
        reject("支付成功\n¥3.00\n验证码123456",ProbeResult.UNSAFE);
        reject("支付成功\n¥12.00\n退款成功",ProbeResult.UNSAFE);
        reject("待付款\n¥12.00",ProbeResult.UNSAFE);
        reject("支付成功\n¥10\n支付成功\n¥10",ProbeResult.UNSAFE);
        reject("付款成功\n美元 10.00",ProbeResult.AMOUNT);
        reject("支付成功\n订单号：1234567",ProbeResult.AMOUNT);
        System.out.println("QuickTest checks passed: "+count);
    }
}
