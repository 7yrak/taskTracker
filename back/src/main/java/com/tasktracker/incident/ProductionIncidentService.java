package com.tasktracker.incident;

import java.io.IOException;
import java.io.InputStream;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Seguimiento de incidentes productivos. La planilla se compara primero (preview) y solo se guarda lo que
 * el usuario confirma (apply). Los campos file_* recuerdan lo último que dijo la planilla, para distinguir
 * un cambio hecho a mano en el portal de un cambio que viene en el archivo.
 */
@Service
@Profile("!kova")
public class ProductionIncidentService {
    public record Row(String number, String status, Integer priority, String assignee, String summary,
                      LocalDateTime openedAt, LocalDateTime modifiedAt, LocalDateTime targetAt) {}
    public record Incident(Row row, String lastComment, Long assigneeId) {}
    public record Entry(LocalDateTime at, String detail, boolean comment) {}
    public record Diff(String field, String current, String file, boolean manual) {}
    /** kind: NEW, CHANGED, SAME o MISSING (abierto en el portal y ausente en la planilla). */
    public record Item(String kind, Row row, List<Diff> diffs, List<String> warnings) {}
    public record Preview(List<Item> items, List<String> warnings) {}
    public record Choice(Row row, List<String> take) {}
    public record Apply(List<Choice> items, List<String> close) {}
    public record Result(int created, int updated, int closed) {}
    /** memberId enlaza a una persona de Equipo; assignee deja un texto libre (vacío = sin responsable). */
    public record Edit(String status, Integer priority, String assignee, String comment, Long memberId) {}
    /** Cambio o eliminación sobre varios incidentes a la vez; edit se aplica igual a cada uno. */
    public record Bulk(List<String> numbers, Edit edit) {}
    private record Member(long id, String name, boolean active) {}

    private static final Set<String> DONE = Set.of("restored", "closed");
    // El nombre sale de Equipo cuando hay enlace, para que un cambio de nombre se refleje aquí.
    private static final String SELECT = "SELECT p.*, COALESCE(m.name, p.assignee) AS responsible FROM prod_incident p "
        + "LEFT JOIN team_members m ON m.id = p.assignee_id";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
    private final JdbcTemplate db;

    public ProductionIncidentService(JdbcTemplate db) { this.db = db; }

    private static LocalDateTime now() { return LocalDateTime.now(ZoneId.of("America/Santiago")); }
    private static LocalDateTime time(ResultSet r, String column) throws SQLException {
        Timestamp t = r.getTimestamp(column);
        return t == null ? null : t.toLocalDateTime();
    }
    private static Row row(ResultSet r) throws SQLException {
        return new Row(r.getString("number"), r.getString("status"), (Integer) r.getObject("priority"),
            r.getString("responsible"), r.getString("summary"), time(r, "opened_at"), time(r, "modified_at"), time(r, "target_at"));
    }
    private static boolean open(String status) { return !DONE.contains(status.toLowerCase(Locale.ROOT)); }

    public List<Incident> list() {
        Map<String, String> comments = new HashMap<>();
        db.query("SELECT number,detail FROM prod_incident_log WHERE comment ORDER BY id",
            r -> { comments.put(r.getString(1), r.getString(2)); });
        return db.query(SELECT + " ORDER BY p.opened_at DESC, p.number DESC",
            (r, i) -> new Incident(row(r), comments.getOrDefault(r.getString("number"), ""), (Long) r.getObject("assignee_id", Long.class)));
    }

    public List<Entry> log(String number) {
        return db.query("SELECT at,detail,comment FROM prod_incident_log WHERE number=? ORDER BY id DESC",
            (r, i) -> new Entry(time(r, "at"), r.getString(2), r.getBoolean(3)), number);
    }

    private record Stored(Row row, String fileStatus, Integer filePriority, String fileAssignee, Long assigneeId) {}

    private Map<String, Stored> stored() {
        Map<String, Stored> all = new LinkedHashMap<>();
        db.query(SELECT + " ORDER BY p.number", r -> {
            all.put(r.getString("number"), new Stored(row(r), r.getString("file_status"),
                (Integer) r.getObject("file_priority"), r.getString("file_assignee"),
                r.getObject("assignee_id", Long.class)));
        });
        return all;
    }

    private void note(String number, String detail, boolean comment) {
        db.update("INSERT INTO prod_incident_log(number,at,detail,comment) VALUES (?,?,?,?)", number, now(), detail, comment);
    }

