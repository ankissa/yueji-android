package io.github.ankissa.yueji;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.accessibilityservice.GestureDescription;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.*;

/** Main-thread, user-started, time-limited reader. No clicks, screenshots or navigation. */
final class BillScan implements Runnable {
    private final AccessibilityService service;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final WindowManager wm;
    private long deadline;
    private LinearLayout bar;
    private TextView progress;
    private Button pause;
    private BillSession session;
    private String src,pkg;
    private List<String> previous=Collections.emptyList();
    private boolean paused,entered,swipeAllowed;
    private int missed,unreadable;
    private BillLayout.Turns turns;

    BillScan(AccessibilityService service){
        this.service=service;wm=service.getSystemService(WindowManager.class);
    }
    void start(BillSession s,String source,boolean allowSwipe){
        stop("已停止");
        session=s;src=source;swipeAllowed=allowSwipe;turns=new BillLayout.Turns();
        pkg=new String[]{Payment.WX,Payment.ALI,Payment.CMB,Payment.BOC}[Bill.SOURCES.indexOf(src)];
        deadline=SystemClock.elapsedRealtime()+180000;
        entered=paused=false;unreadable=missed=0;previous=Collections.emptyList();
        s.scanning=true;
        try{
            bar=new LinearLayout(service);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setBackgroundColor(0xf0105e50);
            progress=new TextView(service);progress.setTextColor(0xffffffff);progress.setTextSize(12);progress.setMaxWidth((int)(service.getResources().getDisplayMetrics().widthPixels*.55f));
            progress.setPadding(14,6,10,6);bar.addView(progress);
            pause=button("暂停");pause.setOnClickListener(v->{
                paused=!paused;pause.setText(paused?"继续":"暂停");
                if(!paused)turns.resume();
                show(paused?"已暂停":"继续识别");
            });
            button("停止").setOnClickListener(v->stop(entered?"已停止，请返回月记":
                "未读取到账单明细。请点「如何导出账单？」后导入账单文件"));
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
    boolean active(){return session!=null;}
    void stop(String reason){
        handler.removeCallbacks(this);
        if(session!=null){session.status=reason;session.scanning=false;}
        if(bar!=null)try{wm.removeViewImmediate(bar);}catch(RuntimeException ignored){}
        bar=null;session=null;progress=null;pause=null;previous=Collections.emptyList();
    }

    void unavailable(String message,boolean recognized){
        if(entered && ++missed>=2){
            stop(message+"，已停止。缺少明细请导入账单文件");return;
        }
        unreadable=recognized?unreadable+1:0;
        if(unreadable>=5){
            stop(message+"。请点「如何导出账单？」后导入账单文件");return;
        }
        show(message+(recognized?" · 可导入文件":""));
    }
    @Override public void run(){
        if(session==null)return;
        if(session.canceled||SystemClock.elapsedRealtime()>=deadline||locked()){
            stop("已停止或超时，请核对已读取的范围。缺少明细可导入账单文件");return;
        }
        if(!paused)try{
            AccessibilityNodeInfo root=service.getRootInActiveWindow();
            if(root==null)unavailable("系统未提供页面内容",false);
            else try{
                if(pkg.equals(String.valueOf(root.getPackageName())))read(root);
                else if(entered)stop("已离开应用，扫描停止");
                else {unreadable=0;show("请打开账单");}
            }finally{root.recycle();}
        }catch(RuntimeException e){stop("读取中断，请使用文件补录");}
        if(session!=null)handler.postDelayed(this,1100);
    }
    private boolean locked(){
        return service.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    static final class Target {
        final AccessibilityNodeInfo node;
        final int rank;
        Target(AccessibilityNodeInfo n,int score){node=AccessibilityNodeInfo.obtain(n);rank=score;}
    }
    private static final int FORWARD=AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
    private static final int DOWN=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId();
    private static final int PAGE=Build.VERSION.SDK_INT>=29?
        AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_DOWN.getId():0;
    static boolean supports(AccessibilityNodeInfo node,int action){
        for(AccessibilityNodeInfo.AccessibilityAction a:node.getActionList())
            if(a.getId()==action)return true;
        return false;
    }
    // Inspect the selected window for title and toolbar cues before assembling any rows.
    static final class Page {
        final BillLayout layout=new BillLayout();
        final List<Target> targets=new ArrayList<>();
        final Rect bounds=new Rect();
        final String pkg;
        final int window;
        int left;
        boolean truncated;
        Page(AccessibilityNodeInfo root,String pkg){
            this.pkg=pkg;window=root.getWindowId();root.getBoundsInScreen(bounds);
        }
        static String label(CharSequence c){
            return c==null||c.length()>420?"":c.toString().trim();
        }
        void visit(AccessibilityNodeInfo n,int depth,boolean collect){
            if(layout.deny||truncated)return;
            if(depth>40||--left<0){truncated=true;return;}
            if(n.getWindowId()!=window || n.getPackageName()!=null&&!pkg.contentEquals(n.getPackageName()))return;
            if(n.isPassword() || n.isEditable()&&n.isFocused()){layout.deny=true;return;}
            if(n.isEditable())return;
            String text="",desc="";
            Rect box=new Rect();
            boolean visible=n.isVisibleToUser();
            if(visible){
                n.getBoundsInScreen(box);
                visible=box.intersect(bounds);
            }
            if(visible){
                text=label(n.getText());desc=label(n.getContentDescription());
                if(!collect){
                    if(!text.isEmpty())layout.inspect(text);
                    if(!desc.isEmpty()&&!desc.equals(text))layout.inspect(desc);
                    String cls=String.valueOf(n.getClassName());
                    boolean web=cls.endsWith("WebView");
                    layout.web|=web;
                    boolean action=supports(n,FORWARD)||supports(n,DOWN)||PAGE!=0&&supports(n,PAGE);
                    if((action||n.isScrollable()||web||cls.endsWith("RecyclerView")||cls.endsWith("ListView"))
                            &&box.height()>=bounds.height()/5 && box.width()>=bounds.width()/2){
                        targets.add(new Target(n,(action?100000:0)+(n.isScrollable()?50000:0)+box.height()+depth));
                    }
                }else{
                    String full=desc.length()>text.length()?desc:text;
                    if(!full.isEmpty() && BillPage.complete(BillPage.normal(full)) && box.height()<bounds.height()/3){
                        layout.visible.add(new BillLayout.Label(full,box.left,box.top,box.bottom));
                        return;
                    }
                }
            }
            int start=layout.visible.size();
            for(int i=0;i<n.getChildCount()&&!layout.deny&&!truncated;i++){
                AccessibilityNodeInfo child=n.getChild(i);
                if(child!=null)try{visit(child,depth+1,collect);}finally{child.recycle();}
            }
            if(collect&&visible&&!truncated){
                List<BillLayout.Label> fields=layout.visible.subList(start,layout.visible.size());
                if(fields.isEmpty()){
                    String s=text.isEmpty()?desc:text;
                    if(!s.isEmpty())fields.add(new BillLayout.Label(s,box.left,box.top,box.bottom));
                }else if(fields.size()>=2&&fields.size()<=10&&box.height()<bounds.height()/4){
                    StringJoiner joined=new StringJoiner(" ");
                    for(BillLayout.Label part:fields)joined.add(part.text);
                    String s=joined.toString();
                    if(s.length()<=400&&BillPage.complete(s)&&!BillPage.MONTH.matcher(s).lookingAt()){
                        fields.clear();fields.add(new BillLayout.Label(s,box.left,box.top,box.bottom));
                    }
                }
            }
        }
        boolean advance(int attempt){
            targets.sort((a,b)->Integer.compare(b.rank,a.rank));
            int index=0;
            for(Target t:targets){
                AccessibilityNodeInfo node=t.node;
                if(!node.refresh()||!node.isVisibleToUser()||node.getWindowId()!=window||
                        !pkg.equals(String.valueOf(node.getPackageName())))continue;
                for(int action:new int[]{FORWARD,DOWN,PAGE}){
                    if(action==0 || action!=FORWARD&&!supports(node,action))continue;
                    if(index++<attempt)continue;
                    if(node.performAction(action)) { next=index;return true; }
                }
            }
            return false;
        }
        int next;
        void recycle(){for(Target t:targets)t.node.recycle();}
    }
    // This fallback is separately opted in for each WeChat scan. Use only the
    // interior of an identified, readable list in a full-screen foreground window.
    private boolean swipe(Page page,AccessibilityNodeInfo root){
        if(!swipeAllowed||!src.equals("wx")||turns.swiped||!page.layout.swipeSafe()||locked()||paused
                ||session.canceled||!root.refresh()||root.getWindowId()!=page.window||!root.isVisibleToUser()
                ||!pkg.equals(String.valueOf(root.getPackageName())))return false;
        android.util.DisplayMetrics dm=service.getResources().getDisplayMetrics();
        Rect box=page.bounds;
        if(box.width()<dm.widthPixels*.9f||box.height()<dm.heightPixels*.85f||box.top<0||box.left!=0)return false;
        AccessibilityNodeInfo current=service.getRootInActiveWindow();
        if(current==null)return false;
        try{
            if(current.getWindowId()!=page.window||!pkg.equals(String.valueOf(current.getPackageName())))return false;
            Page check=new Page(current,pkg);
            try{
                check.left=900;check.visit(current,0,false);
                if(check.truncated||!check.layout.swipeSafe()||!check.bounds.equals(box))return false;
            }finally{check.recycle();}
        }finally{current.recycle();}
        float x=box.left+box.width()*.64f;
        android.graphics.Path path=new android.graphics.Path();
        path.moveTo(x,box.top+box.height()*.76f);
        path.lineTo(x,box.top+box.height()*.32f);
        GestureDescription gesture=new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path,0,460)).build();
        return service.dispatchGesture(gesture,null,null);
    }
    private void read(AccessibilityNodeInfo root){
        Page page=new Page(root,pkg);
        try{
            page.left=900;page.visit(root,0,false);
            BillLayout layout=page.layout;
            if(layout.deny){if(entered)stop("已离开账单，扫描停止");else show("请打开账单列表");return;}
            if(!layout.recognized(src)){
                unavailable(layout.title?"未读取到账单明细":"未找到账单页 · 可导入文件",layout.title);
                return;
            }
            if(page.truncated){unavailable("页面层级过多",true);return;}
            page.left=900;page.visit(root,0,true);
            if(page.truncated||layout.deny){unavailable("页面内容不完整",true);return;}
            List<String> items=layout.lines();
            BillPage p=new BillPage(src,items,layout.heading,session.from,session.until);
            if(!p.dated&&!p.end){
                unavailable(p.unreadable>0?"日期或金额未配对":"未读取到账单明细",true);return;
            }
            entered=true;missed=unreadable=0;
            boolean changed=turns.observe(items);
            if(changed){
                int overlap=p.overlap(previous);
                for(int i=overlap;i<p.rows.size();i++){
                    if(session.bills.size()>=Statement.MAX){stop("达到单次上限，请分批检测");return;}
                    session.bills.add(p.rows.get(i));
                }
                previous=p.keys;session.skipped+=p.unreadable;
            }
            if(p.end||p.older){stop(p.end?"已到列表末尾":"已到起始日期");return;}
            if(turns.manual){show("翻页无响应 · 请手动滑动");return;}
            if(!turns.ready()){show("正在核对翻页结果");return;}
            if(!turns.swiped&&turns.attempt<6&&page.advance(turns.attempt)){
                turns.requested(page.next);show("已请求翻页");return;
            }
            if(p.datedCount>=2 && swipe(page,root)){turns.requestedSwipe();show("已请求列表上滑");return;}
            turns.manual=true;show("翻页无响应 · 请手动滑动");
        }finally{page.recycle();}
    }
}
