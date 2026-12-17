package com.tasktracker.capacity;

import java.io.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.*;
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
    /** Mismos colores que la grilla de la aplicación: por posición del proyecto ordenado por id. */
    private static final String[] PALETTE={"#2f6fed","#e8590c","#2b9348","#9c36b5","#d6336c","#0c8599","#c9a400","#6741d9","#e03131","#5c940d","#1098ad","#a66a2c"};
    private static final String HEADER="#0369a1", OFF="#e2e8f0", HOLIDAY="#a5b4fc";

    private interface Content{void write(Sheets x);}
    private static byte[] workbook(Content content) throws IOException {
        try(var wb=new SXSSFWorkbook(200); var buffer=new ByteArrayOutputStream()){
            try{content.write(new Sheets(wb));wb.write(buffer);return buffer.toByteArray();}
            finally{wb.dispose();}
        }
    }
    public byte[] render(String type,CapacityService.Board b,Map<String,CapacityService.Style> kinds,LocalDate today) throws IOException {
        return workbook(x->{
            if("daily".equals(type)) daily(x,b,kinds,today);
            else if("annual".equals(type)) annual(x,b);
            else monthly(x,b);
        });
    }

    /** Estilos reutilizados: Excel admite un número limitado por libro. */
    private static final class Sheets {
        final Workbook wb;
        private final Map<String,CellStyle> styles=new HashMap<>();
        Sheets(Workbook wb){this.wb=wb;}
        CellStyle style(String format,String fill,boolean header,boolean center){
            return styles.computeIfAbsent(format+"|"+fill+"|"+header+"|"+center,k->{
                var st=(XSSFCellStyle)wb.createCellStyle();
                if(format!=null)st.setDataFormat(wb.createDataFormat().getFormat(format));
                if(fill!=null){st.setFillPattern(FillPatternType.SOLID_FOREGROUND);st.setFillForegroundColor(color(fill));}
                st.setVerticalAlignment(VerticalAlignment.CENTER);
                if(center)st.setAlignment(HorizontalAlignment.CENTER);
                st.setBorderBottom(BorderStyle.THIN);st.setBottomBorderColor(color("#cbd5e1"));
                st.setBorderRight(BorderStyle.THIN);st.setRightBorderColor(color("#cbd5e1"));
                var font=(XSSFFont)wb.createFont();
                if(header)font.setBold(true);
                if(fill!=null&&dark(fill))font.setColor(color("#ffffff"));
                st.setFont(font);
                return st;
            });
        }
        private static XSSFColor color(String hex){
            int n=Integer.parseInt(hex.substring(1),16);
            return new XSSFColor(new byte[]{(byte)(n>>16),(byte)(n>>8),(byte)n},null);
        }
        private static boolean dark(String hex){
            int n=Integer.parseInt(hex.substring(1),16);
            return (n>>16)*0.299+((n>>8)&255)*0.587+(n&255)*0.114<=140;
        }
        void text(Row r,int col,String v,String fill){
            var c=r.createCell(col);String value=v==null?"":v;
            c.setCellValue(value.length()>32767?value.substring(0,32767):value);c.setCellStyle(style(null,fill,false,false));
        }
        void text(Row r,int col,String v){text(r,col,v,null);}
        void title(Row r,int col,String v){var c=r.createCell(col);c.setCellValue(v);c.setCellStyle(style(null,HEADER,true,false));}
        void number(Row r,int col,double v,String format,String fill){var c=r.createCell(col);c.setCellValue(v);c.setCellStyle(style(format,fill,false,false));}
        void hours(Row r,int col,int minutes){number(r,col,minutes/60d,"#,##0.00",null);}
        void date(Row r,int col,LocalDate v){
            if(v==null){text(r,col,"");return;}
            var c=r.createCell(col);c.setCellValue(v);c.setCellStyle(style("dd-mm-yyyy",null,false,false));
        }
        /** Hoja de tabla: encabezado destacado y fijo, con filtros. */
        Sheet table(String name,int[] widths,String... headers){
            var s=wb.createSheet(name);var r=s.createRow(0);
            for(int i=0;i<headers.length;i++){title(r,i,headers[i]);s.setColumnWidth(i,widths[Math.min(i,widths.length-1)]*256);}
            s.createFreezePane(1,1);s.setAutoFilter(new CellRangeAddress(0,0,0,headers.length-1));
            landscape(s);
            return s;
        }
        static void landscape(Sheet s){
            s.getPrintSetup().setLandscape(true);s.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
            s.setFitToPage(true);s.getPrintSetup().setFitWidth((short)1);s.getPrintSetup().setFitHeight((short)0);
        }
    }

    private static String projectColor(List<CapacityService.Project> projects,long id){
        int i=projects.stream().map(CapacityService.Project::id).sorted().toList().indexOf(id);
        return PALETTE[Math.max(0,i)%PALETTE.length];
    }
    /** Vista tipo planilla: una fila por persona y proyecto, con los días hacia el lado pintados. */
    private static void calendar(Sheets x,CapacityService.Board b,Map<String,CapacityService.Style> kinds,LocalDate today){
        var s=x.wb.createSheet("Calendario");
        var dates=b.start().datesUntil(b.end().plusDays(1)).toList();
        var months=s.createRow(0);var days=s.createRow(1);
        x.title(months,0,"Persona");x.title(months,1,"Proyecto");x.title(days,0,"");x.title(days,1,"");
        s.setColumnWidth(0,22*256);s.setColumnWidth(1,28*256);
        for(int i=0,from=0;i<dates.size();i++){
            var d=dates.get(i);s.setColumnWidth(i+2,5*256);
            x.title(months,i+2,i==from?MONTHS[d.getMonthValue()-1]+" "+d.getYear():"");
            x.title(days,i+2,d.getDayOfMonth()+" "+"LMXJVSD".charAt(d.getDayOfWeek().getValue()-1));
            if(i==dates.size()-1||dates.get(i+1).getMonthValue()!=d.getMonthValue()){
                if(i>from)s.addMergedRegion(new CellRangeAddress(0,0,from+2,i+2));
                from=i+1;
            }
        }
        int n=2;var used=new TreeMap<Long,String>();var usedKinds=new LinkedHashMap<String,String>();
        for(var person:b.people()){
            var projects=new LinkedHashMap<Long,String>();
            for(var d:person.days())for(var a:d.allocations())projects.put(a.projectId(),a.project());
            used.putAll(projects);
            boolean away=person.days().stream().anyMatch(d->!d.absences().isEmpty());
            var lines=new ArrayList<Long>(projects.keySet());
            if(away)lines.add(-1L);
            if(lines.isEmpty())lines.add(0L);
            int first=n;
            for(long line:lines){
                var r=s.createRow(n++);
                x.text(r,0,r.getRowNum()==first?person.member().name():"");
                x.text(r,1,line==-1?"Ausencias":line==0?"Sin asignaciones":projects.get(line));
                for(int i=0;i<person.days().size();i++){
                    var d=person.days().get(i);
                    var cell=r.createCell(i+2);String fill=null,format=null;
                    var a=d.allocations().stream().filter(it->it.projectId()==line).findFirst().orElse(null);
                    if(d.status().startsWith("Feriado")){fill=HOLIDAY;cell.setCellValue("F");}
                    else if(line==-1&&!d.absences().isEmpty()){
                        var kind=kinds.get(d.absences().getFirst());
                        String letter=kind==null||kind.letter()==null||kind.letter().isBlank()?"O":kind.letter();
                        fill=kind==null||kind.color()==null||kind.color().isBlank()?"#94a3b8":kind.color();
                        cell.setCellValue(letter);usedKinds.put(letter+" · "+b.absenceLabels().getOrDefault(d.absences().getFirst(),d.absences().getFirst()),fill);
                    }
                    else if(d.available()==0&&d.absences().isEmpty())fill=OFF;
                    else if(a!=null&&d.available()>0){fill=projectColor(b.projects(),line);format="0\"%\"";cell.setCellValue(a.percent());}
                    cell.setCellStyle(x.style(format,fill,false,true));
                }
            }
            if(n-first>1)s.addMergedRegion(new CellRangeAddress(first,n-1,0,0));
        }
        n++;
        var legend=s.createRow(n++);x.title(legend,0,"Leyenda");
        for(var e:used.entrySet()){var r=s.createRow(n++);x.text(r,0,"",projectColor(b.projects(),e.getKey()));x.text(r,1,e.getValue());}
        for(var e:usedKinds.entrySet()){var r=s.createRow(n++);x.text(r,0,"",e.getValue());x.text(r,1,e.getKey());}
        var r=s.createRow(n++);x.text(r,0,"",HOLIDAY);x.text(r,1,"F · Feriado");
        r=s.createRow(n);x.text(r,0,"",OFF);x.text(r,1,"Sin jornada");
        int left=today.isBefore(b.start())||today.isAfter(b.end())?2:2+Math.max(0,(int)ChronoUnit.DAYS.between(b.start(),today)-7);
        s.createFreezePane(2,2,left,2);
    }
    private static void daily(Sheets x,CapacityService.Board b,Map<String,CapacityService.Style> kinds,LocalDate today){
        calendar(x,b,kinds,today);
        var s=x.wb.createSheet("Diaria por fecha"); var hdr=s.createRow(0);
        x.title(hdr,0,"Persona"); s.setColumnWidth(0,27*256); s.createFreezePane(1,1);
        var dates=b.start().datesUntil(b.end().plusDays(1)).toList();
        for(int i=0;i<dates.size();i++){
            Cell c=hdr.createCell(i+1); c.setCellValue(dates.get(i));c.setCellStyle(x.style("ddd dd/mm/yyyy",HEADER,true,true));s.setColumnWidth(i+1,17*256);
        }
        for(int i=0;i<b.people().size();i++){
            var p=b.people().get(i); Row r=s.createRow(i+1);x.text(r,0,p.member().name());
            for(int j=0;j<p.days().size();j++){
                var day=p.days().get(j);
                String fill=day.available()==0?OFF:day.overload()>0?"#fdba74":day.assigned()>0?"#dbeafe":null;
                if(day.available()==0&&!day.absences().isEmpty())x.text(r,j+1,b.absenceLabels().getOrDefault(day.absences().getFirst(),day.absences().getFirst()),fill);
                else if(day.status().startsWith("Feriado"))x.text(r,j+1,"Feriado",fill);
                else x.number(r,j+1,day.assigned()/60d,"0.00",fill);
            }
        }
        var detail=x.table("Detalle diario",new int[]{26,13,16,32,16,16,26},"Persona","Fecha","Disponible (h)","Proyecto","% de dedicación","Asignado (h)","Estado");
        int n=1;
        for(var person:b.people())for(var d:person.days()){
            if(d.allocations().isEmpty())detailRow(x,detail.createRow(n++),person,d,null);
            else for(var a:d.allocations())detailRow(x,detail.createRow(n++),person,d,a);
            if(n>=1048500)throw new IllegalArgumentException("Aplica un filtro de personas para exportar menos filas.");
        }
    }
    private static void detailRow(Sheets x,Row r,CapacityService.Person p,CapacityService.Day d,CapacityService.Allocation a){
        x.text(r,0,p.member().name());x.date(r,1,d.date());x.hours(r,2,d.available());
        x.text(r,3,a==null?"":a.project());x.number(r,4,a==null?0:a.percent(),"0\"%\"",null);x.hours(r,5,a==null?0:a.minutes());x.text(r,6,d.status());
    }
    private static void monthly(Sheets x,CapacityService.Board b){
        var s=x.table("Mensual",new int[]{26,16,16,16,16,58,13,13,58},"Persona","Disponible (h)","Asignado (h)","Libre (h)","Sobrecarga (h)","Proyectos","Desde","Hasta","Ausencias");
        var projects=new TreeMap<String,Long>();
        int i=1;for(var p:b.people()){
            Row r=s.createRow(i++);Totals t=totals(p.days());x.text(r,0,p.member().name());
            x.hours(r,1,t.available());x.hours(r,2,t.assigned());x.hours(r,3,t.free());x.hours(r,4,t.overload());
            x.text(r,5,t.projects());x.date(r,6,b.start());x.date(r,7,b.end());x.text(r,8,absences(p.member(),p.days(),b.absenceLabels()));
            for(var d:p.days())for(var a:d.allocations())if(a.minutes()>0)projects.put(a.project(),a.projectId());
        }
        if(projects.isEmpty())return;
        var headers=new ArrayList<String>();headers.add("Persona");headers.addAll(projects.keySet());headers.add("Total (h)");
        var m=x.table("Horas por proyecto",new int[]{26,22},headers.toArray(String[]::new));
        int row=1;for(var p:b.people()){
            Row r=m.createRow(row++);x.text(r,0,p.member().name());int col=1,total=0;
            for(long id:projects.values()){
                int minutes=p.days().stream().flatMap(d->d.allocations().stream()).filter(a->a.projectId()==id).mapToInt(CapacityService.Allocation::minutes).sum();
                total+=minutes;x.hours(r,col++,minutes);
            }
            x.hours(r,col,total);
        }
    }
    private static void annual(Sheets x,CapacityService.Board b){
        var headers=new ArrayList<String>();headers.add("Persona");headers.addAll(List.of(MONTHS));
        var s=x.table("Ocupación anual",new int[]{26,10},headers.toArray(String[]::new));
        var d=x.table("Detalle por mes",new int[]{26,10,16,16,16,16,58,58},"Persona","Mes","Disponible (h)","Asignado (h)","Libre (h)","Sobrecarga (h)","Proyectos","Ausencias");
        int i=1,j=1;for(var p:b.people()){
            Row r=s.createRow(i++);x.text(r,0,p.member().name());
            for(int m=1;m<=12;m++){
                int month=m;var monthDays=p.days().stream().filter(pday->pday.date().getMonthValue()==month).toList();
                Totals t=totals(monthDays);
                double load=t.available()==0?0:(double)t.assigned()/t.available();
                x.number(r,m,load,"0%",load>1?"#fdba74":load>=0.8?"#86efac":load>=0.4?"#fef08a":load>0?"#dbeafe":null);
                var row=d.createRow(j++);x.text(row,0,p.member().name());x.text(row,1,MONTHS[m-1]);x.hours(row,2,t.available());
                x.hours(row,3,t.assigned());x.hours(row,4,t.free());x.hours(row,5,t.overload());x.text(row,6,t.projects());
                x.text(row,7,absences(p.member(),monthDays,b.absenceLabels()));
            }
        }
        var note=s.createRow(i+1);x.text(note,0,"Porcentaje de las horas disponibles que está asignado.");
    }
    public byte[] project(CapacityService.ProjectDetail p) throws IOException {
        return workbook(x->{
            var s=x.wb.createSheet("Resumen");s.setColumnWidth(0,30*256);s.setColumnWidth(1,34*256);Sheets.landscape(s);
            var h=s.createRow(0);x.title(h,0,"Proyecto");x.title(h,1,p.project().name());
            Integer effort=p.project().effortMinutes();
            int n=1;
            Row r=s.createRow(n++);x.text(r,0,"Horas totales");if(effort==null)x.text(r,1,"Sin definir");else x.hours(r,1,effort);
            r=s.createRow(n++);x.text(r,0,"Consumidas hasta ayer (h)");x.hours(r,1,p.past());
            r=s.createRow(n++);x.text(r,0,"Planificadas desde hoy (h)");x.hours(r,1,p.future());
            r=s.createRow(n++);x.text(r,0,"Sin asignar (h)");if(effort==null)x.text(r,1,"—");else x.hours(r,1,p.remaining());
            r=s.createRow(n++);x.text(r,0,"Asignadas sobre el total (h)");x.hours(r,1,p.excess());
            r=s.createRow(n++);x.text(r,0,"Se completan las horas el");if(p.finish()==null)x.text(r,1,"Sin fecha");else x.date(r,1,p.finish());
            r=s.createRow(n);x.text(r,0,"Informe al");x.date(r,1,p.today());

            var people=x.table("Personas",new int[]{28,18},"Persona","% hoy","Consumidas (h)","Planificadas (h)","Total (h)");
            int i=1;for(var m:p.members()){
                var row=people.createRow(i++);x.text(row,0,m.name());x.number(row,1,m.percentToday(),"0\"%\"",null);
                x.hours(row,2,m.pastMinutes());x.hours(row,3,m.futureMinutes());x.hours(row,4,m.pastMinutes()+m.futureMinutes());
            }
            var headers=new ArrayList<String>();headers.add("Mes");p.members().forEach(m->headers.add(m.name()));headers.add("Total (h)");headers.add("Acumulado (h)");
            var months=x.table("Horas por mes",new int[]{14,18},headers.toArray(String[]::new));
            int j=1,acc=0;for(var month:p.months()){
                var row=months.createRow(j++);x.text(row,0,MONTHS[Integer.parseInt(month.month().substring(5))-1]+" "+month.month().substring(0,4));
                int col=1;for(var m:p.members())x.hours(row,col++,month.byMember().getOrDefault(m.memberId(),0));
                int total=month.pastMinutes()+month.futureMinutes();acc+=total;x.hours(row,col++,total);x.hours(row,col,acc);
            }
            var periods=x.table("Períodos",new int[]{28,14,14,12,14},"Persona","Desde","Hasta","%","Horas");
            int k=1;for(var period:p.periods()){
                var row=periods.createRow(k++);x.text(row,0,period.name());x.date(row,1,period.startsOn());x.date(row,2,period.endsOn());
                x.number(row,3,period.percent(),"0\"%\"",null);x.hours(row,4,period.minutes());
            }
        });
    }
    public byte[] availability(CapacityService.Overview o) throws IOException {
        return workbook(x->{
            var s=x.table("Disponibilidad",new int[]{26,18,18,60,20},"Persona","Asignado hasta","Libre desde","Asignaciones","Libre próx. 30 días (h)");
            int i=1;for(var a:o.people()){
                var r=s.createRow(i++);x.text(r,0,a.member().name());x.date(r,1,a.assignedUntil());
                if(a.freeBeyondHorizon())x.text(r,2,"Más de 12 meses");else x.date(r,2,a.freeFrom());
                x.text(r,3,String.join(" · ",a.segments().stream().map(g->g.project()+" "+g.percent()+"% ("+g.startsOn()+" a "+g.endsOn()+")").toList()));
                x.hours(r,4,a.freeMinutes30());
            }
            var p=x.table("Avance por proyecto",new int[]{30,16,16,16,16,18},"Proyecto","Totales (h)","Consumidas (h)","Planificadas (h)","Sin asignar (h)","Término estimado");
            int j=1;for(var project:o.projects()){
                var r=p.createRow(j++);x.text(r,0,project.name());x.hours(r,1,project.effortMinutes());x.hours(r,2,project.consumedMinutes());
                x.hours(r,3,project.plannedMinutes());x.hours(r,4,project.remainingMinutes());x.date(r,5,project.finish());
            }
        });
    }
    public byte[] absenceList(List<CapacityService.Absence> absences,List<CapacityService.Member> members,Map<String,String> labels,List<CapacityService.Holiday> holidays) throws IOException {
        return workbook(x->{
            var s=x.table("Ausencias",new int[]{26,24,14,14,18,26},"Persona","Tipo","Desde","Hasta","Horas por día","Backup (reemplazo)");
            int i=1;for(var a:absences){
                var r=s.createRow(i++);
                x.text(r,0,members.stream().filter(m->m.id()==a.memberId()).map(CapacityService.Member::name).findFirst().orElse(""));
                x.text(r,1,labels.getOrDefault(a.kind(),a.kind()));x.date(r,2,a.startsOn());x.date(r,3,a.endsOn());
                if(a.fromMinute()==0&&a.toMinute()==1440)x.text(r,4,"Día completo");
                else if(a.toMinute()==1440)x.text(r,4,"Medio día (tarde)");
                else x.hours(r,4,a.toMinute()-a.fromMinute());
                x.text(r,5,a.backupMemberId()==null?"":members.stream().filter(m->m.id()==a.backupMemberId()).map(CapacityService.Member::name).findFirst().orElse(""));
            }
            var h=x.table("Feriados",new int[]{14,50},"Fecha","Feriado");
            int j=1;for(var day:holidays){var r=h.createRow(j++);x.date(r,0,day.date());x.text(r,1,day.label());}
        });
    }
    static String hours(int n){return String.format(Locale.ROOT,"%.2f h",n/60d);}
}
