package com.tasktracker.service;

import com.tasktracker.catalog.CatalogService;
import com.tasktracker.dto.TaskImportResult;
import com.tasktracker.dto.TaskRequest;
import com.tasktracker.model.*;
import com.tasktracker.repository.ProjectRepository;
import com.tasktracker.repository.TaskRepository;
import com.tasktracker.repository.TeamMemberRepository;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.*;

/** Carga masiva de tareas desde la plantilla Excel. Solo crea: nunca modifica ni borra. */
@Service
@RequiredArgsConstructor
public class TaskBulkLoadService {
    static final int MAX_ROWS = 500;
    private static final String SHEET = "Tareas";
    /** Las primeras columnas son las obligatorias. */
    private static final int REQUIRED_COLUMNS = 2;
    private static final String[] HEADERS = {"Proyecto", "Tarea", "Subtarea de", "Responsable 1", "Responsable 2",
        "Responsable 3", "Inicio", "Término", "Prioridad", "Estado", "Descripción"};
    private static final int[] WIDTHS = {28, 40, 30, 26, 26, 26, 14, 14, 14, 16, 50};

    /** Fila revisada; con errores no se puede crear. */
    public record Row(int line, String project, String title, String parent, List<String> assignees,
                      LocalDate startDate, LocalDate dueDate, String priority, String status,
                      boolean duplicate, List<String> errors, List<String> warnings) {}

    private record Parsed(Row row, TaskRequest request, Integer parentLine, Long parentId) {}

    private final TaskService taskService;
    private final TaskRepository tasks;
    private final ProjectRepository projects;
    private final TeamMemberRepository members;
    private final CatalogService catalog;

    // ── Plantilla ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public byte[] template() throws IOException {
        try (var book = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet(SHEET);
            var header = sheet.createRow(0);
            var requiredStyle = ExcelReportStyle.cell(book, "B91C1C", true);
            var optionalStyle = ExcelReportStyle.cell(book, "0369A1", true);
            var dateStyle = book.createCellStyle();
            dateStyle.setDataFormat(book.createDataFormat().getFormat("dd/mm/yyyy"));
            for (int c = 0; c < HEADERS.length; c++) {
                var cell = header.createCell(c);
                boolean required = c < REQUIRED_COLUMNS;
                cell.setCellValue(HEADERS[c] + (required ? " (obligatorio)" : " (opcional)"));
                cell.setCellStyle(required ? requiredStyle : optionalStyle);
                sheet.setColumnWidth(c, WIDTHS[c] * 256);
            }
            sheet.setDefaultColumnStyle(6, dateStyle);
            sheet.setDefaultColumnStyle(7, dateStyle);
            sheet.createFreezePane(0, 1);

            var lists = book.createSheet("Listas");
            var people = members.findAll().stream().filter(TeamMember::isActive).map(TeamMember::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList();
            dropdown(book, sheet, lists, 0, "Proyectos",
                openProjects().stream().map(Project::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList(), 0);
            dropdown(book, sheet, lists, 1, "Personas", people, 3, 4, 5);
            dropdown(book, sheet, lists, 2, "Prioridades", List.copyOf(labels("PRIORITY").values()), 8);
            dropdown(book, sheet, lists, 3, "Estados", List.copyOf(labels("TASK_STATUS").values()), 9);

            var help = book.createSheet("Ayuda");
            String[] notes = {
                "Escribe una tarea por fila en la hoja Tareas y vuelve a cargar este archivo.",
                "Encabezado rojo = obligatorio (Proyecto y Tarea). Encabezado azul = opcional.",
                "Subtarea de: nombre de la tarea principal (de esta planilla o ya creada en el mismo proyecto).",
                "Fechas: día/mes/año, por ejemplo 15/03/2027.",
                "Sin prioridad queda Media; sin estado queda Pendiente.",
                "Máximo " + MAX_ROWS + " tareas por carga.",
                "Ejemplo: Proyecto = (elige uno) · Tarea = Preparar paso a producción · Inicio = 15/03/2027"
            };
            for (int i = 0; i < notes.length; i++) help.createRow(i).createCell(0).setCellValue(notes[i]);
            help.setColumnWidth(0, 110 * 256);
            book.write(output);
            return output.toByteArray();
        }
    }

    private void dropdown(XSSFWorkbook book, Sheet target, Sheet lists, int column, String title,
                          List<String> values, int... targets) {
        row(lists, 0).createCell(column).setCellValue(title);
        lists.setColumnWidth(column, 34 * 256);
        for (int i = 0; i < values.size(); i++) row(lists, i + 1).createCell(column).setCellValue(values.get(i));
        if (values.isEmpty()) return;
        var name = book.createName();
        name.setNameName("Lista" + title);
        char letter = (char) ('A' + column);
        name.setRefersToFormula("Listas!$" + letter + "$2:$" + letter + "$" + (values.size() + 1));
        var helper = target.getDataValidationHelper();
        for (int c : targets) {
            var validation = helper.createValidation(helper.createFormulaListConstraint("Lista" + title),
                new CellRangeAddressList(1, MAX_ROWS, c, c));
            validation.setShowErrorBox(true);
            validation.createErrorBox("Valor no válido", "Elige un valor de la lista.");
            target.addValidationData(validation);
        }
    }

    private static org.apache.poi.ss.usermodel.Row row(Sheet sheet, int index) {
        var row = sheet.getRow(index);
        return row == null ? sheet.createRow(index) : row;
    }

    // ── Revisión y creación ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Row> preview(MultipartFile file) {
        return parse(file).stream().map(Parsed::row).toList();
    }

