package com.tasktracker.capacity;

import com.tasktracker.model.Project;
import com.tasktracker.model.TeamMember;
import com.tasktracker.repository.ProjectRepository;
import com.tasktracker.repository.TeamMemberRepository;
import com.tasktracker.security.AuthTestSupport;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.*;
import javax.sql.DataSource;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.DateUtil;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:capacity;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect","spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class CapacityApiTest extends AuthTestSupport {
    @Autowired DataSource source;
    @Autowired CapacityService service;
    @Autowired MockMvc mvc;
    @Autowired ProjectRepository projects;
    @Autowired TeamMemberRepository team;
    @BeforeEach void schema(){new ResourceDatabasePopulator(new FileSystemResource("src/main/resources/db/migration/V2__capacidad.sql"),new FileSystemResource("src/main/resources/db/migration/V3__capacidad_personas.sql"),new FileSystemResource("src/main/resources/db/migration/V4__configuracion.sql"),new FileSystemResource("src/main/resources/db/migration/V9__ausencia_backup.sql")).execute(source);}
    long member(String name){return team.save(TeamMember.builder().name(name).email(name.toLowerCase()+"@example.test").build()).getId();}
    long project(String name){return projects.save(Project.builder().name(name).build()).getId();}
    LocalDate d(String s){return LocalDate.parse(s);}
    CapacityService.RuleEdit r(long p,int pct){return new CapacityService.RuleEdit(p,pct);}

    @Test void scheduleCopyKeepsExceptionsAndUsesNewWeekHolidaysAndLeave(){
        long a=member("CapAlex"),p=project("Cap A"),q=project("Cap B");
        LocalDate prior=d("2027-06-14"),target=d("2027-06-21");
        service.setRules(a,prior,"WEEK",List.of(r(p,75)));
        service.setRules(a,prior.plusDays(2),"DAY",List.of(r(p,0),r(q,100)));
        service.addAbsence(new CapacityService.Absence(0,a,target.plusDays(2),target.plusDays(2),"PERMISO",0,240,null));
        service.addAbsence(new CapacityService.Absence(0,a,target.plusDays(4),target.plusDays(4),"LICENCIA",0,1440,null));
        service.setRules(a,target.plusDays(3),"DAY",List.of(r(p,50),r(q,25)));
        var preview=service.copy(target,a,false).getFirst();
        assertEquals(954,preview.minutes()); assertEquals(4,preview.daysUnavailable());
        assertTrue(service.rules(target,target).isEmpty());
        assertFalse(service.copy(target,a,true).getFirst().alreadyPlanned());
        assertTrue(service.copy(target,a,true).getFirst().alreadyPlanned());
        var week=service.board(target,target.plusDays(6),a).people().getFirst().days();
        assertEquals(0,week.get(0).available());
        assertEquals(378,week.get(1).assigned());
        assertEquals(198,week.get(2).assigned());
        assertEquals(50,week.get(3).allocations().get(0).percent());
        assertTrue(week.get(2).allocations().stream().noneMatch(x->x.projectId()==q));
        assertEquals(0,week.get(4).assigned());
        assertEquals(2,week.get(3).allocations().size());
    }
    @Test void forecastDistributesLastRemainderAndNeverInventsCapacity(){
        long a=member("ForecastAlex"),b=member("ForecastDani"),p=project("Forecast project");
        LocalDate starts=d("2027-01-04");
        service.setProject(p,new CapacityService.ProjectPlan(6000,starts));
        for(int n=0;n<2;n++){
            service.setRules(a,starts.plusWeeks(n),"WEEK",List.of(r(p,75)));
            service.setRules(b,starts.plusWeeks(n),"WEEK",List.of(r(p,100)));
        }
        var f=service.forecast(p,starts,starts.plusWeeks(2));
        assertEquals(6000,f.planned());assertEquals(0,f.remaining());
        assertEquals(d("2027-01-12"),f.finish());
        assertEquals(2571,f.contributions().stream().filter(x->x.memberId()==a).findFirst().orElseThrow().forecastMinutes());
        assertEquals(3429,f.contributions().stream().filter(x->x.memberId()==b).findFirst().orElseThrow().forecastMinutes());
    }
    @Test void rangeAssignmentSplitsAcrossProjectsAndFeedsTheForecastWithoutWeeklyRules(){
        long a=member("RangeRod"),p=project("Range Entel"),q=project("Range Vice");
        LocalDate from=d("2027-03-01");
        service.setRange(a,p,from,d("2027-04-30"),50);
        service.setRange(a,q,from,d("2027-03-31"),50);
        var days=service.board(from,d("2027-03-31"),a).people().getFirst().days();
        assertEquals(2,days.get(1).allocations().size());
        assertEquals(252,days.get(1).allocations().get(0).minutes());
        service.setRange(a,p,d("2027-03-10"),d("2027-03-10"),0);
        days=service.board(from,d("2027-03-31"),a).people().getFirst().days();
        assertEquals(1,days.get(9).allocations().size());
        assertEquals(2,days.get(8).allocations().size());
        assertEquals(2,days.get(10).allocations().size());
        var conflict=assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.setRange(a,p,from,from.plusDays(6),60));
        assertEquals(409,conflict.getStatusCode().value());
        assertEquals(2,service.board(from,from.plusDays(6),a).people().getFirst().days().get(1).allocations().size());
        service.setProject(p,new CapacityService.ProjectPlan(6000,from));
        var f=service.forecast(p,from,d("2027-12-31"));
        assertEquals(0,f.remaining());assertNotNull(f.finish());
    }
    @Test void editingAnAssignmentReplacesItAndKeepsTheOriginalWhenRejected() throws Exception {
        long a=member("EditRod"),p=project("Edit Entel"),q=project("Edit Soporte");
        LocalDate from=d("2027-05-03"),to=d("2027-05-14");
        service.setRange(a,p,from,to,25);service.setRange(a,q,from,to,25);
        long id=service.ranges(from,to).stream().filter(r->r.memberId()==a&&r.projectId()==p).findFirst().orElseThrow().id();
        mvc.perform(put("/api/capacity/ranges/"+id).with(owner()).with(csrf()).contentType("application/json")
            .content("{\"projectId\":"+p+",\"from\":\"2027-05-05\",\"to\":\"2027-05-07\",\"percent\":75}"))
            .andExpect(status().isNoContent());
        var edited=service.ranges(from,to).stream().filter(r->r.memberId()==a&&r.projectId()==p).toList();
        assertEquals(1,edited.size()); // no leftovers of the previous period
        assertEquals(d("2027-05-05"),edited.getFirst().startsOn());
        assertEquals(d("2027-05-07"),edited.getFirst().endsOn());
        assertEquals(75,edited.getFirst().percent());
        var conflict=assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->service.updateRange(edited.getFirst().id(),p,from,to,80));
        assertEquals(409,conflict.getStatusCode().value());
        assertEquals(75,service.ranges(from,to).stream().filter(r->r.memberId()==a&&r.projectId()==p).findFirst().orElseThrow().percent());
        var gone=assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.updateRange(id,p,from,to,10));
        assertEquals(404,gone.getStatusCode().value());
    }
    @Test void projectProgressSeparatesPastFromPlannedHoursAndFlagsOverAssignment(){
        long a=member("ProgressNico"),p=project("Progress P");
        LocalDate today=CapacityService.today(),monday=CapacityMath.monday(today);
        LocalDate before=monday.minusWeeks(3),after=monday.plusWeeks(3);
        service.setRange(a,p,before,after,100);
        // La fecha de inicio es posterior a lo asignado: lo anterior igual cuenta.
        service.setProject(p,new CapacityService.ProjectPlan(60,today));
        var days=service.board(before,after,a).people().getFirst().days();
        int past=days.stream().filter(x->x.date().isBefore(today)).mapToInt(x->x.assigned()).sum();
        int future=days.stream().filter(x->!x.date().isBefore(today)).mapToInt(x->x.assigned()).sum();
        var progress=service.overview().projects().stream().filter(x->x.projectId()==p).findFirst().orElseThrow();
        assertTrue(past>0&&future>0);
        assertEquals(past,progress.consumedMinutes());
        assertEquals(future,progress.plannedMinutes());
        assertEquals(0,progress.remainingMinutes());
        assertEquals(past+future-60,progress.excessMinutes());
        assertEquals(before,progress.startsOn());
        var contribution=progress.contributions().getFirst();
        assertEquals(past,contribution.pastMinutes());
        assertEquals(future,contribution.futureMinutes());
    }
    @Test void overloadSaysWhichDayAndProjectsAndLongPeriodsAreAllowed(){
        long a=member("OverNico"),p=project("Over Entel"),q=project("Over Soporte");
        service.setRange(a,p,d("2027-01-04"),d("2028-06-30"),75); // más de un año
        var conflict=assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->service.setRange(a,q,d("2028-03-06"),d("2028-03-10"),50));
        assertEquals(409,conflict.getStatusCode().value());
        assertEquals("OverNico quedaría en 125% el 06-03-2028 (Over Entel 75% + Over Soporte 50%). El máximo es 100%.",conflict.getReason());
    }
    @Test void removingDaysFromTheCalendarSplitsAssignmentsAndAbsences() throws Exception {
        long a=member("DaysIsa"),p=project("Days Entel"),q=project("Days Soporte");
        LocalDate monday=d("2027-08-02"),friday=d("2027-08-13");
        service.setRange(a,p,monday,friday,75);service.setRange(a,q,monday,friday,25);
        mvc.perform(delete("/api/capacity/people/"+a+"/days?from=2027-08-04&to=2027-08-04&projectId="+p).with(owner()).with(csrf())).andExpect(status().isNoContent());
        var parts=service.ranges(monday,friday).stream().filter(r->r.memberId()==a&&r.projectId()==p).toList();
        assertEquals(List.of(d("2027-08-02")+"/"+d("2027-08-03"),d("2027-08-05")+"/"+friday),parts.stream().map(r->r.startsOn()+"/"+r.endsOn()).toList());
        var day=service.board(d("2027-08-04"),d("2027-08-04"),a).people().getFirst().days().getFirst();
        assertEquals(List.of(q),day.allocations().stream().map(x->x.projectId()).toList());
        // Sin proyecto se quitan todos; el sobrante de fin de semana no queda guardado.
        service.removeDays(a,null,d("2027-08-09"),friday);
        service.setRange(a,p,d("2027-08-16"),d("2027-08-22"),50);
        service.removeDays(a,p,d("2027-08-16"),d("2027-08-20"));
        assertTrue(service.ranges(monday,d("2027-08-31")).stream().filter(r->r.memberId()==a).allMatch(r->!r.endsOn().isAfter(d("2027-08-08"))));
        service.addAbsence(new CapacityService.Absence(0,a,monday,d("2027-08-06"),"VACACIONES",0,1440,null));
        assertTrue(service.allAbsences().size()>=service.absences(monday,friday).size());
        mvc.perform(get("/api/capacity/absences").with(owner())).andExpect(status().isOk());
        long id=service.absences(monday,friday).stream().filter(x->x.memberId()==a).findFirst().orElseThrow().id();
        mvc.perform(delete("/api/capacity/absences/"+id+"/days?from=2027-08-04&to=2027-08-04").with(owner()).with(csrf())).andExpect(status().isNoContent());
        var leave=service.absences(monday,friday).stream().filter(x->x.memberId()==a).map(x->x.startsOn()+"/"+x.endsOn()+" "+x.kind()).sorted().toList();
        assertEquals(List.of("2027-08-02/2027-08-03 VACACIONES","2027-08-05/2027-08-06 VACACIONES"),leave);
    }
    @Test void anAbsenceCanNameItsBackup() throws Exception {
        long a=member("BkAna"),b=member("BkBea");
        mvc.perform(post("/api/capacity/absences").with(owner()).with(csrf()).contentType("application/json")
            .content("{\"memberId\":"+a+",\"startsOn\":\"2027-10-04\",\"endsOn\":\"2027-10-05\",\"kind\":\"VACACIONES\",\"fromMinute\":0,\"toMinute\":1440,\"backupMemberId\":"+b+"}"))
            .andExpect(status().isNoContent());
        var saved=service.allAbsences().stream().filter(x->x.memberId()==a).findFirst().orElseThrow();
        assertEquals(b,saved.backupMemberId());
        mvc.perform(put("/api/capacity/absences/"+saved.id()).with(owner()).with(csrf()).contentType("application/json")
            .content("{\"memberId\":"+a+",\"startsOn\":\"2027-10-04\",\"endsOn\":\"2027-10-05\",\"kind\":\"VACACIONES\",\"fromMinute\":0,\"toMinute\":1440,\"backupMemberId\":"+a+"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(put("/api/capacity/absences/"+saved.id()).with(owner()).with(csrf()).contentType("application/json")
            .content("{\"memberId\":"+a+",\"startsOn\":\"2027-10-04\",\"endsOn\":\"2027-10-05\",\"kind\":\"VACACIONES\",\"fromMinute\":0,\"toMinute\":1440,\"backupMemberId\":999999999}"))
            .andExpect(status().isBadRequest());
        assertEquals(b,service.allAbsences().stream().filter(x->x.id()==saved.id()).findFirst().orElseThrow().backupMemberId());
        service.removeAbsenceDays(saved.id(),d("2027-10-05"),d("2027-10-05"));
        assertEquals(b,service.allAbsences().stream().filter(x->x.memberId()==a).findFirst().orElseThrow().backupMemberId());
    }
    @Test void anAbsenceCanBeEdited() throws Exception {
        long a=member("EditAna"),b=member("EditBea");
        service.addAbsence(new CapacityService.Absence(0,a,d("2027-09-06"),d("2027-09-07"),"VACACIONES",0,1440,null));
        long id=service.allAbsences().stream().filter(x->x.memberId()==a).findFirst().orElseThrow().id();
        mvc.perform(put("/api/capacity/absences/"+id).with(owner()).with(csrf()).contentType("application/json")
            .content("{\"memberId\":"+b+",\"startsOn\":\"2027-09-08\",\"endsOn\":\"2027-09-10\",\"kind\":\"LICENCIA\",\"fromMinute\":0,\"toMinute\":240}"))
            .andExpect(status().isNoContent());
        var edited=service.allAbsences().stream().filter(x->x.id()==id).findFirst().orElseThrow();
        assertEquals(new CapacityService.Absence(id,b,d("2027-09-08"),d("2027-09-10"),"LICENCIA",0,240,null),edited);
        assertTrue(service.allAbsences().stream().noneMatch(x->x.memberId()==a));
        mvc.perform(put("/api/capacity/absences/"+id).with(owner()).with(csrf()).contentType("application/json")
            .content("{\"memberId\":"+b+",\"startsOn\":\"2027-09-10\",\"endsOn\":\"2027-09-08\",\"kind\":\"LICENCIA\",\"fromMinute\":0,\"toMinute\":240}"))
            .andExpect(status().isBadRequest());
        mvc.perform(put("/api/capacity/absences/999999999").with(owner()).with(csrf()).contentType("application/json")
            .content("{\"memberId\":"+b+",\"startsOn\":\"2027-09-08\",\"endsOn\":\"2027-09-10\",\"kind\":\"LICENCIA\",\"fromMinute\":0,\"toMinute\":240}"))
            .andExpect(status().isNotFound());
    }
    @Test void adjacentPiecesOfTheSameProjectAndPercentAreJoined(){
        long a=member("JoinEva"),p=project("Join Entel");
        LocalDate monday=d("2027-09-06"),friday=d("2027-09-17");
        service.setRange(a,p,monday,friday,75);
        service.removeDays(a,p,d("2027-09-08"),d("2027-09-08"));
        service.setRange(a,p,d("2027-09-08"),d("2027-09-08"),75);
        assertEquals(List.of("2027-09-06/2027-09-17 75"),pieces(a));
        // Otro porcentaje no se junta; al volver al mismo, sí.
        service.setRange(a,p,d("2027-09-08"),d("2027-09-08"),50);
        assertEquals(List.of("2027-09-06/2027-09-07 75","2027-09-08/2027-09-08 50","2027-09-09/2027-09-17 75"),pieces(a));
        service.setRange(a,p,d("2027-09-08"),d("2027-09-08"),75);
        // Un fin de semana entre medio no separa; un día hábil libre sí.
        service.setRange(a,p,d("2027-09-20"),d("2027-09-21"),75);
        service.setRange(a,p,d("2027-09-23"),d("2027-09-24"),75);
        assertEquals(List.of("2027-09-06/2027-09-21 75","2027-09-23/2027-09-24 75"),pieces(a));
    }
    private List<String> pieces(long member){
        return service.ranges(d("2027-09-01"),d("2027-09-30")).stream().filter(r->r.memberId()==member)
            .map(r->r.startsOn()+"/"+r.endsOn()+" "+r.percent()).sorted().toList();
    }
    @Test void overviewShowsUntilWhenEachPersonIsAssignedAndWhenTheyAreFree(){
        long a=member("OverviewNico"),b=member("OverviewFree"),c=member("OverviewNotListed"),p=project("Overview P");
        service.addToRoster(b);service.addToRoster(b);
        LocalDate start=CapacityMath.monday(CapacityService.today()).plusWeeks(1),end=start.plusDays(20);
        service.setRange(a,p,start,end,100);
        service.setProject(p,new CapacityService.ProjectPlan(60*60,start));
        var o=service.overview();
        var nico=o.people().stream().filter(x->x.member().id()==a).findFirst().orElseThrow();
        assertFalse(nico.assignedUntil().isAfter(end));assertTrue(nico.assignedUntil().isAfter(end.minusDays(4)));
        assertTrue(nico.freeFrom().isAfter(nico.assignedUntil()));assertFalse(nico.freeBeyondHorizon());
        assertEquals(1,nico.segments().size());assertEquals(100,nico.segments().getFirst().percent());
        var free=o.people().stream().filter(x->x.member().id()==b).findFirst().orElseThrow();
        assertNull(free.assignedUntil());assertEquals(CapacityService.today(),free.freeFrom());assertEquals(100,free.freePercentToday());
        assertTrue(o.people().stream().noneMatch(x->x.member().id()==c));
        assertTrue(o.others().stream().anyMatch(x->x.id()==c));
        var progress=o.projects().stream().filter(x->x.projectId()==p).findFirst().orElseThrow();
        assertEquals(0,progress.consumedMinutes());assertEquals(3600,progress.plannedMinutes()+progress.remainingMinutes()-progress.excessMinutes());
    }
    @Test void onlyAddedPeopleAreListedAndRemovalIsBlockedWhileTheyHaveAssignments(){
        long a=member("RosterAna"),b=member("RosterBeto"),p=project("Roster P");
        LocalDate today=CapacityService.today();
        assertTrue(service.board(today,today.plusDays(6),null).people().stream().noneMatch(x->x.member().id()==a||x.member().id()==b));
        service.addToRoster(a);
        assertTrue(service.board(today,today.plusDays(6),null).people().stream().anyMatch(x->x.member().id()==a));
        assertTrue(service.board(today,today.plusDays(6),null).people().stream().noneMatch(x->x.member().id()==b));
        service.setRange(a,p,today,today.plusDays(10),50);
        var blocked=assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.removeFromRoster(a));
        assertEquals(409,blocked.getStatusCode().value());
        service.setRange(a,p,today,today.plusDays(10),0);
        service.removeFromRoster(a);
        assertTrue(service.board(today,today.plusDays(6),null).people().stream().noneMatch(x->x.member().id()==a));
        service.setRange(b,p,today,today.plusDays(3),100); // assigned people show up even if never added explicitly
        assertTrue(service.board(today,today.plusDays(6),null).people().stream().anyMatch(x->x.member().id()==b));
    }
    @Test void someoneOnLeaveTodayIsNotShownAsFreeAndTheExportsNameTheAbsence() throws Exception {
        long a=member("LeaveVale");service.addToRoster(a);
        LocalDate today=CapacityService.today(),last=today.plusDays(20);
        service.addAbsence(new CapacityService.Absence(0,a,today,last,"VACACIONES",0,1440,null));
        var row=service.overview().people().stream().filter(x->x.member().id()==a).findFirst().orElseThrow();
        assertEquals("Vacaciones",row.todayStatus());
        assertTrue(row.backOn().isAfter(last));assertEquals(row.backOn(),row.freeFrom());
        assertEquals(1,row.upcoming().size());
        var person=service.board(today,last,a).people().getFirst();
        assertTrue(CapacityExcel.absences(person.member(),person.days(),service.absenceLabels()).startsWith("Vacaciones "));
        var bytes=mvc.perform(get("/api/capacity/excel/monthly?year="+today.getYear()+"&month="+today.getMonthValue()+"&memberId="+a).with(owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(bytes))){
            assertEquals("Ausencias",wb.getSheetAt(0).getRow(0).getCell(8).getStringCellValue());
        }
    }
    @Test void fourExportsRequireSessionAndDailyHasAnActualDateCellForEveryDay() throws Exception {
        long a=member("ExcelSample"),p=project("Excel Project");
        mvc.perform(get("/api/capacity/excel/daily?year=2028")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/capacity/project/"+p).with(owner()).contentType("application/json")
            .content("{\"effortMinutes\":6000,\"startsOn\":\"2028-01-03\"}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/capacity/project/"+p).with(owner()).with(csrf()).contentType("application/json")
            .content("{\"effortMinutes\":6000,\"startsOn\":\"2028-01-03\"}")).andExpect(status().isNoContent());
        mvc.perform(put("/api/capacity/people/"+a+"/assignments").with(owner()).with(csrf()).contentType("application/json")
            .content("{\"date\":\"2028-01-03\",\"basis\":\"WEEK\",\"projects\":[{\"projectId\":"+p+",\"percent\":75}]}"))
            .andExpect(status().isNoContent());
        for(String v:List.of("daily","monthly","project","annual")){
            var bytes=mvc.perform(get("/api/capacity/excel/"+v+"?year=2028&month=1&projectId="+p+"&week=2028-01-03&memberId="+a).with(owner()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andReturn().getResponse().getContentAsByteArray();
            try(var wb=new XSSFWorkbook(new ByteArrayInputStream(bytes))){
                assertNotNull(wb.getSheetAt(0).getRow(0));
                if(v.equals("daily")){
                    assertEquals("Calendario",wb.getSheetName(0));
                    var painted=wb.getSheet("Calendario").getRow(2);
                    assertEquals("ExcelSample",painted.getCell(0).getStringCellValue());
                    assertEquals("Excel Project",painted.getCell(1).getStringCellValue());
                    assertEquals(75,painted.getCell(4).getNumericCellValue()); // lunes 3 de enero
                    var days=wb.getSheet("Diaria por fecha");
                    var first=days.getRow(0);
                    assertEquals(367,first.getLastCellNum());
                    assertTrue(DateUtil.isCellDateFormatted(first.getCell(60)));
                    assertEquals(d("2028-02-29"),first.getCell(60).getLocalDateTimeCellValue().toLocalDate());
                    assertEquals(d("2028-12-31"),first.getCell(366).getLocalDateTimeCellValue().toLocalDate());
                    assertEquals(6.3,days.getRow(1).getCell(3).getNumericCellValue());
                    assertNotNull(wb.getSheet("Detalle diario"));
                }
            }
        }
    }
    @Test void projectDetailCountsHoursEvenWithoutATotalAndExportsThem() throws Exception {
        long a=member("DetailAna"),p=project("Detail P");
        LocalDate start=CapacityMath.monday(CapacityService.today()).plusWeeks(2);
        service.setRange(a,p,start,start.plusDays(11),50);
        var open=service.detail(p);
        assertNull(open.project().effortMinutes());
        assertTrue(open.future()>0);assertEquals(0,open.past());assertEquals(0,open.remaining());assertNull(open.finish());
        assertEquals(open.future(),open.members().getFirst().futureMinutes());
        assertEquals(open.future(),open.periods().getFirst().minutes());
        assertEquals(open.future(),open.months().stream().mapToInt(m->m.futureMinutes()).sum());
        assertEquals(open.future(),open.weeks().stream().mapToInt(w->w.futureMinutes()).sum());
        service.setProject(p,new CapacityService.ProjectPlan(open.future()+600,start));
        assertEquals(600,service.detail(p).remaining());
        mvc.perform(get("/api/capacity/project/"+p+"/detail").with(owner())).andExpect(status().isOk());
        var bytes=mvc.perform(get("/api/capacity/excel/project?year="+start.getYear()+"&projectId="+p).with(owner()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(bytes))){
            assertEquals(open.future()/60d,wb.getSheet("Personas").getRow(1).getCell(4).getNumericCellValue(),0.001);
            assertNotNull(wb.getSheet("Horas por mes"));assertNotNull(wb.getSheet("Períodos"));
        }
        for(String view:List.of("availability","absences"))
            mvc.perform(get("/api/capacity/excel/"+view+"?year="+start.getYear()).with(owner())).andExpect(status().isOk());
    }
    @Test void closedProjectsAreFlaggedAndLeaveTheProgressTable(){
        long p=project("Closed P");
        service.setProject(p,new CapacityService.ProjectPlan(600,d("2027-01-04")));
        var entity=projects.findById(p).orElseThrow();entity.setStatus(com.tasktracker.model.ProjectStatus.CLOSED);projects.save(entity);
        assertTrue(service.projects().stream().filter(x->x.id()==p).findFirst().orElseThrow().closed());
        assertTrue(service.overview().projects().stream().noneMatch(x->x.projectId()==p));
    }
    @Test void overlappingAbsencesAreNotCountedTwice(){
        assertEquals(300,CapacityMath.unavailable(480,List.of(new CapacityMath.Span(30,240),new CapacityMath.Span(120,330))));
        assertEquals(1,Arrays.stream(CapacityMath.assignmentMinutes(1,new int[]{50,50})).sum());
    }
}
