package io.github.ankissa.yueji;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.*;
import android.widget.*;

final class Ui {
    static final int INK=0xff173d34, GREEN=0xff106957, MUTED=0xff526d66, WARN=0xff924410;
    static final int MINT=0xffdef3e9, PAPER=0xfff3f6f2, WHITE=0xffffffff;
    static int dp(Context c,int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable rounded(Context c,int color,int radius){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(dp(c,radius));
        return bg;
    }
    static LinearLayout column(Context c,int pad){
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int d=dp(c,pad);
        l.setPadding(d,d,d,d);
        return l;
    }
    static LinearLayout page(Activity a){
        ScrollView scroll=new ScrollView(a);
        scroll.setBackgroundColor(PAPER);
        if(Build.VERSION.SDK_INT>=35)scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets p=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(p.left,p.top,p.right,p.bottom);
            return insets;
        });
        LinearLayout l=column(a,18);
        scroll.addView(l);
        a.setContentView(scroll);
        return l;
    }
    static void append(LinearLayout parent,View v,int gap) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=dp(parent.getContext(),gap);
        parent.addView(v,p);
    }
    static LinearLayout card(LinearLayout parent){
        LinearLayout box=column(parent.getContext(),18);
        box.setBackground(rounded(parent.getContext(),WHITE,20));
        append(parent,box,14);
        return box;
    }
    static TextView text(LinearLayout parent,String s,int size,int color,boolean bold,int gap){
        TextView v=new TextView(parent.getContext());
        v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setLineSpacing(dp(parent.getContext(),3),1);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
        append(parent,v,gap);
        return v;
    }
    static TextView note(LinearLayout parent,String s){return text(parent,s,14,MUTED,false,7);}
    static void heading(LinearLayout parent,String s){text(parent,s,18,INK,true,0);}
    static Button button(LinearLayout parent,String title,boolean solid,Runnable run){
        Context c=parent.getContext();
        Button b=new Button(c);
        GradientDrawable bg=rounded(c,solid?GREEN:MINT,14);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x26000000),bg,null));
        b.setText(title);b.setTextSize(16);b.setAllCaps(false);
        b.setTextColor(solid?WHITE:GREEN);
        b.setMinimumHeight(dp(c,50));b.setPadding(dp(c,8),dp(c,9),dp(c,8),dp(c,9));
        b.setOnClickListener(v->run.run());
        append(parent,b,13);
        return b;
    }
}
