package io.github.ankissa.yueji;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;
import static io.github.ankissa.yueji.ProbeResult.*;

/** One foreground snapshot. Keep only transaction cues, never a transcript or a cross-page cache. */
final class PaymentView {
    private static final String NUMBER="(?:\\d{1,3}(?:,\\d{3})+|\\d{1,8})\\.\\d{2}";
    private static final Pattern PRICE=Pattern.compile("¥\\s*("+NUMBER+")(?![\\d.])|(?<![\\d.])("+NUMBER+")\\s*元");
    private static final Pattern AMT=Pattern.compile("([+-]?)\\s*¥?\\s*("+NUMBER+")\\s*元?");
    private static final Pattern PACKET=Pattern.compile("(\\d+)个红包,?共¥?("+NUMBER+")元");
    private static final Pattern FIELD=Pattern.compile(
        "[+-]?¥?"+NUMBER+"元?|[-+¥]|\\d+个红包,?|共(?:¥?"+NUMBER+"元)?|元|账单详情|当前状态|转账说明|微信转账|"+
        "交易成功|支付成功|对方已收钱|对方已收款|已收款|待对方收款|转账时间|收款时间|支付时间|付款时间|交易时间|"+
        "\\d{4}年\\d{1,2}月\\d{1,2}日|\\d{1,2}:\\d{2}:\\d{2}");
    private static final Pattern DATE=Pattern.compile("(\\d{4})[年/-](\\d{1,2})[月/-](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2}):(\\d{2})");
    private static final Pattern BLOCKED=Pattern.compile("密码|验证码|动态码|校验码|付款码|安全码");
    private static final Pattern REVERSED=Pattern.compile("已退[还回款]|已被退|已过期|已撤销|交易关闭|交易失败|退款成功|已取消|退回中");
    private final String channel;
    private final AliHeader ali;
    final boolean extended;
    private final boolean wx;
    private final StringBuilder receipt=new StringBuilder();
    private boolean receiptPossible=true, seen, blocked, editable;
    private final Map<Box,Card> cards=new LinkedHashMap<>();
    private final StringBuilder fields=new StringBuilder();
    private String title="",payee="",billName="",previous="";
    private boolean cover,transferLabel,chatControl,packetTitle;
    private int items;

    PaymentView(String channel,boolean enabled) {
        this.channel=channel;
        wx="微信支付".equals(channel);
        extended=enabled && (wx || "支付宝".equals(channel));
        ali=extended && !wx?new AliHeader():null;
    }
    boolean seen(){return seen;}

    // An image is a fallback for missing information only. Never retry an
    // unsafe page, refund, explicit conflict or a completed text result.
    static boolean canCapture(String channel,String entry,int sdk,boolean consent){
        return consent && sdk>=30 && "微信支付".equals(channel) &&
            ("无障碍快捷方式".equals(entry) || "控制中心".equals(entry));
    }
    boolean needsImage(ProbeResult result){
        if(!wx || blocked || result.cents>0 || (editable && !chatControl && !transferLabel))return false;
        switch(result.status){
            case EMPTY:case WRONG:case AMOUNT:case "转账金额不明确":
            case "未确认转账方向":case "未找到可读的转账卡片":
            case "交易状态不明确":case "交易时间不明确":return true;
            default:return false;
        }
    }
    static boolean sensitive(CharSequence label){
        if(label==null)return false;
        String s=label.toString();
        return BLOCKED.matcher(s).find() || REVERSED.matcher(s).find() ||
            Payment.has(s,"输入金额|支付中|待付款|未支付|确认付款|确认支付|指纹支付|人脸验证");
    }
    boolean finished(){return blocked || (!extended && !receiptPossible);}
    void input(){editable=true;}
    void altAmount(String s,Box pos){
        if(ali!=null && s.length()<60)ali.accept(s,pos,true);
    }
    String amountSummary(){return ali==null?"":ali.summary();}

