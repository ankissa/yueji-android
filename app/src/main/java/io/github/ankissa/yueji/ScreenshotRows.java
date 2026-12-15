package io.github.ankissa.yueji;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;

/** Read signed amounts from a single screenshot. Never pair rows across images. */
final class ScreenshotRows {
    private static final Pattern MONEY=Pattern.compile("(?<![\\d.,])([+-]\\s*¥?\\s*(?:\\d{1,3}(?:,\\d{3})+|\\d{1,8})\\.\\d{2})(?![\\d.,])");
    private static final Pattern HEADER=Pattern.compile("^(20\\d{2})年(\\d{1,2})月(?!\\d+日)(?:$|\\s|支出|收入)");
    final List<Bill> bills=new ArrayList<>();
    int skipped;
    private static String clean(String s){
        return BillPage.normal(Normalizer.normalize(s,Normalizer.Form.NFKC)
            .replace('—','-').replace('–','-'))
            .replaceAll("(?<=\\p{IsHan}) +(?=\\p{IsHan})","")
            .replaceAll("(?<=\\d) *([.:]) *(?=\\d)","$1")
            .replaceAll("(?<=\\d) +(?=[年月日])","")
            .replaceAll("(?<=[年月]) +(?=\\d)","")
            .replaceAll("(?<=日)(?=\\d)", " ").trim();
    }
    private static boolean discard(String s){
        return BillPage.summary(s)||BillPage.blocked(s)||Payment.has(s,"余额|总计|结余|小计|交易失败|已关闭|未付款|未支付|待付款|已取消|美元|港币|日元|欧元|USD|HKD|EUR|JPY|[€$]");
    }
    private static boolean dated(String s){
        return BillPage.dateLike(s)&&!discard(s);
    }
    private static String name(String s){
        return Bill.CLOCK.matcher(BillPage.PART.matcher(Bill.DATE.matcher(s).replaceAll(" ")).replaceAll(" "))
            .replaceAll(" ").replaceAll("今天|昨天|星期[一二三四五六日天]|周[一二三四五六日天]|\\d{1,2}日|人民币|交易成功|支付成功|付款成功|^¥|元$"," ").trim();
    }
    ScreenshotRows(String source,String text,LocalDate from,LocalDate until){
        if(!Bill.SOURCES.contains(source)||text==null||text.length()>64000)throw new IllegalArgumentException();
        List<String> lines=new ArrayList<>();
        for(String line:text.split("\\R")){
            String s=clean(line);
            if(!s.isEmpty()&&s.length()<=300)lines.add(s);
            if(lines.size()>500)throw new IllegalArgumentException();
        }
        String heading="";
        for(int i=0;i<lines.size();i++){
            String line=lines.get(i);
            Matcher header=HEADER.matcher(line);
            if(header.find()){heading=header.group(1)+"年"+header.group(2)+"月";continue;}
            Matcher m=MONEY.matcher(line);
            if(!m.find()){
                if(line.matches(".*\\d+\\.\\d{2}元?$")&&!discard(line))skipped++;
                continue;
            }
            String price=m.group(1),rest=line.substring(0,m.start())+" "+line.substring(m.end());
            if(m.find()||discard(line)){skipped++;continue;}
            int prev=i-1;
            String merchant=name(rest),stamp=rest;
            // Wallet list rows generally have the date and time on the line below the shop.
            if(!dated(rest)&&i+1<lines.size()){
                String next=lines.get(i+1);
                if(dated(next)&&!MONEY.matcher(next).find()&&name(next).isEmpty()){
                    stamp=next;i++;
                }
            }
            if(merchant.isEmpty()){
                if(prev>=0){
                    String before=lines.get(prev);
                    if(!dated(before)&&!discard(before)&&!MONEY.matcher(before).find()&&!HEADER.matcher(before).find()
                        &&!BillPage.TITLE.matcher(before).matches())merchant=name(before);
                }
            }
            if(merchant.isEmpty()||!dated(stamp)){skipped++;continue;}
            try{
                String period=heading;
                if(period.isEmpty()&&from.getYear()==until.getYear()&&BillPage.PART.matcher(stamp).find())
                    period=from.getYear()+"年"+from.getMonthValue()+"月";
                String dt=BillPage.stamp(stamp,period);
                Bill b=Bill.parse(source,dt,price,"",merchant,"",line,line,"");
                if(b!=null&&!b.date.isBefore(from)&&!b.date.isAfter(until)){
                    b.screenshot=true;
                    bills.add(b);
                }
            }catch(IllegalArgumentException|java.time.DateTimeException e){skipped++;}
        }
    }
}
