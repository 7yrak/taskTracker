package com.tasktracker.config;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Colores personalizados de la interfaz (marca, paleta de estados y leyenda de Disponibilidad).
 * La lista de tokens permitidos debe coincidir con {@code front/src/app/core/theme-tokens.ts}.
 * Solo se guardan los valores que difieren de los de fábrica. Lee cualquier usuario; escribe OWNER/ADMIN.
 */
@RestController
@org.springframework.context.annotation.Profile("!kova") // Las instancias KOVA no tienen Configuración ni la tabla app_theme.
@RequestMapping("/api/theme")
public class ThemeController {

    static final Set<String> TOKENS = Set.of(
        "accent", "header", "signal",
        "red", "orange", "amber", "green", "blue", "purple", "pink", "gray",
        "holiday", "nonworking", "overload");
    private static final Pattern HEX = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private final JdbcTemplate db;

    public ThemeController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping
    public Map<String, String> get() {
        var result = new TreeMap<String, String>();
        db.query("SELECT token, hex FROM app_theme", rs -> { result.put(rs.getString(1), rs.getString(2)); });
        return result;
    }

    /** Reemplaza el conjunto completo de personalizaciones: todo se valida antes de guardar. */
    @PutMapping
    @Transactional
    public Map<String, String> put(@RequestBody Map<String, String> colors) {
        if (colors.size() > TOKENS.size()) throw new IllegalArgumentException("Hay colores de más.");
        var clean = new TreeMap<String, String>();
        colors.forEach((token, value) -> {
            if (!TOKENS.contains(token)) throw new IllegalArgumentException("El color «" + token + "» no existe.");
            if (value == null || !HEX.matcher(value).matches())
                throw new IllegalArgumentException("El color de «" + token + "» debe ser hexadecimal, por ejemplo #215B7A.");
            clean.put(token, value.toUpperCase(Locale.ROOT));
        });
        db.update("DELETE FROM app_theme");
        clean.forEach((token, value) -> db.update("INSERT INTO app_theme(token, hex) VALUES (?, ?)", token, value));
        return clean;
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset() {
        db.update("DELETE FROM app_theme");
    }
}
