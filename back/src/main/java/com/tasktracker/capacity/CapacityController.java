package com.tasktracker.capacity;

import java.io.IOException;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import org.springframework.web.server.ResponseStatusException;
@RestController
@Profile("!kova") // First rollout: single-owner TaskTracker; no schema or data changes to customer instances.
@RequestMapping("/api/capacity")
public class CapacityController {
    private final CapacityService service;
    private final CapacityExcel excel;
    public CapacityController(CapacityService service,CapacityExcel excel){this.service=service;this.excel=excel;}
    @ExceptionHandler(ResponseStatusException.class) public ResponseEntity<Map<String,String>> explain(ResponseStatusException e){
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",Objects.toString(e.getReason(),"No se pudo completar la operación.")));
    }
    public record Setup(List<CapacityService.Member> people,List<CapacityService.Project> projects,LocalDate today){}
    public record MemberPlan(int[] minutes,String region){}
    public record Assignment(LocalDate date,String basis,List<CapacityService.RuleEdit> projects){}
    public record RangeEdit(long projectId,LocalDate from,LocalDate to,int percent){}
    public record Copy(LocalDate week, Long memberId, boolean confirm){}
    public record ClosedDay(LocalDate date,String region,String label){}
    @GetMapping("/setup") public Setup setup(){return new Setup(service.members(),service.projects(),CapacityService.today());}
    @GetMapping("/board") public CapacityService.Board board(@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(required=false) Long memberId){
        return service.board(from,to,memberId);
    }
    @GetMapping("/project/{id}") public CapacityService.Forecast project(@PathVariable long id,@RequestParam LocalDate week,@RequestParam LocalDate through){
        return service.forecast(id,week,through);
    }
    @GetMapping("/project/{id}/detail") public CapacityService.ProjectDetail detail(@PathVariable long id){return service.detail(id);}
    @PutMapping("/project/{id}") public ResponseEntity<Void> project(@PathVariable long id,@RequestBody CapacityService.ProjectPlan p){
        service.setProject(id,p);return ResponseEntity.noContent().build();
    }
    @PutMapping("/people/{id}/schedule") public ResponseEntity<Void> schedule(@PathVariable long id,@RequestBody MemberPlan p){
        service.setMember(id,p.minutes(),p.region());return ResponseEntity.noContent().build();
    }
    @GetMapping("/people/{id}/rules") public List<CapacityService.RuleEdit> rule(@PathVariable long id,@RequestParam LocalDate date,@RequestParam String basis){
        CapacityService.checkDate(date);
        LocalDate effective="WEEK".equals(basis)?CapacityMath.monday(date):date;
        return service.rules(effective,effective).stream().filter(r->r.memberId()==id&&r.basis().equals(basis))
              .map(r->new CapacityService.RuleEdit(r.projectId(),r.percent())).toList();
    }
    @PutMapping("/people/{id}/assignments") public ResponseEntity<Void> assignments(@PathVariable long id,@RequestBody Assignment p){
        service.setRules(id,p.date(),p.basis(),p.projects());return ResponseEntity.noContent().build();
    }
    @GetMapping("/overview") public CapacityService.Overview overview(){return service.overview();}
    @GetMapping("/people/{id}/ranges") public List<CapacityService.RangeItem> personRanges(@PathVariable long id,@RequestParam LocalDate from,@RequestParam LocalDate to){
        CapacityService.validateRange(from,to,366*3);
        return service.ranges(from,to).stream().filter(r->r.memberId()==id).toList();
    }
    @PutMapping("/people/{id}/ranges") public ResponseEntity<Void> setRange(@PathVariable long id,@RequestBody RangeEdit e){
        service.setRange(id,e.projectId(),e.from(),e.to(),e.percent());return ResponseEntity.noContent().build();
    }
    @PutMapping("/ranges/{id}") public ResponseEntity<Void> updateRange(@PathVariable long id,@RequestBody RangeEdit e){
        service.updateRange(id,e.projectId(),e.from(),e.to(),e.percent());return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/ranges/{id}") public ResponseEntity<Void> deleteRange(@PathVariable long id){service.deleteRange(id);return ResponseEntity.noContent().build();}
    @PostMapping("/roster/{memberId}") public ResponseEntity<Void> addPerson(@PathVariable long memberId){service.addToRoster(memberId);return ResponseEntity.noContent().build();}
    @DeleteMapping("/roster/{memberId}") public ResponseEntity<Void> removePerson(@PathVariable long memberId){service.removeFromRoster(memberId);return ResponseEntity.noContent().build();}
    @PostMapping("/copy-week") public List<CapacityService.CopyItem> copy(@RequestBody Copy p){return service.copy(p.week(),p.memberId(),p.confirm());}
    @GetMapping("/absences") public List<CapacityService.Absence> absences(@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to){
        return from==null&&to==null?service.allAbsences():service.absences(from,to);
    }
    @PostMapping("/absences") public ResponseEntity<Void> add(@RequestBody CapacityService.Absence a){service.addAbsence(a);return ResponseEntity.noContent().build();}
    @PutMapping("/absences/{id}") public ResponseEntity<Void> updateAbsence(@PathVariable long id,@RequestBody CapacityService.Absence a){service.updateAbsence(id,a);return ResponseEntity.noContent().build();}
    @DeleteMapping("/absences/{id}/days") public ResponseEntity<Void> removeAbsenceDays(@PathVariable long id,@RequestParam LocalDate from,@RequestParam LocalDate to){
        service.removeAbsenceDays(id,from,to);return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/people/{id}/days") public ResponseEntity<Void> removeDays(@PathVariable long id,@RequestParam LocalDate from,@RequestParam LocalDate to,@RequestParam(required=false) Long projectId){
        service.removeDays(id,projectId,from,to);return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/absences/{id}") public ResponseEntity<Void> delete(@PathVariable long id){service.deleteAbsence(id);return ResponseEntity.noContent().build();}
    @GetMapping("/holidays") public List<CapacityService.Holiday> holidays(@RequestParam int year){return service.holidays(year);}
    @DeleteMapping("/holidays") public ResponseEntity<Void> removeHoliday(@RequestParam LocalDate date,@RequestParam String region){service.removeHoliday(date,region);return ResponseEntity.noContent().build();}
    @GetMapping("/default-week") public int[] defaultWeek(){return service.defaultWeek();}
    @PutMapping("/default-week") public ResponseEntity<Void> defaultWeek(@RequestBody int[] minutes){service.setDefaultWeek(minutes);return ResponseEntity.noContent().build();}
    @DeleteMapping("/people/{id}/schedule") public ResponseEntity<Void> resetSchedule(@PathVariable long id){service.resetMember(id);return ResponseEntity.noContent().build();}
    @DeleteMapping("/project/{id}") public ResponseEntity<Void> clearProject(@PathVariable long id){service.clearProject(id);return ResponseEntity.noContent().build();}
    @PutMapping("/holidays") public ResponseEntity<Void> close(@RequestBody ClosedDay d){service.close(d.date(),d.region(),d.label());return ResponseEntity.noContent().build();}
    @GetMapping("/excel/{view}") public ResponseEntity<byte[]> download(@PathVariable String view,@RequestParam int year,
            @RequestParam(defaultValue="1") int month,
            @RequestParam(required=false) Long projectId,@RequestParam(required=false) Long memberId) throws IOException {
        if(year<2020||year>2100||month<1||month>12||!Set.of("project","monthly","daily","annual","availability","absences").contains(view))
            CapacityService.bad("Vista, mes o año inválidos.");
        byte[] result;
        if("project".equals(view)){
            if(projectId==null)CapacityService.bad("Selecciona un proyecto.");
            result=excel.project(service.detail(projectId));
        }else if("availability".equals(view)){
            result=excel.availability(service.overview());
        }else if("absences".equals(view)){
            var all=service.allAbsences().stream().filter(a->memberId==null||a.memberId()==memberId).toList();
            result=excel.absenceList(all,service.members(),service.absenceLabels(),service.holidays(year));
        }else{
            LocalDate start=LocalDate.of(year,1,1), end=start.plusYears(1).minusDays(1);
            if("monthly".equals(view)){start=LocalDate.of(year,month,1);end=start.plusMonths(1).minusDays(1);}
            var b=service.board(start,end,memberId);
            if(b.people().size()>200)CapacityService.bad("Selecciona una persona para exportar un equipo de este tamaño.");
            result=excel.render(view,b,service.absenceStyles(),CapacityService.today());
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=tasktracker-capacidad-"+view+"-"+year+".xlsx")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).body(result);
    }
}