    @Transactional
    public void edit(String number, Edit edit) {
        Stored s = stored().get(number);
        if (s == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El incidente no existe.");
        Row c = s.row();
        String status = edit.status() == null ? c.status() : clean(edit.status(), 60);
        if (status.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El estado no puede quedar vacío.");
        Integer priority = edit.priority() == null ? c.priority() : edit.priority();
        String assignee = c.assignee();
        Long assigneeId = s.assigneeId();
        if (edit.memberId() != null) {
            Member member = members().stream()
                .filter(m -> m.id() == edit.memberId() && (m.active() || Long.valueOf(m.id()).equals(s.assigneeId()))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Esa persona no está en Equipo."));
            assignee = clean(member.name(), 160);
            assigneeId = member.id();
        } else if (edit.assignee() != null && !clean(edit.assignee(), 160).equals(c.assignee())) {
            assignee = clean(edit.assignee(), 160);
            assigneeId = null;
        }
        db.update("UPDATE prod_incident SET status=?,priority=?,assignee=?,assignee_id=? WHERE number=?",
            status, priority, assignee, assigneeId, number);
        if (!status.equals(c.status())) note(number, "Estado: " + c.status() + " → " + status, false);
        if (!Objects.equals(priority, c.priority())) note(number, "Prioridad: " + text(c.priority()) + " → " + text(priority), false);
        if (!assignee.equals(c.assignee())) note(number, "Responsable: " + text(c.assignee()) + " → " + text(assignee), false);
        String comment = clean(edit.comment(), 2500);
        if (!comment.isEmpty()) note(number, comment, true);
    }

    private static final int BULK_MAX = 500;

    private static List<String> numbers(List<String> requested) {
        List<String> numbers = requested == null ? List.of() : requested.stream().filter(Objects::nonNull).distinct().toList();
        if (numbers.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No hay incidentes seleccionados.");
        if (numbers.size() > BULK_MAX) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Máximo " + BULK_MAX + " incidentes por operación.");
        return numbers;
    }

    /** Todo o nada: si algún incidente no existe o el cambio es inválido, no se modifica ninguno. */
    @Transactional
    public int editAll(Bulk request) {
        if (request.edit() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No hay cambios que aplicar.");
        List<String> numbers = numbers(request.numbers());
        for (String number : numbers) edit(number, request.edit());
        return numbers.size();
    }

    /** El historial se elimina con el incidente (ON DELETE CASCADE). Una nueva carga de planilla puede volver a crearlo. */
    @Transactional
    public int delete(List<String> requested) {
        List<String> numbers = numbers(requested);
        Set<String> existing = stored().keySet();
        if (!existing.containsAll(numbers)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Algún incidente seleccionado ya no existe.");
        for (String number : numbers) {
            db.update("DELETE FROM prod_incident_log WHERE number=?", number);
            db.update("DELETE FROM prod_incident WHERE number=?", number);
        }
        return numbers.size();
    }

    private List<Member> members() {
        return db.query("SELECT id,name,active FROM team_members", (r, i) -> new Member(r.getLong(1), r.getString(2), r.getBoolean(3)));
    }

    private static Set<String> words(String name) {
        String plain = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        Set<String> words = new HashSet<>(Arrays.asList(plain.toLowerCase(Locale.ROOT).split("[^a-z]+")));
        words.remove("");
        return words;
    }
    /** «Sergio Fica» es «Fica Troncoso, Sergio Javier»: todas las palabras del nombre corto (mínimo dos) están en el otro. */
    static boolean samePerson(String one, String other) {
        if (Objects.equals(one, other)) return true;
        Set<String> a = words(one), b = words(other);
        return Math.min(a.size(), b.size()) >= 2 && (a.containsAll(b) || b.containsAll(a));
    }
    /** Persona de Equipo que corresponde al texto de la planilla, solo si no hay duda. */
    private static Member match(List<Member> members, String text) {
        List<Member> found = members.stream().filter(m -> samePerson(m.name(), text) && words(m.name()).size() >= 2).toList();
        return found.size() == 1 ? found.get(0) : null;
    }

    private static String clean(String value, int max) {
        String v = value == null ? "" : value.trim().replaceAll("[ \\t]+", " ");
        return v.length() > max ? v.substring(0, max) : v;
    }
    private static String text(Object value) {
        if (value instanceof LocalDateTime t) return DATE.format(t);
        return value == null || value.toString().isEmpty() ? "(vacío)" : value.toString();
    }

    public Preview preview(InputStream file) {
        List<String> warnings = new ArrayList<>();
        Map<String, Row> rows = read(file, warnings);
        Map<String, Stored> current = stored();
        List<Item> items = new ArrayList<>();
        for (Row f : rows.values()) {
            Stored s = current.get(f.number());
            List<Diff> diffs = s == null ? List.of() : diffs(s, f);
            List<String> notes = warnings(f);
            if (s != null && s.row().modifiedAt() != null && f.modifiedAt() != null && f.modifiedAt().isBefore(s.row().modifiedAt()))
                notes.add("La planilla trae una modificación más antigua que la guardada.");
            items.add(new Item(s == null ? "NEW" : diffs.isEmpty() ? "SAME" : "CHANGED", f, diffs, notes));
        }
        current.values().stream().filter(s -> !rows.containsKey(s.row().number()) && open(s.row().status()))
            .forEach(s -> items.add(new Item("MISSING", s.row(), List.of(), List.of())));
        return new Preview(items, warnings);
    }

    private static List<Diff> diffs(Stored s, Row f) {
        Row c = s.row();
        List<Diff> diffs = new ArrayList<>();
        diff(diffs, "status", c.status(), f.status(), !Objects.equals(c.status(), s.fileStatus()));
        diff(diffs, "priority", c.priority(), f.priority(), !Objects.equals(c.priority(), s.filePriority()));
        if (!samePerson(c.assignee(), f.assignee()))
            diff(diffs, "assignee", c.assignee(), f.assignee(), !samePerson(c.assignee(), s.fileAssignee()));
        diff(diffs, "summary", c.summary(), f.summary(), false);
        diff(diffs, "openedAt", c.openedAt(), f.openedAt(), false);
        diff(diffs, "targetAt", c.targetAt(), f.targetAt(), false);
        return diffs;
    }
    private static void diff(List<Diff> out, String field, Object current, Object file, boolean manual) {
        if (!Objects.equals(current, file)) out.add(new Diff(field, text(current), text(file), manual));
    }

    private static List<String> warnings(Row r) {
        List<String> w = new ArrayList<>();
        if (r.summary().replace("PyR", "").replaceAll("[-\\s]", "").isEmpty()) w.add("El resumen viene sin descripción.");
        if (r.priority() == null) w.add("Sin prioridad.");
        if (open(r.status())) {
            if (r.assignee().isEmpty()) w.add("Abierto sin responsable.");
            if (r.targetAt() != null && r.targetAt().isBefore(now())) w.add("Plazo de atención vencido.");
        }
        return w;
    }

    @Transactional
    public Result apply(Apply request) {
        Map<String, Stored> current = stored();
        List<Member> members = members().stream().filter(Member::active).toList();
        int created = 0, updated = 0, closed = 0;
        for (Choice choice : request.items() == null ? List.<Choice>of() : request.items()) {
            Row f = choice.row();
            if (f == null || clean(f.number(), 40).isEmpty() || clean(f.status(), 60).isEmpty())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hay una fila sin número o sin estado.");
            String number = clean(f.number(), 40);
            Stored s = current.get(number);
            if (s == null) {
                db.update("INSERT INTO prod_incident(number,status,priority,assignee,summary,opened_at,modified_at,target_at,"
                        + "file_status,file_priority,file_assignee) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    number, clean(f.status(), 60), f.priority(), clean(f.assignee(), 160), clean(f.summary(), 1000),
                    f.openedAt(), f.modifiedAt(), f.targetAt(), clean(f.status(), 60), f.priority(), clean(f.assignee(), 160));
                link(number, match(members, f.assignee()));
                note(number, "Cargado desde la planilla con estado " + f.status(), false);
                created++;
                continue;
            }
            Row c = s.row();
            Set<String> take = choice.take() == null ? Set.of() : new HashSet<>(choice.take());
            String status = take.contains("status") ? clean(f.status(), 60) : c.status();
            Integer priority = take.contains("priority") ? f.priority() : c.priority();
            String assignee = take.contains("assignee") ? clean(f.assignee(), 160) : c.assignee();
            LocalDateTime modified = f.modifiedAt() == null || (c.modifiedAt() != null && f.modifiedAt().isBefore(c.modifiedAt()))
                ? c.modifiedAt() : f.modifiedAt();
            db.update("UPDATE prod_incident SET status=?,priority=?,assignee=?,summary=?,opened_at=?,modified_at=?,target_at=?,"
                    + "file_status=?,file_priority=?,file_assignee=? WHERE number=?",
                status, priority, assignee, take.contains("summary") ? clean(f.summary(), 1000) : c.summary(),
                take.contains("openedAt") ? f.openedAt() : c.openedAt(), modified,
                take.contains("targetAt") ? f.targetAt() : c.targetAt(),
                clean(f.status(), 60), f.priority(), clean(f.assignee(), 160), number);
            if (take.contains("assignee")) {
                db.update("UPDATE prod_incident SET assignee_id=NULL WHERE number=?", number);
                link(number, match(members, assignee));
            } else if (s.assigneeId() == null) {
                link(number, match(members, assignee));
            }
            for (Diff d : diffs(s, f)) {
                if (take.contains(d.field())) note(number, "Planilla · " + label(d.field()) + ": " + d.current() + " → " + d.file(), false);
            }
            if (!take.isEmpty()) updated++;
        }
        for (String number : request.close() == null ? List.<String>of() : request.close()) {
            Stored s = current.get(number);
            if (s == null || !open(s.row().status())) continue;
            edit(number, new Edit("Closed", null, null, null, null));
            closed++;
        }
        return new Result(created, updated, closed);
    }

    private void link(String number, Member member) {
        if (member != null)
            db.update("UPDATE prod_incident SET assignee_id=?,assignee=? WHERE number=?", member.id(), clean(member.name(), 160), number);
    }

    private static String label(String field) {
        return switch (field) {
            case "status" -> "Estado";
            case "priority" -> "Prioridad";
            case "assignee" -> "Responsable";
            case "summary" -> "Resumen";
            case "openedAt" -> "Apertura";
            default -> "Plazo";
        };
    }

    private static Map<String, Row> read(InputStream file, List<String> warnings) {
        try (Workbook book = WorkbookFactory.create(file)) {
            Sheet sheet = book.getSheet("Incident List") != null ? book.getSheet("Incident List") : book.getSheetAt(0);
            DataFormatter format = new DataFormatter(Locale.ROOT);
            Map<String, Integer> columns = new HashMap<>();
            org.apache.poi.ss.usermodel.Row head = sheet.getRow(sheet.getFirstRowNum());
            if (head != null) head.forEach(c -> columns.put(format.formatCellValue(c).trim().toLowerCase(Locale.ROOT), c.getColumnIndex()));
            for (String needed : List.of("incident #", "status", "summary")) {
                if (!columns.containsKey(needed))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La planilla no tiene la columna «" + needed + "».");
            }
            Map<String, Row> rows = new LinkedHashMap<>();
            for (int i = sheet.getFirstRowNum() + 1; i <= sheet.getLastRowNum(); i++) {
                org.apache.poi.ss.usermodel.Row line = sheet.getRow(i);
                if (line == null) continue;
                java.util.function.Function<String, Cell> cell = name -> columns.containsKey(name) ? line.getCell(columns.get(name)) : null;
                java.util.function.Function<String, String> value = name -> clean(format.formatCellValue(cell.apply(name)), 1000);
                String number = clean(value.apply("incident #"), 40), status = clean(value.apply("status"), 60);
                if (number.isEmpty()) {
                    if (!status.isEmpty()) warnings.add("Fila " + (i + 1) + ": sin número de incidente, no se carga.");
                    continue;
                }
                if (status.isEmpty()) {
                    warnings.add("Incidente " + number + ": sin estado, no se carga.");
                    continue;
                }
                String priority = value.apply("priority");
                Row row = new Row(number, status, priority.matches("\\d{1,2}") ? Integer.valueOf(priority) : null,
                    clean(value.apply("assignee"), 160), value.apply("summary"),
                    date(cell.apply("open date")), date(cell.apply("last modified date")), date(cell.apply("service target")));
                if (rows.put(number, row) != null) warnings.add("Incidente " + number + " repetido en la planilla: se usa la última fila.");
            }
            if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La planilla no trae incidentes.");
            return rows;
        } catch (IOException | RuntimeException e) {
            if (e instanceof ResponseStatusException r) throw r;
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No se pudo leer el archivo. Debe ser un Excel (.xlsx).");
        }
    }

    private static LocalDateTime date(Cell cell) {
        if (cell == null || cell.getCellType() != CellType.NUMERIC) return null;
        // Excel guarda fracciones de día: se redondea al segundo para que la misma fecha compare igual.
        return cell.getLocalDateTimeCellValue().plusNanos(500_000_000).truncatedTo(ChronoUnit.SECONDS);
    }
}