    /** Assemble only adjacent monetary fragments in the bill header. Do not scan the
     * transaction time, rewards, bank or item text for possible amounts. */
    private static final class AliHeader {
        private static final Pattern MONEY=Pattern.compile(
            "(?:支付金额|交易金额|账单金额|实付金额|金额|实付)?[:，,]?(?:人民币)?"+
            "(支出|收入|负|[-+])?¥?([-+])?((?:\\d{1,3}(?:,\\d{3})+|\\d{1,8})(?:\\.\\d{1,2})?)(元?)");
        private static final Pattern PIECE=Pattern.compile("(?:支出|收入|负|[-+¥])?¥?(?:[\\d,.]{1,12})?元?|元");
        final Set<Long> negative=new HashSet<>(),unsigned=new HashSet<>();
        boolean positive,beyondStatus,beyondHeader,bad;
        int fragments;
        String pending="";
        Box last;
        void flush(){
            if(!pending.isEmpty())add(pending);
            pending="";last=null;
        }
        private void add(String s){
            Matcher m=MONEY.matcher(s);
            if(!m.matches())return;
            String direction=m.group(1),sign=m.group(2),number=m.group(3);
            if("+".equals(direction)||"收入".equals(direction)||"+".equals(sign)){positive=true;return;}
            if(!number.contains(".") && m.group(4).isEmpty())return;
            long value=cents(number);
            if(direction!=null || sign!=null)negative.add(value);else unsigned.add(value);
        }
        void accept(String raw,Box pos,boolean description){
            String s=Payment.normalize(raw).replaceAll("[\\s\\u00a0\\u200b-\\u200f\\u202a-\\u202e\\ufeff]","")
                .replaceAll("[−－﹣–—]","-").replace('＋','+').replace('．','.');
            if(s.isEmpty())return;
            if(s.matches(".*(?:支付时间|付款方式|关联记录|商品说明|账单管理|支付奖励|交易单号).*")){
                if(!description){flush();beyondHeader=true;}
                return;
            }
            // Some WebViews report the status before the amount in traversal order.
            boolean top=pos!=null && pos.top>=0 && pos.bottom>pos.top && pos.bottom<=380;
            if((beyondHeader||beyondStatus) && !top)return;
            if(s.matches(".*(?:退款|已退回|交易关闭|交易失败).*")){bad=true;return;}
            if(description){
                if(s.contains("¥") || s.contains("元") || s.matches(".*[-+负支出收入].*"))add(s);
                return;
            }
            boolean ends=s.endsWith("交易成功")||s.endsWith("支付成功");
            if(ends)s=s.substring(0,s.length()-4).replaceFirst("[,，]$","");
            if(!s.isEmpty() && PIECE.matcher(s).matches()){
                fragments++;
                boolean sameLine=last==null || pos==null || last.bottom<=last.top || pos.bottom<=pos.top ||
                    (last.bottom>=pos.top && pos.bottom>=last.top);
                if(!sameLine || pending.length()+s.length()>30 || s.matches("^[-+支负收].*") ||
                    (pending.matches(".*\\.\\d{2}元?") && !s.equals("元")))flush();
                pending+=s;
                last=pos;
            }else{
                flush();
                if(!s.isEmpty())add(s);
            }
            if(ends){flush();beyondStatus=true;}
        }
        String summary(){
            flush();
            return " 金额片段"+fragments+" 负"+negative.size()+" 无符号"+unsigned.size()+(positive?" 正号":"");
        }
        ProbeResult bill(String merchant,String when){
            flush();
            String channel="支付宝账单详情";
            if(bad || positive)return failure("交易方向需核对",channel,"存在收入或退款标志，未作为支出。");
            Set<Long> values=new HashSet<>(negative);
            values.addAll(unsigned);
            if(values.size()!=1 || values.contains(0L))
                return failure(AMOUNT,channel,values.isEmpty()?"未读到完整金额，请让账单顶部和支付时间同时可见。":
                    "金额为零或候选不唯一，已停止推断。");
            boolean uncertain=negative.isEmpty();
            return new ProbeResult(uncertain?"金额可读 · 方向待核对":"账单 · 支出",channel,
                "支付时间   "+when+(uncertain?"\n未读取到收支符号，请对照原账单。":""),
                values.iterator().next(),merchant,uncertain?Kind.UNSIGNED:Kind.EXPENSE,when);
        }
    }

