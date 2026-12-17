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
    public static void main(String[] args){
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
            "月记模拟付款页\n支付成功\n¥16.80\n商户：瑞幸咖啡\n付款方式：模拟钱包\n保持此页打开\n下拉控制中心，点「月记识别」。也可使用已配置的手势或无障碍按钮。\n下方按钮可单独验证页面读取，帮助判断快捷入口是否正常。\n直接测试页面读取\n返回测试设置\n本页仅为演示，没有发生真实交易。");
        check(demo.amount().equals("¥ 16.80") && demo.merchant.equals("瑞幸咖啡"),"sample");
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
