package io.github.ankissa.yueji;

import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Parses one visible list at a time. Raw accessibility strings never leave this call. */
final class BillPage {
    static final Pattern TITLE=Pattern.compile("^(?:微信支付账单|微信账单|我的账单|全部账单|账单|账单明细|收支明细|交易记录|交易明细|明细查询|交易明细查询|账户明细|银行卡明细|收支记录|收支分析|全部交易|历史交易明细|活期明细)(?:[ ,·-]*(?:标题|微信支付|微信))?$");
    static final Pattern PRICE=Pattern.compile("(?<![\\d.,])([+\\-−]\\s*[¥￥]?\\s*(?:\\d{1,3}(?:,\\d{3})+|\\d{1,8})(?:\\.\\d{1,2})?)(?![\\d.,])");
    static final Pattern PART=Pattern.compile("(?<![\\d-])(\\d{1,2})[月/-](\\d{1,2})(?:日|(?=\\s|$))");
    static final Pattern MONTH=Pattern.compile("((?:19|20|21)\\d{2})年(\\d{1,2})月(?!\\d+日)");
    static final Pattern END=Pattern.compile("^(?:没有更多(?:记录|账单|数据)?了?|已到底|到底了|无更多记录|已显示全部账单)[~～。… ]*$");
    static String normal(String item){
        return Payment.normalize(item).replace('－','-').replace('−','-').replace('＋','+')
            .replaceAll("[\\u200b-\\u200f\\ufeff]","").replaceAll("[\\s\\p{Zs}]+"," ")
            .replaceAll(",(?!\\d{3}(?:\\.|,))"," ").replaceAll("(\\d)\\s*([年月日:])\\s*(?=\\d)","$1$2")
            .replaceAll("([年月:])\\s+(?=\\d)","$1").trim();
    }
    static boolean dateLike(String s){
        return PART.matcher(s).find()||Bill.DATE.matcher(s).find()||s.contains("今天")||s.contains("昨天")||Payment.has(s,"\\d{1,2}日");
    }
    static boolean summary(String s){
        return Payment.has(s,"合计|总支出|月支出|总收入|收入共|支出共|余额[: ]|本月共|^支出\\s*[¥+-]|^收入\\s*[¥+-]|支出.*收入");
    }
    static boolean complete(String s){
        Matcher p=PRICE.matcher(s);
        return p.find()&&!p.find()&&dateLike(s)&&!summary(s);
    }
    final List<Bill> rows=new ArrayList<>();
    final List<String> keys=new ArrayList<>();
    boolean older,end,dated;
    int unreadable,datedCount;
    static boolean blocked(String s){return Payment.has(s,"密码|验证码|校验码|动态码|确认支付|确认转账|人脸识别|身份验证|登录|转账确认")
            || Payment.has(s,"支付成功|付款成功")&&!complete(s);}
    static String stamp(String text,String heading){
        Matcher full=Bill.DATE.matcher(text);
        if(full.find())return text;
        Matcher m=MONTH.matcher(heading),part=PART.matcher(text);
        String year=m.find()?m.group(1):"";
        if(part.find()){
            if(year.isEmpty()) year=Integer.toString(LocalDate.now().getYear());
            LocalDate d=LocalDate.of(Integer.parseInt(year),Integer.parseInt(part.group(1)),Integer.parseInt(part.group(2)));
            if(d.isAfter(LocalDate.now())&&heading.isEmpty())d=d.minusYears(1);
            return d+" "+text;
        }
        if(text.contains("今天")||text.contains("昨天"))return LocalDate.now().minusDays(text.contains("昨天")?1:0)+" "+text;
        Matcher day=Pattern.compile("(?<!\\d)(\\d{1,2})日").matcher(text);
        if(!year.isEmpty()&&day.find())return year+"-"+m.group(2)+"-"+day.group(1)+" "+text;
        throw new IllegalArgumentException();
    }
    BillPage(String src,List<String> items,String heading,LocalDate from,LocalDate until){
        for(String item:items){
            String s=normal(item);
            if(END.matcher(s).matches()){end=true;continue;}
            Matcher month=MONTH.matcher(s);
            if(month.lookingAt()&&(month.end()==s.length()||summary(s))){heading=month.group();continue;}
            if(blocked(s)||summary(s))continue;
            Matcher p=PRICE.matcher(s);
            if(!p.find())continue;
            String price=p.group();
            if(p.find()){unreadable++;continue;}
            try{
                String dt=stamp(s,heading);
                LocalDate date=Bill.date(dt);
                String name=Bill.DATE.matcher(s).replaceAll(" ");
                name=PART.matcher(name).replaceAll(" ");
                name=Bill.CLOCK.matcher(name).replaceAll(" ").replace(price," ")
                    .replaceAll("今天|昨天|星期[一二三四五六日天]|周[一二三四五六日天]|\\d{1,2}日|人民币|交易成功|支付成功|付款成功|支付方式[: ]*|招商银行.*卡.*|中国银行.*卡.*"," ").trim();
                if(name.isEmpty())throw new IllegalArgumentException();
                Bill b=Bill.parse(src,dt,price,"",name,"",s,s,"");
                dated=true;datedCount++;
                if(date.isBefore(from)){older=true;continue;}
                if(date.isAfter(until))continue;
                if(b!=null){rows.add(b);keys.add(Payment.hash(b.key()));}
            }catch(RuntimeException e){unreadable++;}
        }
    }

    // Remove only the overlapping tail of the previous viewport, retaining equal purchases in a list.
    int overlap(List<String> previous){
        for(int n=Math.min(previous.size(),keys.size());n>0;n--)
            if(previous.subList(previous.size()-n,previous.size()).equals(keys.subList(0,n)))return n;
        return 0;
    }
}
