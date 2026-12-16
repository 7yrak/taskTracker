package com.tasktracker.service;

import com.tasktracker.capacity.CapacityService;
import com.tasktracker.catalog.CatalogService;
import com.tasktracker.model.TeamMember;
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
import java.util.*;
import java.util.regex.Pattern;

/**
 * Carga masiva del equipo desde una planilla Excel. Solo crea personas: nunca modifica ni borra.
 * Por defecto es todo-o-nada (si alguna fila tiene errores no se crea nada); con {@code skipInvalid}
 * se crean las filas válidas y las demás quedan informadas.
 */
@Service
@RequiredArgsConstructor
public class TeamBulkLoadService {
    static final int MAX_ROWS = 300;
    private static final String SHEET = "Equipo";
    private static final String[] HEADERS = {"Nombre", "Correo", "Rol"};
    private static final int[] WIDTHS = {34, 40, 30};
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s,;]+@[^@\\s,;]+\\.[^@\\s,;]{2,}$");

    public enum Status { NEW, EXISTS, INACTIVE_EXISTS, ERROR }

    /** Fila revisada. {@code status} resume qué ocurrirá con ella al confirmar. */
    public record Row(int line, String name, String email, String role, Status status,
                      List<String> errors, List<String> warnings) {}

    public record Preview(List<Row> rows, int toCreate, int existing, int withErrors, int maxRows) {}

    public record Result(int created, int skippedExisting, int skippedInvalid, int addedToRoster, List<String> warnings) {}

    private final TeamMemberRepository members;
    private final CatalogService catalog;
    /** En instancias KOVA no hay tablas de Capacidad: «agregar al planificador» no hace nada. */
    private final org.springframework.beans.factory.ObjectProvider<CapacityService> capacityProvider;
    private final org.springframework.core.env.Environment env;

    /** KOVA no tiene lista de roles de Configuración (catalog_option no existe): el rol es texto libre. */
    private boolean kova() { return env.acceptsProfiles(org.springframework.core.env.Profiles.of("kova")); }

    private List<CatalogService.Option> roleOptions() {
        if (kova()) return List.of();
        return catalog.all().stream().filter(o -> o.catalog().equals("ROLE")).toList();
    }

    private boolean addToRoster(Long memberId) {
        if (kova()) return false; // CapacityService existe en KOVA, pero sus tablas no.
        var capacity = capacityProvider.getIfAvailable();
        if (capacity == null) return false;
        capacity.addToRoster(memberId);
        return true;
    }

    // ── Plantilla ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public byte[] template() throws IOException {
        try (var book = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet(SHEET);
            var header = sheet.createRow(0);
            var requiredStyle = ExcelReportStyle.cell(book, "B91C1C", true);
            var optionalStyle = ExcelReportStyle.cell(book, "0369A1", true);
            for (int c = 0; c < HEADERS.length; c++) {
                var cell = header.createCell(c);
                boolean required = c < 2;
                cell.setCellValue(HEADERS[c] + (required ? " (obligatorio)" : " (opcional)"));
                cell.setCellStyle(required ? requiredStyle : optionalStyle);
                sheet.setColumnWidth(c, WIDTHS[c] * 256);
            }
            sheet.createFreezePane(0, 1);

            var lists = book.createSheet("Listas");
            var roles = roleOptions().stream().filter(CatalogService.Option::active)
                .map(CatalogService.Option::label).sorted(String.CASE_INSENSITIVE_ORDER).toList();
            lists.createRow(0).createCell(0).setCellValue("Roles");
            lists.setColumnWidth(0, 34 * 256);
            for (int i = 0; i < roles.size(); i++) lists.createRow(i + 1).createCell(0).setCellValue(roles.get(i));
            if (!roles.isEmpty()) {
                var name = book.createName();
                name.setNameName("ListaRoles");
                name.setRefersToFormula("Listas!$A$2:$A$" + (roles.size() + 1));
                var helper = sheet.getDataValidationHelper();
                var validation = helper.createValidation(helper.createFormulaListConstraint("ListaRoles"),
                    new CellRangeAddressList(1, MAX_ROWS, 2, 2));
                // Un rol nuevo es válido: se agrega a Configuración al confirmar la carga.
                validation.setShowErrorBox(false);
                sheet.addValidationData(validation);
            }

            var help = book.createSheet("Ayuda");
            String[] notes = {
                "Escribe una persona por fila en la hoja Equipo y vuelve a cargar este archivo.",
                "Encabezado rojo = obligatorio (Nombre y Correo). Encabezado azul = opcional.",
                "El correo identifica a la persona: si ya existe en Equipo, la fila se omite (no se modifica).",
                "El rol puede elegirse de la lista o escribirse; un rol nuevo se agrega a Configuración.",
                "Máximo " + MAX_ROWS + " personas por carga.",
                "Ejemplo: Nombre = Ana Reyes · Correo = ana.reyes@empresa.com · Rol = Analista"
            };
            for (int i = 0; i < notes.length; i++) help.createRow(i).createCell(0).setCellValue(notes[i]);
            help.setColumnWidth(0, 110 * 256);
            book.write(output);
            return output.toByteArray();
        }
    }

    // ── Revisión y creación ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Preview preview(MultipartFile file) {
        var rows = parse(file);
        int create = (int) rows.stream().filter(r -> r.status() == Status.NEW).count();
        int errors = (int) rows.stream().filter(r -> r.status() == Status.ERROR).count();
        return new Preview(rows, create, rows.size() - create - errors, errors, MAX_ROWS);
    }

    @Transactional
    public Result apply(MultipartFile file, boolean skipInvalid, boolean addToRoster) {
        var rows = parse(file);
        long invalid = rows.stream().filter(r -> r.status() == Status.ERROR).count();
        if (invalid > 0 && !skipInvalid)
            throw new IllegalArgumentException("La planilla tiene " + invalid + " fila(s) con errores y no se creó nada. "
                + "Corrígela o confirma cargando solo las filas válidas.");
        var known = new HashSet<String>();
        roleOptions().forEach(o -> known.add(key(o.label())));
        var warnings = new ArrayList<String>();
        int created = 0, existing = 0, roster = 0;
        var byEmail = new HashMap<String, TeamMember>();
        members.findAll().forEach(m -> byEmail.put(key(m.getEmail()), m));
        for (var row : rows) {
            if (row.status() == Status.ERROR) continue;
            if (row.status() != Status.NEW) {
                existing++;
                // Quien ya está en Equipo y activo también puede entrar al planificador de Disponibilidad.
                var saved = byEmail.get(key(row.email()));
                if (addToRoster && row.status() == Status.EXISTS && saved != null) { if (addToRoster(saved.getId())) roster++; }
                continue;
            }
            if (!kova() && !row.role().isEmpty() && known.add(key(row.role()))) {
                try {
                    catalog.add("ROLE", new CatalogService.Edit(row.role(), null, null, null, null));
                } catch (RuntimeException e) {
                    warnings.add("Fila " + row.line() + ": el rol «" + row.role() + "» no se pudo agregar a Configuración.");
                }
            }
            var saved = members.save(TeamMember.builder().name(row.name()).email(row.email())
                .role(row.role().isEmpty() ? null : row.role()).build());
            created++;
            if (addToRoster) { if (addToRoster(saved.getId())) roster++; }
        }
        if (invalid > 0) warnings.add(invalid + " fila(s) con errores no se cargaron.");
        return new Result(created, existing, (int) invalid, roster, warnings);
    }

    private List<Row> parse(MultipartFile file) {
        var raw = read(file);
        var byEmail = new HashMap<String, TeamMember>();
        members.findAll().forEach(m -> byEmail.put(key(m.getEmail()), m));
        var firstLine = new HashMap<String, Integer>();
        var result = new ArrayList<Row>();
        for (var cells : raw) {
            int line = cells.line();
            String name = cells.cells()[0], email = cells.cells()[1], role = cells.cells()[2];
            var errors = new ArrayList<String>();
            var warnings = new ArrayList<String>();
            if (name.isEmpty()) errors.add("Falta el nombre.");
            else if (name.length() > 255) errors.add("El nombre supera los 255 caracteres.");
            if (email.isEmpty()) errors.add("Falta el correo.");
            else if (!EMAIL.matcher(email).matches() || email.length() > 255) errors.add("El correo «" + email + "» no es válido.");
            if (role.length() > 60) errors.add("El rol admite hasta 60 caracteres.");
            Status status = Status.NEW;
            if (!email.isEmpty() && errors.isEmpty()) {
                Integer previous = firstLine.putIfAbsent(key(email), line);
                var saved = byEmail.get(key(email));
                if (previous != null) errors.add("El correo está repetido en la planilla (fila " + previous + ").");
                else if (saved != null) {
                    status = saved.isActive() ? Status.EXISTS : Status.INACTIVE_EXISTS;
                    warnings.add(saved.isActive() ? "Ya existe en Equipo: se omite."
                        : "Existe dada de baja: se omite. Reactívala desde Equipo.");
                }
            }
            if (!errors.isEmpty()) status = Status.ERROR;
            result.add(new Row(line, name, email, role, status, errors, warnings));
        }
        return result;
    }

    /** Fila no vacía de la planilla: número de línea y texto de cada columna. */
    private record Raw(int line, String[] cells) {}

    private List<Raw> read(MultipartFile file) {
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
            var rows = new ArrayList<Raw>();
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                var source = sheet.getRow(i);
                if (source == null) continue;
                var cells = new String[HEADERS.length];
                Arrays.fill(cells, "");
                boolean any = false;
                for (int c = 0; c < HEADERS.length; c++) {
                    var cell = source.getCell(c);
                    if (cell == null) continue;
                    cells[c] = format.formatCellValue(cell).trim();
                    any |= !cells[c].isEmpty();
                }
                if (!any) continue;
                rows.add(new Raw(i + 1, cells));
                if (rows.size() > MAX_ROWS) throw new IllegalArgumentException("La carga admite hasta " + MAX_ROWS + " personas.");
            }
            if (rows.isEmpty()) throw new IllegalArgumentException("La planilla no tiene personas.");
            return rows;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("No se pudo leer el archivo. Usa la plantilla en formato .xlsx.");
        }
    }

    private static String key(String value) {
        return Normalizer.normalize(value == null ? "" : value.trim(), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
