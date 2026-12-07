package com.tasktracker.capacity;

import java.io.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;

@Service
public class CapacityExcel {
    private static final String[] MONTHS={"Ene","Feb","Mar","Abr","May","Jun","Jul","Ago","Sep","Oct","Nov","Dic"};
    public record Totals(int available,int assigned,int free,int overload,String projects){}
    public static Totals totals(List<CapacityService.Day> days){
        int available=0,assigned=0,free=0,overload=0;
        var projects=new TreeMap<String,Integer>();
        for(var d:days){
            available+=d.available(); assigned+=d.assigned(); free+=d.free(); overload+=d.overload();
            for(var a:d.allocations()) if(a.minutes()>0) projects.merge(a.project(),a.minutes(),Integer::sum);
        }
        String text=String.join(" · ",projects.entrySet().stream().map(p->p.getKey()+" "+hours(p.getValue())).toList());
        return new Totals(available,assigned,free,overload,text);
    }
    /** Días y horas de ausencia por tipo, p. ej. "Vacaciones 5 días (42,00 h)". */
    static String absences(CapacityService.Member member,List<CapacityService.Day> days,Map<String,String> labels){
        var totals=new TreeMap<String,double[]>();
        for(var d:days){
            if(d.absences().isEmpty())continue;
            var t=totals.computeIfAbsent(labels.getOrDefault(d.absences().getFirst(),d.absences().getFirst()),k->new double[2]);
            t[0]+=(double)d.away()/member.minutes()[d.date().getDayOfWeek().getValue()-1];t[1]+=d.away();
        }
        return String.join(" · ",totals.entrySet().stream().map(e->{
            String n=new java.text.DecimalFormat("0.##",java.text.DecimalFormatSymbols.getInstance(Locale.forLanguageTag("es-CL"))).format(e.getValue()[0]);
            return e.getKey()+" "+n+(n.equals("1")?" día (":" días (")+hours((int)e.getValue()[1])+")";
        }).toList());
    }
    public byte[] render(String type,CapacityService.Board b,Long projectId,CapacityService.Forecast forecast) throws IOException {
        try(var wb=new SXSSFWorkbook(80); var buffer=new ByteArrayOutputStream()){
            try{
                if("daily".equals(type)) daily(wb,b);
                else if("annual".equals(type)) annual(wb,b);
                else if("monthly".equals(type)) monthly(wb,b);
                else project(wb,b,projectId,forecast);
                wb.write(buffer);return buffer.toByteArray();
            }finally{wb.dispose();}
        }
    }
    private static void daily(Workbook wb,CapacityService.Board b){
        var s=wb.createSheet("Diaria por fecha"); var hdr=s.createRow(0);
        str(hdr,0,"Persona"); s.setColumnWidth(0,27*256); s.createFreezePane(1,1);
        var dateStyle=wb.createCellStyle(); dateStyle.setDataFormat(wb.createDataFormat().getFormat("ddd dd/mm/yyyy"));
        var stateStyle=new HashMap<String,CellStyle>();
        var dates=b.start().datesUntil(b.end().plusDays(1)).toList();
        for(int i=0;i<dates.size();i++){
            Cell c=hdr.createCell(i+1); c.setCellValue(dates.get(i));c.setCellStyle(dateStyle);s.setColumnWidth(i+1,17*256);
        }
        for(int i=0;i<b.people().size();i++){
            var p=b.people().get(i); Row r=s.createRow(i+1);str(r,0,p.member().name());
            for(int j=0;j<p.days().size();j++){
                var day=p.days().get(j);Cell c=r.createCell(j+1);
                if(day.available()==0&&!day.absences().isEmpty())c.setCellValue(b.absenceLabels().getOrDefault(day.absences().getFirst(),day.absences().getFirst()));
                else if(day.status().startsWith("Feriado"))c.setCellValue("Feriado");
                else c.setCellValue(day.assigned()/60d);
                String state=day.available()==0?"off":day.overload()>0?"warn":day.assigned()>0?"busy":"free";
                c.setCellStyle(stateStyle.computeIfAbsent(state,k->{
                    var st=wb.createCellStyle();st.setDataFormat(wb.createDataFormat().getFormat("0.00"));
                    if(!"free".equals(k)){
                        st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                        st.setFillForegroundColor((short)("off".equals(k)?IndexedColors.GREY_25_PERCENT.index:"warn".equals(k)?IndexedColors.LIGHT_ORANGE.index:IndexedColors.PALE_BLUE.index));
                    }return st;
                }));
            }
        }
        var detail=wb.createSheet("Detalle diario");
        head(detail,"Persona","Fecha","Disponible (h)","Proyecto","% de dedicación","Asignado (h)","Estado");
        int n=1;
        for(var person:b.people())for(var d:person.days()){
            if(d.allocations().isEmpty()){
                var r=detail.createRow(n++);detailRow(r,person,d,null);
            }else for(var a:d.allocations())detailRow(detail.createRow(n++),person,d,a);
            if(n>=1048500)throw new IllegalArgumentException("Aplica un filtro de personas para exportar menos filas.");
        }
    }
    private static void detailRow(Row r,CapacityService.Person p,CapacityService.Day d,CapacityService.Allocation a){
        str(r,0,p.member().name());str(r,1,d.date().toString());num(r,2,d.available()/60d);
        str(r,3,a==null?"":a.project());num(r,4,a==null?0:a.percent());num(r,5,a==null?0:a.minutes()/60d);str(r,6,d.status());
    }
    private static void monthly(Workbook wb,CapacityService.Board b){
        var s=wb.createSheet("Mensual");head(s,"Persona","Disponible (h)","Asignado (h)","Libre (h)","Sobrecarga (h)","Proyectos","Desde","Hasta","Ausencias");
        s.setColumnWidth(5,58*256);s.setColumnWidth(8,58*256);
        int i=1;for(var p:b.people()){
            Row r=s.createRow(i++);Totals t=totals(p.days());str(r,0,p.member().name());
            num(r,1,t.available()/60d);num(r,2,t.assigned()/60d);num(r,3,t.free()/60d);num(r,4,t.overload()/60d);
            str(r,5,t.projects());str(r,6,b.start().toString());str(r,7,b.end().toString());str(r,8,absences(p.member(),p.days(),b.absenceLabels()));
        }
    }
    private static void annual(Workbook wb,CapacityService.Board b){
        var s=wb.createSheet("Resumen anual");var h=s.createRow(0);str(h,0,"Persona");s.setColumnWidth(0,27*256);
        for(int m=0;m<12;m++){str(h,m+1,MONTHS[m]);s.setColumnWidth(m+1,28*256);}
        s.createFreezePane(1,1);var d=wb.createSheet("Detalle por mes");
        head(d,"Persona","Mes","Disponible (h)","Asignado (h)","Libre (h)","Sobrecarga (h)","Proyectos","Ausencias");d.setColumnWidth(7,58*256);
        int i=1,j=1;for(var p:b.people()){
            Row r=s.createRow(i++);str(r,0,p.member().name());
            for(int m=1;m<=12;m++){
                int month=m;var monthDays=p.days().stream().filter(pday->pday.date().getMonthValue()==month).toList();
                Totals t=totals(monthDays);String away=absences(p.member(),monthDays,b.absenceLabels());
                str(r,m,hours(t.free())+" libres · "+hours(t.overload())+" sobrecarga"+(away.isEmpty()?"":" · "+away));
                var row=d.createRow(j++);str(row,0,p.member().name());str(row,1,MONTHS[m-1]);num(row,2,t.available()/60d);
                num(row,3,t.assigned()/60d);num(row,4,t.free()/60d);num(row,5,t.overload()/60d);str(row,6,t.projects());str(row,7,away);
            }
        }
    }
    private static void project(Workbook wb,CapacityService.Board b,long project,CapacityService.Forecast f){
        var s=wb.createSheet("Equipo por proyecto");var h=s.createRow(0);str(h,0,"Persona");
        var dates=b.start().datesUntil(b.end().plusDays(1)).toList();
        for(int d=0;d<dates.size();d++){str(h,1+d*2,dates.get(d)+" h");str(h,2+d*2,dates.get(d)+" %");s.setColumnWidth(1+d*2,19*256);s.setColumnWidth(2+d*2,19*256);}
        int totalCol=1+dates.size()*2;str(h,totalCol,"Aporte (h)");str(h,totalCol+1,"Ausencias en la semana");s.setColumnWidth(totalCol+1,45*256);s.setColumnWidth(0,26*256);s.createFreezePane(1,1);
        int i=1;
        for(var p:b.people()){
            if(p.days().stream().flatMap(d->d.allocations().stream()).noneMatch(a->a.projectId()==project))continue;
            Row r=s.createRow(i++);str(r,0,p.member().name());int col=1,sum=0;
            for(var d:p.days()){
                var a=d.allocations().stream().filter(it->it.projectId()==project).findFirst().orElse(null);
                int mins=a==null?0:a.minutes();sum+=mins;
                num(r,col++,mins/60d);num(r,col++,a==null?0:a.percent());
            }
            num(r,totalCol,sum/60d);str(r,totalCol+1,absences(p.member(),p.days(),b.absenceLabels()));
        }
        var meta=wb.createSheet("Proyección");head(meta,"Proyecto","Horas totales","Horas cubiertas","Pendiente (h)","Término estimado");
        var r=meta.createRow(1);str(r,0,f.project().name());if(f.project().effortMinutes()!=null)num(r,1,f.project().effortMinutes()/60d);
        num(r,2,f.planned()/60d);num(r,3,f.remaining()/60d);str(r,4,f.finish()==null?"Sin fecha":f.finish().toString());
    }
    static String hours(int n){return String.format(Locale.ROOT,"%.2f h",n/60d);}
    private static void head(Sheet s,String... vals){var r=s.createRow(0);for(int i=0;i<vals.length;i++){str(r,i,vals[i]);s.setColumnWidth(i,23*256);}s.createFreezePane(1,1);}
    private static void str(Row r,int col,String v){r.createCell(col).setCellValue(v.length()>32767?v.substring(0,32767):v);}
    private static void num(Row r,int col,double n){r.createCell(col).setCellValue(n);}
}