    /** Crea las filas elegidas. Una subtarea espera a que su tarea principal exista. */
    @Transactional
    public TaskImportResult apply(MultipartFile file, Collection<Integer> lines) {
        var wanted = new HashSet<>(lines);
        var pending = new ArrayList<>(parse(file).stream()
            .filter(p -> wanted.contains(p.row().line()) && p.request() != null).toList());
        int skipped = wanted.size() - pending.size();
        var created = new HashMap<Integer, Long>();
        var warnings = new ArrayList<String>();
        boolean progress = true;
        while (progress) {
            progress = false;
            for (var iterator = pending.iterator(); iterator.hasNext(); ) {
                var item = iterator.next();
                Long parentId = item.parentId();
                if (item.parentLine() != null) {
                    parentId = created.get(item.parentLine());
                    if (parentId == null) continue;
                }
                var r = item.request();
                var task = taskService.createAndReturnTask(new TaskRequest(r.title(), r.description(), r.status(),
                    r.priority(), r.projectId(), r.assigneeIds(), r.startDate(), r.dueDate(), r.progressActual(),
                    parentId, null));
                created.put(item.row().line(), task.getId());
                iterator.remove();
                progress = true;
            }
        }
        for (var item : pending) {
            warnings.add("Fila " + item.row().line() + ": no se creó porque su tarea principal no se cargó.");
        }
        return new TaskImportResult(created.size(), skipped + pending.size(), warnings);
    }

