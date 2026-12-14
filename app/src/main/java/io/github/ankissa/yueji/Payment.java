package io.github.ankissa.yueji;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Only normalized transaction fields cross the boundary into the ledger. */
final class Payment {
    static final String WX="com.tencent.mm", ALI="com.eg.android.AlipayGphone",
            BOC="com.chinamworld.bocmbci", CMB="cmb.pb";
    static final String[] OPTIONS={"enabled","pages","wx","ali","boc","cmb","bocWx","cmbWx"};
    String source, channel="", bank="", merchant="", tail="", order="", fingerprint, reason="", type="out";
    long time, amount;

    static String source(String pkg,String title) {
        if (ALI.equals(pkg)) return "ali";
        if (BOC.equals(pkg)) return "boc";
        if (CMB.equals(pkg)) return "cmb";
        if (!WX.equals(pkg)) return "";
        switch (title.trim()) {
            case "微信支付": case "微信支付凭证": return "wx";
            case "中国银行微银行": case "中国银行信用卡": return "bocWx";
            case "招商银行": case "招商银行信用卡": return "cmbWx";
            default: return "";
        }
    }

    static String hash(String value) {
        try {
            byte[] b=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return new java.math.BigInteger(1,Arrays.copyOf(b,16)).toString(16);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    static boolean has(String text,String regex) { return Pattern.compile(regex).matcher(text).find(); }
    static String field(String text,String regex) {
        Matcher m=Pattern.compile(regex).matcher(text);
        return m.find()?m.group(1).trim():"";
    }
    static String normalize(String text) {
        return text.replace('￥','¥').replace('：',':').replace('，',',')
                .replaceAll("[\\t \\u00a0]+"," ").trim();
    }
    private static final String NUMBER="(?<![\\d.,])(\\d{1,3}(?:,\\d{3})+|\\d{1,8})(\\.\\d{1,2})?(?![\\d.]|,\\d{3})";
    private static final String PRICE="(?:人民币|CNY|RMB|¥)?\\s*[-−]?\\s*¥?\\s*"+NUMBER+"\\s*(?:元)?";
    private static final Pattern PAID=Pattern.compile("(?:实付(?:金额|款)?|实际(?:支付|扣款|付款)(?:金额)?)\\s*[:为]?\\s*"+PRICE);
    private static final Pattern LABELED=Pattern.compile("(?:消费|支出|支付|付款|扣款|交易|退款|退回|转账|入账|到账|收款|还款|转入|转出)(?:成功|金额|了|人民币|金额为|共计|共|合计)*\\s*[:为]?\\s*"+PRICE);
    private static final Pattern MONEY=Pattern.compile("(?:(?:人民币|CNY|RMB|¥)\\s*[-−]?\\s*¥?\\s*"+NUMBER+"|"+NUMBER+"\\s*元)");
    private static Set<Long> amounts(Pattern pattern,String text) {
        Set<Long> values=new LinkedHashSet<>();
        Matcher m=pattern.matcher(text);
        while(m.find()) {
            if (m.end()<text.length() && "年月日时分折%:".indexOf(text.charAt(m.end()))>=0) continue;
            int i=m.group(1)==null?3:1;
            String num=m.group(i).replace(",","")+(m.group(i+1)==null?"":m.group(i+1));
            long cents=new BigDecimal(num).movePointRight(2).longValueExact();
            if(cents<=9999999999L) values.add(cents);
        }
        return values;
    }
    private static long transactionTime(String s,long received) {
        Matcher m=Pattern.compile("(?:(\\d{1,2})[月/-](\\d{1,2})日?\\s*)?(?<!\\d)(\\d{1,2}):(\\d{2})(?::(\\d{2}))?").matcher(s);
        if(!m.find()) return received;
        try {
            ZoneId zone=ZoneId.systemDefault();
            LocalDate date=Instant.ofEpochMilli(received).atZone(zone).toLocalDate();
            LocalTime clock=LocalTime.of(Integer.parseInt(m.group(3)),Integer.parseInt(m.group(4)),
                    m.group(5)==null?0:Integer.parseInt(m.group(5)));
            for(int i=0;i<=1;i++) {
                LocalDate d=date.minusDays(i);
                if(m.group(1)!=null && (d.getMonthValue()!=Integer.parseInt(m.group(1)) ||
                        d.getDayOfMonth()!=Integer.parseInt(m.group(2)))) continue;
                long t=d.atTime(clock).atZone(zone).toInstant().toEpochMilli();
                if(t<=received+60000 && received-t<=(m.group(1)==null?300000:86400000)) return t;
            }
        } catch(DateTimeException ignored) {}
        return received;
    }
    static Payment parse(String source,String text,long received,String event) {
        if(text==null || text.length()>4096 || source.isEmpty()) return null;
        String s=normalize(text);
        if(has(s,"(?:满|累计|本月|上月|本周|今日共|每笔|每月|单笔)(?:支付|消费|支出|交易)|(?:消费|支付)满|可享|领券|已过期|限时|免息|账单日|最低还款|预计扣|将于|拟扣|待入账|还款提醒|交易未完成|未支付|已失效|未付款|扣款中|取消支付|免密支付已开通")) return null;
        if(has(s,"验证码|动态码|校验码|密码|失败|未成功|已取消|待支付|待付款|待扣款|即将扣款|支付请求|请付款|请支付|交易关闭|已关闭|优惠券领取|领红包|抽奖|营销|月账单|日账单|支付中|处理中|支付提醒.{0,8}请|预授权")) return null;
        boolean page=source.endsWith("Page"), official=source.endsWith("Wx");
        boolean wallet=source.startsWith("wx")||source.startsWith("ali");
        boolean other=has(s,"退[款回]|退货|退还|冲正|撤销|转账|转入|转出|收款成功|收款金额|收款到账|已收款|收到|收入|入账|到账|还款|红包|充值|提现|取现|汇款|还贷");
        boolean success=has(s,"支付成功|付款成功|扣款成功|消费成功|成功支付|成功付款|已支付|已付款|已扣款|完成支付|支付凭证|付款凭证|付款金额|支付金额|交易成功|向[^,\\n]{1,40}(?:支付|付款)了");
        if(page && !has(s,"^(?:支付成功|付款成功|已支付成功|交易成功)(?:\\s|$|¥)")) return null;
        if(!other && !success && !has(s,"消费|支出|扣款|实付|支付人民币|支付\\s*[¥\\d]")) return null;
        if(official && !has(s,"尾号|账户|储蓄卡|信用卡|借记卡|动账|交易提醒|消费提醒")) return null;
        Payment p=new Payment();
        p.source=source;
        p.time=transactionTime(s,received);
        p.channel=source.startsWith("wx")?"微信支付":source.startsWith("ali")?"支付宝":
                has(s,"微信|财付通")?"微信支付":s.contains("支付宝")?"支付宝":"";
        p.bank=source.startsWith("boc")?"中国银行":source.startsWith("cmb")?"招商银行":
                has(s,"中国银行|中行[卡储信借]")?"中国银行":has(s,"招商银行|招行[卡储信借]")?"招商银行":"";
        p.tail=field(s,"(?:尾号|卡号末四位|卡尾数|\\*{2,}|卡\\s*[（(])\\s*[:为]?\\s*(\\d{4})(?!\\d)");
        String id=field(s,"(?:交易单号|交易号|支付单号|订单号|订单编号|流水号)\\s*:?\\s*([a-zA-Z0-9_-]{5,80})");
        if(!id.isEmpty()) p.order=hash(id);
        String name=field(s,"(?:商户名称|商家名称|商户全称|交易商户|收款方|收款商户|商户|商家|付款给|收款单位)\\s*:?\\s*([^\\n,。;；【|]{1,60})");
        String payee=field(s,"向([^,\\n。;；]{1,40}?)(?:完成支付|支付|付款)");
        if(!payee.isEmpty()) name=payee;
        if(name.isEmpty()) name=field(s,"(?:向|在|于)([^,\\n。;；]{2,40}?)(?:完成支付|支付|付款|消费)");
        name=name.replaceFirst("(?:\\s*(?:实付|支付金额|付款金额|交易时间|付款方式|支付方式|订单号|交易单号|尾号|余额|交易金额|¥|人民币|\\d+\\.\\d{2}元)).*$","")
                .replaceFirst("^(?:财付通|微信支付|支付宝)[-*－]","").trim();
        if(!has(name,"\\d(?:[ -]?\\d){6}|[<>]|\\*{2}|\\d月|\\d日|\\d:\\d|银行卡|尾号|^(?:微信支付|支付宝|财付通|信息|金额|成功)$"))
            p.merchant=name;
        Set<Long> values=amounts(PAID,s);
        if(values.isEmpty()) {
            String clean=s.replaceAll("(?:可用余额|余额|可用额度|原价|优惠|立减|已省|节省|折扣|减免|积分抵扣)(?:金额)?\\s*[:为]?\\s*(?:人民币|¥)?\\s*[\\d.,]+\\s*元?","");
            clean=clean.replaceAll("(?:尾号|卡号|末四位|卡尾数|订单号|交易单号|流水号)\\s*[:为]?\\s*[\\da-zA-Z*-]+"," ")
                    .replaceAll("\\d{1,4}[-/年]\\d{1,2}[-/月]\\d{1,2}日?|\\d{1,2}月\\d{1,2}日|\\d{1,2}:\\d{2}(?::\\d{2})?"," ");
            values=amounts(LABELED,clean);
            Set<Long> money=amounts(MONEY,clean);
            if(!money.isEmpty()) values.addAll(money);
        }
        if(values.size()==1) p.amount=values.iterator().next();
        if(p.amount==0 && values.size()==1) return null;
        if(p.amount==0 && (!success && !other || values.isEmpty() && !has(s,"金额|¥|人民币|元"))) return null;
        if(has(s,"外币|美元|港币|日元|USD|HKD|EUR|JPY|[€$]")) {
            p.reason="请核对实付金额和币种"; p.amount=0; p.type="review";
        } else if(other) {
            p.reason="非普通消费，请核对收支";
            p.type=has(s,"退款|退回|退还|收款成功|收款金额|已收款|收到|转入|收入|入账|到账")?"in":"review";
        } else if(p.amount==0) {
            p.reason="请核对实付金额和币种"; p.amount=0;
        } else if(official) p.reason="公众号提醒，需核对来源";
        else if(wallet && !success || !wallet && !has(s,"消费|支出|扣款|支付成功|付款成功|已支付|支付人民币"))
            p.reason="请核对交易状态";
        if(p.reason.isEmpty() && !has(s,"[¥￥元]|人民币|CNY|RMB|实付|支付金额|付款金额|交易金额|消费金额"))
            p.reason="请核对金额";
        p.fingerprint=hash(source+"|"+event+"|"+p.amount+"|"+p.order+"|"+p.type);
        return p;
    }
    static String category(String name) {
        if(has(name,"餐|食堂|咖啡|瑞幸|肯德基|麦当劳|奶茶|茶饮|外卖|面馆|饭店|烧烤|蜜雪|火锅|汉堡|烘焙")) return "餐饮";
        if(has(name,"地铁|公交|滴滴|铁路|打车|交通|单车|加油|停车|出行|12306")) return "交通";
        if(has(name,"超市|商店|便利店|淘宝|京东|商场|百货|天猫|拼多多")) return "购物";
        if(has(name,"房租|物业|水费|电费|燃气")) return "住房";
        if(has(name,"书店|教材|学费|文具|课程")) return "学习";
        if(has(name,"影院|电影|游戏|乐园")) return "娱乐";
        if(has(name,"医院|药房|药店|诊所")) return "医疗";
        return "其他";
    }
}
