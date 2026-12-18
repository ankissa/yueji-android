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
    static final String[] OPTIONS={"enabled","pages","wx","ali","boc","cmb","bocWx","cmbWx","transfers","health"};
    String funding="";
    boolean transfer;
    String source, channel="", bank="", merchant="", tail="", order="", fingerprint, reason="", type="out";
    long time, amount;

    static String source(String pkg,String title) {
        if (ALI.equals(pkg)) return "ali";
        if (BOC.equals(pkg)) return "boc";
        if (CMB.equals(pkg)) return "cmb";
        if (!WX.equals(pkg)) return "";
        switch (title.trim()) {
            case "微信支付": case "微信支付凭证": case "微信收款助手": return "wx";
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
    // Check aggregates before looking for a single amount. A dated receipt may also say 昨日.
    static boolean summary(String text) {
        String s=text.replaceAll("[\\s\\u3000\\u200b]+","");
        if(has(s,"(?:昨日|昨天|上周|上月)(?:的)?(?:银行|信用|储蓄|借记)?卡账单|卡账单(?:已出|已生成|出炉|已送达|来了)"))return true;
        if(has(s,"(?:收支|交易|账单|消费|支出|支付|付款)(?:统计|汇总|小结|总结|总额|总计|总金额)|总支出|总消费|累计支出|共(?:计)?\\d+笔|(?:日报|周报|月报|日账单|周账单|月账单)|(?:每日|每周|每月|昨日|昨天|上周|上月)(?:总结|小结|回顾|收支|账单)")) return true;
        if(!has(s,"昨日|昨天|上周|本周|上月|本月|今日|今天|本日|上个?星期|近[七7]天"))return false;
        if(has(s,"(?:共计?|累计|合计|一共|总共)(?:支付|消费|支出|花费|花了|付款|交易)|(?:支付|支出|消费|付款)(?:合计|共计|总计|了?\\d+笔)"))return true;
        if(has(s,"\\d{1,2}[:：]\\d{2}|订单号|交易单号|流水号|收款方|商户|(?:自动|免密)(?:付款|支付|扣款|扣费|续费)|代扣|付款成功|支付成功|扣款成功"))return false;
        return has(s,"(?:昨日|昨天|上周|本周|上月|本月|上个?星期|近[七7]天).{0,32}(?:支付金额|已支付|支付了|支付[:¥￥\\d]|消费|支出|花费|花了|付款金额|已付款|付款了)");
    }
    private static final String DEBIT="(?:自动(?:付款|支付|扣款|扣费|续费|代扣)|免密(?:支付|付款|扣款)|代扣(?:款)?|扣费|续费)";
    private static final String COMPLETED="支付成功|付款成功|扣款成功|消费成功|成功支付|成功付款|已支付|已付款|已扣款|完成支付|交易成功|向[^,\\n]{1,40}(?:支付|付款)了";
    private static boolean completedDebit(String compact) {
        return has(compact,"(?:已(?:成功)?(?:通过|完成)?|成功)"+DEBIT+"|"+DEBIT+"(?:成功|已成功|已完成|完成|了)|已(?:成功)?向[^,。]{1,30}自动(?:付款|支付)");
    }
    // Fixed labels only. Never copy notification content into the diagnostic log.
    static String skipReason(String source,String text) {
        if(summary(text))return "已跳过收支汇总";
        if(!"ali".equals(source))return "";
        String s=normalize(text).replaceAll("[\\s\\u3000\\u200b]+","");
        boolean total=has(s,"(?:交易|消费|支付|支出|付款)(?:金额)?(?:共计|合计|累计)");
        boolean completed=has(s,COMPLETED)||completedDebit(s);
        if(total && (!completed||has(s,"昨日|昨天|本周|上周|本月|上月|其中|账单|共\\d+笔")))return "已跳过收支汇总";
        // An offer can quote a hypothetical successful payment. A discount on an actual receipt
        // is not evidence of an ad by itself.
        if(has(s,"限量(?:发放|领取|抢)|赶快来?抢|快来(?:抢|领)|(?:立即|点击|前往)(?:领|抢)|抢红包|领红包|领券|抽奖|营销|【广告】|广告推广|支付满|(?:支付|付款)成功后(?:可|有|即|享|领|得)"))
            return "已跳过营销广告";
        if(has(s,"最高(?:可)?(?:获?得|领|享|省|减|立减|返|抵|有|抢|达|赢|优惠|¥?\\d)|优惠活动|满\\d+(?:元)?减")
                && !(completed && PAID.matcher(s).find()))return "已跳过营销广告";
        if(has(s,"到店.{0,10}立减|支付立减|红包(?:限时|发放|福利|待领)|限时(?:优惠|领取)|可享|优惠券领取")
                && !completed)return "已跳过营销广告";
        return "";
    }
    void applyTransferSetting(boolean enabled){
        if(enabled&&transfer)reason="";
    }
    static Payment parse(String source,String text,long received,String event) {
        if(text==null || text.length()>4096 || source.isEmpty()) return null;
        String s=normalize(text);
        if(!skipReason(source,s).isEmpty())return null;
        String compact=s.replaceAll("\\s+","");
        if(has(compact,"(?:将|即将|预计|计划|预定|下次|待|准备|拟|尚未|未)(?:于.{0,16})?(?:为你|为您|发起|进行)?(?:自动|免密)?(?:代扣|扣款|扣费|续费|付款|支付)|(?:自动|免密)?(?:代扣|扣款|扣费|续费|付款|支付)(?:中|即将|未完成|未扣款|申请中)|签约成功|(?:自动|免密).{0,6}(?:已开通|开通成功|已签约|已解约)|(?:扣款|扣费|续费)前提醒|暂未扣款|未扣费"))return null;
        boolean debit=completedDebit(compact);
        if(!debit && !has(compact,"已扣款|已付款|已支付|扣款成功|支付成功|付款成功")
                && has(compact,DEBIT+"提醒|扣款提醒|自动扣款计划|续费通知.{0,12}到期|(?:明天|明日|即将|预计|下次|将从|将为).{0,24}(?:扣款|扣费|代扣|续费|自动付款)"))return null;
        if(has(compact,"(?:取消|关闭|开通|解约|签约|未完成|尚未完成|未能|未能成功)(?:了|您的|该)?"+DEBIT+"|"+DEBIT+"(?:已取消|关闭|签约|开通|解约|未成功|未完成)|未成功扣款"))return null;
        if(has(s,"(?:满|累计|本月|上月|本周|今日共|每笔|每月|单笔)(?:支付|消费|支出|交易)|(?:消费|支付)满|可享|领券|已过期|限时|免息|账单日|最低还款|预计扣|将于|拟扣|待入账|还款提醒|交易未完成|未支付|已失效|未付款|扣款中|取消支付|免密支付已开通")) return null;
        if(has(s,"验证码|动态码|校验码|密码|失败|未成功|已取消|待支付|待付款|待扣款|即将扣款|支付请求|请付款|请支付|交易关闭|已关闭|优惠券领取|领红包|抽奖|营销|月账单|日账单|支付中|处理中|支付提醒.{0,8}请|预授权")) return null;
        boolean page=source.endsWith("Page"), official=source.endsWith("Wx");
        boolean wallet=source.startsWith("wx")||source.startsWith("ali");
        boolean other=has(s,"退[款回]|退货|退还|冲正|撤销|转账|转入|转出|收款成功|成功收款|收款金额|收款到账|已收款|已存入零钱|收到|收入|入账|到账|还款|红包|充值|提现|取现|汇款|还贷");
        boolean completed=debit||has(s,COMPLETED);
        boolean success=completed||has(s,"支付凭证|付款凭证|付款金额|支付金额");
        if("ali".equals(source)&&!completed){
            // A bare amount next to 支付/支出/红包 is common in promotions, not a receipt.
            boolean receipt=has(s,"支付凭证|付款凭证|收款方|交易单号|订单号|流水号|交易商户|商户名称|商户[: ]|付款方式|支付方式|实付|实际支付");
            boolean movement=has(s,"退款|退回|退还|冲正|撤销|转账|转入|转出|收款成功|成功收款|已收款|入账|到账|还款|充值|提现|汇款|还贷|收到.{0,32}红包|(?:发出|发送)红包");
            if(!receipt&&!movement)return null;
        }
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
        p.funding=field(s,"(?:付款方式|支付方式|扣款方式|资金来源|使用|通过)\\s*:?\\s*(?:中国银行|招商银行|招行|中行|微信|支付宝)?\\s*(零钱通|零钱|余额宝|余额|花呗|信用卡|储蓄卡|借记卡|银行卡)(?!不足|提醒|变动)");
        if(p.funding.isEmpty()&&!wallet)p.funding=field(s,"(信用卡|储蓄卡|借记卡)");
        String id=field(s,"(?:交易单号|交易号|支付单号|订单号|订单编号|流水号)\\s*:?\\s*([a-zA-Z0-9_-]{5,80})");
        if(!id.isEmpty()) p.order=hash(id);
        String name=field(s,"(?:商户名称|商家名称|商户全称|交易商户|收款方|收款商户|商户|商家|付款给|收款单位)\\s*:?\\s*([^\\n,。;；【|]{1,60})");
        String payee=field(s,"向([^,\\n。;；]{1,40}?)(?:完成支付|支付|付款)");
        if(!payee.isEmpty()) name=payee;
        if(other && name.isEmpty()) name=field(s,"(?:已转账给|转账来自|收到来自|付款人|转账给)[: ]*([^\\n,。;；【|¥\\d]{1,30}?)(?=的转账|\\s|¥|,|。|$)");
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
            boolean outgoing=has(compact,"已转账给|已成功转账给|向.{1,30}转账成功|已转出");
            boolean incoming=has(compact,"(?:你|您|本人)已收款|已存入(?:你的|您的)?零钱|收款到账|转账到账|收到来自.{1,30}的转账|收款成功|成功收款");
            boolean acceptedByOther=has(compact,"(?:对方|收款方|商家|他人)(?:已|成功)?收[款钱]|已被接收");
            if(acceptedByOther||outgoing)p.type="review";
            if(wallet&&!page && p.amount>0 && has(s,"¥|元|人民币|CNY|RMB")
                    && (outgoing!=incoming) && !(acceptedByOther&&incoming)
                    && !has(compact,"待|未收|未到账|未领取|提醒你|申请|将于|预计|退|还款|红包|充值|提现|取现|冲正|撤销|还贷|汇款|自己|本人账户|本人银行卡|手续费|请求|邀请|冻结|转入银行卡|零钱通|余额宝|理财|测试|示例")){
                p.type=incoming?"in":"out";
                p.transfer=true;
                p.reason=incoming?"转账收款，请确认收入":"转账转出，请确认支出";
            }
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
