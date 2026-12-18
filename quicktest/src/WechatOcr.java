package io.github.ankissa.yueji;

import java.math.BigDecimal;
import static io.github.ankissa.yueji.ProbeResult.Kind;
import java.util.*;
import java.util.regex.*;

/** In-memory, portrait WeChat layouts only. All coordinates scale with the captured window. */
final class WechatOcr {
    interface Reader {
        String read(byte[] gray,int width,int height,int mode,boolean numeric);
    }
    private final int[] pixels;
    private final int w,h;
    private final Reader reader;
    private final boolean dark;
    private static final String DECIMAL="(?:\\d{1,3}(?:,\\d{3}){1,2}|\\d{1,8})\\.\\d{2}";
    private static final Pattern PRICE=Pattern.compile("-?[¥￥]?("+DECIMAL+")");
    private static final Pattern PACKET=Pattern.compile("(\\d+)个红包[,，]?共[¥￥]?("+DECIMAL+")元");
    private static final Pattern PRIVATE=Pattern.compile("密码|验证码|动态码|付款码|输入金额|安全码|支付中|待付款|未支付|已取消|交易关闭");
    private static final Pattern RETURNED=Pattern.compile("已退回|已被退|已退还|已退款|退款成功|已过期|已失效|已撤销|退回中|交易失败");
    private static final String WX="微信 · 本机 OCR";
    String code="O0";

