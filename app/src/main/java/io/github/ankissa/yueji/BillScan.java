package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.graphics.PixelFormat;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.*;

/** Main-thread, user-started, time-limited reader. No clicks, coordinates, screenshots or navigation. */
final class BillScan implements Runnable {
    private final AccessibilityService service;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final WindowManager wm;
    private long deadline;
    private LinearLayout bar;
    private TextView progress;
    private Button pause;
    private BillSession session;
    private String src,pkg,last="";
    private List<String> previous=Collections.emptyList();
    private boolean manual,paused,entered;
    private int unchanged,missed;

    BillScan(AccessibilityService service){
        this.service=service;wm=service.getSystemService(WindowManager.class);
    }
    void start(BillSession s,String source){
        stop("已停止");
        session=s;src=source;
        pkg=new String[]{Payment.WX,Payment.ALI,Payment.CMB,Payment.BOC}[Bill.SOURCES.indexOf(src)];
        deadline=SystemClock.elapsedRealtime()+180000;
        entered=paused=manual=false;unchanged=missed=0;last="";previous=Collections.emptyList();
        s.scanning=true;
        try{
            bar=new LinearLayout(service);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setBackgroundColor(0xf0105e50);
            progress=new TextView(service);progress.setTextColor(0xffffffff);progress.setTextSize(12);
            progress.setPadding(14,6,10,6);bar.addView(progress);
            pause=button("暂停");pause.setOnClickListener(v->{
                paused=!paused;pause.setText(paused?"继续":"暂停");
                if(!paused){manual=false;unchanged=0;}
                show(paused?"已暂停":"继续识别");
            });
            button("停止").setOnClickListener(v->stop("已停止，请返回月记"));
            WindowManager.LayoutParams lp=new WindowManager.LayoutParams(-2,-2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
            lp.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;lp.y=12;
            wm.addView(bar,lp);
            show("请打开账单");handler.postDelayed(this,900);
        }catch(RuntimeException e){stop("无法显示停止按钮，请检查授权");}
    }
    Button button(String title){
        Button b=new Button(service);b.setText(title);b.setTextSize(13);b.setMinWidth(0);b.setMinimumWidth(0);bar.addView(b);return b;
    }
    void show(String msg){
        session.status=msg;
        progress.setText("月记 · "+Bill.label(src)+" · "+session.bills.size()+" 笔\n"+msg);
    }
    void stop(String reason){
        handler.removeCallbacks(this);
        if(session!=null){session.status=reason;session.scanning=false;}
        if(bar!=null)try{wm.removeViewImmediate(bar);}catch(RuntimeException ignored){}
        bar=null;session=null;progress=null;pause=null;previous=Collections.emptyList();
    }
    @Override public void run(){
        if(session==null)return;
        if(session.canceled||SystemClock.elapsedRealtime()>=deadline||service.getSystemService(KeyguardManager.class).isKeyguardLocked()){
            stop("已停止或超时，请核对已读取的范围");return;
        }
        if(!paused)try{
            AccessibilityNodeInfo root=service.getRootInActiveWindow();
            if(root!=null)try{
                if(pkg.contentEquals(String.valueOf(root.getPackageName()))){
                    if(!read(root)&&session!=null){
                        show("等待可读取的账单");
                        if(entered&&++missed>=2)stop("离开账单，已停止");
                    }
                }else if(entered)stop("已离开应用，扫描停止");
            }finally{root.recycle();}
        }catch(RuntimeException e){stop("读取中断，请使用文件补录");}
        if(session!=null)handler.postDelayed(this,1100);
    }
    // Inspect only short toolbar labels before granting access to the selected list.
    static final class Page {
        boolean title,deny;
        String heading="";
        int left=320;
        AccessibilityNodeInfo list;
        int score;
        void visit(AccessibilityNodeInfo n,int depth){
            if(deny||depth>18||--left<0)return;
            if(n.isPassword()||n.isFocused()&&n.isEditable()){deny=true;return;}
            if(n.isVisibleToUser()&&!n.isEditable()){
                String label=label(n);
                if(label.length()<40){
                    if(BillPage.blocked(label)){deny=true;return;}
                    if(BillPage.TITLE.matcher(label).matches())title=true;
                    if(BillPage.MONTH.matcher(label).matches()&&heading.isEmpty())heading=label;
                }
                String cls=String.valueOf(n.getClassName());
                if(n.getChildCount()>0&&(n.isScrollable()||cls.endsWith("RecyclerView")||cls.endsWith("ListView"))){
                    int rank=n.getChildCount()+(cls.endsWith("RecyclerView")||cls.endsWith("ListView")?100:0);
                    if(rank>score){
                        if(list!=null)list.recycle();
                        list=AccessibilityNodeInfo.obtain(n);score=rank;
                    }
                    if(cls.endsWith("RecyclerView")||cls.endsWith("ListView"))return;
                }
            }
            for(int i=0;i<n.getChildCount()&&left>0&&!deny;i++){
                AccessibilityNodeInfo child=n.getChild(i);
                if(child!=null)try{visit(child,depth+1);}finally{child.recycle();}
            }
        }
        static String label(AccessibilityNodeInfo n){
            CharSequence c=n.getText();if(c==null||c.length()==0)c=n.getContentDescription();
            return c==null||c.length()>240?"":c.toString().trim();
        }
        void lines(AccessibilityNodeInfo n,List<String> rows,int depth){
            if(depth>14||--left<0||deny)return;
            if(n.isEditable()||n.isPassword()){deny=true;return;}
            int start=rows.size();
            for(int i=0;i<n.getChildCount()&&left>0;i++){
                AccessibilityNodeInfo c=n.getChild(i);
                if(c!=null)try{lines(c,rows,depth+1);}finally{c.recycle();}
            }
            if(rows.size()==start&&n.isVisibleToUser()){
                String s=label(n);if(!s.isEmpty())rows.add(s);
            }else if(rows.size()>start+1){
                List<String> parts=rows.subList(start,rows.size());
                String s=String.join(" ",parts);
                java.util.regex.Matcher prices=BillPage.PRICE.matcher(s);
                if(s.length()<400&&prices.find()&&!prices.find()&&
                    (BillPage.PART.matcher(s).find()||Bill.DATE.matcher(s).find()||s.contains("今天")||s.contains("昨天")||s.contains("日"))){
                    parts.clear();rows.add(s);
                }
            }
        }
    }
    private boolean read(AccessibilityNodeInfo root){
        Page page=new Page();
        try{
            page.visit(root,0);
            if(page.deny||!page.title||page.list==null||!pkg.contentEquals(String.valueOf(page.list.getPackageName())))return false;
            page.left=400;
            List<String> items=new ArrayList<>();
            page.lines(page.list,items,0);
            if(page.deny||page.left<0)return false;
            BillPage p=new BillPage(src,items,page.heading,session.from,session.until);
            String hash=Payment.hash(String.join("\n",items));
            if(!p.dated&&!p.end)return false;
            entered=true;missed=0;
            if(!hash.equals(last)){
                int overlap=p.overlap(previous);
                for(int i=overlap;i<p.rows.size();i++){
                    if(session.bills.size()>=Statement.MAX){stop("达到单次上限，请分批检测");return true;}
                    session.bills.add(p.rows.get(i));
                }
                previous=p.keys;last=hash;unchanged=0;session.skipped+=p.unreadable;
            }else if(++unchanged>=2&&!manual){stop("列表未变化，已停止自动翻页");return true;}
            if(p.end||p.older){stop(p.end?"已到列表末尾":"已到起始日期");return true;}
            if(!manual&&(!page.list.refresh()||!page.list.isVisibleToUser()||page.list.getWindowId()!=root.getWindowId()||
                    !page.list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)))manual=true;
            show(manual?"请手动滑动":"正在自动翻页");
            return true;
        }finally{if(page.list!=null)page.list.recycle();}
    }
}
