package io.github.ankissa.yueji.reviewtest;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** All operations are serialized on the app main thread. Persist before showing a window. */
final class Store {
    private final SharedPreferences prefs;

    Store(Context c) {
        prefs = c.getSharedPreferences("review-trial", Context.MODE_PRIVATE);
    }

    Trial read() {
        return new Trial(prefs.getInt("count", 0), prefs.getLong("id", 0),
                prefs.getString("message", "还没有测试记录"));
    }

    static String time(long millis) {
        return DateTimeFormatter.ofPattern("HH:mm:ss").format(
                Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    private void save(Trial t, long confirmedId) {
        SharedPreferences.Editor e = prefs.edit().putInt("count", t.count).putLong("id", t.id)
                .putString("message", time(System.currentTimeMillis()) + "  " + t.message);
        // Each row is the same fixed sample, identified by its creation timestamp.
        if (confirmedId != 0) e.putLong("payment." + t.count, confirmedId);
        e.apply();
    }

    Trial prepare() {
        Trial next = read().start(System.currentTimeMillis());
        save(next,0);
        return next;
    }

    String entry(int number) {
        long id = prefs.getLong("payment." + number,0);
        return "第 " + number + " 笔  ·  " + time(id) + "  ·  校园食堂  " + Trial.AMOUNT;
    }

    boolean update(long target, boolean confirm, String status) {
        Trial old = read();
        Trial next = old.change(target, confirm, status);
        if (next == old) return false;
        save(next,confirm ? target : 0);
        return true;
    }

    void confirm(Context c, long target) {
        if (update(target, true, "已确认，记入测试账本"))
            Toast.makeText(c, "已记入测试账本", Toast.LENGTH_SHORT).show();
    }
}