    private List<Parsed> parse(MultipartFile file) {
        List<Map<String, Object>> raw = read(file);
        var projectsByName = new HashMap<String, Project>();
        openProjects().forEach(p -> projectsByName.put(key(p.getName()), p));
        var people = new HashMap<String, List<TeamMember>>();
        members.findAll().stream().filter(TeamMember::isActive).forEach(m -> people.computeIfAbsent(key(m.getName()), k -> new ArrayList<>()).add(m));
        var statuses = byLabel("TASK_STATUS");
        var priorities = byLabel("PRIORITY");

        var existing = new HashMap<String, List<Long>>();
        tasks.findAll().forEach(t -> {
            if (t.getProject() != null)
                existing.computeIfAbsent(t.getProject().getId() + "|" + key(t.getTitle()), k -> new ArrayList<>()).add(t.getId());
        });
        var inFile = new HashMap<String, List<Integer>>();
        for (var cells : raw) {
            inFile.computeIfAbsent(key(text(cells, 0)) + "|" + key(text(cells, 1)), k -> new ArrayList<>())
                .add((Integer) cells.get("line"));
        }

        var result = new ArrayList<Parsed>();
        for (var cells : raw) {
            int line = (Integer) cells.get("line");
            var errors = new ArrayList<String>();
            var warnings = new ArrayList<String>();
            String projectName = text(cells, 0), title = text(cells, 1), parent = text(cells, 2), description = text(cells, 10);

            Project project = projectsByName.get(key(projectName));
            if (projectName.isEmpty()) errors.add("Falta el proyecto.");
            else if (project == null) errors.add("El proyecto «" + projectName + "» no existe o no está activo.");
            if (title.isEmpty()) errors.add("Falta el nombre de la tarea.");
            else if (title.length() > 255) errors.add("El nombre supera los 255 caracteres.");

            var assignees = new LinkedHashMap<Long, String>();
            for (int c = 3; c <= 5; c++) {
                String person = text(cells, c);
                if (person.isEmpty()) continue;
                var found = people.getOrDefault(key(person), List.of());
                if (found.size() == 1) assignees.put(found.get(0).getId(), found.get(0).getName());
                else warnings.add("«" + person + (found.isEmpty() ? "» no está en Equipo" : "» está repetido en Equipo") + ": se creará sin esa persona.");
            }

            LocalDate start = date(cells.get("6"), "inicio", errors);
            LocalDate due = date(cells.get("7"), "término", errors);
            if (start != null && due != null && due.isBefore(start)) errors.add("El término es anterior al inicio.");

            String priority = priorities.get(key(text(cells, 8).isEmpty() ? labels("PRIORITY").get("MEDIUM") : text(cells, 8)));
            if (priority == null) errors.add("La prioridad «" + text(cells, 8) + "» no existe.");
            String status = statuses.get(key(text(cells, 9).isEmpty() ? labels("TASK_STATUS").get("TODO") : text(cells, 9)));
            if (status == null) errors.add("El estado «" + text(cells, 9) + "» no existe.");

            Integer parentLine = null;
            Long parentId = null;
            if (!parent.isEmpty() && project != null) {
                var rows = inFile.getOrDefault(key(projectName) + "|" + key(parent), List.of());
                var saved = existing.getOrDefault(project.getId() + "|" + key(parent), List.of());
                if (rows.size() == 1 && rows.get(0) != line) parentLine = rows.get(0);
                else if (rows.isEmpty() && saved.size() == 1) parentId = saved.get(0);
                else if (rows.isEmpty() && saved.isEmpty()) errors.add("No se encontró la tarea principal «" + parent + "» en ese proyecto.");
                else errors.add("«" + parent + "» no identifica una sola tarea principal.");
            }

            boolean duplicate = false;
            if (project != null && !title.isEmpty()) {
                if (existing.containsKey(project.getId() + "|" + key(title))) {
                    duplicate = true;
                    warnings.add("Ya existe una tarea con ese nombre en el proyecto.");
                } else if (inFile.get(key(projectName) + "|" + key(title)).get(0) != line) {
                    duplicate = true;
                    warnings.add("Está repetida en la planilla.");
                }
            }

            TaskRequest request = errors.isEmpty() ? new TaskRequest(title, description.isEmpty() ? null : description,
                TaskStatus.valueOf(status), TaskPriority.valueOf(priority), project.getId(),
                List.copyOf(assignees.keySet()), start, due, "DONE".equals(status) ? 100 : 0, null, null) : null;
            result.add(new Parsed(new Row(line, project == null ? projectName : project.getName(), title, parent,
                List.copyOf(assignees.values()), start, due,
                priority == null ? text(cells, 8) : labels("PRIORITY").get(priority),
                status == null ? text(cells, 9) : labels("TASK_STATUS").get(status),
                duplicate, errors, warnings), request, parentLine, parentId));
        }
        rejectCycles(result);
        return result;
    }

    private void rejectCycles(List<Parsed> rows) {
        var parents = new HashMap<Integer, Integer>();
        rows.forEach(p -> { if (p.parentLine() != null) parents.put(p.row().line(), p.parentLine()); });
        for (int i = 0; i < rows.size(); i++) {
            var item = rows.get(i);
            var seen = new HashSet<Integer>();
            Integer current = item.row().line();
            while (current != null && seen.add(current)) current = parents.get(current);
            if (current == null) continue;
            item.row().errors().add("Las subtareas se apuntan entre sí en círculo.");
            rows.set(i, new Parsed(item.row(), null, item.parentLine(), null));
        }
    }

