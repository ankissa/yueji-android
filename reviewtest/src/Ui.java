package io.github.ankissa.yueji.reviewtest;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.*;

final class Ui {
    static final int INK=0xff173d34, GREEN=0xff106957, DIM=0xff526d66, WARN=0xff884310;
    static final int BG=0xfff3f6f2, MINT=0xffdef3e9, WHITE=0xffffffff;

    static int dp(Context c, int n) {
        return Math.round(c.getResources().getDisplayMetrics().density * n);
    }

    static GradientDrawable shape(Context c, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(c, radius));
        d.setColor(color);
        return d;
    }

    static LinearLayout column(Context c, int padding) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, padding);
        l.setPadding(p,p,p,p);
        return l;
    }

    static void add(LinearLayout parent, View view, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin = dp(view.getContext(), gap);
        parent.addView(view, lp);
    }

    static LinearLayout card(LinearLayout parent, int gap) {
        LinearLayout box = column(parent.getContext(), 18);
        box.setBackground(shape(parent.getContext(), WHITE, 20));
        add(parent, box, gap);
        return box;
    }

    static TextView label(LinearLayout parent, String s, int size, int color, boolean bold, int gap) {
        TextView v = new TextView(parent.getContext());
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setText(s);
        v.setLineSpacing(dp(v.getContext(), 2), 1);
        add(parent,v,gap);
        return v;
    }

    static TextView hint(LinearLayout parent, String s) {
        return label(parent,s,14,DIM,false,6);
    }

    static Button button(LinearLayout parent, String title, boolean primary, Runnable action) {
        Context c = parent.getContext();
        Button b = new Button(c);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26000000),
                shape(c, primary ? GREEN : MINT, 14), null));
        b.setMinHeight(dp(c,50));
        b.setMinimumHeight(dp(c,50));
        b.setPadding(dp(c,10),dp(c,8),dp(c,10),dp(c,8));
        b.setTextSize(16);
        b.setTextColor(primary ? WHITE : GREEN);
        b.setText(title);
        b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v -> action.run());
        add(parent,b,12);
        return b;
    }

    static void sample(LinearLayout parent, long id) {
        label(parent, "校园食堂",19,INK,true,12);
        label(parent, Trial.AMOUNT,34,GREEN,true,1);
        hint(parent, "模拟支付  ·  支出  ·  " + Store.time(id));
    }
}
