package com.tasktracker.incident;

import java.io.IOException;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("!kova")
@RequestMapping("/api/production-incidents")
public class ProductionIncidentController {
    private final ProductionIncidentService service;
    public ProductionIncidentController(ProductionIncidentService service) { this.service = service; }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> explain(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", Objects.toString(e.getReason(), "No se pudo completar la operación.")));
    }
    @GetMapping public List<ProductionIncidentService.Incident> list() { return service.list(); }
    @GetMapping("/{number}/log") public List<ProductionIncidentService.Entry> log(@PathVariable String number) { return service.log(number); }
    @PutMapping("/{number}") public ResponseEntity<Void> edit(@PathVariable String number, @RequestBody ProductionIncidentService.Edit edit) {
        service.edit(number, edit);
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/preview") public ProductionIncidentService.Preview preview(@RequestParam MultipartFile file) throws IOException {
        try (var stream = file.getInputStream()) { return service.preview(stream); }
    }
    @PostMapping("/apply") public ProductionIncidentService.Result apply(@RequestBody ProductionIncidentService.Apply request) {
        return service.apply(request);
    }
}
