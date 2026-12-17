package com.tasktracker.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.tasktracker.model.TeamMember;
import com.tasktracker.repository.TeamMemberRepository;
import com.tasktracker.security.AuthTestSupport;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.sql.DataSource;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:teamload;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
    "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class TeamBulkLoadTest extends AuthTestSupport {
    @Autowired TeamBulkLoadService loader;
    @Autowired TeamMemberRepository members;
    @Autowired com.tasktracker.capacity.CapacityService capacity;
    @Autowired DataSource source;
    @Autowired MockMvc mvc;

    @BeforeEach void schema() {
        new ResourceDatabasePopulator(new FileSystemResource("src/main/resources/db/migration/V2__capacidad.sql"),
            new FileSystemResource("src/main/resources/db/migration/V3__capacidad_personas.sql"),
            new FileSystemResource("src/main/resources/db/migration/V4__configuracion.sql"),new FileSystemResource("src/main/resources/db/migration/V9__ausencia_backup.sql")).execute(source);
    }

    private MockMultipartFile sheet(String[]... rows) throws Exception {
        var output = new ByteArrayOutputStream();
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(loader.template()))) {
            var sheet = book.getSheet("Equipo");
            for (int r = 0; r < rows.length; r++) {
                var row = sheet.createRow(r + 1);
                for (int c = 0; c < rows[r].length; c++) if (!rows[r][c].isEmpty()) row.createCell(c).setCellValue(rows[r][c]);
            }
            book.write(output);
        }
        return new MockMultipartFile("file", "equipo.xlsx", "application/octet-stream", output.toByteArray());
    }

    @Test void templateHasRequiredHeadersAndHelp() throws Exception {
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(loader.template()))) {
            assertEquals("Nombre (obligatorio)", book.getSheet("Equipo").getRow(0).getCell(0).getStringCellValue());
            assertEquals("Correo (obligatorio)", book.getSheet("Equipo").getRow(0).getCell(1).getStringCellValue());
            assertEquals("Rol (opcional)", book.getSheet("Equipo").getRow(0).getCell(2).getStringCellValue());
            assertNotNull(book.getSheet("Ayuda"));
        }
    }

    @Test void previewClassifiesRowsAndNothingIsSavedUntilConfirmed() throws Exception {
        members.save(TeamMember.builder().name("Existente").email("ya@example.test").build());
        long before = members.count();
        var file = sheet(
            new String[]{"Ana Reyes", "ana.reyes@example.test", "Analista QA"},
            new String[]{"Otra", "YA@example.test", ""},
            new String[]{"", "sin-nombre@example.test", ""},
            new String[]{"Mala", "no-es-correo", ""},
            new String[]{"Repetida", "ANA.reyes@example.test", ""});
        var preview = loader.preview(file);
        assertEquals(5, preview.rows().size());
        assertEquals(1, preview.toCreate());
        assertEquals(1, preview.existing());
        assertEquals(3, preview.withErrors());
        assertEquals(TeamBulkLoadService.Status.EXISTS, preview.rows().get(1).status());
        assertEquals(before, members.count());
    }

    @Test void allOrNothingRejectsWholeFileWhenAnyRowHasErrors() throws Exception {
        long before = members.count();
        var file = sheet(new String[]{"Buena", "buena@example.test", ""}, new String[]{"Mala", "x", ""});
        var e = assertThrows(IllegalArgumentException.class, () -> loader.apply(file, false, false));
        assertTrue(e.getMessage().contains("no se creó nada"));
        assertEquals(before, members.count());
    }

    @Test void skipInvalidCreatesOnlyValidRowsAndRegistersNewRoles() throws Exception {
        var file = sheet(new String[]{"Carla", "carla@example.test", "Rol Nuevo X"}, new String[]{"Mala", "x", ""},
            new String[]{"Dora", "dora@example.test", ""});
        var result = loader.apply(file, true, false);
        assertEquals(2, result.created());
        assertEquals(1, result.skippedInvalid());
        assertEquals("Rol Nuevo X", members.findByEmail("carla@example.test").orElseThrow().getRole());
        assertNull(members.findByEmail("dora@example.test").orElseThrow().getRole());
        var again = loader.apply(sheet(new String[]{"Carla", "carla@example.test", "Rol Nuevo X"}), false, false);
        assertEquals(0, again.created());
        assertEquals(1, again.skippedExisting());
    }

    @Test void addToRosterPutsNewAndExistingActivePeopleInTheAvailabilityPlanner() throws Exception {
        members.save(TeamMember.builder().name("Vieja").email("vieja@example.test").build());
        var result = loader.apply(sheet(new String[]{"Nueva", "nueva@example.test", ""},
            new String[]{"Vieja", "vieja@example.test", ""}), false, true);
        assertEquals(1, result.created());
        assertEquals(2, result.addedToRoster());
        assertTrue(capacity.roster().contains(members.findByEmail("nueva@example.test").orElseThrow().getId()));
        assertTrue(capacity.roster().contains(members.findByEmail("vieja@example.test").orElseThrow().getId()));
    }

    @Test void rejectsFilesThatAreNotTheTemplateAndTooManyRows() throws Exception {
        var junk = new MockMultipartFile("file", "x.xlsx", "application/octet-stream", "no es excel".getBytes());
        assertThrows(IllegalArgumentException.class, () -> loader.preview(junk));
        String[][] many = new String[TeamBulkLoadService.MAX_ROWS + 1][];
        for (int i = 0; i < many.length; i++) many[i] = new String[]{"P" + i, "p" + i + "@example.test", ""};
        assertThrows(IllegalArgumentException.class, () -> loader.preview(sheet(many)));
        assertThrows(IllegalArgumentException.class, () -> loader.preview(sheet()));
    }

    @Test void ownerCanImportThroughTheApi() throws Exception {
        var file = sheet(new String[]{"Api", "api@example.test", ""});
        mvc.perform(multipart("/api/members/import/preview").file(file).with(owner()).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.toCreate").value(1));
        mvc.perform(multipart("/api/members/import/apply").file(file).with(owner()).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.created").value(1));
        mvc.perform(get("/api/members/import/template").with(owner())).andExpect(status().isOk());
        mvc.perform(post("/api/members/import/preview").with(csrf())).andExpect(status().is4xxClientError());
    }
}
