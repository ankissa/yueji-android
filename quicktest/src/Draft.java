package io.github.ankissa.yueji;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** Only confirmed drafts are persisted. Amounts are unsigned integer cents. */
final class Draft {
    static final String IN="收入",OUT="支出";
    static final String[] CHANNELS={"微信","支付宝","模拟付款"};
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter WX=DateTimeFormatter.ofPattern("uuuu年M月d日 H:mm:ss",Locale.ROOT)
        .withResolverStyle(ResolverStyle.STRICT);
    final String id,group;
    String channel,direction,category,note,when;
    long cents;
    boolean approximate;

    Draft(ProbeResult r,LocalDateTime now){
        if(r.cents<=0 || r.kind==ProbeResult.Kind.PENDING)throw new IllegalArgumentException();
        id=UUID.randomUUID().toString();
        channel=r.channel.startsWith("微信")?"微信":r.channel.startsWith("支付宝")?"支付宝":"模拟付款";
        cents=r.cents;
        note=r.merchant;
        direction=OUT;
        switch(r.kind){
            case RECEIPT:direction=IN;group="转账";break;
            case SENT:group="转账";break;
            case UNSIGNED:direction="";group="消费";break;
            case PACKET:direction="";group="红包";break;
            default:group="消费";
        }
        category=group.equals("消费")?"其他":group;
        try{
            LocalDateTime time=LocalDateTime.parse(r.timestamp,r.timestamp.contains("年")?WX:CLOCK);
            when=time.format(CLOCK);
        }catch(DateTimeException e){
            approximate=true;
            when=now.format(CLOCK);
        }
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
        return ageMillis>=0 && ageMillis<=600000L;
    }
}
