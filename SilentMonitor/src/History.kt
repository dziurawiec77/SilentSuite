package com.silentsuite.silentmonitor

import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

data class HistoryRead(val points:List<Point>,val damaged:Int)
fun parseHistory(lines:Sequence<String>):HistoryRead{
 val rows=mutableListOf<Point>();var bad=0
 for(line in lines){
  if(line.isBlank())continue
  val cols=line.split(';')
  val stamp=cols.firstOrNull()?.toLongOrNull()
  if(cols.size!=5||stamp==null||stamp<=0){bad++;continue}
  val values=cols.drop(1).map{if(it=="NA")null else it.toDoubleOrNull()?.takeIf{d->d.isFinite()}}
  if(cols.drop(1).zip(values).any{(s,v)->s!="NA"&&v==null}){bad++;continue}
  rows.add(Point(stamp,values))
  if(rows.size>3600){rows.sortBy{it.t};rows.subList(0,rows.size-1800).clear()}
 }
 return HistoryRead(rows.distinctBy{it.t}.sortedBy{it.t}.takeLast(1800),bad)
}
fun historyLine(a:Point)=a.t.toString()+";"+a.values.joinToString(";"){it?.toString()?:"NA"}
class History(private val file:File){
 private val atomic=AtomicFile(file)
 private val recovery=File(file.parentFile,file.name+".damaged")
 @Synchronized fun read():HistoryRead{
  try{return atomic.openRead().bufferedReader().use{parseHistory(it.lineSequence())}}
  catch(e:FileNotFoundException){if(listOf(file,File(file.path+".bak"),File(file.path+".new")).all{java.nio.file.Files.notExists(it.toPath())})return HistoryRead(emptyList(),0);throw e}
 }
 @Synchronized fun append(points:List<Point>){
  val old=read() // Fail closed on a real read error.
  if(old.damaged>0&&!recovery.exists()){
   // Retain original bytes before replacing the partly damaged history.
   val backup=AtomicFile(recovery)
   val out=backup.startWrite()
   try{atomic.openRead().use{it.copyTo(out)};backup.finishWrite(out)}
   catch(t:Throwable){backup.failWrite(out);throw t}
  }
  val data=(old.points+points).distinctBy{it.t}.sortedBy{it.t}.takeLast(1800).joinToString("\n"){historyLine(it)}
  val out=atomic.startWrite()
  try{out.write(data.toByteArray(Charsets.UTF_8));atomic.finishWrite(out)}
  catch(t:Throwable){atomic.failWrite(out);throw t}
  check(atomic.openRead().bufferedReader().use{it.readText()}==data){"Nie potwierdzono zapisu historii"}
 }
 @Synchronized fun clear():Boolean{
  atomic.delete();AtomicFile(recovery).delete()
  return listOf(file,recovery).none{it.exists()||File(it.path+".bak").exists()||File(it.path+".new").exists()}
 }
 fun hasRecovery()=recovery.exists()
}
