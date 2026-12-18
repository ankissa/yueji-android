package io.github.ankissa.yueji;

import android.app.*;
import android.content.Context;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static io.github.ankissa.yueji.Ui.*;

/** Edit inside the existing panel. Do not launch an Activity over the wallet. */
final class DraftEditor {
    private final Context context;
    private final Draft draft;
    private EditText amount,category,noteField,time;
    private RadioGroup directions,channels;
    private Dialog picker;

    DraftEditor(Context context,Draft draft){
        this.context=context;
        this.draft=draft;
    }
    void render(LinearLayout box,Runnable save,Runnable cancel){
        box.setFocusableInTouchMode(true);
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
        directions.setOnCheckedChangeListener((g,id)->refreshCategory());
        channels.setOnCheckedChangeListener((g,id)->refreshCategory());
        noteField=field(box,"备注",draft.note,80,InputType.TYPE_CLASS_TEXT);
        noteField.setHint("可选");
        button(box,"确认记入测试账本",true,()->submit(save));
        button(box,"取消",false,cancel);
    }
    private void refreshCategory(){
        if(!value(category).equals(draft.category))draft.choose(value(category));
        draft.direction=choice(directions);
        draft.channel=choice(channels);
        if(draft.picked)return;
        try(TestLedger db=new TestLedger(context)){
            db.suggest(draft,null);
        }catch(RuntimeException unavailable){
            draft.recommend(null);
        }
        category.setText(draft.category);
    }
    void dismiss(){
        if(picker!=null)picker.dismiss();
    }
    private void showPicker(Dialog dialog){
        Window w=dialog.getWindow();
        w.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY);
        w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        try{
            dialog.show();
            picker=dialog;
        }catch(RuntimeException e){ProbeService.toast(context,"未能显示时间选择器，原时间已保留");}
    }

    private EditText field(LinearLayout box,String label,String value,int max,int type){
        note(box,label);
        EditText e=new EditText(context);
        e.setInputType(type);e.setSingleLine(true);
        e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setTextColor(INK);e.setHintTextColor(MUTED);e.setTextSize(16);
        // Reject excess precision instead of silently truncating a pasted amount.
        if(max>0)
            e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setText(value);e.setSelectAllOnFocus(true);
        e.setMinimumHeight(dp(context,46));
        append(box,e,0);
        return e;
    }
    private void pickTime(){
        DateTimeFormatter format=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT);
        LocalDateTime old=LocalDateTime.parse(value(time),format);
        DatePickerDialog date=new DatePickerDialog(context,(v,y,m,d)->{
            TimePickerDialog clock=new TimePickerDialog(context,(picker,h,min)->{
                LocalDateTime selected=LocalDateTime.of(y,m+1,d,h,min,old.getSecond());
                time.setText(selected.format(format));
            },old.getHour(),old.getMinute(),true);
            showPicker(clock);
        },old.getYear(),old.getMonthValue()-1,old.getDayOfMonth());
        showPicker(date);
    }
    static RadioGroup options(LinearLayout box,String label,String[] choices,String current){
        Context context=box.getContext();
        note(box,label);
        RadioGroup group=new RadioGroup(context);
        group.setOrientation(LinearLayout.HORIZONTAL);
        for(String choice:choices){
            RadioButton b=new RadioButton(context);
            b.setId(View.generateViewId());b.setText(choice);b.setTextColor(INK);b.setTextSize(14);
            group.addView(b,new RadioGroup.LayoutParams(0,dp(context,46),1));
            if(choice.equals(current))group.check(b.getId());
        }
        append(box,group,0);
        return group;
    }
    private static String value(EditText e){return e.getText().toString().trim();}
    static String choice(RadioGroup group){
        RadioButton b=group.findViewById(group.getCheckedRadioButtonId());
        return b==null?"":b.getText().toString();
    }
    private void submit(Runnable save){
        long cents=Draft.parseMoney(value(amount));
        if(cents==0){amount.setError("请输入正数，最多两位小数");amount.requestFocus();return;}
        if(choice(directions).isEmpty()){ProbeService.toast(context,"请先选择收入或支出");return;}
        if(!Draft.validTime(value(time))){time.setError("请填写有效日期和时间，如 2026-01-01 12:00:00");time.requestFocus();return;}
        if(value(category).isEmpty()){category.setError("请填写分类");category.requestFocus();return;}
        draft.direction=choice(directions);draft.channel=choice(channels);
        draft.cents=cents;draft.note=value(noteField);
        if(!value(category).equals(draft.category))draft.choose(value(category));
        if(!draft.when.equals(value(time)))draft.approximate=false;
        draft.when=value(time);
        save.run();
    }
}
