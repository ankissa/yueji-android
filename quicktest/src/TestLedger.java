package io.github.ankissa.yueji;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

final class TestLedger extends SQLiteOpenHelper {
    enum Result { SAVED, ALREADY_SAVED, SIMILAR }
    TestLedger(Context c){super(c.getApplicationContext(),"quick-test.db",null,3);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE entries(id TEXT PRIMARY KEY, channel TEXT, family TEXT, direction TEXT,"+
            " cents INTEGER, category TEXT, note TEXT, happened TEXT, approx INTEGER, saved INTEGER, chat INTEGER,"+
            " shop TEXT, manual INTEGER NOT NULL DEFAULT 0)");
        index(db);
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        if(oldVersion<1 || oldVersion>2 || newVersion!=3)throw new IllegalStateException("Unknown test database version");
        // NULL marks unknown chat provenance and merchants. Never train from legacy notes.
        if(oldVersion==1)db.execSQL("ALTER TABLE entries ADD COLUMN chat INTEGER");
        db.execSQL("ALTER TABLE entries ADD COLUMN shop TEXT");
        db.execSQL("ALTER TABLE entries ADD COLUMN manual INTEGER NOT NULL DEFAULT 0");
        index(db);
    }
    private static void index(SQLiteDatabase db){
        db.execSQL("CREATE INDEX entries_shop ON entries(channel,family,direction,shop,manual)");
        db.execSQL("CREATE INDEX entries_match ON entries(channel,family,direction,cents)");
    }
    // Confirmed rows are the only source of memory. Deleting a correction undoes it.
    void suggest(Draft d,Set<String> shortcuts){
        String memory=null;
        if(!d.shopKey().isEmpty()){
            try(Cursor c=getReadableDatabase().rawQuery(
                    "SELECT category FROM entries WHERE channel=? AND family=? AND direction=? "+
                    "AND shop=? AND manual=1 ORDER BY rowid DESC LIMIT 1",
                    new String[]{d.channel,d.group,d.direction,d.shopKey()})){
                if(c.moveToFirst())memory=c.getString(0);
            }
        }
        d.recommend(memory);
        if(shortcuts==null || d.direction.isEmpty())return;
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT category FROM entries WHERE channel=? AND family=? AND direction=? "+
                "GROUP BY category ORDER BY count(*) DESC,max(rowid) DESC LIMIT 3",
                new String[]{d.channel,d.group,d.direction})){
            while(c.moveToNext())shortcuts.add(c.getString(0));
        }
    }

    static final class Match {
        final String when,category,note;
        final boolean approximate;
        Match(Cursor c){
            when=c.getString(1);approximate=c.getInt(2)!=0;
            category=c.getString(5);note=c.getString(6);
        }
    }
    Match match;
    private Result check(SQLiteDatabase db,Draft d,long now,boolean allowSimilar){
        match=null;
        try(Cursor c=db.rawQuery("SELECT id,happened,approx,saved,shop,category,note FROM entries WHERE id=? OR "+
                "(channel=? AND family=? AND direction=? AND cents=?) ORDER BY approx ASC,rowid DESC",
                new String[]{d.id,d.channel,d.group,d.direction,Long.toString(d.cents)})){
            while(c.moveToNext()){
                if(d.id.equals(c.getString(0)))return Result.ALREADY_SAVED;
                if(!allowSimilar && match==null && !d.differentShop(c.getString(4)) &&
                        d.similar(c.getString(1),c.getInt(2)!=0,now-c.getLong(3)))match=new Match(c);
            }
        }
        return match==null?Result.SAVED:Result.SIMILAR;
    }

    Result save(Draft d,boolean allowSimilar){
        if(!d.valid())throw new IllegalArgumentException();
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            long now=System.currentTimeMillis();
            Result check=check(db,d,now,allowSimilar);
            if(check!=Result.SAVED)return check;
            ContentValues v=new ContentValues();
            v.put("id",d.id);v.put("channel",d.channel);v.put("family",d.group);
            v.put("direction",d.direction);v.put("cents",d.cents);v.put("category",d.category);
            v.put("note",d.note);v.put("happened",d.when);v.put("approx",d.approximate);v.put("saved",now);
            v.put("chat",d.chatEstimate());
            v.put("shop",d.shopKey());v.put("manual",d.remember());
            db.insertOrThrow("entries",null,v);
            db.setTransactionSuccessful();
            return Result.SAVED;
        }finally{db.endTransaction();}
    }

    static final class Candidate {
        final String id,when,category,note;
        final boolean legacy;
        Candidate(Cursor c){
            id=c.getString(0);when=c.getString(1);category=c.getString(2);note=c.getString(3);
            legacy=c.isNull(4);
        }
    }

    List<Candidate> candidates(Draft detail){
        return candidates(getReadableDatabase(),detail);
    }
    private List<Candidate> candidates(SQLiteDatabase db,Draft d){
        if(!d.valid() || !d.hasTransferTime())return Collections.emptyList();
        List<Candidate> options=new ArrayList<>();
        long now=System.currentTimeMillis();
        try(Cursor c=db.rawQuery("SELECT id,happened,category,note,chat,approx FROM entries "+
                "WHERE channel=? AND family=? AND direction=? AND cents=? "+
                "AND ((approx=0 AND happened=?) OR (approx=1 AND saved BETWEEN ? AND ?)) ORDER BY rowid DESC",
                new String[]{d.channel,d.group,d.direction,Long.toString(d.cents),d.when,
                    Long.toString(now-Draft.RECENT_MS),Long.toString(now)})){
            while(c.moveToNext()){
                // A matching, already timed entry wins over any number of weak matches.
                if(c.getInt(5)==0)return Collections.emptyList();
                if(c.isNull(4) || c.getInt(4)==1)
                    options.add(new Candidate(c));
            }
        }
        return options;
    }
    boolean updateTime(Draft detail,Candidate chosen){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            // Recheck after the user's decision, inside the write transaction.
            for(Candidate current:candidates(db,detail)){
                if(!current.id.equals(chosen.id) || !current.when.equals(chosen.when))continue;
                ContentValues patch=new ContentValues();
                patch.put("happened",detail.when);
                patch.put("approx",0);
                if(db.update("entries",patch,"id=? AND happened=? AND approx=1",
                        new String[]{current.id,current.when})!=1)return false;
                db.setTransactionSuccessful();
                return true;
            }
            return false;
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
