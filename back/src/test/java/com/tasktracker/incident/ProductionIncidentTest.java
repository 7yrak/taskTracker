package com.tasktracker.incident;

import com.tasktracker.security.AuthTestSupport;
import java.io.*;
import java.time.LocalDateTime;
import java.util.*;
import javax.sql.DataSource;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:prodincidents;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect","spring.jpa.show-sql=false"})
class ProductionIncidentTest extends AuthTestSupport {
    @Autowired DataSource source;
    @Autowired JdbcTemplate db;
    @Autowired ProductionIncidentService service;

    @BeforeEach void schema() {
        new ResourceDatabasePopulator(new FileSystemResource("src/main/resources/db/migration/V5__incidentes_productivos.sql")).execute(source);
        db.update("DELETE FROM prod_incident");
    }

    /** Filas {número, estado, responsable}. */
    private static InputStream excel(String[]... rows) throws IOException {
        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Incident List");
            var head = List.of("Incident #", "Status", "Open Date", "Priority", "Assignee", "Summary");
            var first = sheet.createRow(0);
            for (int i = 0; i < head.size(); i++) first.createCell(i).setCellValue(head.get(i));
            for (int n = 0; n < rows.length; n++) {
                var line = sheet.createRow(n + 1);
                line.createCell(0).setCellValue(Double.parseDouble(rows[n][0]));
                line.createCell(1).setCellValue(rows[n][1]);
                line.createCell(2).setCellValue(46358.759467592587);
                line.createCell(3).setCellValue(3);
                line.createCell(4).setCellValue(rows[n][2]);
                line.createCell(5).setCellValue("PyR - Error " + rows[n][0]);
            }
            book.write(out);
            return new ByteArrayInputStream(out.toByteArray());
        }
    }
    private void load(InputStream file) {
        var choices = service.preview(file).items().stream().filter(i -> !i.kind().equals("MISSING"))
            .map(i -> new ProductionIncidentService.Choice(i.row(), i.diffs().stream().filter(d -> !d.manual())
                .map(ProductionIncidentService.Diff::field).toList())).toList();
        service.apply(new ProductionIncidentService.Apply(choices, List.of()));
    }
    private ProductionIncidentService.Item item(ProductionIncidentService.Preview p, String number) {
        return p.items().stream().filter(i -> i.row().number().equals(number)).findFirst().orElseThrow();
    }

    @Test void secondLoadShowsDifferencesAndKeepsManualChangesUnlessChosen() throws Exception {
        load(excel(new String[]{"1", "Open", "Ana"}, new String[]{"2", "Open", "Ana"}));
        service.edit("1", new ProductionIncidentService.Edit("Restored", null, null, "Quedó resuelto"));

        var preview = service.preview(excel(new String[]{"1", "Open", "Ana"}, new String[]{"3", "Open", ""}));
        var changed = item(preview, "1");
        assertEquals("CHANGED", changed.kind());
        assertEquals(List.of(new ProductionIncidentService.Diff("status", "Restored", "Open", true)), changed.diffs());
        assertEquals("MISSING", item(preview, "2").kind());
        assertTrue(item(preview, "3").warnings().contains("Abierto sin responsable."));
        assertEquals(2, service.list().size(), "la comparación no guarda nada");

        var result = service.apply(new ProductionIncidentService.Apply(
            List.of(new ProductionIncidentService.Choice(changed.row(), List.of()),
                new ProductionIncidentService.Choice(item(preview, "3").row(), List.of())), List.of("2")));
        assertEquals(new ProductionIncidentService.Result(1, 0, 1), result);
        var saved = new HashMap<String, ProductionIncidentService.Incident>();
        service.list().forEach(i -> saved.put(i.row().number(), i));
        assertEquals("Restored", saved.get("1").row().status());
        assertEquals("Quedó resuelto", saved.get("1").lastComment());
        assertEquals("Closed", saved.get("2").row().status());
        assertEquals(LocalDateTime.of(2026, 12, 2, 18, 13, 38), saved.get("3").row().openedAt());
    }

    @Test void sameFileAgainHasNoDifferences() throws Exception {
        load(excel(new String[]{"1", "Open", "Ana"}));
        assertEquals("SAME", item(service.preview(excel(new String[]{"1", "Open", "Ana"})), "1").kind());
    }

    @Test void rejectsFilesThatAreNotTheExpectedSheet() {
        var error = assertThrows(ResponseStatusException.class, () -> service.preview(new ByteArrayInputStream("x".getBytes())));
        assertEquals(400, error.getStatusCode().value());
    }
}
