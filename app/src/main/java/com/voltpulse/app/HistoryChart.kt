package com.voltpulse.app
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
class HistoryChart(context:Context):View(context){
 var points:List<HistoryPoint> = emptyList()
  set(v){field=v;invalidate()}
 private val line=Paint(3).apply{color=0xFF10B981.toInt();strokeWidth=5f;style=Paint.Style.STROKE}
 private val grid=Paint(3).apply{color=0xFF334155.toInt();strokeWidth=1f}
 private val text=Paint(3).apply{color=0xFF94A3B8.toInt();textSize=25f}
 override fun onDraw(canvas:Canvas){
  super.onDraw(canvas);val l=42f;val r=width-18f;val t=20f;val b=height-34f
  for(i in 0..4){val y=t+(b-t)*i/4f;canvas.drawLine(l,y,r,y,grid);canvas.drawText((100-i*25).toString()+"%",2f,y+8f,text)}
  if(points.isEmpty()){canvas.drawText("Collecting battery history…",l+10f,(t+b)/2f,text);return}
  val first=points.first().time.toFloat();val span=(points.last().time-points.first().time).toFloat().coerceAtLeast(1f);val path=Path()
  points.forEachIndexed{i,p->val x=l+(r-l)*(p.time-first)/span;val y=b-(b-t)*p.level/100f;if(i==0)path.moveTo(x,y)else path.lineTo(x,y)}
  canvas.drawPath(path,line);canvas.drawText(points.size.toString()+" samples",l,b+27f,text)
 }
}
