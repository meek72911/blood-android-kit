package dev.blood.android.data;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

/** Private generic key/value database, not a general SQL execution endpoint. */
public final class LocalStore extends SQLiteOpenHelper {
    public LocalStore(Context context){super(context.getApplicationContext(),"blood_sdk_data_v1.db",null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY NOT NULL, v TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
        // Future versions must supply explicit migrations, never drop existing data.
        throw new IllegalStateException("Unsupported database migration");
    }
    public String get(String key){
        try(Cursor c=getReadableDatabase().query("kv",new String[]{"v"},"k=?",new String[]{key},null,null,null,"1")){
            return c.moveToFirst()?c.getString(0):null;
        }
    }
    private static void put(SQLiteDatabase db,String key,String value){
        if(DatabaseUtils.longForQuery(db,"SELECT count(*) FROM kv WHERE k=?",new String[]{key})==0
                && DatabaseUtils.queryNumEntries(db,"kv")>=DataLimits.MAX_RECORDS)
            throw new IllegalStateException("database quota reached");
        ContentValues v=new ContentValues();v.put("k",key);v.put("v",value);
        if(db.insertWithOnConflict("kv",null,v,SQLiteDatabase.CONFLICT_REPLACE)<0)
            throw new IllegalStateException("database insert failed");
    }
    public void put(String key,String value){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{put(db,key,value);db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    public boolean remove(String key){return getWritableDatabase().delete("kv","k=?",new String[]{key})>0;}
    public void batch(List<String> keys,List<String> values){
        if(keys.size()!=values.size() || keys.isEmpty() || keys.size()>DataLimits.MAX_BATCH)
            throw new IllegalArgumentException("invalid batch");
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{for(int i=0;i<keys.size();i++)put(db,keys.get(i),values.get(i));db.setTransactionSuccessful();}
        finally{db.endTransaction();}
    }
    public List<String> keys(String after,int limit){
        List<String> result=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("kv",new String[]{"k"},"k>?",new String[]{after},null,null,"k ASC",Integer.toString(limit))){
            while(c.moveToNext())result.add(c.getString(0));
        }
        return result;
    }
}
