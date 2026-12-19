package io.github.ankissa.yueji.reviewtest;

/** One pending sample at most. An old window cannot confirm a newer sample. */
final class Trial {
    static final int TIMEOUT = 15;
    static final int YUAN = 18;
    static final String AMOUNT = "¥" + YUAN + ".00";
    final int count;
    final long id;
    final String message;

    Trial(int count, long id, String message) {
        this.count = count;
        this.id = id;
        this.message = message;
    }

    Trial start(long now) {
        if (id != 0) return this;
        return new Trial(count, now, "已准备模拟账单");
    }

    String total() {
        return "¥" + (long)count * YUAN + ".00";
    }

    Trial change(long target, boolean confirm, String status) {
        if (target == 0 || target != id) return this;
        return new Trial(confirm ? count + 1 : count, confirm ? 0 : id, status);
    }

    static String blocked(boolean unlocked, boolean allowed) {
        if (!unlocked) return "屏幕已锁定或熄灭，未显示账单";
        if (!allowed) return "未获悬浮窗权限，已保留待确认";
        return null;
    }
}
