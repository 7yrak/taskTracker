package com.tasktracker.capacity;

import com.tasktracker.catalog.CatalogService;
import com.tasktracker.model.Project;
import com.tasktracker.model.ProjectStatus;
import com.tasktracker.model.TeamMember;
import com.tasktracker.repository.ProjectRepository;
import com.tasktracker.repository.TeamMemberRepository;
import com.tasktracker.security.AuthTestSupport;
import java.time.LocalDate;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:configuration;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect","spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class ConfigurationTest extends AuthTestSupport {
    @Autowired DataSource source;
    @Autowired CatalogService catalogs;
    @Autowired CapacityService capacity;
    @Autowired MockMvc mvc;
    @Autowired ProjectRepository projects;
    @Autowired TeamMemberRepository team;
    @BeforeEach void schema(){
        new ResourceDatabasePopulator(new FileSystemResource("src/main/resources/db/migration/V2__capacidad.sql"),
            new FileSystemResource("src/main/resources/db/migration/V3__capacidad_personas.sql"),
            new FileSystemResource("src/main/resources/db/migration/V4__configuracion.sql")).execute(source);
    }
    private CatalogService.Option option(String catalog,String code){
        return catalogs.all().stream().filter(o->o.catalog().equals(catalog)&&o.code().equals(code)).findFirst().orElse(null);
    }
    private static CatalogService.Edit name(String label){return new CatalogService.Edit(label,null,null,null,null);}
    private static CatalogService.Edit visible(boolean active){return new CatalogService.Edit(null,null,null,null,active);}
    private static int rejected(Runnable action){return assertThrows(ResponseStatusException.class,action::run).getStatusCode().value();}

    @Test void statesWithLogicCanBeRenamedButNotAddedDeletedOrHiddenWhileInUse(){
        catalogs.update("PROJECT_STATUS","MONITORING",name("En control"));
        assertEquals("En control",option("PROJECT_STATUS","MONITORING").label());
        assertThrows(IllegalArgumentException.class,()->com.tasktracker.model.TaskStatus.valueOf("EN_PRUEBAS"));
        catalogs.add("TASK_STATUS",name("En pruebas"));
        var custom=com.tasktracker.model.TaskStatus.valueOf("EN_PRUEBAS");
        assertTrue(custom.isCustom());
        catalogs.delete("TASK_STATUS","EN_PRUEBAS");
        assertThrows(IllegalArgumentException.class,()->com.tasktracker.model.TaskStatus.valueOf("EN_PRUEBAS"));
        assertEquals(400,rejected(()->catalogs.delete("TASK_STATUS","BLOCKED")));
        assertEquals(409,rejected(()->catalogs.update("TASK_STATUS","TODO",visible(false))));
        assertEquals(409,rejected(()->catalogs.update("INCIDENT_STATUS","UAT",visible(false))));
        projects.save(Project.builder().name("Planning one").status(ProjectStatus.PLANNING).build());
        assertEquals(409,rejected(()->catalogs.update("PROJECT_STATUS","PLANNING",visible(false))));
        catalogs.update("PROJECT_STATUS","CLOSED",visible(false));
        assertFalse(option("PROJECT_STATUS","CLOSED").active());
    }
    @Test void rolesFollowTheirNewNameAndUsedOnesCannotBeDeleted(){
        var member=team.save(TeamMember.builder().name("Rol Uno").email("rol@example.test").role("Dev / API").build());
        catalogs.add("ROLE",name("Dev / API"));
        assertEquals(409,rejected(()->catalogs.delete("ROLE","Dev / API")));
        catalogs.update("ROLE","Dev / API",name("Backend"));
        assertEquals("Backend",team.findById(member.getId()).orElseThrow().getRole());
        assertNotNull(option("ROLE","Backend"));
    }
    @Test void newAbsenceTypesCanBeUsedAndTheBaseWeekAppliesToPeopleWithoutTheirOwn(){
        catalogs.add("ABSENCE_TYPE",new CatalogService.Edit("Capacitación","#00AAFF","C",null,null));
        var member=team.save(TeamMember.builder().name("Tipo Nuevo").email("tipo@example.test").build());
        LocalDate day=LocalDate.parse("2027-03-02");
        capacity.addAbsence(new CapacityService.Absence(0,member.getId(),day,day,"CAPACITACION",0,1440));
        assertEquals("Capacitación",capacity.board(day,day,member.getId()).people().getFirst().days().getFirst().status());
        assertEquals(409,rejected(()->catalogs.delete("ABSENCE_TYPE","CAPACITACION")));
        capacity.setDefaultWeek(new int[]{540,540,540,540,360,0,0});
        assertEquals(360,capacity.board(day.plusDays(3),day.plusDays(3),member.getId()).people().getFirst().days().getFirst().available());
        capacity.setDefaultWeek(CapacityService.DEFAULT);
    }
    @Test void theApiExplainsWhyAChangeIsRejected() throws Exception {
        mvc.perform(get("/api/catalogs")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/catalogs/PRIORITY?code=LOW").with(owner()).with(csrf()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
    }
    @Autowired com.tasktracker.service.TaskService tasks;
    @Autowired com.tasktracker.service.IncidentService incidents;

    @Test void ownStatesCanBeSavedAndClosedProjectsHideTheirTasks(){
        catalogs.add("TASK_STATUS",name("Esperando cliente"));
        catalogs.add("INCIDENT_STATUS",name("En espera"));
        long p=projects.save(com.tasktracker.model.Project.builder().name("Own states").build()).getId();
        var waiting=com.tasktracker.model.TaskStatus.valueOf("ESPERANDO_CLIENTE");
        var task=tasks.create(new com.tasktracker.dto.TaskRequest("Tarea",null,waiting,null,p,null,null,null,null,null,null));
        assertEquals("ESPERANDO_CLIENTE",tasks.findById(task.id()).status());

        var incident=incidents.create(new com.tasktracker.dto.IncidentRequest("Falla","Detalle",com.tasktracker.model.IncidentEnvironment.DESA,
            com.tasktracker.model.TaskPriority.HIGH,"QA",p,null,null,null,null,null,null,null,null,null,null));
        var paused=incidents.transition(incident.id(),new com.tasktracker.dto.IncidentTransitionRequest("MOVE:EN_ESPERA","Ana",null,null));
        assertEquals("EN_ESPERA",paused.status().name());
        var back=incidents.transition(incident.id(),new com.tasktracker.dto.IncidentTransitionRequest("RESUME","Ana",null,null));
        assertEquals("REGISTERED",back.status().name());

        var project=projects.findById(p).orElseThrow();project.setStatus(com.tasktracker.model.ProjectStatus.CLOSED);projects.save(project);
        assertTrue(tasks.findAll(null,null,null,null).stream().noneMatch(t->t.id().equals(task.id())));
    }
}
