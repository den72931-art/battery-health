package com.voltpulse.app
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class HistoryPoint(val time:Long,val level:Int,val temperatureC:Double?,val voltageMv:Int?,val status:String?,val source:String?,val chargeCounterUah:Int?)
data class ChargeSession(val start:Long,val end:Long?,val startLevel:Int,val endLevel:Int?)
class HistoryStore(context:Context):SQLiteOpenHelper(context,"voltpulse_history.db",null,2){
 override fun onCreate(db:SQLiteDatabase){
  db.execSQL("CREATE TABLE samples(id INTEGER PRIMARY KEY AUTOINCREMENT,time INTEGER NOT NULL,level INTEGER NOT NULL,temp REAL,voltage INTEGER,current REAL,status TEXT,source TEXT,charge_counter INTEGER)")
  db.execSQL("CREATE INDEX samples_time_idx ON samples(time)")
  db.execSQL("CREATE TABLE sessions(id INTEGER PRIMARY KEY AUTOINCREMENT,start_time INTEGER NOT NULL,end_time INTEGER,start_level INTEGER NOT NULL,end_level INTEGER)")
 }
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){
  if(oldVersion<2) db.execSQL("ALTER TABLE samples ADD COLUMN charge_counter INTEGER")
 }
 @Synchronized fun addSample(s:BatterySnapshot,time:Long=System.currentTimeMillis()){
  val level=s.level?:return
  writableDatabase.execSQL("INSERT INTO samples(time,level,temp,voltage,current,status,source,charge_counter) VALUES(?,?,?,?,?,?,?,?)",arrayOf(time,level,s.temperatureC,s.voltageMv,s.currentMa,s.status,s.source,s.chargeCounterUah))
  writableDatabase.execSQL("DELETE FROM samples WHERE time < ?",arrayOf(time-30L*24*60*60*1000))
 }
 fun samples(hours:Int=24):List<HistoryPoint>{
  val out=mutableListOf<HistoryPoint>();val cutoff=System.currentTimeMillis()-hours.toLong()*3600000
  readableDatabase.rawQuery("SELECT time,level,temp,voltage,status,source,charge_counter FROM samples WHERE time>=? ORDER BY time",arrayOf(cutoff.toString())).use{c->while(c.moveToNext())out+=HistoryPoint(c.getLong(0),c.getInt(1),if(c.isNull(2))null else c.getDouble(2),if(c.isNull(3))null else c.getInt(3),if(c.isNull(4))null else c.getString(4),if(c.isNull(5))null else c.getString(5),if(c.isNull(6))null else c.getInt(6))}
  return out
 }
 @Synchronized fun startSession(time:Long,level:Int){
  val active=readableDatabase.rawQuery("SELECT id FROM sessions WHERE end_time IS NULL LIMIT 1",null).use{it.moveToFirst()}
  if(!active)writableDatabase.execSQL("INSERT INTO sessions(start_time,start_level) VALUES(?,?)",arrayOf(time,level))
 }
 @Synchronized fun finishSession(time:Long,level:Int?){writableDatabase.execSQL("UPDATE sessions SET end_time=?,end_level=? WHERE id=(SELECT id FROM sessions WHERE end_time IS NULL ORDER BY id DESC LIMIT 1)",arrayOf(time,level))}
 fun samplesSince(startTime:Long):List<CapacitySample>{
  val out=mutableListOf<CapacitySample>()
  readableDatabase.rawQuery("SELECT time,level,charge_counter,status,source FROM samples WHERE time>=? ORDER BY time",arrayOf(startTime.toString())).use{c->
   while(c.moveToNext())out+=CapacitySample(c.getLong(0),c.getInt(1),if(c.isNull(2))null else c.getInt(2),if(c.isNull(3))null else c.getString(3),if(c.isNull(4))null else c.getString(4))
  }
  return out
 }
 fun sessions():List<ChargeSession>{
  val out=mutableListOf<ChargeSession>()
  readableDatabase.rawQuery("SELECT start_time,end_time,start_level,end_level FROM sessions ORDER BY start_time DESC LIMIT 100",null).use{c->while(c.moveToNext())out+=ChargeSession(c.getLong(0),if(c.isNull(1))null else c.getLong(1),c.getInt(2),if(c.isNull(3))null else c.getInt(3))}
  return out
 }
 fun exportCsv():String{
  val b=StringBuilder("type,timestamp,start_level,end_level,temperature_c,voltage_mv,current_ma,status,power_source\n")
  readableDatabase.rawQuery("SELECT time,level,temp,voltage,current,status,source FROM samples ORDER BY time",null).use{c->
   while(c.moveToNext())b.append("sample,").append(c.getLong(0)).append(',').append(c.getInt(1)).append(",,").append(if(c.isNull(2))"" else c.getDouble(2)).append(',').append(if(c.isNull(3))"" else c.getInt(3)).append(',').append(if(c.isNull(4))"" else c.getDouble(4)).append(',').append(quote(c.getString(5))).append(',').append(quote(c.getString(6))).append('\n')
  }
  readableDatabase.rawQuery("SELECT start_time,end_time,start_level,end_level FROM sessions ORDER BY start_time",null).use{c->
   while(c.moveToNext())b.append("session,").append(c.getLong(0)).append(',').append(c.getInt(2)).append(',').append(if(c.isNull(3))"" else c.getInt(3)).append(",,,,,").append(if(c.isNull(1))"active" else "closed").append('\n')
  }
  return b.toString()
 }
 private fun quote(s:String?):String="\"" +(s?: "").replace("\"","\"\"")+"\""
}
