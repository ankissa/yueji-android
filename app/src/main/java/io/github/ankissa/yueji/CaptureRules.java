package io.github.ankissa.yueji;

import java.util.function.Consumer;

/** Pure rules shared by the Android listeners and the offline regression suite. */
final class CaptureRules {
    private static String clean(CharSequence v){
        return v==null||v.length()>2048?"":v.toString().trim();
    }
    static final class Notice {
        final String text;
        private final String context;
        Notice(String text,String context){this.text=text;this.context=context;}
        void process(String source,long time,String event,Consumer<Payment> save,Consumer<String> log){
            Payment payment=null;
            String reason="";
            try{
                if("ali".equals(source)&&!context.isEmpty())reason=Payment.skipReason(source,context);
                if(reason.isEmpty()&&!text.isEmpty()){
                    payment=Payment.parse(source,text,time,event);
                    if(payment==null)reason=Payment.skipReason(source,text);
                }
            }catch(RuntimeException e){log.accept("识别失败，请核对账单");return;}
            if(payment!=null)save.accept(payment);
            else if(!reason.isEmpty())log.accept(reason);
            else if(Payment.has(text,"支付|付款|扣款|续费|代扣|扣费|消费|转账|收款|红包|支出"))
                log.accept("未识别到已完成的单笔交易");
        }
    }
    // Keep alternative representations for filtering only. Combining their amounts could
    // confuse a truncated preview, an expanded receipt and its original price.
    static Notice capture(String title,String big,CharSequence[] lines,String body,String sub,
                          String bigTitle,String summary){
        String text=notification(title,big,lines,body,sub);
        StringBuilder extra=new StringBuilder();
        for(String part:new String[]{bigTitle,summary,title,sub,body,big})
            if(!part.isEmpty()&&!text.contains(part))extra.append(part).append('\n');
        if(lines!=null && lines.length<=16 && (!big.isEmpty()||text.isEmpty())){
            int size=0;
            for(CharSequence line:lines){
                String part=clean(line);
                size+=part.length();
                if(size>3072)break;
                extra.append(part).append('\n');
            }
        }
        // A short summary may have already suppressed the expanded body in notification().
        if(text.isEmpty()&&Payment.summary(body))return new Notice("",body);
        return new Notice(text,extra.length()==0?"":extra.append(text).toString());
    }
    static String notification(String title,String big,CharSequence[] lines,String body,String sub){
        String primary=clean(big);
        if(primary.isEmpty() && lines!=null && lines.length>0){
            if(lines.length>16)return "";
            StringBuilder joined=new StringBuilder();
            int receipts=0;
            for(CharSequence line:lines){
                String part=clean(line);
                if(part.isEmpty())continue;
                if(Payment.has(part,"支付成功|付款成功|已支付|已付款|扣款成功|已扣款|成功收款|收款成功|交易成功|已自动|代扣成功|转账到账|已转账给|自动续费成功") && ++receipts>1)return "";
                joined.append(part).append('\n');
                if(joined.length()>3072)return "";
            }
            primary=joined.toString().trim();
        }
        if(primary.isEmpty())primary=clean(body);
        if(primary.isEmpty()||primary.contains("条新消息")||primary.contains("条未读"))return "";
        // Never let an expanded style hide a summary or pending status from the short text.
        if(!primary.equals(body) && (Payment.summary(body)||Payment.has(body,"待支付|待扣款|即将|预计|失败|验证码|已取消|未完成|将于")))return "";
        if(!sub.isEmpty()&&!primary.contains(sub)&&!title.contains(sub))primary=sub+"\n"+primary;
        return title+"\n"+primary;
    }
    enum Window { PAYMENT, NEUTRAL, CLOSE }
    static Window window(boolean wx,String className){
        String name=className.substring(className.lastIndexOf('.')+1);
        if(name.matches(wx?"Wallet(?:OrderInfo|PayResult|Pay|Cashier)\\w*UI|RemittanceResult\\w*UI|WalletSuccPage\\w*UI":
                "(?:PayResult|PaymentResult|TradeResult|Cashier|MspCashier)\\w*|FlyBirdWindowActivity|MspContainerActivity"))
            return Window.PAYMENT;
        if(name.matches("(?i)(?:\\w*Dialog\\w*|UIPageFragmentActivity|FrameLayout|LinearLayout|ViewGroup|View|TextView|PopupWindow|[a-z]\\d?)"))
            return Window.NEUTRAL;
        return Window.CLOSE;
    }
    static String issue(boolean selected,boolean access,boolean pages,String pageGrant){
        if(!selected)return "";
        boolean pageOff=pages&&"disabled".equals(pageGrant);
        if(!access)return pageOff?"通知使用权和无障碍服务已关闭":"通知使用权已关闭";
        return pageOff?"付款页无障碍服务已关闭":"";
    }
}
