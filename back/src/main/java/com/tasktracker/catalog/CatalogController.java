package com.tasktracker.catalog;

import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("!kova") // Las instancias KOVA no tienen estas tablas: la interfaz usa los valores por defecto.
@RequestMapping("/api/catalogs")
public class CatalogController {
    private final CatalogService service;
    public CatalogController(CatalogService service){this.service=service;}

    @GetMapping public List<CatalogService.Option> all(){return service.all();}
    @PostMapping("/{catalog}") public ResponseEntity<Void> add(@PathVariable String catalog,@RequestBody CatalogService.Edit edit){
        service.add(catalog,edit);return ResponseEntity.noContent().build();
    }
    // El código va como parámetro porque los roles pueden contener espacios o barras.
    @PutMapping("/{catalog}") public ResponseEntity<Void> update(@PathVariable String catalog,@RequestParam String code,@RequestBody CatalogService.Edit edit){
        service.update(catalog,code,edit);return ResponseEntity.noContent().build();
    }
    @DeleteMapping("/{catalog}") public ResponseEntity<Void> delete(@PathVariable String catalog,@RequestParam String code){
        service.delete(catalog,code);return ResponseEntity.noContent().build();
    }
    @ExceptionHandler(ResponseStatusException.class) public ResponseEntity<Map<String,String>> explain(ResponseStatusException e){
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",Objects.requireNonNullElse(e.getReason(),"No se pudo guardar.")));
    }
}
