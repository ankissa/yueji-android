package io.github.ankissa.yueji;

/** Pure rules shared by the Android listeners and the offline regression suite. */
final class CaptureRules {
    private static String clean(CharSequence v){
        return v==null||v.length()>2048?"":v.toString().trim();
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
