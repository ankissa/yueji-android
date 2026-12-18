package io.github.ankissa.yueji;

import android.app.*;
import android.content.Intent;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.List;
import static io.github.ankissa.yueji.Ui.*;

/** A private, short-lived editor. No transaction data goes into intents or saved state. */
public final class DraftEditor extends Activity {
    private static Draft pending;
    private Draft draft;
    private EditText amount,category,noteField,time;
    private RadioGroup directions,channels;
    private boolean saved;
    private AlertDialog warning;

    static void open(ProbeService service,Draft draft,boolean similar){
        pending=draft;
        try{
            service.startActivity(new Intent(service,DraftEditor.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                .putExtra("token",draft.id).putExtra("similar",similar));
            new Handler(Looper.getMainLooper()).postDelayed(()->{
                if(pending==draft){
                    pending=null;
                    ProbeService.toast(service,"未能打开编辑窗口，请检查后台弹窗限制");
                }
            },4000);
        }catch(RuntimeException e){
            pending=null;
            ProbeService.toast(service,"未能打开编辑窗口，请检查后台弹窗限制");
        }
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(pending==null || !pending.id.equals(getIntent().getStringExtra("token")) || ProbeService.locked(this)){
            finish();return;
        }
        draft=pending;pending=null;
        LinearLayout box=page(this);
        box.setFilterTouchesWhenObscured(true);
        box.setFocusableInTouchMode(true);box.requestFocus();
        text(box,"编辑这笔",22,INK,true,0);
        note(box,"确认后只存入本机测试账本");
        amount=field(box,"金额（元）",Draft.money(draft.cents),0,
            InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setTextSize(26);
        directions=options(box,"收支方向",new String[]{Draft.OUT,Draft.IN},draft.direction);
        channels=options(box,"支付渠道",Draft.CHANNELS,draft.channel);
        time=field(box,draft.approximate?"时间 · 默认当前时间，点按修改":"交易时间 · 点按修改",
            draft.when,19,InputType.TYPE_CLASS_DATETIME);
        time.setFocusable(false);
        time.setClickable(true);
        time.setOnClickListener(v->pickTime());
        category=field(box,"分类",draft.category,16,InputType.TYPE_CLASS_TEXT);
        noteField=field(box,"备注",draft.note,80,InputType.TYPE_CLASS_TEXT);
        noteField.setHint("可选");
        button(box,"确认记入测试账本",true,this::submit);
        button(box,"取消",false,this::finish);
        getWindow().setLayout(Math.min(dp(this,388),getResources().getDisplayMetrics().widthPixels-dp(this,20)),
            WindowManager.LayoutParams.WRAP_CONTENT);
        if(getIntent().getBooleanExtra("similar",false))confirmSimilar();
    }

    private EditText field(LinearLayout box,String label,String value,int max,int type){
        note(box,label);
        EditText e=new EditText(this);
        e.setInputType(type);e.setSingleLine(true);
        e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setTextColor(INK);e.setHintTextColor(MUTED);e.setTextSize(16);
        // Reject excess precision instead of silently truncating a pasted amount.
        if(max>0)
            e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setText(value);e.setSelectAllOnFocus(true);
        e.setMinimumHeight(dp(this,46));
        append(box,e,0);
        return e;
    }
    private void pickTime(){
        DateTimeFormatter format=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT);
        LocalDateTime old=LocalDateTime.parse(value(time),format);
        DatePickerDialog date=new DatePickerDialog(this,(v,y,m,d)->{
            TimePickerDialog clock=new TimePickerDialog(this,(picker,h,min)->{
                LocalDateTime selected=LocalDateTime.of(y,m+1,d,h,min,old.getSecond());
                time.setText(selected.format(format));
            },old.getHour(),old.getMinute(),true);
            clock.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            clock.show();
        },old.getYear(),old.getMonthValue()-1,old.getDayOfMonth());
        date.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        date.show();
    }
    private RadioGroup options(LinearLayout box,String label,String[] choices,String current){
        note(box,label);
        RadioGroup group=new RadioGroup(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        for(String choice:choices){
            RadioButton b=new RadioButton(this);
            b.setId(View.generateViewId());b.setText(choice);b.setTextColor(INK);b.setTextSize(14);
            group.addView(b,new RadioGroup.LayoutParams(0,dp(this,46),1));
            if(choice.equals(current))group.check(b.getId());
        }
        append(box,group,0);
        return group;
    }
    private static String value(EditText e){return e.getText().toString().trim();}
    private static String choice(RadioGroup group){
        RadioButton b=group.findViewById(group.getCheckedRadioButtonId());
        return b==null?"":b.getText().toString();
    }
    private void submit(){
        long cents=Draft.parseMoney(value(amount));
        if(cents==0){amount.setError("请输入正数，最多两位小数");amount.requestFocus();return;}
        if(choice(directions).isEmpty()){ProbeService.toast(this,"请先选择收入或支出");return;}
        if(!Draft.validTime(value(time))){time.setError("请填写有效日期和时间，如 2026-01-01 12:00:00");time.requestFocus();return;}
        if(value(category).isEmpty()){category.setError("请填写分类");category.requestFocus();return;}
        draft.direction=choice(directions);draft.channel=choice(channels);
        draft.cents=cents;draft.category=value(category);draft.note=value(noteField);
        if(!draft.when.equals(value(time)))draft.approximate=false;
        draft.when=value(time);
        save(false);
    }
    private void confirmSimilar(){
        if(draft.hasTransferTime()){
            try(TestLedger db=new TestLedger(this)){
                List<TestLedger.Candidate> options=db.candidates(draft);
                if(!options.isEmpty()){confirmTime(options);return;}
            }catch(android.database.SQLException e){
                ProbeService.toast(this,"暂时无法核对原记录，请稍后重试");return;
            }
        }
        warning=new AlertDialog.Builder(this).setTitle("可能已经记过")
            .setMessage("测试账本有时间相近或相同的同类记录，渠道、收支和金额相同。请核对聊天和详情是否属于同一笔。")
            .setNegativeButton("不再记", (d,i)->finish())
            .setNeutralButton("返回编辑",null)
            .setPositiveButton("仍记一笔",(d,i)->save(true)).create();
        warning.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        warning.show();
    }
    private void confirmTime(List<TestLedger.Candidate> options){
        ScrollView scroll=new ScrollView(this);
        scroll.setFilterTouchesWhenObscured(true);
        LinearLayout box=column(this,18);
        scroll.addView(box);
        heading(box,"微信转账  ·  "+draft.direction+"  ¥"+Draft.money(draft.cents));
        String label=Draft.IN.equals(draft.direction)?"收款时间":"转账时间";
        text(box,label+"    "+draft.when,16,GREEN,true,8);
        note(box,"若是同一笔，只更新原记录时间。保留原分类和备注，不新增账目。");
        boolean multiple=options.size()>1;
        text(box,multiple?"请选择要更新的原记录":"请核对原记录",15,INK,true,14);
        RadioGroup group=new RadioGroup(this);
        append(box,group,4);
        for(TestLedger.Candidate row:options){
            RadioButton item=new RadioButton(this);
            item.setId(View.generateViewId());
            item.setTag(row);
            item.setText((row.legacy?"旧版记录 · 来源不明":"聊天记录")+"  ·  "+row.category+
                "\n原时间  "+row.when+(row.note.isEmpty()?"":"\n备注  "+row.note));
            item.setTextColor(INK);item.setTextSize(15);
            item.setPadding(dp(this,6),dp(this,9),0,dp(this,9));
            group.addView(item,new RadioGroup.LayoutParams(-1,-2));
            if(!multiple)group.check(item.getId());
        }
        warning=new AlertDialog.Builder(this).setTitle("更新原记录时间？").setView(scroll)
            .setNegativeButton("取消",(dialog,i)->finish())
            .setNeutralButton("仍记一笔",(dialog,i)->save(true))
            .setPositiveButton("更新原时间",(dialog,i)->{
                View selected=group.findViewById(group.getCheckedRadioButtonId());
                if(selected!=null)updateTime((TestLedger.Candidate)selected.getTag());
            }).create();
        warning.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        warning.show();
        Button update=warning.getButton(AlertDialog.BUTTON_POSITIVE);
        update.setEnabled(!multiple);
        group.setOnCheckedChangeListener((g,id)->update.setEnabled(id!=View.NO_ID));
    }
    private void updateTime(TestLedger.Candidate chosen){
        if(saved || isFinishing() || ProbeService.locked(this))return;
        try(TestLedger db=new TestLedger(this)){
            saved=db.updateTime(draft,chosen);
            ProbeService.toast(this,saved?"已更新原记录时间，未新增账目":"匹配已失效，未修改。请重新识别");
            finish();
        }catch(android.database.SQLException e){
            ProbeService.toast(this,"未能更新时间，请重试");
        }
    }
    private void save(boolean allowSimilar){
        if(saved || isFinishing() || ProbeService.locked(this))return;
        try(TestLedger db=new TestLedger(this)){
            TestLedger.Result result=db.save(draft,allowSimilar);
            if(result==TestLedger.Result.SIMILAR){confirmSimilar();return;}
            saved=true;
            ProbeService.toast(this,result==TestLedger.Result.SAVED?"已记入测试账本":"本次已保存");
            finish();
        }catch(RuntimeException e){ProbeService.toast(this,"未能保存，请重试");}
    }
    @Override protected void onStop(){
        super.onStop();
        if(!isFinishing())finish();
    }
    @Override protected void onDestroy(){
        if(warning!=null)warning.dismiss();
        super.onDestroy();
    }
}
