package io.github.ankissa.yueji;

import java.util.*;
import java.util.regex.Matcher;

/** Geometry of visible accessibility labels only. Never retained between scans. */
final class BillLayout {
    /** An accepted action is only a request. Advance only after the visible rows change. */
    static final class Turns {
        String fingerprint="";
        boolean manual,swiped;
        int same,attempt;
        void resume(){manual=swiped=false;same=attempt=0;}
        boolean observe(List<String> items){
            String hash=Payment.hash(String.join("\n",items));
            if(hash.equals(fingerprint)){same++;return false;}
            fingerprint=hash;same=attempt=0;swiped=false;return true;
        }
        boolean ready(){return !manual&&(same==0||same>=2);}
        void requested(int next){attempt=next;same=0;}
        void requestedSwipe(){swiped=true;same=0;}
    }
    static final class Label {
        final String text;
        final int x,y,height;
        Label(String text,int left,int top,int bottom){
            this.text=BillPage.normal(text);
            x=left;y=top+(bottom-top)/2;height=Math.max(1,bottom-top);
        }
    }
    boolean title,filter,search,stats,month,web,deny;
    String heading="";
    final List<Label> visible=new ArrayList<>();

    void inspect(String label) {
        if(label.isEmpty())return;
        String s=BillPage.normal(label);
        if(BillPage.blocked(s)||s.matches("账单详情|交易详情|转账详情|付款详情|账单下载|申请下载账单|支付密码"))deny=true;
        if(s.length()>80)return;
        title|=BillPage.TITLE.matcher(s).matches();
        filter|=s.contains("筛选交易");
        search|=s.contains("查找交易");
        stats|=s.contains("收支统计");
        Matcher m=BillPage.MONTH.matcher(s);
        if(m.lookingAt()){
            month=true;
            if(heading.isEmpty())heading=m.group();
        }
    }
    boolean recognized(String source){
        if(deny)return false;
        if(!source.equals("wx"))return title;
        // In WeChat the title can be outside the WebView or missing from its tree.
        int tools=(filter?1:0)+(search?1:0)+(stats?1:0);
        return title && (tools>0 || month || web) || tools>=2 && (month||web);
    }
    boolean swipeSafe(){
        return !deny&&month&&(filter&&search||stats&&(filter||search))&&(title||web);
    }
    static boolean chrome(String s){
        return s.isEmpty() || BillPage.TITLE.matcher(s).matches() || BillPage.summary(s) ||
            s.matches("返回|关闭|更多|按钮|图标|头像|图片|加载中[. …]*|(?:筛选交易|查找交易|收支统计).*");
    }
    static boolean anchor(String text){return BillPage.PRICE.matcher(text).find();}
    private static final Comparator<Label> ORDER=Comparator.comparingInt((Label v)->v.y).thenComparingInt(v->v.x);
    List<String> lines(){
        List<Label> labels=new ArrayList<>();
        for(Label v:visible){
            Matcher month=BillPage.MONTH.matcher(v.text);
            if(month.lookingAt()&&(month.end()==v.text.length()||BillPage.summary(v.text))){
                labels.add(new Label(month.group(),v.x,v.y,v.y));
            }else if(!chrome(v.text))labels.add(v);
        }
        labels.sort(ORDER);
        List<String> out=new ArrayList<>();
        // A complete row can also be a single content description. Do not mix
        // fields across such a row, a sticky month header or a footer.
        List<Label> loose=new ArrayList<>();
        for(Label v:labels){
            if(BillPage.MONTH.matcher(v.text).matches()||BillPage.END.matcher(v.text).matches()||BillPage.complete(v.text)){
                combine(loose,out);
                loose.clear();
                out.add(v.text);
            }else loose.add(v);
        }
        combine(loose,out);
        return out;
    }
    private static void combine(List<Label> labels,List<String> out){
        if(labels.isEmpty())return;
        List<Label> prices=new ArrayList<>(),other=new ArrayList<>();
        for(int i=0;i<labels.size();i++){
            Label v=labels.get(i);
            if(v.text.matches("[+-]\\s*¥?") && i+1<labels.size()){
                Label n=labels.get(i+1);
                if(n.text.matches("¥?\\s*[\\d,]+(?:\\.\\d{1,2})?元?")&&n.y-v.y<=Math.max(n.height,v.height)){
                    v=new Label(v.text+n.text,v.x,v.y-v.height/2,v.y+v.height/2);
                    i++;
                }
            }
            if(anchor(v.text))prices.add(v);else other.add(v);
        }
        for(int i=0;i<prices.size();i++){
            Label price=prices.get(i);
            List<Label> row=new ArrayList<>();
            int radius=Math.max(3*price.height,3);
            if(i>0)radius=Math.min(radius,(price.y-prices.get(i-1).y-1)/2);
            if(i+1<prices.size())radius=Math.min(radius,(prices.get(i+1).y-price.y-1)/2);
            for(Label v:other)if(Math.abs(v.y-price.y)<=radius)row.add(v);
            row.add(price);
            row.sort(ORDER);
            StringJoiner line=new StringJoiner(" ");
            int dates=0;
            for(Label v:row){
                if(BillPage.dateLike(v.text))dates++;
                line.add(v.text);
            }
            // Clipped neighbours or an ambiguous layout should not donate a date.
            out.add(dates==1?line.toString():price.text);
        }
    }
}
