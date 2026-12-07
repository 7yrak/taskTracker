package com.tasktracker.catalog;

import java.text.Normalizer;
import java.util.*;
import com.tasktracker.model.*;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Opciones editables de los selectores. Todas las listas admiten valores nuevos; los de fábrica tienen
 * lógica asociada, así que se renombran u ocultan pero no se borran. */
@Service
public class CatalogService {
    public record Option(String catalog,String code,String label,String color,String letter,int sortOrder,boolean active,boolean builtin){}
    public record Edit(String label,String color,String letter,Integer sortOrder,Boolean active){}

    /** Listas cuyos valores se pueden borrar todos. */
    static final Set<String> OPEN=Set.of("ABSENCE_TYPE","ROLE");
    private static final Map<String,Class<? extends OpenCode>> TYPES=Map.of(
        "PROJECT_STATUS",ProjectStatus.class,"TASK_STATUS",TaskStatus.class,"PRIORITY",TaskPriority.class,
        "INCIDENT_STATUS",IncidentStatus.class,"ENVIRONMENT",IncidentEnvironment.class,"REMINDER_STATUS",ReminderStatus.class);
    private static final Map<String,Set<String>> FACTORY=Map.of(
        "PROJECT_STATUS",Set.of("INITIATED","PLANNING","IN_PROGRESS","ON_HOLD","MONITORING","COMPLETED","CLOSED"),
        "TASK_STATUS",Set.of("TODO","IN_PROGRESS","IN_REVIEW","DONE","BLOCKED","STOPPED"),
        "PRIORITY",Set.of("LOW","MEDIUM","HIGH","CRITICAL"),
        "INCIDENT_STATUS",Set.of("REGISTERED","DEVELOPMENT","CERT","QA_APPROVED","UAT","CLIENT_APPROVED","CLOSED","CANCELLED"),
        "ENVIRONMENT",Set.of("DESA","CERT","UAT","PROD"),"REMINDER_STATUS",Set.of("PENDING","IN_PROGRESS","COMPLETED","OVERDUE"),
        "EVIDENCE_TYPE",Set.of("INCIDENT","CORRECTION"));
    /** Restricciones antiguas de la base que solo aceptan los valores de fábrica (se intentan quitar al arrancar). */
    private static final Map<String,List<String>> CHECKS=Map.of(
        "PROJECT_STATUS",List.of("projects_status_check"),"TASK_STATUS",List.of("tasks_status_check"),
        "PRIORITY",List.of("tasks_priority_check","incidents_priority_check"),
        "INCIDENT_STATUS",List.of("incidents_status_check","incident_events_from_status_check","incident_events_to_status_check"),
        "ENVIRONMENT",List.of("incidents_detected_environment_check"),"REMINDER_STATUS",List.of("reminders_status_check"));
    /** Valores que el sistema asigna solo: no se pueden ocultar. */
    private static final Set<String> REQUIRED=Set.of("PROJECT_STATUS:INITIATED","PROJECT_STATUS:IN_PROGRESS","PROJECT_STATUS:COMPLETED",
        "TASK_STATUS:TODO","TASK_STATUS:DONE","PRIORITY:MEDIUM","REMINDER_STATUS:PENDING","REMINDER_STATUS:COMPLETED",
        "ENVIRONMENT:DESA","EVIDENCE_TYPE:INCIDENT");
    private static final Map<String,List<String>> USAGE=Map.of(
        "PROJECT_STATUS",List.of("projects.status"),"TASK_STATUS",List.of("tasks.status"),
        "INCIDENT_STATUS",List.of("incidents.status","incident_events.from_status","incident_events.to_status"),
        "PRIORITY",List.of("tasks.priority","incidents.priority"),"ENVIRONMENT",List.of("incidents.detected_environment"),
        "REMINDER_STATUS",List.of("reminders.status"),"EVIDENCE_TYPE",List.of("incident_attachments.category"),
        "ABSENCE_TYPE",List.of("capacity_absence.kind"),"ROLE",List.of("team_members.role"));

    private final JdbcTemplate db;
    public CatalogService(JdbcTemplate db){this.db=db;}

    /** Quita las restricciones antiguas. Si el usuario de la aplicación no es dueño de la tabla, queda como está y
     * Configuración avisa al intentar agregar (ver docs/catalogos.md). */
    @EventListener(ApplicationReadyEvent.class)
    public void start(){
        for(var list:CHECKS.values())for(String check:list){
            String table=check.startsWith("incident_events")?"incident_events":check.substring(0,check.indexOf('_'));
            try{db.execute("ALTER TABLE IF EXISTS "+table+" DROP CONSTRAINT IF EXISTS "+check);}
            catch(org.springframework.dao.DataAccessException e){
                org.slf4j.LoggerFactory.getLogger(CatalogService.class).warn("No se pudo quitar {}: {}",check,e.getMostSpecificCause().getMessage());
            }
        }
        register();
    }
    public void register(){
        try{
            var options=all();
            TYPES.forEach((catalog,type)->{
                var codes=new HashMap<String,Integer>();
                options.stream().filter(o->o.catalog().equals(catalog)).forEach(o->codes.put(o.code(),o.sortOrder()));
                OpenCode.register(type,codes);
            });
        }catch(org.springframework.dao.DataAccessException e){
            // Sin la tabla del mantenedor solo existen los valores de fábrica.
        }
    }
    public static boolean builtin(String catalog,String code){return FACTORY.getOrDefault(catalog,Set.of()).contains(code);}

    public List<Option> all(){
        return db.query("SELECT catalog,code,label,color,letter,sort_order,active FROM catalog_option ORDER BY catalog,sort_order,label",
            (r,i)->new Option(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getInt(6),r.getBoolean(7),builtin(r.getString(1),r.getString(2))));
    }

