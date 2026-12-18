package io.github.ankissa.yueji;

import android.content.Context;
import android.graphics.PixelFormat;
import android.view.*;
import android.widget.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Collections;
import static io.github.ankissa.yueji.Ui.*;

/** Keep all decisions in the same secure accessibility window. No Activity handoff. */
final class ResultPanel {
    private final ProbeService service;
    private final Runnable close;
    private final WindowManager wm;
    private final WindowManager.LayoutParams layout;
    private final ScrollView scroll;
    private final LinearLayout box;
    private final Context c;
    private final Draft draft;
    private final String source;
    private boolean closed;
    private DraftEditor editor;

    ResultPanel(ProbeService service,ProbeResult result,String via,long ms,Runnable close){
        this.service=service;
        this.close=close;
        c=new ContextThemeWrapper(service,android.R.style.Theme_Material_Light_NoActionBar);
        wm=service.getSystemService(WindowManager.class);
        scroll=new ScrollView(c);
        scroll.setBackground(rounded(c,WHITE,22));
        scroll.setOnKeyListener((v,key,event)->{
            if(key!=KeyEvent.KEYCODE_BACK)return false;
            if(event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled())close.run();
            return true;
        });
        scroll.setFilterTouchesWhenObscured(true);
        box=column(c,20);
        scroll.addView(box);
        int width=Math.min(dp(c,368),c.getResources().getDisplayMetrics().widthPixels-dp(c,32));
        layout=new WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT);
        layout.gravity=Gravity.CENTER;
        layout.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            |WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN;
        source=result.channel+(result.cents>0 && !result.channel.contains("OCR")?" · 文字识别":"");
        if(result.cents<=0 || result.kind==ProbeResult.Kind.PENDING){
            draft=null;
            header(result.status,via,ms);
            if(result.cents>0)text(box,result.amount(),32,GREEN,true,4);
            note(box,result.cents>0?"对方还没收款，请等交易完成再记账。":result.detail);
            button(box,"关闭",true,close);
        }else{
            draft=new Draft(result,LocalDateTime.now());
            if(!offerTime())preview(result,via,ms);
        }
        wm.addView(scroll,layout);
    }

    private void header(String title,String via,long ms){
        text(box,"月记  /  测试账本     "+via+" · "+ms+" ms",13,GREEN,true,0);
        note(box,source);
        text(box,title,19,draft==null?WARN:INK,true,10);
    }
    private void preview(ProbeResult result,String via,long ms){
        header(result.status,via,ms);
        text(box,result.amount(),32,GREEN,true,4);
        if(!draft.note.isEmpty())text(box,draft.note,16,INK,true,4);
        note(box,(draft.direction.isEmpty()?"":draft.direction+"  ·  ")+draft.when);
        if(draft.chatEstimate()){
            service.panelStatus("聊天待确认");
            text(box,"暂用当前时间。保存后 10 分钟内再识别详情，可更新原时间。",14,WARN,false,3);
            note(box,"取当前可见的右侧卡片，请核对是否为目标交易。");
        }else if(draft.approximate){
            service.panelStatus("无完整时间");
            text(box,"未读到完整时间，已填当前时间。补记请修改。",14,WARN,false,3);
        }else if(draft.hasTransferTime()){
            service.panelStatus("无可更新时间");
            note(box,"没有找到 10 分钟内可更新时间的同额聊天记录。请先核对测试账本。");
        }
        RadioGroup choices=null;
        if(draft.direction.isEmpty()){
            choices=DraftEditor.options(box,"请选择收支方向",new String[]{Draft.OUT,Draft.IN},"");
        }
        LinearLayout categories=column(c,0);
        append(box,categories,6);
        categories(categories);
        Button confirm=button(box,"确认记入测试账本",true,()->save(false));
        if(choices!=null){
            confirm.setEnabled(false);
            confirm.setAlpha(.45f);
            choices.setOnCheckedChangeListener((group,id)->{
                draft.direction=DraftEditor.choice(group);
                categories(categories);
                confirm.setEnabled(draft.valid());
                confirm.setAlpha(draft.valid()?1f:.45f);
                service.extendPreview();
            });
        }
        LinearLayout actions=new LinearLayout(c);
        append(box,actions,8);
        Button edit=button(actions,"编辑这笔",false,this::edit);
        Button cancel=button(actions,"取消",false,close);
        edit.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-2,1);
        right.leftMargin=dp(c,8);
        cancel.setLayoutParams(right);
    }

    private void categories(LinearLayout parent){
        parent.removeAllViews();
        LinkedHashSet<String> frequent=new LinkedHashSet<>();
        try(TestLedger db=new TestLedger(c)){
            db.suggest(draft,frequent);
        }catch(RuntimeException unavailable){
            draft.recommend(null);
        }
        LinkedHashSet<String> options=new LinkedHashSet<>();
        options.add(draft.category);
        options.addAll(frequent);
        if(!"消费".equals(draft.group))options.add(draft.group);
        if(Draft.IN.equals(draft.direction))Collections.addAll(options,"工资","兼职","报销","其他");
        else if("消费".equals(draft.group))Collections.addAll(options,"餐饮","交通","购物","住房","学习","娱乐","医疗","其他");
        else Collections.addAll(options,"人情","礼物","其他");

        TextView label=text(parent,"",14,MUTED,false,2);
        HorizontalScrollView strip=new HorizontalScrollView(c);
        append(parent,strip,4);
        LinearLayout row=new LinearLayout(c);
        strip.addView(row);
        for(String name:options){
            Button b=button(row,name,false,()->{
                draft.choose(name);
                highlight(row,label);
                service.extendPreview();
            });
            b.setMinimumWidth(dp(c,64));b.setMinWidth(dp(c,64));
            b.setMinimumHeight(dp(c,48));b.setMinHeight(dp(c,48));
            b.setTextSize(15);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);
            p.rightMargin=dp(c,6);
            b.setLayoutParams(p);
        }
        highlight(row,label);
    }
    private void highlight(LinearLayout row,TextView label){
        label.setText((draft.picked?"已选择":draft.reason)+"  ·  "+draft.category);
        for(int i=0;i<row.getChildCount();i++){
            Button b=(Button)row.getChildAt(i);
            boolean selected=draft.category.contentEquals(b.getText());
            b.setSelected(selected);
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(selected?GREEN:MINT));
            b.setTextColor(selected?WHITE:GREEN);
        }
    }

    private boolean active(){
        if(closed)return false;
        if(!service.previewActive()){
            close.run();
            ProbeService.toast(c,"原页面已切换，本次未保存");
            return false;
        }
        return true;
    }
    private void reset(){
        box.removeAllViews();
        scroll.scrollTo(0,0);
    }
    boolean editing(){return editor!=null;}
    private void edit(){
        if(!active())return;
        DraftEditor form=new DraftEditor(c,draft);
        LinearLayout fields=column(c,0);
        form.render(fields,()->save(false),close);
        try{
            service.trackEditor(true);
            layout.flags&=~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            wm.updateViewLayout(scroll,layout);
        }catch(RuntimeException e){
            layout.flags|=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            service.trackEditor(false);
            service.panelStatus("编辑不可用");
            ProbeService.toast(c,"无法打开编辑表单，仍可在此核对或取消");
            return;
        }
        editor=form;
        service.panelStatus("编辑中");
        reset();
        append(box,fields,0);
        service.extendPreview();
    }
    private void save(boolean allowSimilar){
        if(!active())return;
        if(!draft.valid()){ProbeService.toast(c,"请检查金额、收支、时间和分类");return;}
        TestLedger.Result state;
        TestLedger.Match match;
        try(TestLedger db=new TestLedger(c)){
            state=db.save(draft,allowSimilar);
            match=db.match;
        }catch(RuntimeException e){
            service.panelStatus("保存失败");
            ProbeService.toast(c,"未能保存，请重试");return;
        }
        if(state==TestLedger.Result.SIMILAR){
            // Keep the focused window and its original-app guard during review.
            // Dropping focus here can leave the overlay as the active root.
            if(editor!=null){
                editor.dismiss();
                c.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(scroll.getWindowToken(),0);
            }
            service.extendPreview();
            if(!offerTime())duplicate(match);
            return;
        }
        close.run();
        service.panelStatus("已保存");
        ProbeService.toast(c,state==TestLedger.Result.SAVED?"已记入测试账本":"本次已保存");
    }
    private void duplicate(TestLedger.Match prior){
        reset();
        service.panelStatus("重复待核对");
        heading(box,"可能已经记过");
        text(box,draft.channel+" · "+draft.direction+"  ¥"+Draft.money(draft.cents),20,GREEN,true,8);
        note(box,draft.approximate || prior.approximate?
            "10 分钟内保存过同额记录，有时间待核对。":"已有同额记录，交易时间相同。");
        comparison("这次识别",draft.when,draft.approximate,draft.category,draft.note);
        comparison("账本已有",prior.when,prior.approximate,prior.category,prior.note);
        note(box,"若确实是两笔交易，可选「仍记一笔」。");
        button(box,"不再记",true,close);
        button(box,"返回编辑",false,this::edit);
        button(box,"仍记一笔",false,()->save(true));
    }

    private void comparison(String label,String time,boolean estimate,String category,String note){
        text(box,label+"  ·  "+category,15,INK,true,10);
        text(box,time+(estimate?"（识别时刻）":"")+(note.isEmpty()?"":"\n"+note),14,MUTED,false,2);
    }

    /** Read only. Run as soon as a timestamped detail is recognized, before any insert. */
    private boolean offerTime(){
        if(!draft.hasTransferTime())return false;
        List<TestLedger.Candidate> options;
        try(TestLedger db=new TestLedger(c)){
            options=db.candidates(draft);
        }catch(RuntimeException e){
            reset();
            heading(box,"暂时无法核对原记录");
            note(box,"本次未写入。请关闭后重新识别。");
            button(box,"关闭",true,close);
            return true;
        }
        if(options.isEmpty())return false;
        reset();
        service.panelStatus("时间待核对");
        heading(box,"更新原记录时间？");
        note(box,source);
        text(box,"微信转账  ·  "+draft.direction+"  ¥"+Draft.money(draft.cents),20,INK,true,6);
        String label=Draft.IN.equals(draft.direction)?"收款时间":"转账时间";
        text(box,label+"  "+draft.when,16,GREEN,true,8);
        note(box,"若是同一笔，只更新原时间，保留原分类和备注。");
        boolean multiple=options.size()>1;
        text(box,multiple?"请选择要更新的原记录":"请核对原记录",15,INK,true,12);
        RadioGroup group=new RadioGroup(c);
        append(box,group,4);
        for(TestLedger.Candidate row:options){
            RadioButton item=new RadioButton(c);
            item.setId(View.generateViewId());
            item.setTag(row);
            item.setText((row.legacy?"旧版记录 · 来源不明":"聊天记录")+"  ·  "+row.category+
                "\n原时间  "+row.when+(row.note.isEmpty()?"":"\n备注  "+row.note));
            item.setTextColor(INK);item.setTextSize(15);
            item.setPadding(dp(c,6),dp(c,9),0,dp(c,9));
            group.addView(item,new RadioGroup.LayoutParams(-1,-2));
            if(!multiple)group.check(item.getId());
        }
        Button update=button(box,"更新原时间",true,()->{
            View selected=group.findViewById(group.getCheckedRadioButtonId());
            if(selected!=null)updateTime((TestLedger.Candidate)selected.getTag());
        });
        update.setEnabled(!multiple);
        update.setAlpha(multiple?.45f:1f);
        group.setOnCheckedChangeListener((g,id)->{
            update.setEnabled(id!=View.NO_ID);
            update.setAlpha(update.isEnabled()?1f:.45f);
            service.extendPreview();
        });
        button(box,"取消",false,close);
        button(box,"编辑这笔",false,this::edit);
        button(box,"仍记一笔",false,()->save(true));
        return true;
    }
    private void updateTime(TestLedger.Candidate chosen){
        if(!active())return;
        boolean updated;
        try(TestLedger db=new TestLedger(c)){
            updated=db.updateTime(draft,chosen);
        }catch(RuntimeException e){
            ProbeService.toast(c,"未能更新时间，请重试");return;
        }
        close.run();
        service.panelStatus(updated?"时间已更新":"匹配已失效");
        ProbeService.toast(c,updated?"已更新原记录时间，未新增账目":"匹配已失效，未修改。请重新识别");
    }
    void close(){
        closed=true;
        if(editor!=null)editor.dismiss();
        try{wm.removeViewImmediate(scroll);}catch(IllegalArgumentException ignored){}
    }
}
