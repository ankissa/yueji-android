package io.github.ankissa.yueji;

import android.app.*;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.LinearLayout;
import java.util.List;
import static io.github.ankissa.yueji.Ui.*;

public final class TestBook extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        render();
    }
    private void render(){
        LinearLayout page=page(this);
        text(page,"测试账本",25,INK,true,0);
        note(page,"按保存顺序显示最近 100 笔，仅在本机保存。删除手选分类的记录会撤销对应记忆。");
        button(page,"返回",false,this::finish);
        try(TestLedger db=new TestLedger(this)){
            List<TestLedger.Row> rows=db.recent();
            if(rows.isEmpty()){note(page,"还没有记录。在识别浮窗中确认后，这里就会显示账目。");return;}
            button(page,"清空测试账本",false,()->remove(null));
            for(TestLedger.Row row:rows){
                LinearLayout box=card(page);
                heading(box,row.title);note(box,row.description);
                button(box,"删除这笔",false,()->remove(row.id));
            }
        }catch(RuntimeException e){note(page,"无法读取测试账本，请稍后重试。");}
    }
    private void remove(String id){
        new AlertDialog.Builder(this).setTitle(id==null?"清空全部测试记录？":"删除这笔测试记录？")
            .setMessage("只影响测试账本及对应的分类记忆，删除后无法恢复。")
            .setNegativeButton("取消",null)
            .setPositiveButton("确认删除",(d,i)->{
                try(TestLedger db=new TestLedger(this)){db.delete(id);}
                catch(RuntimeException e){ProbeService.toast(this,"删除失败，请重试");return;}
                render();
            }).show();
    }
}
