package io.github.ankissa.yueji;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A single ephemeral diagnostic. Never include source text in errors. */
final class ProbeResult {
    static final String SELF="io.github.ankissa.yueji.quicktest";
    static final String SAMPLE="月记模拟付款页";
    static final String RECEIVED="收入 · 已收款";
    static final String LOST="未找到付款窗口", EMPTY="页面文字不可读", WRONG="未识别到交易页面",
            UNSAFE="此页面不适合识别", AMOUNT="实付金额不明确", OK="识别成功";
    enum Kind { EXPENSE, SENT, RECEIPT, CHAT_SENT, CHAT_RECEIPT, PENDING, PACKET, UNSIGNED }
    final Kind kind;
    final String timestamp;
    final String status,channel,detail;
    final long cents;
    final String merchant;

    ProbeResult(String status,String channel,String detail,long cents,String merchant) {
        this(status,channel,detail,cents,merchant,Kind.EXPENSE,"");
    }
    ProbeResult(String status,String channel,String detail,long cents,String merchant,Kind kind,String timestamp) {
        this.kind=kind;
        this.timestamp=timestamp;
        this.status=status;
        this.channel=channel;
        this.detail=detail;
        this.cents=cents;
        this.merchant=merchant;
    }
    static ProbeResult failure(String status,String channel,String detail) {
        return new ProbeResult(status,channel,detail,0,"");
    }
    static String channel(String pkg,boolean sampleVisible) {
        if (Payment.WX.equals(pkg)) return "微信支付";
        if (Payment.ALI.equals(pkg)) return "支付宝";
        return sampleVisible && SELF.equals(pkg) ? "模拟付款" : "";
    }
    static ProbeResult lost() {
        return failure(LOST,"","请停留在微信、支付宝的目标页面或模拟页。若控制中心尚未收起，请上滑收起后重试。");
    }
    private static final Pattern HEADER=Pattern.compile(
        "^(?:(?:返回|关闭|完成|微信支付|支付宝|支付结果|付款结果|"+SAMPLE+")\\s+){0,6}"+
        "(支付成功|付款成功|已支付成功|交易成功|支付已完成|已付款)(?=\\s|¥|$)");
    // Stop at the first non-receipt label. Do not collect an unrelated chat or wallet page.
    static boolean plausibleStart(String text) {
        String s=Payment.normalize(text);
        return HEADER.matcher(s).find() || s.matches(
            "(?:(?:返回|关闭|完成|微信支付|支付宝|支付结果|付款结果|"+SAMPLE+")(?:\\s+|$)){1,6}");
    }
    static ProbeResult parse(String channel,String raw) {
        if (channel.isEmpty()) return lost();
        if (raw==null || raw.trim().isEmpty())
            return failure(EMPTY,channel,"窗口已找到，但系统未提供可读文字。可对照模拟页测试。");
        if (raw.length()>1800 || Payment.has(raw,"密码|验证码|动态码|校验码|付款码|安全码|支付失败|支付中|未支付|待付款|已取消|交易关闭|退款成功|转账成功|收款成功"))
            return unsafe(channel);
        String text=Payment.normalize(raw.replace('\r','\n'));
        Matcher header=HEADER.matcher(text);
        if (!header.find() || ("模拟付款".equals(channel) && !text.startsWith(SAMPLE)))
            return failure(WRONG,channel,"已读到文字，但未找到明确的付款成功标志。请确认当前页。");
        String body=text.substring(header.end()).trim();
        if (Payment.has(body,"支付成功|付款成功|交易成功|已付款")) return unsafe(channel);
        // A bare decimal on a line of its own is common when the currency symbol is an image.
        body=body.replaceAll("(?m)^([0-9]{1,8}\\.\\d{2})$","¥$1");
        String source="支付宝".equals(channel)?"aliPage":"wxPage";
        Payment p=Payment.parse(source,"支付成功\n"+body,System.currentTimeMillis(),"probe");
        if (p==null || p.amount<=0 || !p.reason.isEmpty())
            return failure(AMOUNT,channel,"已找到成功标志，但无法确认唯一的人民币实付金额或交易类型。");
        String name=p.merchant;
        if (name.isEmpty()) {
            // Only infer an unlabeled merchant when a shop-like name is next to the price.
            String[] lines=body.split("\\n");
            for(int i=0;i<Math.min(2,lines.length);i++) {
                String line=lines[i].trim();
                if(line.matches("[一-龥A-Za-z·（）() ]{2,30}(?:店|超市|咖啡|食堂|餐厅|面馆|便利店|商场|书城)"))
                    name=line;
            }
        }
        if (Payment.has(name,"账户|账号|卡号|订单|流水|尾号|\\d{5}|\\*|[¥￥]")) name="";
        return new ProbeResult(OK,channel,"请对照原页核对金额。",p.amount,name);
    }
    static ProbeResult unsafe(String channel) {
        return failure(UNSAFE,channel,"检测到输入框、敏感信息或复杂内容，已停止本次读取。");
    }
    String amount() {
        return String.format(Locale.ROOT,"¥ %,d.%02d",cents/100,cents%100);
    }
}
