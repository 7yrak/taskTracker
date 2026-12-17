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
    // 42 h semanales (Ley 21.561, desde abril de 2026): 8 h 24 min de lunes a viernes. Editable por persona.
    static final int[] DEFAULT={504,504,504,504,504,0,0};
    /** Nombres vigentes de los tipos de ausencia (mantenedor de Configuración). */
    public Map<String,String> absenceLabels(){
        var labels=new HashMap<String,String>();
        db.query("SELECT code,label FROM catalog_option WHERE catalog='ABSENCE_TYPE'",r->{labels.put(r.getString(1),r.getString(2));});
        return labels;
    }
    public int[] defaultWeek(){
        return db.query("SELECT mon,tue,wed,thu,fri,sat,sun FROM capacity_default_week WHERE id=1",
            (r,i)->new int[]{r.getInt(1),r.getInt(2),r.getInt(3),r.getInt(4),r.getInt(5),r.getInt(6),r.getInt(7)})
            .stream().findFirst().orElse(DEFAULT.clone());
    }
    @Transactional
    public void setDefaultWeek(int[] m){
        if(m==null||m.length!=7||Arrays.stream(m).anyMatch(x->x<0||x>1440))bad("Jornada inválida.");
        db.update("DELETE FROM capacity_default_week");
        db.update("INSERT INTO capacity_default_week VALUES(1,?,?,?,?,?,?,?)",m[0],m[1],m[2],m[3],m[4],m[5],m[6]);
    }
    @Transactional
    public void resetMember(long person){lock("team_members",person);db.update("DELETE FROM capacity_member WHERE member_id=?",person);}
    @Transactional
    public void clearProject(long project){lock("projects",project);db.update("DELETE FROM capacity_project WHERE project_id=?",project);}
    @Transactional
    public void removeHoliday(LocalDate date,String region){checkDate(date);db.update("DELETE FROM capacity_close WHERE closed_on=? AND region=?",date,region);}
    private final JdbcTemplate db;
    public CapacityService(JdbcTemplate db){this.db=db;}
    public record Member(long id,String name,int[] minutes,String region,boolean active){}
    public record Project(long id,String name,Integer effortMinutes,LocalDate startsOn,boolean closed){}
    public record Rule(long memberId,long projectId,LocalDate date,String basis,int percent){}
    record Key(long member,LocalDate date,String basis){}
    public record Absence(long id,long memberId,LocalDate startsOn,LocalDate endsOn,String kind,int fromMinute,int toMinute,Long backupMemberId){}
    record Closing(LocalDate date,String region,String label){}
    public record Allocation(long projectId,String project,int percent,int minutes){}
    public record Day(LocalDate date,int available,int assigned,int free,int overload,String status,List<Allocation> allocations,List<String> absences,int away){}
    public record Person(Member member,List<Day> days){}
    public record Board(LocalDate start,LocalDate end,List<Project> projects,List<Person> people,boolean calendarDocumented,Map<String,String> absenceLabels){}
    public record CopyItem(long memberId,String name,int rules,int minutes,int daysUnavailable,boolean alreadyPlanned){}
    public record ProjectPlan(int effortMinutes,LocalDate startsOn){}
    public record RuleEdit(long projectId,int percent){}
    public record RangeItem(long id,long memberId,long projectId,LocalDate startsOn,LocalDate endsOn,int percent){}
    public record Segment(long projectId,String project,LocalDate startsOn,LocalDate endsOn,int percent){}
    public record Availability(Member member,LocalDate assignedUntil,LocalDate freeFrom,boolean freeBeyondHorizon,int freePercentToday,
                               int availableMinutes30,int freeMinutes30,List<Segment> segments,
                               String todayStatus,LocalDate backOn,List<Absence> upcoming){}
    /** consumed: asignado hasta ayer; planned: de hoy en adelante; remaining: sin asignar; excess: asignado sobre las horas totales. */
    public record ProjectProgress(long projectId,String name,int effortMinutes,LocalDate startsOn,int consumedMinutes,int plannedMinutes,
                                  int remainingMinutes,int excessMinutes,LocalDate finish,List<Contribution> contributions){}
    public record Overview(LocalDate today,LocalDate horizonEnd,List<Availability> people,List<ProjectProgress> projects,List<Member> others){}
    public record Forecast(Project project,int assignedInWeek,int planned,int remaining,LocalDate finish,int past,int future,List<Contribution> contributions){}
    public record Contribution(long memberId,String name,int weeklyMinutes,int forecastMinutes,int pastMinutes,int futureMinutes){}
    public record MemberHours(long memberId,String name,int pastMinutes,int futureMinutes,int percentToday){}
    public record MonthHours(String month,int pastMinutes,int futureMinutes,Map<Long,Integer> byMember){}
    public record WeekHours(LocalDate week,int pastMinutes,int futureMinutes){}
    public record Period(long rangeId,long memberId,String name,LocalDate startsOn,LocalDate endsOn,int percent,int minutes){}
    /** Todo lo de un proyecto: horas consumidas y planificadas por persona, mes y semana, aunque no tenga horas totales. */
    public record ProjectDetail(Project project,LocalDate today,int past,int future,int remaining,int excess,LocalDate finish,int fullWeekMinutes,
                                List<MemberHours> members,List<MonthHours> months,List<WeekHours> weeks,List<Period> periods){}
    public record Style(String letter,String color){}
    public Map<String,Style> absenceStyles(){
        var styles=new HashMap<String,Style>();
        db.query("SELECT code,letter,color FROM catalog_option WHERE catalog='ABSENCE_TYPE'",r->{styles.put(r.getString(1),new Style(r.getString(2),r.getString(3)));});
        return styles;
    }
    @Transactional(readOnly=true)
    public ProjectDetail detail(long id){
        var conf=projects().stream().filter(x->x.id()==id).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Proyecto inexistente."));
        LocalDate today=today(), last=lastAssigned(id);
        var ranges=db.query("SELECT id,member_id,project_id,starts_on,ends_on,percentage FROM capacity_range WHERE project_id=? ORDER BY starts_on,member_id",
            (r,i)->new RangeItem(r.getLong(1),r.getLong(2),r.getLong(3),r.getObject(4,LocalDate.class),r.getObject(5,LocalDate.class),r.getInt(6)),id);
        var names=members().stream().collect(Collectors.toMap(Member::id,Member::name));
        var past=new HashMap<Long,Integer>(); var future=new HashMap<Long,Integer>(); var percentToday=new HashMap<Long,Integer>();
        var months=new TreeMap<String,int[]>(); var byMonth=new HashMap<String,Map<Long,Integer>>();
        var weeks=new TreeMap<LocalDate,int[]>(); var byRange=new HashMap<Long,Integer>(); var involved=new LinkedHashSet<Long>();
        int target=conf.effortMinutes()==null?0:conf.effortMinutes(), used=0;
        LocalDate finish=null;
        LocalDate from=countingStart(id,last==null?today:last);
        if(last!=null){
            validateRange(from,last,366*8);
            for(LocalDate cursor=from;!cursor.isAfter(last);cursor=cursor.plusDays(366)){
                LocalDate end=cursor.plusDays(365).isAfter(last)?last:cursor.plusDays(365);
                var b=board(cursor,end,null);
                for(int i=0;i<=ChronoUnit.DAYS.between(cursor,end);i++){
                    LocalDate date=cursor.plusDays(i);
                    int slot=date.isBefore(today)?0:1;
                    var month=months.computeIfAbsent(date.toString().substring(0,7),k->new int[2]);
                    var week=weeks.computeIfAbsent(CapacityMath.monday(date),k->new int[2]);
                    for(var person:b.people())for(var a:person.days().get(i).allocations()){
                        if(a.projectId()!=id)continue;
                        long member=person.member().id();
                        involved.add(member);
                        if(date.equals(today))percentToday.put(member,a.percent());
                        if(a.minutes()==0)continue;
                        (slot==0?past:future).merge(member,a.minutes(),Integer::sum);
                        month[slot]+=a.minutes(); week[slot]+=a.minutes();
                        byMonth.computeIfAbsent(date.toString().substring(0,7),k->new HashMap<>()).merge(member,a.minutes(),Integer::sum);
                        for(var r:ranges)if(r.memberId()==member&&!date.isBefore(r.startsOn())&&!date.isAfter(r.endsOn()))byRange.merge(r.id(),a.minutes(),Integer::sum);
                        used+=a.minutes();
                        if(target>0&&finish==null&&used>=target)finish=date;
                    }
                }
            }
        }
        int done=sum(past), planned=sum(future);
        var people=involved.stream().map(m->new MemberHours(m,names.get(m),past.getOrDefault(m,0),future.getOrDefault(m,0),percentToday.getOrDefault(m,0)))
            .sorted(Comparator.comparing(MemberHours::name)).toList();
        int[] base=defaultWeek();
        return new ProjectDetail(conf,today,done,planned,Math.max(0,target-done-planned),target>0?Math.max(0,done+planned-target):0,finish,Arrays.stream(base).sum(),people,
            months.entrySet().stream().map(e->new MonthHours(e.getKey(),e.getValue()[0],e.getValue()[1],byMonth.getOrDefault(e.getKey(),Map.of()))).toList(),
            weeks.entrySet().stream().map(e->new WeekHours(e.getKey(),e.getValue()[0],e.getValue()[1])).toList(),
            ranges.stream().map(r->new Period(r.id(),r.memberId(),names.get(r.memberId()),r.startsOn(),r.endsOn(),r.percent(),byRange.getOrDefault(r.id(),0))).toList());
    }
    static LocalDate today(){return LocalDate.now(CHILE);}
    public List<Member> members(){
        int[] base=defaultWeek();
        return db.query("""
          SELECT m.id,m.name,c.mon,c.tue,c.wed,c.thu,c.fri,c.sat,c.sun,c.region,m.active
          FROM team_members m LEFT JOIN capacity_member c ON m.id=c.member_id ORDER BY m.name,m.id
          """,(r,i)->new Member(r.getLong(1),r.getString(2),
          r.getObject(3)==null?base.clone():new int[]{r.getInt(3),r.getInt(4),r.getInt(5),r.getInt(6),r.getInt(7),r.getInt(8),r.getInt(9)},
          Optional.ofNullable(r.getString(10)).orElse("CL"),r.getBoolean(11)));
    }
    public List<Project> projects(){
        return db.query("""
          SELECT p.id,p.name,c.effort_minutes,c.starts_on,p.status FROM projects p LEFT JOIN capacity_project c
          ON p.id=c.project_id ORDER BY p.name,p.id
          """,(r,i)->new Project(r.getLong(1),r.getString(2),r.getObject(3,Integer.class),r.getObject(4,LocalDate.class),"CLOSED".equals(r.getString(5))));
    }
    /** Registro completo de ausencias, sin límite de fechas. */
    public List<Absence> allAbsences(){
        return db.query("SELECT id,member_id,starts_on,ends_on,kind,from_minute,to_minute,backup_member_id FROM capacity_absence ORDER BY starts_on DESC,id DESC",
            (r,i)->new Absence(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class),
                r.getString(5),r.getInt(6),r.getInt(7),r.getObject(8,Long.class)));
    }
    public List<Absence> absences(LocalDate start,LocalDate end){
        validateRange(start,end,366);
        return db.query("""
          SELECT id,member_id,starts_on,ends_on,kind,from_minute,to_minute,backup_member_id FROM capacity_absence
          WHERE starts_on<=? AND ends_on>=? ORDER BY starts_on,id
          """,(r,i)->new Absence(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class),
            r.getString(5),r.getInt(6),r.getInt(7),r.getObject(8,Long.class)),end,start);
    }
    List<Rule> rules(LocalDate from,LocalDate to){
        return db.query("""
          SELECT member_id,project_id,effective_date,basis,percentage FROM capacity_rule
          WHERE effective_date BETWEEN ? AND ? ORDER BY member_id,effective_date,project_id
          """,(r,i)->new Rule(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getString(4),r.getInt(5)),from,to);
    }
    public List<RangeItem> ranges(LocalDate from,LocalDate to){
        return db.query("""
          SELECT id,member_id,project_id,starts_on,ends_on,percentage FROM capacity_range
          WHERE starts_on<=? AND ends_on>=? ORDER BY id
          """,(r,i)->new RangeItem(r.getLong(1),r.getLong(2),r.getLong(3),r.getObject(4,LocalDate.class),r.getObject(5,LocalDate.class),r.getInt(6)),to,from);
    }
    @Transactional(readOnly=true)
    public Board board(LocalDate start,LocalDate end,Long onlyMember){
        validateRange(start,end,366);
        var everyone=members();
        var absenceNames=absenceLabels();
        var projs=projects();
        var names=projs.stream().collect(Collectors.toMap(Project::id,Project::name));
        var grouped=rules(CapacityMath.monday(start),end).stream().collect(Collectors.groupingBy(r->new Key(r.memberId(),r.date(),r.basis())));
        var rangesByPerson=ranges(start,end).stream().collect(Collectors.groupingBy(RangeItem::memberId));
        // Only people added to the planner appear, plus anyone who already has assignments in this window.
        var shown=new HashSet<Long>();
        if(onlyMember!=null)shown.add(onlyMember);
        else{shown.addAll(roster());shown.addAll(rangesByPerson.keySet());grouped.keySet().forEach(k->shown.add(k.member()));}
        var people=everyone.stream().filter(m->shown.contains(m.id())).toList();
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
                List<String> kinds=closed==null&&work>0?absent.stream().map(Absence::kind).distinct().toList():List.of();
                String status=closed!=null?"Feriado · "+closed:work==0?"Sin jornada":kinds.isEmpty()?"":
                    kinds.stream().map(k->absenceNames.getOrDefault(k,k)).collect(Collectors.joining(", "))+(available>0?" (parcial)":"");
                var effective=new TreeMap<Long,Integer>();
                for(var range:rangesByPerson.getOrDefault(member.id(),List.of()))
                    if(!d.isBefore(range.startsOn())&&!d.isAfter(range.endsOn()))effective.put(range.projectId(),range.percent());
                for(var rule:grouped.getOrDefault(new Key(member.id(),CapacityMath.monday(d),"WEEK"),List.of()))effective.put(rule.projectId(),rule.percent());
                for(var rule:grouped.getOrDefault(new Key(member.id(),d,"DAY"),List.of()))effective.put(rule.projectId(),rule.percent());
                var entries=effective.entrySet().stream().filter(x->x.getValue()>0&&names.containsKey(x.getKey())).toList();
                var mins=CapacityMath.assignmentMinutes(available,entries.stream().mapToInt(Map.Entry::getValue).toArray());
                var allocations=new ArrayList<Allocation>();
                for(int pos=0;pos<mins.length;pos++){
                    var entry=entries.get(pos); allocations.add(new Allocation(entry.getKey(),names.get(entry.getKey()),entry.getValue(),mins[pos]));
                }
                int assigned=Arrays.stream(mins).sum();
                days.add(new Day(d,available,assigned,Math.max(0,available-assigned),Math.max(0,assigned-available),status,allocations,kinds,kinds.isEmpty()?0:work-available));
            }
            rows.add(new Person(member,days));
        }
        return new Board(start,end,projs,rows,dates.stream().map(LocalDate::getYear).distinct().allMatch(ChileHolidays::documented),absenceNames);
    }
    public List<Long> roster(){return db.queryForList("SELECT member_id FROM capacity_roster",Long.class);}
    @Transactional
    public void addToRoster(long member){
        lock("team_members",member);
        if(db.queryForObject("SELECT count(*) FROM capacity_roster WHERE member_id=?",Integer.class,member)==0)
            db.update("INSERT INTO capacity_roster(member_id) VALUES(?)",member);
    }
    /** Removing is blocked while the person still has assignments from today on, so nothing silently drops out of a project's hours. */
    @Transactional
    public void removeFromRoster(long member){
        lock("team_members",member);
        var until=db.queryForList("SELECT max(ends_on) FROM capacity_range WHERE member_id=? AND ends_on>=?",LocalDate.class,member,today());
        if(!until.isEmpty()&&until.getFirst()!=null)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Todavía tiene asignaciones hasta el "+until.getFirst()+". Quita o acorta sus asignaciones antes de sacar a esa persona del planificador.");
        db.update("DELETE FROM capacity_roster WHERE member_id=?",member);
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
    public record Holiday(LocalDate date,String region,String label,boolean manual){}
    /** Feriados nacionales calculados del año, más los agregados a mano. */
    public List<Holiday> holidays(int year){
        checkDate(LocalDate.of(year,1,1));
        var list=new ArrayList<Holiday>();
        ChileHolidays.national(year).forEach((date,label)->list.add(new Holiday(date,"CL",label,false)));
        list.addAll(db.query("SELECT closed_on,region,label FROM capacity_close WHERE closed_on BETWEEN ? AND ?",
            (r,i)->new Holiday(r.getObject(1,LocalDate.class),r.getString(2),r.getString(3),true),LocalDate.of(year,1,1),LocalDate.of(year,12,31)));
        list.sort(Comparator.comparing(Holiday::date));
        return list;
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
        lock("team_members",a.memberId()); validateAbsence(a);
        db.update("INSERT INTO capacity_absence(member_id,starts_on,ends_on,kind,from_minute,to_minute,backup_member_id) VALUES(?,?,?,?,?,?,?)",
            a.memberId(),a.startsOn(),a.endsOn(),a.kind(),a.fromMinute(),a.toMinute(),a.backupMemberId());
    }
    /** Edita una ausencia registrada: persona, tipo, fechas y duración. Un tipo ya inactivo se puede conservar al editar. */
    @Transactional
    public void updateAbsence(long id,Absence a){
        var current=db.queryForList("SELECT kind FROM capacity_absence WHERE id=?",String.class,id);
        if(current.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Esa ausencia ya no existe.");
        lock("team_members",a.memberId()); validateAbsence(a,current.getFirst());
        db.update("UPDATE capacity_absence SET member_id=?,starts_on=?,ends_on=?,kind=?,from_minute=?,to_minute=?,backup_member_id=? WHERE id=?",
            a.memberId(),a.startsOn(),a.endsOn(),a.kind(),a.fromMinute(),a.toMinute(),a.backupMemberId(),id);
    }
    private void validateAbsence(Absence a){validateAbsence(a,null);}
    private void validateAbsence(Absence a,String keepKind){
        validateRange(a.startsOn(),a.endsOn(),366);
        if(a.kind()==null||db.queryForObject("SELECT COUNT(*) FROM catalog_option WHERE catalog='ABSENCE_TYPE' AND code=?"+(a.kind().equals(keepKind)?"":" AND active=TRUE"),Integer.class,a.kind())==0
            ||a.fromMinute()<0||a.toMinute()>1440||a.toMinute()<=a.fromMinute())bad("Tramo de ausencia inválido.");
        if(a.backupMemberId()!=null){
            if(a.backupMemberId()==a.memberId())bad("El backup debe ser otra persona distinta de quien se ausenta.");
            if(db.queryForObject("SELECT COUNT(*) FROM team_members WHERE id=?",Integer.class,a.backupMemberId())==0)bad("El backup indicado no existe en el equipo.");
        }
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
        LocalDate from=countingStart(id,conf.startsOn()==null?CapacityMath.monday(week):conf.startsOn());
        LocalDate first=CapacityMath.monday(week), last=first.plusDays(6);
        var bw=board(first,last,null);
        var names=new LinkedHashMap<Long,String>();
        var weekly=new HashMap<Long,Integer>(); var totals=new HashMap<Long,Integer>();
        var past=new HashMap<Long,Integer>(); var future=new HashMap<Long,Integer>(); LocalDate today=today();
        for(var p:bw.people()){
            int value=0;
            for(var d:p.days())for(var x:d.allocations())if(x.projectId()==id)value+=x.minutes();
            if(p.days().stream().anyMatch(d->d.allocations().stream().anyMatch(a->a.projectId()==id))){
                names.put(p.member().id(),p.member().name());weekly.put(p.member().id(),value);
            }
        }
        int target=conf.effortMinutes()==null?0:conf.effortMinutes(), remaining=target;
        LocalDate finish=null;
        // Después de la última asignación no queda nada que sumar.
        LocalDate lastAssigned=lastAssigned(id);
        if(lastAssigned!=null&&lastAssigned.isBefore(through))through=lastAssigned;
        if(target>0&&lastAssigned!=null&&!through.isBefore(from)){
            validateRange(from,through,366*8);
            for(LocalDate cursor=from;!cursor.isAfter(through);){
                LocalDate end=cursor.plusDays(365); if(end.isAfter(through))end=through;
                var b=board(cursor,end,null);
                for(int i=0;i<=ChronoUnit.DAYS.between(cursor,end);i++){
                    var weights=new int[b.people().size()];
                    for(int j=0;j<weights.length;j++){
                        var person=b.people().get(j);
                        weights[j]=person.days().get(i).allocations().stream().filter(a->a.projectId()==id).mapToInt(Allocation::minutes).sum();
                    }
                    var bucket=cursor.plusDays(i).isBefore(today)?past:future;
                    for(int j=0;j<weights.length;j++)if(weights[j]>0){
                        var person=b.people().get(j).member();
                        names.putIfAbsent(person.id(),person.name());
                        bucket.merge(person.id(),weights[j],Integer::sum);
                    }
                    int sum=Arrays.stream(weights).sum();
                    int use=Math.min(remaining,sum);
                    var split=CapacityMath.proportional(use,weights);
                    for(int j=0;j<split.length;j++)if(split[j]>0){
                        var person=b.people().get(j).member();
                        totals.merge(person.id(),split[j],Integer::sum);
                    }
                    remaining-=use;
                    if(use>0&&remaining==0)finish=cursor.plusDays(i);
                }
                cursor=end.plusDays(1);
            }
        }
        var contribution=names.entrySet().stream().map(e->new Contribution(e.getKey(),e.getValue(),weekly.getOrDefault(e.getKey(),0),totals.getOrDefault(e.getKey(),0),
            past.getOrDefault(e.getKey(),0),future.getOrDefault(e.getKey(),0))).toList();
        return new Forecast(conf,sum(weekly),target-remaining,remaining,finish,sum(past),sum(future),contribution);
    }
    private static int sum(Map<Long,Integer> minutes){return minutes.values().stream().mapToInt(Integer::intValue).sum();}
    /** Lo asignado antes de la fecha de inicio del proyecto también cuenta. */
    private LocalDate countingStart(long project,LocalDate configured){
        var first=db.queryForList("SELECT starts_on FROM capacity_range WHERE project_id=? UNION ALL SELECT effective_date FROM capacity_rule WHERE project_id=? AND percentage>0 ORDER BY 1",LocalDate.class,project,project);
        return !first.isEmpty()&&first.getFirst().isBefore(configured)?first.getFirst():configured;
    }
    private LocalDate lastAssigned(long project){
        LocalDate range=db.queryForObject("SELECT max(ends_on) FROM capacity_range WHERE project_id=?",LocalDate.class,project);
        LocalDate rule=db.queryForObject("SELECT max(effective_date) FROM capacity_rule WHERE project_id=? AND percentage>0",LocalDate.class,project);
        LocalDate ruled=rule==null?null:rule.plusDays(6);
        return range==null||ruled!=null&&ruled.isAfter(range)?ruled:range;
    }
    /** Assigns a percentage of one person's day to a project for a date range; percent 0 clears the project in that range. */
    @Transactional
    public void setRange(long member,long project,LocalDate from,LocalDate to,int percent){
        lock("team_members",member); lock("projects",project); validateRange(from,to,366*3);
        if(percent<0||percent>100)bad("El porcentaje debe estar entre 0 y 100.");
        release(member,project,from,to);
        if(percent==0)return; // quitar nunca se rechaza
        insertJoined(member,project,from,to,percent);
        rejectOverload(member,from,to);
    }
    /** Une la asignación nueva con las del mismo proyecto y porcentaje que quedan pegadas, para no acumular trozos. */
    private void insertJoined(long member,long project,LocalDate from,LocalDate to,int percent){
        var same=db.query("SELECT id,member_id,project_id,starts_on,ends_on,percentage FROM capacity_range WHERE member_id=? AND project_id=? AND percentage=? ORDER BY starts_on",
            (r,i)->new RangeItem(r.getLong(1),r.getLong(2),r.getLong(3),r.getObject(4,LocalDate.class),r.getObject(5,LocalDate.class),r.getInt(6)),member,project,percent);
        LocalDate start=from,end=to;
        for(int i=same.size()-1;i>=0;i--){
            var old=same.get(i);
            if(old.endsOn().isBefore(start)&&touches(member,old.endsOn(),start)&&old.startsOn().plusDays(366*3).isAfter(end)){deleteRange(old.id());start=old.startsOn();}
        }
        for(var old:same)
            if(old.startsOn().isAfter(end)&&touches(member,end,old.startsOn())&&start.plusDays(366*3).isAfter(old.endsOn())){deleteRange(old.id());end=old.endsOn();}
        insertRange(member,project,start,end,percent);
    }
    /** Dos períodos están pegados si entre ellos no hay ningún día con jornada (a lo más, una semana). */
    private boolean touches(long member,LocalDate end,LocalDate nextStart){
        return !end.plusDays(7).isBefore(nextStart)&&!hasWorkday(member,end.plusDays(1),nextStart.minusDays(1));
    }
    /** Saca un período de las asignaciones de un proyecto: la que lo contiene se parte y conserva el resto. */
    private void release(long member,long project,LocalDate from,LocalDate to){
        var overlapping=db.query("SELECT id,member_id,project_id,starts_on,ends_on,percentage FROM capacity_range WHERE member_id=? AND project_id=? AND starts_on<=? AND ends_on>=?",
            (r,i)->new RangeItem(r.getLong(1),r.getLong(2),r.getLong(3),r.getObject(4,LocalDate.class),r.getObject(5,LocalDate.class),r.getInt(6)),member,project,to,from);
        for(var old:overlapping){
            db.update("DELETE FROM capacity_range WHERE id=?",old.id());
            if(hasWorkday(member,old.startsOn(),from.minusDays(1)))insertRange(member,project,old.startsOn(),from.minusDays(1),old.percent());
            if(hasWorkday(member,to.plusDays(1),old.endsOn()))insertRange(member,project,to.plusDays(1),old.endsOn(),old.percent());
        }
    }
    /** Un sobrante que solo cae en días sin jornada (por ejemplo, un fin de semana) no se guarda. */
    private boolean hasWorkday(long member,LocalDate from,LocalDate to){
        if(from.isAfter(to))return false;
        int[] week=members().stream().filter(m->m.id()==member).findFirst().map(Member::minutes).orElseGet(this::defaultWeek);
        for(LocalDate d=from;!d.isAfter(to)&&d.isBefore(from.plusDays(7));d=d.plusDays(1))if(week[d.getDayOfWeek().getValue()-1]>0)return true;
        return false;
    }
    /** Quita días de las asignaciones de una persona; sin proyecto, de todos. */
    @Transactional
    public void removeDays(long member,Long project,LocalDate from,LocalDate to){
        lock("team_members",member); validateRange(from,to,366*3);
        var affected=project!=null?List.of(project):db.queryForList("SELECT DISTINCT project_id FROM capacity_range WHERE member_id=? AND starts_on<=? AND ends_on>=?",Long.class,member,to,from);
        for(long id:affected)release(member,id,from,to);
    }
    /** Quita días de una ausencia y conserva el resto con el mismo tipo y horario. */
    @Transactional
    public void removeAbsenceDays(long id,LocalDate from,LocalDate to){
        validateRange(from,to,366*3);
        var found=db.query("SELECT id,member_id,starts_on,ends_on,kind,from_minute,to_minute,backup_member_id FROM capacity_absence WHERE id=?",
            (r,i)->new Absence(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class),r.getString(5),r.getInt(6),r.getInt(7),r.getObject(8,Long.class)),id);
        if(found.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Esa ausencia ya no existe.");
        var old=found.getFirst();
        if(old.startsOn().isAfter(to)||old.endsOn().isBefore(from))return;
        lock("team_members",old.memberId());
        deleteAbsence(id);
        if(hasWorkday(old.memberId(),old.startsOn(),from.minusDays(1)))insertAbsence(old,old.startsOn(),from.minusDays(1));
        if(hasWorkday(old.memberId(),to.plusDays(1),old.endsOn()))insertAbsence(old,to.plusDays(1),old.endsOn());
    }
    private void insertAbsence(Absence a,LocalDate from,LocalDate to){
        db.update("INSERT INTO capacity_absence(member_id,starts_on,ends_on,kind,from_minute,to_minute,backup_member_id) VALUES(?,?,?,?,?,?,?)",a.memberId(),from,to,a.kind(),a.fromMinute(),a.toMinute(),a.backupMemberId());
    }
    /** El tablero admite un año por consulta; un período más largo se revisa por tramos. */
    private void rejectOverload(long member,LocalDate from,LocalDate to){
        for(LocalDate cursor=from;!cursor.isAfter(to);cursor=cursor.plusDays(366)){
            LocalDate end=cursor.plusDays(365).isAfter(to)?to:cursor.plusDays(365);
            for(var person:board(cursor,end,member).people())for(var day:person.days()){
                int total=day.allocations().stream().mapToInt(Allocation::percent).sum();
                if(total<=100)continue;
                var detail=day.allocations().stream().filter(a->a.percent()>0).map(a->a.project()+" "+a.percent()+"%").collect(Collectors.joining(" + "));
                throw new ResponseStatusException(HttpStatus.CONFLICT,person.member().name()+" quedaría en "+total+"% el "
                    +day.date().format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy"))+" ("+detail+"). El máximo es 100%.");
            }
        }
    }
    /** Replaces one assignment: its old period and project are released before applying the new values. */
    @Transactional
    public void updateRange(long id,long project,LocalDate from,LocalDate to,int percent){
        if(percent<1||percent>100)bad("El porcentaje debe estar entre 1 y 100.");
        var owner=db.queryForList("SELECT member_id FROM capacity_range WHERE id=?",Long.class,id);
        if(owner.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Esa asignación ya no existe.");
        lock("team_members",owner.getFirst());
        deleteRange(id);
        setRange(owner.getFirst(),project,from,to,percent);
    }
    @Transactional
    public void deleteRange(long id){db.update("DELETE FROM capacity_range WHERE id=?",id);}
    private void insertRange(long m,long p,LocalDate from,LocalDate to,int pct){
        db.update("INSERT INTO capacity_range(member_id,project_id,starts_on,ends_on,percentage) VALUES(?,?,?,?,?)",m,p,from,to,pct);
    }
    /** Who is assigned until when, when they become free, and how far each project's hours have been consumed. */
    @Transactional(readOnly=true)
    public Overview overview(){
        LocalDate today=today(), end=today.plusDays(364);
        var board=board(today,end,null);
        var leave=absences(today,end).stream().collect(Collectors.groupingBy(Absence::memberId));
        var people=new ArrayList<Availability>();
        for(var person:board.people()){
            var open=new LinkedHashMap<Long,Segment>();
            var segments=new ArrayList<Segment>();
            LocalDate until=null;
            int avail30=0,free30=0;
            for(int i=0;i<person.days().size();i++){
                var day=person.days().get(i);
                if(i<30){avail30+=day.available();free30+=day.free();}
                if(day.available()==0)continue; // weekends, holidays and leave do not break an assignment
                var present=new HashSet<Long>();
                for(var a:day.allocations()){
                    if(a.percent()<=0)continue;
                    present.add(a.projectId());
                    var seg=open.get(a.projectId());
                    if(seg!=null&&seg.percent()==a.percent())open.put(a.projectId(),new Segment(seg.projectId(),seg.project(),seg.startsOn(),day.date(),seg.percent()));
                    else{
                        if(seg!=null)segments.add(seg);
                        open.put(a.projectId(),new Segment(a.projectId(),a.project(),day.date(),day.date(),a.percent()));
                    }
                    until=day.date();
                }
                for(var id:new ArrayList<>(open.keySet()))if(!present.contains(id))segments.add(open.remove(id));
            }
            segments.addAll(open.values());
            segments.sort(Comparator.comparing(Segment::startsOn).thenComparing(Segment::project));
            var upcoming=leave.getOrDefault(person.member().id(),List.of());
            var now=upcoming.stream().filter(a->!a.startsOn().isAfter(today)).toList();
            var fullToday=now.stream().filter(a->a.fromMinute()==0&&a.toMinute()==1440).findFirst();
            var current=person.days().getFirst();
            String todayStatus=fullToday.map(a->board.absenceLabels().getOrDefault(a.kind(),a.kind()))
                .orElse(!now.isEmpty()?board.absenceLabels().getOrDefault(now.getFirst().kind(),now.getFirst().kind())+" (parcial)"
                    :current.status().startsWith("Feriado")?"Feriado":current.available()==0?"Sin jornada":"");
            var firstOpen=person.days().stream().filter(d->d.available()>0).map(Day::date).findFirst().orElse(null);
            LocalDate backOn=fullToday.isPresent()?firstOpen:null;
            LocalDate freeFrom=today; boolean beyond=false;
            if(until!=null){
                freeFrom=null;
                for(var day:person.days())if(day.date().isAfter(until)&&day.available()>0){freeFrom=day.date();break;}
                beyond=freeFrom==null;
            }else if(fullToday.isPresent()||person.days().stream().anyMatch(d->!d.absences().isEmpty()&&(firstOpen==null||d.date().isBefore(firstOpen)))){
                // Sin asignaciones pero ausente: no está disponible hasta que vuelve.
                freeFrom=firstOpen; beyond=firstOpen==null;
            }
            int freePct=Math.max(0,100-current.allocations().stream().mapToInt(Allocation::percent).sum());
            people.add(new Availability(person.member(),until,freeFrom,beyond,freePct,avail30,free30,segments,todayStatus,backOn,upcoming));
        }
        var progress=new ArrayList<ProjectProgress>();
        for(var project:board.projects()){
            if(project.closed()||project.effortMinutes()==null||project.effortMinutes()<=0)continue;
            LocalDate from=countingStart(project.id(),project.startsOn()==null?today:project.startsOn());
            var full=forecast(project.id(),today,(from.isAfter(today)?from:today).plusDays(730));
            progress.add(new ProjectProgress(project.id(),project.name(),project.effortMinutes(),from,full.past(),full.future(),full.remaining(),
                Math.max(0,full.past()+full.future()-project.effortMinutes()),full.finish(),full.contributions()));
        }
        var shownIds=board.people().stream().map(x->x.member().id()).collect(Collectors.toSet());
        var others=members().stream().filter(m->m.active()&&!shownIds.contains(m.id())).toList();
        return new Overview(today,end,people,progress,others);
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
