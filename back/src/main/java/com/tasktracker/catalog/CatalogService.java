package com.tasktracker.catalog;

import java.text.Normalizer;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Opciones editables de los selectores. Los estados con lógica asociada conservan su código: solo cambia
 * cómo se muestran. Las listas libres (ausencias y roles) además admiten altas y bajas. */
@Service
public class CatalogService {
    public record Option(String catalog,String code,String label,String color,String letter,int sortOrder,boolean active){}
    public record Edit(String label,String color,String letter,Integer sortOrder,Boolean active){}

    static final Set<String> OPEN=Set.of("ABSENCE_TYPE","ROLE");
    /** Valores que el sistema asigna solo: no se pueden ocultar. */
    private static final Set<String> REQUIRED=Set.of("PROJECT_STATUS:INITIATED","PROJECT_STATUS:IN_PROGRESS","PROJECT_STATUS:COMPLETED",
        "TASK_STATUS:TODO","TASK_STATUS:DONE","PRIORITY:MEDIUM","REMINDER_STATUS:PENDING","REMINDER_STATUS:COMPLETED",
        "ENVIRONMENT:DESA","EVIDENCE_TYPE:INCIDENT");
    private static final Map<String,List<String>> USAGE=Map.of(
        "PROJECT_STATUS",List.of("projects.status"),"TASK_STATUS",List.of("tasks.status"),
        "PRIORITY",List.of("tasks.priority","incidents.priority"),"ENVIRONMENT",List.of("incidents.detected_environment"),
        "REMINDER_STATUS",List.of("reminders.status"),"EVIDENCE_TYPE",List.of("incident_attachments.category"),
        "ABSENCE_TYPE",List.of("capacity_absence.kind"),"ROLE",List.of("team_members.role"));

    private final JdbcTemplate db;
    public CatalogService(JdbcTemplate db){this.db=db;}

    public List<Option> all(){
        return db.query("SELECT catalog,code,label,color,letter,sort_order,active FROM catalog_option ORDER BY catalog,sort_order,label",
            (r,i)->new Option(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getInt(6),r.getBoolean(7)));
    }

    @Transactional
    public void add(String catalog,Edit edit){
        if(!OPEN.contains(catalog))fail(HttpStatus.BAD_REQUEST,"En esta lista no se pueden agregar valores: el sistema decide cosas según cada uno.");
        String label=label(edit.label());
        uniqueLabel(catalog,label,null);
        String code=catalog.equals("ROLE")?label:code(catalog,label);
        if(label.length()>60&&catalog.equals("ROLE"))fail(HttpStatus.BAD_REQUEST,"El rol admite hasta 60 caracteres.");
        int next=db.queryForObject("SELECT COALESCE(MAX(sort_order),0)+1 FROM catalog_option WHERE catalog=?",Integer.class,catalog);
        db.update("INSERT INTO catalog_option(catalog,code,label,color,letter,sort_order,active) VALUES(?,?,?,?,?,?,TRUE)",
            catalog,code,label,color(edit.color()),letter(edit.letter(),label),edit.sortOrder()==null?next:edit.sortOrder());
    }

    @Transactional
    public void update(String catalog,String code,Edit edit){
        var current=find(catalog,code);
        String label=edit.label()==null?current.label():label(edit.label());
        uniqueLabel(catalog,label,code);
        boolean active=edit.active()==null?current.active():edit.active();
        if(!active&&current.active()&&!OPEN.contains(catalog)){
            if(catalog.equals("INCIDENT_STATUS")||REQUIRED.contains(catalog+":"+code))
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
    }

    @Transactional
    public void delete(String catalog,String code){
        if(!OPEN.contains(catalog))fail(HttpStatus.BAD_REQUEST,"En esta lista no se pueden borrar valores; puedes ocultarlos.");
        find(catalog,code);
        int used=usage(catalog,code);
        if(used>0)fail(HttpStatus.CONFLICT,"No se puede borrar porque está en uso (registros: "+used+"). Puedes ocultarlo.");
        db.update("DELETE FROM catalog_option WHERE catalog=? AND code=?",catalog,code);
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
