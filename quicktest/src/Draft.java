package io.github.ankissa.yueji;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** Only confirmed drafts are persisted. Amounts are unsigned integer cents. */
final class Draft {
    static final long RECENT_MS=10*60*1000L;
    static final String IN="收入",OUT="支出";
    static final String[] CHANNELS={"微信","支付宝","模拟付款"};
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter WX=DateTimeFormatter.ofPattern("uuuu年M月d日 H:mm:ss",Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT);
    final String id,group;
    private final String originalChannel,merchantKey,rule;
    private String suggested;
    String reason;
    boolean picked;
    private final ProbeResult.Kind kind;
    private final String originalDirection,originalTime;
    private final long originalCents;
    String channel,direction,category,note,when;
    long cents;
    boolean approximate;

    Draft(ProbeResult r,LocalDateTime now){
        if(r.cents<=0 || r.kind==ProbeResult.Kind.PENDING)throw new IllegalArgumentException();
        id=UUID.randomUUID().toString();
        channel=r.channel.startsWith("微信")?"微信":r.channel.startsWith("支付宝")?"支付宝":"模拟付款";
        kind=r.kind;
        originalCents=cents=r.cents;
        note=r.merchant;
        direction=OUT;
        switch(r.kind){
            case CHAT_RECEIPT:case RECEIPT:direction=IN;group="转账";break;
            case CHAT_SENT:case SENT:group="转账";break;
            case UNSIGNED:direction="";group="消费";break;
            case PACKET:direction="";group="红包";break;
            default:group="消费";
        }
        originalChannel=channel;
        String shop=group.equals("消费")?shopName(r.merchant):"";
        merchantKey=shop.isEmpty()?"":Payment.hash(shop);
        rule=shop.contains("淘宝闪购")?"餐饮":Payment.category(shop);
        recommend(null);
        try{
            LocalDateTime time=LocalDateTime.parse(r.timestamp,r.timestamp.contains("年")?WX:CLOCK);
            if(time.getYear()<1)throw new DateTimeException("Invalid year");
            when=time.format(CLOCK);
        }catch(DateTimeException e){
            approximate=true;
            when=now.format(CLOCK);
        }
        originalDirection=direction;
        originalTime=approximate?"":when;
    }

    // Never infer a merchant from an editable note, chat contact or transfer recipient.
    static String shopName(String raw){
        String s=raw.trim().replaceAll("[ \\u3000]+"," ").toLowerCase(Locale.ROOT);
        if(s.length()<2 || s.length()>32 || !s.matches("[一-龥a-z0-9 ·（）()&.-]+") ||
            !Payment.has(s,"[一-龥a-z]") || Payment.has(s,"\\d{5}|单号|订单|账号|账户|卡号|尾号|银行|手机号|验证码|金额|密码") ||
            s.matches("微信支付|微信|支付宝|商户|商家|名称|全称|付款方式|支付方式|交易时间|支付时间|当前状态|收款方|收款人|支付成功|交易成功|付款成功|账单详情|付款码|个人收款|扫码支付|未知|其他"))return "";
        return s;
    }
    String shopKey(){
        return channel.equals(originalChannel) && !direction.isEmpty()?merchantKey:"";
    }
    void recommend(String memory){
        if(memory!=null && !shopKey().isEmpty()){
            suggested=memory;
            reason="上次手选";
        }else if(!shopKey().isEmpty() && OUT.equals(direction) && !"其他".equals(rule)){
            suggested=rule;
            reason="商户推荐";
        }else{
            suggested=group.equals("消费")?"其他":group;
            reason="默认分类";
        }
        if(!picked)category=suggested;
    }
    void choose(String value){
        category=value;
        picked=true;
    }
    boolean remember(){
        return !shopKey().isEmpty() && (picked || !category.equals(suggested));
    }
    boolean differentShop(String other){
        return other!=null && !other.isEmpty() && !shopKey().isEmpty() && !other.equals(shopKey());
    }

    // Only unmodified matching fields can link a chat card to a later detail.
    // Category and note may have been customised and are never replaced.
    private boolean sameTransfer(){
        return "微信".equals(channel) && cents==originalCents && direction.equals(originalDirection);
    }
    boolean chatEstimate(){
        return approximate && sameTransfer() &&
            (kind==ProbeResult.Kind.CHAT_SENT || kind==ProbeResult.Kind.CHAT_RECEIPT);
    }
    boolean hasTransferTime(){
        return !approximate && !originalTime.isEmpty() && originalTime.equals(when) && sameTransfer() &&
            (kind==ProbeResult.Kind.SENT || kind==ProbeResult.Kind.RECEIPT);
    }
    static boolean validTime(String s){
        try{return LocalDateTime.parse(s,CLOCK).getYear()>0;}
        catch(DateTimeException e){return false;}
    }
    static long parseMoney(String s){
        if(!s.matches("[0-9]{1,8}(?:\\.[0-9]{1,2})?"))return 0;
        return new BigDecimal(s).movePointRight(2).longValueExact();
    }
    static String money(long cents){return BigDecimal.valueOf(cents,2).toPlainString();}
    boolean valid(){
        return cents>0 && cents<=9999999999L && (IN.equals(direction)||OUT.equals(direction))
            && validTime(when) && Arrays.asList(CHANNELS).contains(channel)
            && !category.trim().isEmpty() && category.length()<=16 && note.length()<=80;
    }
    // The query already matches channel, transaction family, direction and cents.
    // A missing timestamp is weaker evidence. Never merge by amount.
    boolean similar(String previousTime,boolean previousApproximate,long ageMillis){
        if(!approximate && !previousApproximate)return when.equals(previousTime);
        return ageMillis>=0 && ageMillis<=RECENT_MS;
    }
}
