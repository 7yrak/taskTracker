package com.tasktracker.capacity;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CapacityService {
    static final ZoneId CHILE=ZoneId.of("America/Santiago");
    static final int[] DEFAULT={480,480,480,480,480,0,0};
    private final JdbcTemplate db;
    public CapacityService(JdbcTemplate db){this.db=db;}
    public record Member(long id,String name,int[] minutes,String region){}
    public record Project(long id,String name,Integer effortMinutes,LocalDate startsOn){}
    public record Rule(long memberId,long projectId,LocalDate date,String basis,int percent){}
    record Key(long member,LocalDate date,String basis){}
    public record Absence(long id,long memberId,LocalDate startsOn,LocalDate endsOn,String kind,int fromMinute,int toMinute){}
    record Closing(LocalDate date,String region,String label){}
    public record Allocation(long projectId,String project,int percent,int minutes){}
    public record Day(LocalDate date,int available,int assigned,int free,int overload,String status,List<Allocation> allocations){}
    public record Person(Member member,List<Day> days){}
    public record Board(LocalDate start,LocalDate end,List<Project> projects,List<Person> people,boolean calendarDocumented){}
    public record CopyItem(long memberId,String name,int rules,int minutes,int daysUnavailable,boolean alreadyPlanned){}
    public record ProjectPlan(int effortMinutes,LocalDate startsOn){}
    public record RuleEdit(long projectId,int percent){}
    public record Forecast(Project project,int assignedInWeek,int planned,int remaining,LocalDate finish,List<Contribution> contributions){}
    public record Contribution(long memberId,String name,int weeklyMinutes,int forecastMinutes){}
    static LocalDate today(){return LocalDate.now(CHILE);}
    public List<Member> members(){
        return db.query("""
          SELECT m.id,m.name,c.mon,c.tue,c.wed,c.thu,c.fri,c.sat,c.sun,c.region
          FROM team_members m LEFT JOIN capacity_member c ON m.id=c.member_id ORDER BY m.name,m.id
          """,(r,i)->new Member(r.getLong(1),r.getString(2),
          r.getObject(3)==null?DEFAULT.clone():new int[]{r.getInt(3),r.getInt(4),r.getInt(5),r.getInt(6),r.getInt(7),r.getInt(8),r.getInt(9)},
          Optional.ofNullable(r.getString(10)).orElse("CL")));
    }
    public List<Project> projects(){
        return db.query("""
          SELECT p.id,p.name,c.effort_minutes,c.starts_on FROM projects p LEFT JOIN capacity_project c
          ON p.id=c.project_id ORDER BY p.name,p.id
          """,(r,i)->new Project(r.getLong(1),r.getString(2),r.getObject(3,Integer.class),r.getObject(4,LocalDate.class)));
    }
    public List<Absence> absences(LocalDate start,LocalDate end){
        validateRange(start,end,366);
        return db.query("""
          SELECT id,member_id,starts_on,ends_on,kind,from_minute,to_minute FROM capacity_absence
          WHERE starts_on<=? AND ends_on>=? ORDER BY starts_on,id
          """,(r,i)->new Absence(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class),
            r.getString(5),r.getInt(6),r.getInt(7)),end,start);
    }
    List<Rule> rules(LocalDate from,LocalDate to){
        return db.query("""
          SELECT member_id,project_id,effective_date,basis,percentage FROM capacity_rule
          WHERE effective_date BETWEEN ? AND ? ORDER BY member_id,effective_date,project_id
          """,(r,i)->new Rule(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getString(4),r.getInt(5)),from,to);
    }
    @Transactional(readOnly=true)
    public Board board(LocalDate start,LocalDate end,Long onlyMember){
        validateRange(start,end,366);
        var people=members();
        if(onlyMember!=null)people=people.stream().filter(m->m.id()==onlyMember).toList();
        var projs=projects();
        var names=projs.stream().collect(Collectors.toMap(Project::id,Project::name));
        var grouped=rules(CapacityMath.monday(start),end).stream().collect(Collectors.groupingBy(r->new Key(r.memberId(),r.date(),r.basis())));
        var byPerson=absences(start,end).stream().collect(Collectors.groupingBy(Absence::memberId));
        var holiday=db.query("SELECT closed_on,region,label FROM capacity_close WHERE closed_on BETWEEN ? AND ?",
              (r,i)->new Closing(r.getObject(1,LocalDate.class),r.getString(2),r.getString(3)),start,end)
              .stream().collect(Collectors.groupingBy(Closing::date));
        var rows=new ArrayList<Person>(); var dates=start.datesUntil(end.plusDays(1)).toList();
        for(var member:people){
            var days=new ArrayList<Day>(dates.size());
            for(LocalDate d:dates){
                int work=member.minutes()[d.getDayOfWeek().getValue()-1];
                var absent=byPerson.getOrDefault(member.id(),List.of()).stream()
                     .filter(x->!d.isBefore(x.startsOn())&&!d.isAfter(x.endsOn())).toList();
                var spans=absent.stream().map(x->new CapacityMath.Span(x.fromMinute(),x.toMinute())).toList();
                String closed=holiday.getOrDefault(d,List.of()).stream()
                    .filter(x->x.region().equals("CL")||x.region().equals(member.region())).map(Closing::label).findFirst().orElse(ChileHolidays.label(d,member.region()));
                int available=closed==null?work-CapacityMath.unavailable(work,spans):0;
                String status=closed!=null?"Feriado · "+closed:work==0?"Sin jornada":available==0?"No disponible":available<work?"Disponibilidad parcial":"";
                var effective=new TreeMap<Long,Integer>();
                for(var rule:grouped.getOrDefault(new Key(member.id(),CapacityMath.monday(d),"WEEK"),List.of()))effective.put(rule.projectId(),rule.percent());
                for(var rule:grouped.getOrDefault(new Key(member.id(),d,"DAY"),List.of()))effective.put(rule.projectId(),rule.percent());
                var entries=effective.entrySet().stream().filter(x->x.getValue()>0&&names.containsKey(x.getKey())).toList();
                var mins=CapacityMath.assignmentMinutes(available,entries.stream().mapToInt(Map.Entry::getValue).toArray());
                var allocations=new ArrayList<Allocation>();
                for(int pos=0;pos<mins.length;pos++){
                    var entry=entries.get(pos); allocations.add(new Allocation(entry.getKey(),names.get(entry.getKey()),entry.getValue(),mins[pos]));
                }
                int assigned=Arrays.stream(mins).sum();
                days.add(new Day(d,available,assigned,Math.max(0,available-assigned),Math.max(0,assigned-available),status,allocations));
            }
            rows.add(new Person(member,days));
        }
        return new Board(start,end,projs,rows,dates.stream().map(LocalDate::getYear).distinct().allMatch(ChileHolidays::documented));
    }
    @Transactional
    public void setProject(long project,ProjectPlan p){
        lock("projects",project); checkDate(p.startsOn());
        if(p.effortMinutes()<=0||p.effortMinutes()>6000000)bad("Ingresa horas entre 0 y 100.000.");
        db.update("DELETE FROM capacity_project WHERE project_id=?",project);
        db.update("INSERT INTO capacity_project(project_id,effort_minutes,starts_on) VALUES(?,?,?)",project,p.effortMinutes(),p.startsOn());
    }
    @Transactional
    public void setMember(long person,int[] minutes,String region){
        lock("team_members",person);
        if(minutes==null||minutes.length!=7||Arrays.stream(minutes).anyMatch(x->x<0||x>1440)||!validRegion(region))bad("Jornada o región inválida.");
        db.update("DELETE FROM capacity_member WHERE member_id=?",person);
        db.update("INSERT INTO capacity_member VALUES (?,?,?,?,?,?,?,?,?)",person,minutes[0],minutes[1],minutes[2],minutes[3],minutes[4],minutes[5],minutes[6],region);
    }
    @Transactional
    public void close(LocalDate d,String region,String label){
        checkDate(d);
        if(!validRegion(region)||label==null||label.isBlank()||label.length()>80)bad("Nombre o región inválida.");
        db.update("DELETE FROM capacity_close WHERE closed_on=? AND region=?",d,region);
        db.update("INSERT INTO capacity_close VALUES (?,?,?)",d,region,label.trim());
    }
    @Transactional
    public void addAbsence(Absence a){
        lock("team_members",a.memberId()); validateRange(a.startsOn(),a.endsOn(),366);
        if(a.kind()==null||!Set.of("VACACIONES","LICENCIA","ADMINISTRATIVO","PERMISO","OTRA").contains(a.kind())
            ||a.fromMinute()<0||a.toMinute()>1440||a.toMinute()<=a.fromMinute())bad("Tramo de ausencia inválido.");
        db.update("INSERT INTO capacity_absence(member_id,starts_on,ends_on,kind,from_minute,to_minute) VALUES(?,?,?,?,?,?)",
            a.memberId(),a.startsOn(),a.endsOn(),a.kind(),a.fromMinute(),a.toMinute());
    }
    @Transactional
    public void deleteAbsence(long id){db.update("DELETE FROM capacity_absence WHERE id=?",id);}
    @Transactional
    public void setRules(long member,LocalDate date,String basis,List<RuleEdit> items){
        lock("team_members",member); checkDate(date);
        if(basis==null||!Set.of("WEEK","DAY").contains(basis)||items==null||items.size()>100)bad("Asignación inválida.");
        LocalDate key=basis.equals("WEEK")?CapacityMath.monday(date):date;
        var known=projects().stream().map(Project::id).collect(Collectors.toSet());
        var seen=new HashSet<Long>();
        for(var item:items){
            if(item==null||!known.contains(item.projectId())||!seen.add(item.projectId())||item.percent()<0||item.percent()>100)bad("Cada proyecto debe tener un porcentaje entre 0 y 100.");
        }
        if(basis.equals("WEEK")&&items.stream().mapToInt(RuleEdit::percent).sum()>100)bad("La asignación semanal no puede superar 100%.");
        db.update("DELETE FROM capacity_rule WHERE member_id=? AND effective_date=? AND basis=?",member,key,basis);
        for(var item:items)insert(member,item.projectId(),key,basis,item.percent());
        var week=board(basis.equals("WEEK")?key:date,basis.equals("WEEK")?key.plusDays(6):date,member);
        if(week.people().stream().flatMap(x->x.days().stream()).anyMatch(day->day.allocations().stream().mapToInt(Allocation::percent).sum()>100))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"El reparto de algún día suma más de 100%. Revisa sus excepciones.");
    }
    private void insert(long m,long p,LocalDate d,String b,int pct){
        db.update("INSERT INTO capacity_rule(member_id,project_id,effective_date,basis,percentage) VALUES(?,?,?,?,?)",m,p,d,b,pct);
    }
    @Transactional
    public List<CopyItem> copy(LocalDate requested,Long member,boolean commit){
        checkDate(requested);
        LocalDate target=CapacityMath.monday(requested), source=target.minusWeeks(1);
        if(commit){
            var ids=members().stream().filter(x->member==null||x.id()==member).map(Member::id).sorted().toList();
            for(long id:ids)lock("team_members",id);
        }
        var sourceRules=rules(source,source).stream().filter(r->r.basis().equals("WEEK"))
            .collect(Collectors.groupingBy(Rule::memberId));
        var targetRules=rules(target,target.plusDays(6));
        var targetWeeks=targetRules.stream().filter(x->x.basis().equals("WEEK")).map(Rule::memberId).collect(Collectors.toSet());
        var dailyRules=targetRules.stream().filter(x->x.basis().equals("DAY")).collect(Collectors.groupingBy(r->new Key(r.memberId(),r.date(),"DAY")));
        var current=board(target,target.plusDays(6),member);
        var out=new ArrayList<CopyItem>();
        for(var row:current.people()){
            long id=row.member().id(); var previous=sourceRules.getOrDefault(id,List.of());
            if(previous.isEmpty())continue;
            boolean skip=targetWeeks.contains(id); int mins=0,closed=0;
            for(var day:row.days()){
                if(day.available()==0)closed++;
                var effective=new HashMap<Long,Integer>();
                previous.forEach(rule->effective.put(rule.projectId(),rule.percent()));
                dailyRules.getOrDefault(new Key(id,day.date(),"DAY"),List.of()).forEach(rule->effective.put(rule.projectId(),rule.percent()));
                int sum=effective.values().stream().mapToInt(Integer::intValue).sum();
                if(sum>100)skip=true;
                mins+=(day.available()*sum+50)/100;
            }
            if(commit&&!skip)for(var rule:previous)insert(id,rule.projectId(),target,"WEEK",rule.percent());
            out.add(new CopyItem(id,row.member().name(),previous.size(),mins,closed,skip));
        }
        return out;
    }
    @Transactional(readOnly=true)
    public Forecast forecast(long id,LocalDate week,LocalDate through){
        checkDate(week); checkDate(through);
        var conf=projects().stream().filter(x->x.id()==id).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        LocalDate from=conf.startsOn()==null?CapacityMath.monday(week):conf.startsOn();
        LocalDate first=CapacityMath.monday(week), last=first.plusDays(6);
        var bw=board(first,last,null);
        var names=new LinkedHashMap<Long,String>();
        var weekly=new HashMap<Long,Integer>(); var totals=new HashMap<Long,Integer>();
        for(var p:bw.people()){
            int value=0;
            for(var d:p.days())for(var x:d.allocations())if(x.projectId()==id)value+=x.minutes();
            if(p.days().stream().anyMatch(d->d.allocations().stream().anyMatch(a->a.projectId()==id))){
                names.put(p.member().id(),p.member().name());weekly.put(p.member().id(),value);
            }
        }
        int target=conf.effortMinutes()==null?0:conf.effortMinutes(), remaining=target;
        LocalDate finish=null;
        if(target>0&&!through.isBefore(from)){
            validateRange(from,through,366*3);
            for(LocalDate cursor=from;!cursor.isAfter(through)&&remaining>0;){
                LocalDate end=cursor.plusDays(365); if(end.isAfter(through))end=through;
                var b=board(cursor,end,null);
                for(int i=0;i<=ChronoUnit.DAYS.between(cursor,end)&&remaining>0;i++){
                    var weights=new int[b.people().size()];
                    for(int j=0;j<weights.length;j++){
                        var person=b.people().get(j);
                        weights[j]=person.days().get(i).allocations().stream().filter(a->a.projectId()==id).mapToInt(Allocation::minutes).sum();
                    }
                    int sum=Arrays.stream(weights).sum();
                    int use=Math.min(remaining,sum);
                    var split=CapacityMath.proportional(use,weights);
                    for(int j=0;j<split.length;j++)if(split[j]>0){
                        var person=b.people().get(j).member();
                        names.putIfAbsent(person.id(),person.name());
                        totals.merge(person.id(),split[j],Integer::sum);
                    }
                    remaining-=use;
                    if(remaining==0)finish=cursor.plusDays(i);
                }
                cursor=end.plusDays(1);
            }
        }
        var contribution=names.entrySet().stream().map(e->new Contribution(e.getKey(),e.getValue(),weekly.getOrDefault(e.getKey(),0),totals.getOrDefault(e.getKey(),0))).toList();
        return new Forecast(conf,weekly.values().stream().mapToInt(Integer::intValue).sum(),target-remaining,remaining,finish,contribution);
    }
    private void lock(String table,long id){
        if(!Set.of("projects","team_members").contains(table))throw new IllegalArgumentException();
        if(db.queryForList("SELECT id FROM "+table+" WHERE id=? FOR UPDATE",Long.class,id).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Registro inexistente.");
    }
    private static boolean validRegion(String r){return r!=null&&r.matches("CL(?:-[A-Z]{2,3})?");}
    static void validateRange(LocalDate start,LocalDate end,int max){
        checkDate(start);checkDate(end);
        if(start.isAfter(end)||ChronoUnit.DAYS.between(start,end)>=max)bad("Rango fuera de los límites de planificación.");
    }
    static void checkDate(LocalDate d){if(d==null||d.getYear()<2020||d.getYear()>2100)bad("Fecha no válida.");}
    static void bad(String m){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}
}