    @Transactional
    public void add(String catalog,Edit edit){
        if(!OPEN.contains(catalog)&&!FACTORY.containsKey(catalog))fail(HttpStatus.NOT_FOUND,"Esa lista no existe.");
        for(String check:CHECKS.getOrDefault(catalog,List.of()))
            if(db.queryForObject("SELECT COUNT(*) FROM information_schema.table_constraints WHERE lower(constraint_name)=?",Integer.class,check)>0)
                fail(HttpStatus.CONFLICT,"La base de datos todavía limita esta lista. Hay que quitar la restricción "+check+" (ver back/docs/catalogos.md).");
        String label=label(edit.label());
        uniqueLabel(catalog,label,null);
        String code=catalog.equals("ROLE")?label:code(catalog,label);
        if(label.length()>60&&catalog.equals("ROLE"))fail(HttpStatus.BAD_REQUEST,"El rol admite hasta 60 caracteres.");
        int next=db.queryForObject("SELECT COALESCE(MAX(sort_order),0)+1 FROM catalog_option WHERE catalog=?",Integer.class,catalog);
        db.update("INSERT INTO catalog_option(catalog,code,label,color,letter,sort_order,active) VALUES(?,?,?,?,?,?,TRUE)",
            catalog,code,label,color(edit.color()),letter(edit.letter(),label),edit.sortOrder()==null?next:edit.sortOrder());
        register();
    }

    @Transactional
    public void update(String catalog,String code,Edit edit){
        var current=find(catalog,code);
        String label=edit.label()==null?current.label():label(edit.label());
        uniqueLabel(catalog,label,code);
        boolean active=edit.active()==null?current.active():edit.active();
        if(!active&&current.active()&&!OPEN.contains(catalog)){
            if(catalog.equals("INCIDENT_STATUS")&&builtin(catalog,code)||REQUIRED.contains(catalog+":"+code))
                fail(HttpStatus.CONFLICT,"El sistema usa este valor automáticamente: se puede renombrar, pero no ocultar.");
            int used=usage(catalog,code);
            if(used>0)fail(HttpStatus.CONFLICT,"No se puede ocultar porque está en uso (registros: "+used+"). Cámbialos primero.");
        }
        String newCode=code;
        if(catalog.equals("ROLE")&&!label.equals(code)){
            if(label.length()>60)fail(HttpStatus.BAD_REQUEST,"El rol admite hasta 60 caracteres.");
            newCode=label;
            db.update("UPDATE team_members SET role=? WHERE role=?",label,code);
        }
        db.update("UPDATE catalog_option SET code=?,label=?,color=?,letter=?,sort_order=?,active=? WHERE catalog=? AND code=?",
            newCode,label,edit.color()==null?current.color():color(edit.color()),edit.letter()==null?current.letter():letter(edit.letter(),label),
            edit.sortOrder()==null?current.sortOrder():edit.sortOrder(),active,catalog,code);
        register();
    }

    @Transactional
    public void delete(String catalog,String code){
        if(builtin(catalog,code))fail(HttpStatus.BAD_REQUEST,"Este valor es del sistema: no se puede borrar, solo renombrar u ocultar.");
        find(catalog,code);
        int used=usage(catalog,code);
        if(used>0)fail(HttpStatus.CONFLICT,"No se puede borrar porque está en uso (registros: "+used+"). Puedes ocultarlo.");
        db.update("DELETE FROM catalog_option WHERE catalog=? AND code=?",catalog,code);
        register();
    }

    private Option find(String catalog,String code){
        return all().stream().filter(o->o.catalog().equals(catalog)&&o.code().equals(code)).findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Esa opción no existe."));
    }
    private int usage(String catalog,String code){
        int total=0;
        for(String column:USAGE.getOrDefault(catalog,List.of())){
            String[] parts=column.split("\\.");
            total+=db.queryForObject("SELECT COUNT(*) FROM "+parts[0]+" WHERE "+parts[1]+"=?",Integer.class,code);
        }
        return total;
    }
    private void uniqueLabel(String catalog,String label,String except){
        if(all().stream().anyMatch(o->o.catalog().equals(catalog)&&o.label().equalsIgnoreCase(label)&&!o.code().equals(except)))
            fail(HttpStatus.CONFLICT,"Ya existe una opción con ese nombre.");
    }
    private String code(String catalog,String label){
        String base=Normalizer.normalize(label,Normalizer.Form.NFD).replaceAll("\\p{M}","").toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+","_");
        base=base.substring(0,Math.min(base.length(),20));
        var codes=new HashSet<String>();
        all().stream().filter(o->o.catalog().equals(catalog)).forEach(o->codes.add(o.code()));
        String code=base;
        for(int i=2;codes.contains(code);i++)code=base+"_"+i;
        return code;
    }
    private static String label(String value){
        if(value==null||value.isBlank()||value.trim().length()>80)fail(HttpStatus.BAD_REQUEST,"Ingresa un nombre de hasta 80 caracteres.");
        return value.trim();
    }
    private static String color(String value){
        if(value==null||value.isBlank())return "";
        if(!value.matches("#[0-9A-Fa-f]{6}"))fail(HttpStatus.BAD_REQUEST,"Color inválido.");
        return value;
    }
    private static String letter(String value,String label){
        String letter=value==null||value.isBlank()?label.substring(0,1):value.trim();
        return letter.substring(0,Math.min(letter.length(),2)).toUpperCase(Locale.ROOT);
    }
    private static void fail(HttpStatus status,String message){throw new ResponseStatusException(status,message);}
}