    /** Cada fila: número de línea, textos por columna y, para las fechas, el valor tal como viene. */
    private List<Map<String, Object>> read(MultipartFile file) {
        try (var input = file.getInputStream(); var book = new XSSFWorkbook(input)) {
            var sheet = book.getSheet(SHEET);
            if (sheet == null) sheet = book.getSheetAt(0);
            var format = new DataFormatter();
            var header = sheet.getRow(0);
            for (int c = 0; c < HEADERS.length; c++) {
                String found = header == null ? "" : format.formatCellValue(header.getCell(c))
                    .replaceAll("[(](obligatorio|opcional)[)]", "").trim();
                if (!key(found).equals(key(HEADERS[c])))
                    throw new IllegalArgumentException("El archivo no es la plantilla: falta la columna «" + HEADERS[c] + "».");
            }
            var rows = new ArrayList<Map<String, Object>>();
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                var source = sheet.getRow(i);
                if (source == null) continue;
                var cells = new HashMap<String, Object>();
                for (int c = 0; c < HEADERS.length; c++) {
                    var cell = source.getCell(c);
                    if (cell == null) continue;
                    if ((c == 6 || c == 7) && cell.getCellType() == CellType.NUMERIC) {
                        cells.put("" + c, cell.getLocalDateTimeCellValue().toLocalDate());
                    } else {
                        String value = format.formatCellValue(cell).trim();
                        if (!value.isEmpty()) cells.put("" + c, value);
                    }
                }
                if (cells.isEmpty()) continue;
                cells.put("line", i + 1);
                rows.add(cells);
                if (rows.size() > MAX_ROWS) throw new IllegalArgumentException("La carga admite hasta " + MAX_ROWS + " tareas.");
            }
            if (rows.isEmpty()) throw new IllegalArgumentException("La plantilla no tiene tareas.");
            return rows;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("No se pudo leer el archivo. Usa la plantilla en formato .xlsx.");
        }
    }

    private static String text(Map<String, Object> cells, int column) {
        Object value = cells.get("" + column);
        return value == null ? "" : value.toString();
    }

    private static LocalDate date(Object value, String name, List<String> errors) {
        if (value == null) return null;
        if (value instanceof LocalDate date) return date;
        for (String pattern : List.of("d/M/uuuu", "d-M-uuuu", "uuuu-MM-dd")) {
            try {
                return LocalDate.parse(value.toString(), DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT));
            } catch (DateTimeParseException ignored) {
                // Se prueba el siguiente formato.
            }
        }
        errors.add("La fecha de " + name + " «" + value + "» no se entiende.");
        return null;
    }

    private List<Project> openProjects() {
        return projects.findAll().stream().filter(p -> p.getStatus() != ProjectStatus.ON_HOLD
            && p.getStatus() != ProjectStatus.COMPLETED && p.getStatus() != ProjectStatus.CLOSED).toList();
    }

    /** Código → nombre visible, según lo definido en Configuración. */
    private Map<String, String> labels(String list) {
        var labels = new LinkedHashMap<String, String>();
        if (list.equals("PRIORITY")) {
            labels.put("LOW", "Baja"); labels.put("MEDIUM", "Media"); labels.put("HIGH", "Alta"); labels.put("CRITICAL", "Crítica");
        } else {
            labels.put("TODO", "Pendiente"); labels.put("IN_PROGRESS", "En progreso"); labels.put("IN_REVIEW", "En revisión");
            labels.put("DONE", "Completada"); labels.put("BLOCKED", "Bloqueada"); labels.put("STOPPED", "Detenido");
        }
        try {
            catalog.all().stream().filter(o -> o.catalog().equals(list)).forEach(o -> {
                if (o.active()) labels.put(o.code(), o.label());
                else labels.remove(o.code());
            });
        } catch (org.springframework.dao.DataAccessException e) {
            // Sin la tabla del mantenedor quedan los nombres de fábrica.
        }
        return labels;
    }

    private Map<String, String> byLabel(String list) {
        var codes = new HashMap<String, String>();
        labels(list).forEach((code, label) -> codes.put(key(label), code));
        return codes;
    }

    /** Compara nombres sin distinguir mayúsculas, acentos ni espacios repetidos. */
    private static String key(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
