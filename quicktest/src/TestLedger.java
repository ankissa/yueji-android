package io.github.ankissa.yueji;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

final class TestLedger extends SQLiteOpenHelper {
    enum Result { SAVED, ALREADY_SAVED, SIMILAR }
    TestLedger(Context c){super(c.getApplicationContext(),"quick-test.db",null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE entries(id TEXT PRIMARY KEY, channel TEXT, family TEXT, direction TEXT,"+
            " cents INTEGER, category TEXT, note TEXT, happened TEXT, approx INTEGER, saved INTEGER)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        throw new IllegalStateException("Unknown test database version");
    }

    Result save(Draft d,boolean allowSimilar){
        if(!d.valid())throw new IllegalArgumentException();
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            long now=System.currentTimeMillis();
            try(Cursor c=db.rawQuery("SELECT id,happened,approx,saved FROM entries WHERE id=? OR "+
                    "(channel=? AND family=? AND direction=? AND cents=?)",
                    new String[]{d.id,d.channel,d.group,d.direction,Long.toString(d.cents)})){
                boolean similar=false;
                while(c.moveToNext()){
                    if(d.id.equals(c.getString(0)))return Result.ALREADY_SAVED;
                    similar|=d.similar(c.getString(1),c.getInt(2)!=0,now-c.getLong(3));
                }
                if(similar && !allowSimilar)return Result.SIMILAR;
            }
            ContentValues v=new ContentValues();
            v.put("id",d.id);v.put("channel",d.channel);v.put("family",d.group);
            v.put("direction",d.direction);v.put("cents",d.cents);v.put("category",d.category);
            v.put("note",d.note);v.put("happened",d.when);v.put("approx",d.approximate);v.put("saved",now);
            db.insertOrThrow("entries",null,v);
            db.setTransactionSuccessful();
            return Result.SAVED;
        }finally{db.endTransaction();}
    }

    static final class Row {
        final String id,title,description;
        Row(Cursor c){
            id=c.getString(0);
            title=c.getString(1)+"  ¥"+Draft.money(c.getLong(2))+"    "+c.getString(3);
            description=c.getString(4)+" · "+c.getString(5)+(c.getInt(6)==1?"（识别时刻）":"")
                +(c.getString(7).isEmpty()?"":"\n"+c.getString(7));
        }
    }
    List<Row> recent(){
        List<Row> rows=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(
            "SELECT id,direction,cents,category,channel,happened,approx,note FROM entries ORDER BY rowid DESC LIMIT 100",null)){
            while(c.moveToNext())rows.add(new Row(c));
        }
        return rows;
    }
    void delete(String id){
        getWritableDatabase().delete("entries",id==null?null:"id=?",id==null?null:new String[]{id});
    }
}
