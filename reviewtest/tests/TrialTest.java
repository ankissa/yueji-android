package io.github.ankissa.yueji.reviewtest;

public final class TrialTest {
    public static void main(String[] args) {
        Trial empty = new Trial(0,0,"");
        assert empty.change(0,true,"") == empty;
        Trial a = empty.start(10);
        assert a.id == 10 && a.count == 0;
        assert a.start(11) == a;
        for (String status : new String[]{"锁屏","权限关闭","超时","稍后","停止"}) {
            a = a.change(10,false,status);
            assert a.count == 0 && a.id == 10 && status.equals(a.message);
        }
        Trial restored = new Trial(a.count,a.id,a.message);
        Trial saved = restored.change(10,true,"已保存");
        assert saved.id == 0 && saved.count == 1;
        assert "¥0.00".equals(restored.total());
        assert "¥18.00".equals(saved.total());
        assert saved.change(10,true,"") == saved;
        Trial b = saved.start(20);
        assert b.id == 20 && b.count == 1;
        assert b.change(10,true,"") == b;
        assert b.change(20,true,"").count == 2;
        assert Trial.blocked(true,true) == null;
        assert Trial.blocked(false,true) != null;
        assert Trial.blocked(false,false).equals(Trial.blocked(false,true));
        assert Trial.blocked(true,false) != null;
        assert Trial.TIMEOUT == 15;
        System.out.println("TRIAL_TEST_OK");
    }
}
