package com.tasktracker.controller;

import com.tasktracker.dto.CommentDTO;
import com.tasktracker.dto.StatusUpdateRequest;
import com.tasktracker.dto.TaskDTO;
import com.tasktracker.dto.TaskImportResult;
import com.tasktracker.dto.TaskRequest;
import com.tasktracker.dto.TaskViewExportRow;
import com.tasktracker.model.TaskPriority;
import com.tasktracker.model.TaskStatus;
import com.tasktracker.service.TaskBulkLoadService;
import com.tasktracker.service.TaskService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
public class TaskController {

    private final com.tasktracker.service.RowHierarchyService hierarchy;
    private final TaskService taskService;
    private final TaskBulkLoadService bulkLoad;
    private final com.tasktracker.service.TaskViewExcelService taskViewExcel;

    @PatchMapping("/bulk")
    public List<TaskDTO> bulkUpdate(@Valid @RequestBody com.tasktracker.dto.TaskBulkUpdateRequest request) {
        return taskService.bulkUpdate(request);
    }

    @PostMapping("/bulk-delete")
    public Map<String, Integer> bulkDelete(@RequestBody List<Long> ids) {
        return Map.of("deleted", taskService.bulkDelete(ids));
    }

    @PostMapping("/export/view")
    public ResponseEntity<byte[]> exportView(
            @RequestBody @jakarta.validation.constraints.NotEmpty
            @jakarta.validation.constraints.Size(max = 10000)
            List<@Valid TaskViewExportRow> rows) throws IOException {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"tareas.xlsx\"")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(taskViewExcel.export(rows));
    }

 @PatchMapping("/{id}/hierarchy")
 @ResponseStatus(HttpStatus.NO_CONTENT)
 public void move(@PathVariable Long id, @RequestBody com.tasktracker.dto.HierarchyMoveRequest request) {
  hierarchy.moveTask(id, request);
 }
    @GetMapping
    public List<TaskDTO> getAll(
        @RequestParam(required = false) List<Long>   projectId,
        @RequestParam(required = false) List<String> status,
        @RequestParam(required = false) List<String> priority,
        @RequestParam(required = false) List<Long>   assigneeId
    ) {
        List<TaskStatus> statuses = null;
        if (status != null && !status.isEmpty()) {
            statuses = new ArrayList<>();
            for (String s : status) {
                try {
                    statuses.add(TaskStatus.valueOf(s.trim().toUpperCase()));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Invalid status value provided: '" + s + "'. Allowed values are: " + TaskStatus.values());
                }
            }
        }

        List<TaskPriority> priorities = null;
        if (priority != null && !priority.isEmpty()) {
            priorities = new ArrayList<>();
            for (String p : priority) {
                try {
                    priorities.add(TaskPriority.valueOf(p.trim().toUpperCase()));
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Invalid priority value provided: '" + p + "'. Allowed values are: " + TaskPriority.values());
                }
            }
        }

        return taskService.findAll(projectId, statuses, priorities, assigneeId);
    }

    @GetMapping("/{id}")
    public TaskDTO getById(@PathVariable Long id) {
        return taskService.findById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TaskDTO create(@Valid @RequestBody TaskRequest req) {
        return taskService.create(req);
    }

    @PutMapping("/{id}")
    public TaskDTO update(@PathVariable Long id, @Valid @RequestBody TaskRequest req) {
        return taskService.update(id, req);
    }

    @PatchMapping("/{id}/status")
    public TaskDTO updateStatus(@PathVariable Long id, @Valid @RequestBody StatusUpdateRequest req) {
        TaskStatus taskStatus;
        try {
            taskStatus = TaskStatus.valueOf(req.status().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Estado de tarea no válido: '" + req.status() + "'. Los valores permitidos son: " + TaskStatus.values());
        }
        return taskService.updateStatus(id, taskStatus);
    }

    @PostMapping("/{id}/comments")
    public TaskDTO addComment(@PathVariable Long id, @RequestBody CommentDTO comment) {
        return taskService.addComment(id, comment);
    }

    @PutMapping("/{id}/comments/{commentId}")
    public TaskDTO updateComment(@PathVariable Long id, @PathVariable Long commentId, @RequestBody CommentDTO comment) {
        return taskService.updateComment(id, commentId, comment);
    }

    @DeleteMapping("/{id}/comments/{commentId}")
    public TaskDTO deleteComment(@PathVariable Long id, @PathVariable Long commentId) {
        return taskService.deleteComment(id, commentId);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        taskService.delete(id);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAll() {
        taskService.deleteAll();
    }

    @PostMapping(value = "/import/preview", consumes = "multipart/form-data")
    public List<com.tasktracker.service.TaskBulkLoadService.Row> importPreview(@RequestParam("file") MultipartFile file) {
        return bulkLoad.preview(file);
    }

    @PostMapping(value = "/import/apply", consumes = "multipart/form-data")
    public TaskImportResult importApply(@RequestParam("file") MultipartFile file,
            @RequestParam("lines") List<Integer> lines) {
        return bulkLoad.apply(file, lines);
    }

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> downloadTemplate() throws IOException {
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"plantilla-tareas.xlsx\"")
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(bulkLoad.template());
    }
}
