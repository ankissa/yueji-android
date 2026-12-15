package io.github.ankissa.yueji;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** A single historical statement line. Never use the notification arrival clock for a bill. */
final class Bill {
    static final List<String> SOURCES=Arrays.asList("wx","ali","cmb","boc");
    static final String[] LABELS={"微信支付","支付宝","招商银行","中国银行"};
    static final Pattern DATE=Pattern.compile("(?<!\\d)((?:19|20|21)\\d{2})[-年/.]?(\\d{1,2})[-月/.]?(\\d{1,2})日?(?!\\d)");
    static final Pattern CLOCK=Pattern.compile("(?<!\\d)(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?!\\d)");
    String source,merchant,note,order="",bank="",channel="",reason="",kind="out",proof="",cat="";
    LocalDate date;
    LocalTime clock;
    long amount;
    boolean screenshot;

    static String label(String source){return LABELS[SOURCES.indexOf(source)];}
    static String clean(String s){
        String v=s.replaceAll("[\\p{Cntrl}\\s\\p{Zs}]+"," ").replaceAll("[0-9０-９](?:[\\s-]?[0-9０-９]){6,}","***")
                .replaceAll("(?:卡号|尾号|卡尾数|卡号末四位|储蓄卡|信用卡|借记卡)[（(：: *]*\\d{4}[）)]?","").trim();
        return v.substring(0,Math.min(v.length(),100));
    }
    static LocalDate date(String text){
        Matcher m=DATE.matcher(text);
        if(!m.find()) throw new IllegalArgumentException("date");
        return LocalDate.of(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)));
    }
    static long cents(String price){
        String s=Payment.normalize(price).replaceAll("[\\s¥元]|人民币|CNY|RMB","").replace('−','-');
        if(!s.matches("[-+]?(?:\\d{1,8}|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d{1,2})?")) throw new IllegalArgumentException("amount");
        long n=new BigDecimal(s.replace(",","")).abs().movePointRight(2).longValueExact();
        if(n>9999999999L) throw new IllegalArgumentException("limit");
        return n;
    }
    static Bill parse(String source,String stamp,String price,String direction,String merchant,String detail,
                      String method,String status,String id){
        String all=Payment.normalize(direction+" "+merchant+" "+detail+" "+status);
        if(Payment.has(status,"失败|关闭|未支付|未付款|待支付|取消|处理中|待入账|未完成|交易中|待收款|已过期|已撤销")
                || Payment.has(all,"验证码|动态码|密码|校验码|预授权|待支付|支付失败|交易关闭|待付款")) return null;
        boolean refund=Payment.has(all,"退款|退回|冲正|退还|退货");
        boolean special=refund||Payment.has(all,"本人|自己|互转|还款|还贷|提现|充值|取现|信用卡还|零钱通|余额宝|理财|转入银行卡|不计收支|不计入收支");
        boolean income=Payment.has(direction,"收入|转入|收款成功|收款到账|贷方|入账|^贷(?: |$)")||price.contains("+");
        boolean out=Payment.has(direction,"支出|消费|付款|转出|借方|^借$|扣款")||Payment.has(price,"[-−]");
        if(income&&!special) return null;
        if(!out&&!income&&!special) throw new IllegalArgumentException("direction");
        if(Payment.has(price+" "+method,"美元|港币|欧元|日元|USD|HKD|EUR|JPY|[€$]")) throw new IllegalArgumentException("currency");
        Bill b=new Bill();
        b.source=source;
        b.amount=cents(price);
        if(b.amount==0) return null;
        b.date=date(stamp);
        Matcher m=CLOCK.matcher(Payment.normalize(stamp));
        if(m.find()) b.clock=LocalTime.of(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),
                m.group(3)==null?0:Integer.parseInt(m.group(3)));
        String route=method+" "+all;
        b.channel=source.equals("wx")?"微信支付":source.equals("ali")?"支付宝":
                Payment.has(route,"微信|财付通")?"微信支付":route.contains("支付宝")?"支付宝":"";
        b.bank=source.equals("cmb")?"招商银行":source.equals("boc")?"中国银行":
                Payment.has(method,"招商银行|招行")?"招商银行":Payment.has(method,"中国银行|中行")?"中国银行":"";
        b.merchant=clean(merchant.replaceFirst("^(?:(?:财付通|微信支付|微信|支付宝)[\\s*－\\-:：]*)+",""));
        if(b.merchant.matches("/|其他|转账|无|消费|快捷支付|商户消费|支出|付款|--?")) b.merchant="";
        b.note=clean(b.merchant+(detail.isEmpty()||detail.equals(b.merchant)?"":" "+detail));
        if(id.trim().matches("[a-zA-Z0-9_-]{5,80}")) b.order=Payment.hash(id.trim());
        if(income||refund&&!out) b.kind="in";
        if(special||out&&income) b.reason="划转、还款或退款，请核对收支";
        else if(Payment.has(all,"转账|转出|汇款|转款")&&(b.merchant.isEmpty()||b.merchant.contains("*")||
                !Payment.has(b.note,"餐|饭|房租|货款|学费|书|交通|车费|购物|费用|水费|电费|代付|借款|红包|礼金|付款给|转给|付款用途")))
            b.reason="转账用途不明，请核对";
        else if(!out||b.note.isEmpty()) b.reason="请核对交易用途";
        return b;
    }
    long time(){return date.atTime(clock==null?LocalTime.NOON:clock).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();}
    String key(){return source+"|"+date+"|"+clock+"|"+kind+"|"+amount+"|"+note+"|"+order;}
    String category(AutoBook book){
        if(!cat.isEmpty()) return cat;
        if(kind.equals("in")) return note.contains("退")?"退款":"其他";
        return book.memory.optString(AutoBook.merchantKey(merchant),Payment.category(note));
    }
    Bill edit(JSONObject edit) throws JSONException {
        if(edit==null||!edit.has("date")) return this;
        Bill b=new Bill();
        b.source=source;b.channel=channel;b.bank=bank;b.merchant=merchant;b.reason=reason;b.kind=kind;
        b.date=LocalDate.parse(edit.getString("date"));
        b.amount=edit.getLong("amount"); b.cat=edit.getString("cat").trim(); b.note=clean(edit.getString("note"));
        if(b.date.getYear()<1900||b.date.getYear()>2199||b.cat.isEmpty()||b.cat.length()>12||b.amount<=0||b.amount>9999999999L)
            throw new JSONException("edit");
        b.order=order;b.clock=clock;b.proof=proof;b.screenshot=screenshot;
        return b;
    }
}