    WechatOcr(int[] pixels,int width,int height,Reader reader){
        this.pixels=pixels;w=width;h=height;this.reader=reader;
        int n=0;
        for(int y=1;y<20;y++)for(int x=1;x<20;x++)if(gray(at(w*x/20,h*y/20))<115)n++;
        dark=n>180;
    }
    private int at(int x,int y){return pixels[y*w+x];}
    private static int red(int p){return p>>16&255;}
    private static int green(int p){return p>>8&255;}
    private static int gray(int p){return (red(p)+2*green(p)+(p&255))/4;}
    private static boolean orange(int p){
        int r=red(p),g=green(p),b=p&255;
        return r>115 && g>65 && r-g>24 && g-b>23 && b<165;
    }
    private ProbeResult fail(String reason,String status,String hint){
        code=reason;
        return ProbeResult.failure(status,WX,hint);
    }
    private ProbeResult uncertain(){
        return fail("O4","无法确认金额","请让单笔金额和状态完整显示。不会猜测小数点或自动入账。");
    }
    private ProbeResult success(String type,long cents,String name,String detail,Kind kind,String timestamp){
        if(cents<=0)return uncertain();
        code="OCR-OK";
        return new ProbeResult(type,WX,detail,cents,name,kind,timestamp);
    }
    // Convert just the region being read. Add a white margin for line segmentation.
    private String read(int x,int y,int right,int bottom,int mode,boolean digits,int cardGreen){
        x=Math.max(x,0);y=Math.max(y,0);right=Math.min(w,right);bottom=Math.min(h,bottom);
        if(right<=x || bottom<=y)return "";
        int pad=12,width=right-x+pad*2,height=bottom-y+pad*2;
        byte[] data=new byte[width*height];
        Arrays.fill(data,(byte)255);
        try{
            for(int j=y;j<bottom;j++){
                int k=(j-y+pad)*width+pad;
                for(int i=x;i<right;i++){
                    int p=at(i,j),v=gray(p);
                    if(cardGreen==-2)v=dark?(v>54?0:255):(v<207?0:255);
                    else if(cardGreen>=0)v=green(p)>cardGreen+22?0:255;
                    else v=((dark?255-v:v)-128)*2+128;
                    data[k++]=(byte)Math.max(0,Math.min(255,v));
                }
            }
            String raw=reader.read(data,width,height,mode,digits);
            return raw==null?"":raw.replaceAll("[ \\t\\r\\u00a0]","").replace('．','.').replace('￥','¥')
                .replace('−','-').replace('－','-').replace('＋','+').replace('：',':').trim();
        }finally{Arrays.fill(data,(byte)0);}
    }
    static long money(String s){
        Matcher m=PRICE.matcher(s);
        if(!m.matches())return 0;
        return new BigDecimal(m.group(1).replace(",","")).movePointRight(2).longValueExact();
    }
    // A transfer bubble is a wide horizontal orange band. Locate its own edges,
    // not the amount label (which may lie to the left of centre on a sent card).
    private int[] band(int y){
        int l=w,r=0,n=0;
        for(int x=0;x<w;x+=4)if(orange(at(x,y))){l=Math.min(l,x);r=x;n++;}
        return n*4>w*.40 && r-l>w*.45 && r-l<w*.85?new int[]{l,r}:null;
    }
    private ProbeResult chat(){
        boolean incoming=false;
        for(int y=h*94/100;y>h/10;y-=4){
            int[] edge=band(y);
            if(edge==null)continue;
            int bottom=y;
            while(y>=4 && band(y-4)!=null)y-=4;
            if(bottom-y<w*.14 || bottom-y>w*.38)continue;
            edge=band((y+bottom)/2);
            if(edge==null)continue;
            int x=edge[0],right=edge[1],cw=right-x,ch=bottom-y;
            if(x+right<w*.99){incoming=true;continue;}
            if(x+right<w*1.01 || x<w*.12 || right<w*.73)
                return fail("O5-位置","卡片方向不明","请打开转账详情再试。");
            int bg=green(at(right-cw/12,y+ch/2));
            String label=read(x+cw/40,y+ch*72/100,x+cw*43/100,bottom-ch/30,7,false,bg);
            String status=read(x+cw*26/100,y+ch*36/100,right-cw/25,y+ch*65/100,7,false,bg);
            if(label.contains("红包") || status.contains("领完") || status.contains("领取"))
                return fail("O6","红包封面没有金额","请点开红包详情后再次触发。");
            if(RETURNED.matcher(status).find())return fail("O7","转账已失效","请核对原交易状态。");
            // A receipt on our own side is for money we accepted. A receipt on
            // the other side can be the acknowledgement for our own expense.
            boolean received=status.matches("(?:你|您|我|本人)?已(?:收款|收钱|接收)|收款成功");
            boolean paid=status.contains("已被接收")||status.contains("对方已收");
            boolean waiting=status.contains("待对方")||status.contains("待收款")||status.contains("转账给");
            if(!label.contains("转账"))return fail("O5-标签","无法确认转账卡片","请显示完整卡片，或点开详情。");
            WechatTransfer direction=WechatTransfer.rightCard(paid,received,waiting);
            if(direction==WechatTransfer.UNKNOWN)
                return fail("O5-状态","无法确认转账状态","请点开转账详情再试。");
            String amount=read(x+cw*26/100,y+ch/12,right-cw/25,y+ch*38/100,7,true,bg);
            long value=money(amount);
            if(value==0)return uncertain();
            if(direction==WechatTransfer.RECEIVED)
                return success(ProbeResult.RECEIVED,value,"","微信聊天 · 自己发出的收款回执",direction.chatKind(),"");
            return success(paid?"转出 · 已被接收":"转出 · 待对方收款",value,"","微信聊天 · 最下方可辨认的右侧卡片",direction.chatKind(),"");
        }
        return incoming?fail("O5-左侧","只有左侧卡片","请显示右侧收款回执或转出卡片，或打开转账详情。"):null;
    }
    // Find the large price line above the detail table. Ignore avatars, icons and thin dividers.
    private int[] mainLine(){
        int best=0,top=0;
        for(int y=h/9;y<h*46/100;y++){
            if(!ink(y))continue;
            int start=y;
            while(y<h/2 && ink(y))y++;
            int size=y-start;
            if(size>w*.048 && size<w*.125 && size>best && widePrice(start,y)){top=start;best=size;}
        }
        return best==0?null:new int[]{Math.max(0,top-w/75),Math.min(h,top+best+w/75)};
    }
    // A bright patch inside a dark avatar can be taller than the actual amount.
    // A price with a sign/currency and two decimals extends beyond the avatar.
    private boolean widePrice(int start,int end){
        int left=w,right=0;
        for(int y=start;y<end;y+=3)for(int x=w/10;x<w*9/10;x+=3){
            int v=gray(at(x,y));
            if(dark?v>130:v<115){left=Math.min(left,x);right=Math.max(right,x);}
        }
        return right-left>w*.17;
    }
    private boolean ink(int y){
        int count=0;
        for(int x=w/10;x<w*9/10;x+=3){
            int v=gray(at(x,y));
            if((dark?v>130:v<115) && ++count>w/210)return true;
        }
        return false;
    }
    private static String time(String text,String label){
        Matcher m=Pattern.compile(label+"[:“”]?\\s*(\\d{4}年\\d{1,2}月\\d{1,2}日)\\s*(\\d{1,2}:\\d{2}:\\d{2})").matcher(text);
        return m.find()?m.group(1)+" "+m.group(2):"";
    }
    private ProbeResult transfer(String status,long cents,String name,String text,WechatTransfer direction){
        String label=direction==WechatTransfer.RECEIVED?"收款时间":"转账时间";
        String stamp=time(text,label);
        return success(status,cents,name,label+(stamp.isEmpty()?"未识别":"  "+stamp),direction.kind(),stamp);
    }
    private static String payee(String text){
        Matcher m=Pattern.compile("(?:转账[-一]?转给([^\\n]{1,24})|^([^\\n]{1,24}?)已收款)",Pattern.MULTILINE).matcher(text);
        if(!m.find())return "";
        String s=m.group(1)!=null?m.group(1):m.group(2);
        return s.matches("对方|我|你|您|本人|当前状态:?|.*[\\d¥*<>].*")?"":s;
    }
    private static String shop(String text){
        // Only an explicit, bounded detail field can supply a merchant on a payment result.
        Matcher m=Pattern.compile("(?m)^(?>商户名称|商户全称|商户|商家名称|收款方)[:：]?\\n?([^\\n]{2,32})$").matcher(text);
        if(!m.find())return "";
        String name=m.group(1);
        return m.find() || Draft.shopName(name).isEmpty()?"":name;
    }
    ProbeResult run(){
        if(w<320 || h<w || h>w*4)return fail("O1","请使用竖屏","请全屏打开微信再试。");
        int lo=255,hi=0,header=0;
        for(int y=h/20;y<h*9/10;y+=12)for(int x=0;x<w;x+=12){
            int p=at(x,y),g=gray(p);
            hi=Math.max(hi,g);lo=Math.min(lo,g);
            if(y<h/10 && red(p)>165 && red(p)-green(p)>75)header++;
        }
        if(hi-lo<35)return fail("O2","未取得有效画面","画面空白或受到保护，已停止识别。");
        if(header>w*h/144/45){
            String summary=read(0,h/6,w,h*41/100,6,false,-2);
            Matcher m=PACKET.matcher(summary.replace("\n",""));
            if(!m.find())return fail("O6","红包总额未识别","请显示包含红包个数和总额的那一行。");
            if(!m.group(1).equals("1") || RETURNED.matcher(summary).find())
                return fail("O7","红包状态需核对","多人红包或退款不能直接作为个人收支。");
            long value=money(m.group(2));
            return m.find()?uncertain():success("红包总额 · 方向待核对",value,"","单个红包 · 不累加领取明细",Kind.PACKET,"");
        }
        ProbeResult card=chat();
        if(card!=null)return card;
        int[] line=mainLine();
        if(line==null)return fail("O3-位置","没有检测到主金额","请完整显示单笔详情上方的金额与状态。");
        String text=read(0,h/10,w,h*69/100,6,false,-1);
        if(PRIVATE.matcher(text).find() || RETURNED.matcher(text).find())
            return fail("O7","已停止识别","页面包含敏感提示，或交易未成功。");
        boolean transfer=text.contains("转账时间") || text.contains("收款时间") ||
            (text.contains("当前状态") && Payment.has(text,"转账|对方已收|已收钱|已收款"));
        boolean paid=Payment.has(text,"支付成功|付款成功|交易成功|已支付成功");
        if(!transfer && !paid)return fail("O3-字段","未确认交易状态","请显示交易状态和金额，或打开对应的微信账单详情。");
        String amount=read(w/12,line[0],w*11/12,line[1],7,true,-1);
        boolean plus=amount.startsWith("+");
        if(amount.startsWith("+-"))return uncertain();
        long value=money(plus?amount.substring(1):amount);
        if(value==0)return uncertain();
        if(transfer){
            String name=payee(text);
            WechatTransfer direction=WechatTransfer.detail(text,amount,!name.isEmpty() && text.contains("已收款"));
            if(direction==WechatTransfer.RECEIVED)
                return transfer(ProbeResult.RECEIVED,value,"",text,direction);
            if(direction==WechatTransfer.SENT)
                return transfer("转出 · 对方已收款",value,name,text,direction);
            if(direction==WechatTransfer.PENDING)
                return transfer("转出 · 待对方收款",value,name,text,direction);
            return fail(direction==WechatTransfer.CONFLICT?"O3-冲突":"O3-方向","无法确认收支方向","请核对收款状态，显示完整的微信账单详情。");
        }
        if(plus)return uncertain();
        return success("付款成功 · 金额待核对",value,shop(text),"微信付款结果",Kind.EXPENSE,"");
    }
}