    // Use relative window coordinates; a card's text can be left of centre even on the right.
    static final class Box {
        final int left,top,right,bottom;
        Box(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
        boolean bubble(){
            return right-left>=330 && right-left<=835 && bottom-top>=38 && bottom-top<=270 &&
                   top>=0 && bottom<=1000;
        }
        boolean outgoing(){return left>=120 && left+right>1015 && right>=730;}
        boolean incoming(){return right<=880 && left+right<985 && left<=260;}
    }
    private static final class Card {
        final Set<Long> amounts=new HashSet<>();
        boolean label,sent,receipt,pending,reversed,packet,described;
        int parts;
        void add(String s,boolean description) {
            boolean match=false;
            if(s.matches("(?:微信)?转账") || s.matches(".*(?:^|[ ,，\\n])(?:微信)?转账(?:[ ,，\\n:]|$).*") ||
               s.startsWith("微信转账") || s.endsWith("微信转账")){label=true;match=true;}
            if(s.contains("已被接收") || s.contains("对方已收钱") || s.contains("对方已收款")){sent=true;match=true;}
            else if(s.contains("已收款") || s.contains("已接收")){receipt=true;match=true;}
            if(s.contains("待对方收款") || s.contains("等待对方确认收款") || s.contains("转账给") ||
                s.contains("待收款") || s.contains("待对方接收")){pending=true;match=true;}
            if(REVERSED.matcher(s).find()){reversed=true;match=true;}
            if(s.contains("微信红包"))packet=true;
            Matcher m=PRICE.matcher(s);
            while(m.find()){
                amounts.add(cents(m.group(1)!=null?m.group(1):m.group(2)));match=true;
            }
            if(s.matches(NUMBER)){
                amounts.add(cents(s));match=true;
            }
            if(match){parts++;described|=description;}
        }
    }
    private static long cents(String s) {
        return new BigDecimal(s.replace(",","")).movePointRight(2).longValueExact();
    }
    private static String name(String s){
        s=s.trim();
        if(s.isEmpty() || s.length()>32 || s.matches("返回|更多|关闭|完成|微信支付|支付宝|微信|账单详情|交易成功|图片|头像|对方|我|你|自己") ||
            Payment.has(s,"[<>¥*\\r\\n]|\\d{4}|\\d:\\d|卡号|单号|账户|尾号|银行|头像|密码|验证码|金额|手机号"))return "";
        return s;
    }

    void accept(String raw,Box pos,Box bubble,boolean description) {
        if(finished() || raw==null || raw.trim().isEmpty())return;
        seen=true;
        if(raw.length()>1200){blocked=true;return;}
        String s=Payment.normalize(raw).replace('−','-').replace('－','-').replace('＋','+');
        if(BLOCKED.matcher(s).find()){blocked=true;return;}
        if(receiptPossible){
            if(receipt.length()+s.length()>1799){blocked=true;return;}
            if(plausibleStart(receipt.toString()+s+"\n"))receipt.append(s).append('\n');
            else receiptPossible=false;
        }
        if(!extended)return;
        if(wx){
            if(pos!=null && pos.top<130 && pos.top>=0 && Math.abs(pos.left+pos.right-1000)<150 &&
               pos.bottom<=160 && title.isEmpty())title=name(s);
            if(s.contains("微信红包"))cover=true;
            if(s.endsWith("的红包") && !s.contains("领取了"))packetTitle=true;
            if(s.matches("微信转账|转账") || s.contains("已被接收"))transferLabel=true;
            if(s.matches("按住.*说话|可按住转文字|切换到键盘|切换到按住说话|聊天信息|发送语音"))chatControl=true;
            if(bubble!=null)cards.computeIfAbsent(bubble,b->new Card()).add(s.replace('\n',' '),description);
        }
        // Discard free text. Keep an allowlist of detail fields and the name preceding a signed amount.
        for(String line:s.split("\\n")){
            line=line.trim();
            if(line.isEmpty())continue;
            String compact=line.replaceAll("\\s+","");
            if(ali!=null){
                ali.accept(line,pos,false);
                if(compact.endsWith("交易成功") && !compact.equals("交易成功"))fields.append("交易成功\n");
                if(compact.endsWith("支付成功") && !compact.equals("支付成功"))fields.append("支付成功\n");
            }
            if(wx && compact.matches("转账[-—]?转给.+")){
                payee=name(compact.replaceFirst("^转账[-—]?转给",""));
                fields.append("转账转给\n");
            }
            if(wx && compact.matches("转账[-—]?来自.+"))fields.append("转账来自\n");
            if(wx && compact.matches("(?:当前状态:?)?(?:(?:你|我|您|本人)已收款(?:[,，]?资金已存入零钱)?|已存入零钱|资金已存入零钱|收款成功|已收钱)")){
                fields.append(compact).append('\n');
                continue;
            }
            if(wx && compact.matches("待收款|待接收|待你收款|请确认收款|未收款|处理中"))fields.append("待收款\n");
            if(wx && payee.isEmpty() && compact.endsWith("已收款") && compact.length()>3 &&
               !compact.startsWith("当前状态") && !compact.matches(".*(?:你|我|您|本人)已收款"))payee=name(compact.substring(0,compact.length()-3));
            if(compact.matches("[+-](?:¥?"+NUMBER+"元?)?") && billName.isEmpty())billName=previous;
            previous=items++<10 && !wx?name(line):"";
            if(FIELD.matcher(compact).matches()){
                fields.append(compact).append('\n');
            }else if(compact.endsWith("已收款")){
                fields.append("已收款\n");
            }else{
                Matcher packet=PACKET.matcher(compact);
                while(packet.find())fields.append(packet.group()).append('\n');
                if(REVERSED.matcher(compact).find())fields.append("已退回\n");
                Matcher date=DATE.matcher(line);
                if(date.find()){
                    String label=line.substring(0,date.start()).replaceAll("[ :]+","");
                    if(label.matches("转账时间|收款时间|支付时间|付款时间|交易时间"))fields.append(label).append('\n');
                    fields.append(date.group()).append('\n');
                }else if(compact.matches("当前状态:?(对方已收钱|对方已收款|支付成功|交易成功|待对方收款)")){
                    fields.append("当前状态\n").append(compact.substring(4).replace(":","")).append('\n');
                }
            }
        }
    }
    private ProbeResult chat(){
        Card latest=null;
        int y=-1,count=0,coverY=-1;
        boolean unknown=false,received=false;
        for(Map.Entry<Box,Card> entry:cards.entrySet()){
            Box b=entry.getKey();
            Card c=entry.getValue();
            if(c.packet && b.outgoing())coverY=Math.max(coverY,b.bottom);
            if(!c.label || c.packet || !(c.sent||c.receipt||c.pending||c.reversed))continue;
            if(c.parts<2 && !c.described){unknown=true;continue;}
            if(b.incoming()){received=true;continue;}
            if(!b.outgoing()){unknown=true;continue;}
            count++;
            if(b.bottom>y){latest=c;y=b.bottom;}
        }
        if(coverY>y)return fail("红包封面不含金额","最近的是红包，请打开红包详情后再试。");
        if(latest!=null && !unknown){
            if(latest.reversed)return fail("转账已退回或失效","请核对交易状态，本次不显示收支。");
            if(latest.amounts.size()!=1 || latest.amounts.contains(0L))
                return fail("转账金额不明确","请打开转账详情后再触发。");
            WechatTransfer direction=WechatTransfer.rightCard(latest.sent,latest.receipt,latest.pending);
            if(direction==WechatTransfer.UNKNOWN)return fail("转账状态冲突","请打开对应转账详情。");
            String hint=count>1?"多张转账卡片，取最下方可见的右侧卡片。":"仅核对当前可见卡片。";
            String status=direction==WechatTransfer.RECEIVED?RECEIVED:latest.sent?"转出 · 已被接收":"转出 · 待对方收款";
            return new ProbeResult(status,"微信聊天",
                hint+"\n聊天时间不代表转账时间，请勿与详情重复计算。",latest.amounts.iterator().next(),title,direction.chatKind(),"");
        }
        if(unknown || received || transferLabel)return fail("未确认转账方向",
            "无法确定卡片方向或只读到收款回执。请打开对应转账详情。");
        if(cover && !packetTitle)return fail("红包封面不含金额","请点开红包，在红包详情页再次触发。");
        return null;
    }
    private ProbeResult fail(String status,String detail){return failure(status,channel,detail);}
    private static String time(String text,String key){
        Matcher m=Pattern.compile("(?:"+key+")\\s*:?\\s*"+DATE.pattern()).matcher(text);
        if(!m.find())return "";
        int[] n=new int[6];
        for(int i=0;i<6;i++)n[i]=Integer.parseInt(m.group(i+1));
        try{return LocalDateTime.of(n[0],n[1],n[2],n[3],n[4],n[5])
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss",Locale.ROOT));}
        catch(java.time.DateTimeException e){return "";}
    }
    ProbeResult result(){
        if(blocked)return unsafe(channel);
        if(!seen)return ProbeResult.parse(channel,"");
        if(extended){
            String f=fields.toString().replace("¥\n","¥").replaceAll("([+-])\\n(?=[¥\\d])","$1");
            if(wx){
                ProbeResult chat=chat();
                if(chat!=null && (editable || chatControl || !f.contains("转账时间")))return chat;
                if(editable || chatControl)return fail("未找到可读的转账卡片","请完整显示自己发出的卡片，或点进转账详情再试。");
                Matcher red=PACKET.matcher(f.replaceAll("(个红包,?)\\n共","$1共").replace("共\n","共").replace("\n元","元"));
                if(red.find()){
                    if(!red.group(1).equals("1") || f.contains("已退回"))
                        return fail("红包状态需核对","多人红包总额或退款金额不能直接作为个人收支。");
                    long amount=cents(red.group(2));
                    if(amount<=0 || red.find())return fail(AMOUNT,"请核对红包详情。");
                    return new ProbeResult("红包总额 · 方向待核对","微信红包",
                        "仅取一个红包的总额，不累加领取明细。请确认收发方向。",amount,"",Kind.PACKET,"");
                }
            }
            if(editable)return unsafe(channel);
            boolean transfer=wx && f.contains("转账时间");
            boolean bill=wx?f.contains("当前状态"):f.contains("账单详情") && f.contains("支付时间");
            if(transfer || bill){
                if(f.contains("已退回"))return fail("交易状态需核对","没有确认有效交易。");
                if(!transfer && !f.contains("交易成功") && !f.contains("支付成功"))
                    return fail("交易状态不明确","请显示交易状态后再试。");
                String when=time(f,transfer?"转账时间":"支付时间|付款时间|交易时间");
                if(when.isEmpty())return fail("交易时间不明确","请完整显示交易时间。");
                if(ali!=null)return ali.bill(billName,when);
                String head=f.split("当前状态|转账时间|收款时间|支付时间|付款时间|交易时间|交易成功|支付成功",2)[0];
                long value=0;
                String sign="";
                for(String line:head.split("\\n")){
                    Matcher price=AMT.matcher(line);
                    if(!price.matches())continue;
                    sign=price.group(1);
                    if(value!=0 || (!transfer && !sign.equals("-")))
                        return fail(AMOUNT,"请确认当前页只包含一笔交易。");
                    value=cents(price.group(2));
                }
                if(value==0)return fail(AMOUNT,"请显示页面上方的交易金额。");
                WechatTransfer direction=WechatTransfer.detail(f,sign,!payee.isEmpty() && f.contains("已收款"));
                if(transfer && direction==WechatTransfer.RECEIVED){
                    String collected=time(f,"收款时间");
                    return new ProbeResult(RECEIVED,bill?"微信账单详情":"微信转账详情",
                        (collected.isEmpty()?"收款时间未识别":"收款时间   "+collected),value,"",Kind.RECEIPT,collected);
                }
                if(transfer && direction!=WechatTransfer.SENT && direction!=WechatTransfer.PENDING)
                    return fail("转账方向需核对","请显示金额符号和收款状态。");
                return new ProbeResult(transfer?(direction==WechatTransfer.PENDING?"转出 · 待对方收款":"转出 · 对方已收款"):"账单 · 支出",
                    transfer && !bill?"微信转账详情":(wx?"微信":"支付宝")+"账单详情",
                    (transfer?"转账时间   ":"支付时间   ")+when,value,transfer?payee:billName,
                    transfer?direction.kind():Kind.EXPENSE,when);
            }
        }
        if(!receiptPossible || editable)return fail(WRONG,extended?"未匹配单笔交易。请显示完整卡片、状态或账单上半页。":"如需读取详情或转账卡片，请在绿色测试图标中开启扩展识别。");
        return ProbeResult.parse(channel,receipt.toString());
    }
}
