package com.tasktracker.service;

import com.tasktracker.dto.TaskDTO;
import com.tasktracker.dto.TaskRequest;
import com.tasktracker.dto.CommentDTO;
import com.tasktracker.model.*;
import com.tasktracker.repository.TaskCommentRepository;
import com.tasktracker.repository.ProjectRepository;
import com.tasktracker.repository.TaskRepository;
import com.tasktracker.repository.TeamMemberRepository;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;


@Service
@RequiredArgsConstructor
@Transactional
public class TaskService {

    private static final Set<ProjectStatus> INACTIVE_PROJECT_STATUSES = Set.of(
        ProjectStatus.ON_HOLD,
        ProjectStatus.COMPLETED,
        ProjectStatus.CLOSED
    );

    private static final Logger logger = LoggerFactory.getLogger(TaskService.class);
    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final TeamMemberRepository memberRepository;
    private final TaskCommentRepository taskCommentRepository;
    private final ProjectService projectService;

    @Transactional(readOnly = true)
    public List<TaskDTO> findAll(List<Long> projectIds, List<TaskStatus> statuses,
                                  List<TaskPriority> priorities, List<Long> assigneeIds) {
        Specification<Task> spec = (root, query, cb) -> {
            if (query != null) query.distinct(true);
            List<Predicate> predicates = new ArrayList<>();
            var projectJoin = root.join("project", JoinType.LEFT);
            predicates.add(cb.or(
                cb.isNull(projectJoin.get("id")),
                cb.not(projectJoin.get("status").in(INACTIVE_PROJECT_STATUSES))
            ));
            if (projectIds   != null && !projectIds.isEmpty())
                predicates.add(projectJoin.get("id").in(projectIds));
            if (statuses     != null && !statuses.isEmpty())
                predicates.add(root.get("status").in(statuses));
            if (priorities   != null && !priorities.isEmpty())
                predicates.add(root.get("priority").in(priorities));
            if (assigneeIds  != null && !assigneeIds.isEmpty())
                predicates.add(root.join("assignees", JoinType.LEFT).get("id").in(assigneeIds));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return taskRepository.findAll(spec).stream().map(this::toDTO).toList();
    }

    @Transactional(readOnly = true)
    public TaskDTO findById(Long id) {
        return taskRepository.findById(id).map(this::toDTO)
            .orElseThrow(() -> new NoSuchElementException("Tarea no encontrada: " + id));
    }

    @Transactional(readOnly = true)
    public List<TaskDTO> findByProject(Long projectId) {
        return taskRepository.findByProjectId(projectId).stream().map(this::toDTO).toList();
    }

    /** Borra la selección completa o nada. Los grupos no entran: primero se borran sus subtareas. */
    public int bulkDelete(List<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty() || taskIds.size() > 500)
            throw new IllegalArgumentException("Selecciona entre 1 y 500 tareas");
        var ids = new LinkedHashSet<>(taskIds);
        lockHierarchyProjects();
        var selected = taskRepository.findAllById(ids);
        if (selected.size() != ids.size()) throw new IllegalArgumentException("Una tarea de la selección ya no existe. Actualiza la vista.");
        var affectedProjects = new TreeSet<Long>();
        for (Task task : selected) {
            if (!task.getChildren().isEmpty()) throw new IllegalArgumentException("La tarea #" + task.getId() + " es un grupo. Borra primero sus subtareas.");
            if (task.getProject() != null) affectedProjects.add(task.getProject().getId());
        }
        taskRepository.deleteAll(selected);
        taskRepository.flush();
        affectedProjects.forEach(projectService::syncStatusFromTasks);
        return selected.size();
    }

    public List<TaskDTO> bulkUpdate(com.tasktracker.dto.TaskBulkUpdateRequest request) {
        if (request.status() == null && request.priority() == null && !request.updateAssignees()
                && !request.updateStartDate() && !request.updateDueDate())
            throw new IllegalArgumentException("Selecciona al menos un cambio para aplicar");
        if (request.taskIds() == null || request.taskIds().isEmpty() || request.taskIds().size() > 500)
            throw new IllegalArgumentException("Selecciona entre 1 y 500 tareas");
        var ids = new LinkedHashSet<>(request.taskIds());
        if (ids.size() != request.taskIds().size()) throw new IllegalArgumentException("La selección contiene tareas repetidas");
        lockHierarchyProjects();
        var selected = taskRepository.findAllById(ids);
        if (selected.size() != ids.size()) throw new IllegalArgumentException("Una tarea de la selección ya no existe. Actualiza la vista.");
        List<TeamMember> assignees = null;
        if (request.updateAssignees()) {
            var memberIds = new LinkedHashSet<>(request.assigneeIds() == null ? List.<Long>of() : request.assigneeIds());
            assignees = memberRepository.findAllById(memberIds);
            if (assignees.size() != memberIds.size()) throw new IllegalArgumentException("Un responsable seleccionado ya no existe");
        }
        // Validate the entire selection before touching any entity. The transaction also
        // rolls back the whole batch if persistence or project synchronization fails.
        for (Task task : selected) {
            if (!task.getChildren().isEmpty()) throw new IllegalArgumentException("La tarea #" + task.getId() + " es un grupo. Selecciona sus subtareas para editar sus valores.");
            LocalDate start = request.updateStartDate() ? request.startDate() : task.getStartDate();
            LocalDate due = request.updateDueDate() ? request.dueDate() : task.getDueDate();
            if (start != null && due != null && start.isAfter(due))
                throw new IllegalArgumentException("Tarea #" + task.getId() + ": la fecha de inicio no puede ser posterior al vencimiento");
        }
        var affectedProjects = new TreeSet<Long>();
        for (Task task : selected) {
            if (request.status() != null) {
                task.setStatus(request.status());
                if (request.status() == TaskStatus.DONE) task.setProgressActual(100);
                else if (task.getProgressActual() != null && task.getProgressActual() >= 100) task.setProgressActual(0);
            }
            if (request.priority() != null) task.setPriority(request.priority());
            if (request.updateAssignees()) task.setAssignees(new ArrayList<>(assignees));
            if (request.updateStartDate()) task.setStartDate(request.startDate());
            if (request.updateDueDate()) task.setDueDate(request.dueDate());
            task.setUpdatedAt(LocalDateTime.now());
            if (task.getProject() != null) affectedProjects.add(task.getProject().getId());
        }
        taskRepository.flush();
        if (request.status() != null) affectedProjects.forEach(projectService::syncStatusFromTasks);
        Map<Long, Task> byId = selected.stream().collect(java.util.stream.Collectors.toMap(Task::getId, t -> t));
        return ids.stream().map(id -> toDTO(byId.get(id))).toList();
    }

    private void lockHierarchyProjects() {
        projectRepository.findAll().stream().map(Project::getId).sorted()
            .forEach(projectRepository::findLockedById);
    }

    public TaskDTO create(TaskRequest req) {
        lockHierarchyProjects();
        Task task = buildTask(new Task(), req);
        Task saved = taskRepository.save(task);
        syncProjectStatus(saved.getProject(), null);
        return toDTO(saved);
    }

    public TaskDTO update(Long id, TaskRequest req) {
        lockHierarchyProjects();
        Task task = taskRepository.findById(id)
            .orElseThrow(() -> new NoSuchElementException("Tarea no encontrada: " + id));
        Long oldProjectId = task.getProject() != null ? task.getProject().getId() : null;
        if (!Objects.equals(oldProjectId, req.projectId()) && (task.getParent()!=null || !task.getChildren().isEmpty()))
            throw new IllegalArgumentException("Para cambiar de proyecto un grupo, usa arrastrar y soltar");
        Task saved = taskRepository.save(buildTask(task, req));
        syncProjectStatus(saved.getProject(), oldProjectId);
        return toDTO(saved);
    }

    public TaskDTO updateStatus(Long id, TaskStatus status) { // Recibe TaskStatus directamente
        logger.info("Intentando actualizar estado de la tarea {} al estado: '{}'", id, status);
        Task task = taskRepository.findById(id)
            .orElseThrow(() -> new NoSuchElementException("Tarea no encontrada: " + id));
        if (status == null) {
            throw new IllegalArgumentException("El estado no puede ser nulo.");
        }
        task.setStatus(status);
        Task saved = taskRepository.save(task);
        syncProjectStatus(saved.getProject(), null);
        return toDTO(saved);
    }

    public TaskDTO addComment(Long id, CommentDTO commentDTO) {
        if (commentDTO == null || commentDTO.text() == null || commentDTO.text().trim().isEmpty()) {
            throw new IllegalArgumentException("El comentario no puede estar vacío.");
        }

        Task task = taskRepository.findById(id)
            .orElseThrow(() -> new NoSuchElementException("Tarea no encontrada: " + id));

        if (task.getComments() == null) {
            task.setComments(new ArrayList<>());
        }

        Comment comment = new Comment();
        comment.setAuthor(
            commentDTO.author() != null && !commentDTO.author().trim().isEmpty()
                ? commentDTO.author().trim()
                : "Tú"
        );
        comment.setText(commentDTO.text().trim());
        comment.setDate(commentDTO.date() != null ? commentDTO.date() : LocalDateTime.now());
        comment.setTask(task);

        task.getComments().add(comment);
        task.setUpdatedAt(LocalDateTime.now());

        Task saved = taskRepository.save(task);
        return toDTO(saved);
    }

    public TaskDTO updateComment(Long taskId, Long commentId, CommentDTO commentDTO) {
        if (commentDTO == null || commentDTO.text() == null || commentDTO.text().trim().isEmpty()) {
            throw new IllegalArgumentException("El comentario no puede estar vacío.");
        }

        Task task = taskRepository.findById(taskId)
            .orElseThrow(() -> new NoSuchElementException("Tarea no encontrada: " + taskId));
        Comment comment = taskCommentRepository.findById(commentId)
            .orElseThrow(() -> new NoSuchElementException("Comentario no encontrado: " + commentId));

        if (comment.getTask() == null || comment.getTask().getId() == null || !comment.getTask().getId().equals(task.getId())) {
            throw new NoSuchElementException("Comentario no encontrado: " + commentId);
        }

        comment.setText(commentDTO.text().trim());
        if (commentDTO.author() != null && !commentDTO.author().trim().isEmpty()) {
            comment.setAuthor(commentDTO.author().trim());
        }

        task.setUpdatedAt(LocalDateTime.now());
        Task saved = taskRepository.save(task);
        return toDTO(saved);
    }

    public TaskDTO deleteComment(Long taskId, Long commentId) {
        Task task = taskRepository.findById(taskId)
            .orElseThrow(() -> new NoSuchElementException("Tarea no encontrada: " + taskId));
        Comment comment = taskCommentRepository.findById(commentId)
            .orElseThrow(() -> new NoSuchElementException("Comentario no encontrado: " + commentId));

        if (comment.getTask() == null || comment.getTask().getId() == null || !comment.getTask().getId().equals(task.getId())) {
            throw new NoSuchElementException("Comentario no encontrado: " + commentId);
        }

        task.getComments().removeIf(c -> Objects.equals(c.getId(), commentId));
        task.setUpdatedAt(LocalDateTime.now());
        Task saved = taskRepository.save(task);
        return toDTO(saved);
    }

    // This is a helper for the import service to get the managed entity
    public Task createAndReturnTask(TaskRequest req) {
        Task task = buildTask(new Task(), req);
        Task saved = taskRepository.save(task);
        syncProjectStatus(saved.getProject(), null);
        return saved;
    }

    public void delete(Long id) {
        Task task = taskRepository.findById(id)
            .orElseThrow(() -> new NoSuchElementException("Tarea no encontrada: " + id));
        Long projectId = task.getProject() != null ? task.getProject().getId() : null;
        if (!taskRepository.existsById(id))
            throw new NoSuchElementException("Tarea no encontrada: " + id);
        taskRepository.detachFromParent(id);
        taskRepository.deleteById(id);
        syncProjectStatusById(projectId);
    }

    public void deleteAll() {
        // Borrar dependencias primero para evitar errores de restricción de clave foránea
        taskCommentRepository.deleteAllInBatch();
        taskRepository.deleteAllAssignees();
        taskRepository.clearAllParentReferences();
        taskRepository.deleteAllInBatch();
    }

    private void syncProjectStatus(Project project, Long previousProjectId) {
        if (previousProjectId != null && !previousProjectId.equals(project != null ? project.getId() : null)) {
            projectService.syncStatusFromTasks(previousProjectId);
        }
        if (project != null && project.getId() != null) {
            projectService.syncStatusFromTasks(project.getId());
        }
    }

    private void syncProjectStatusById(Long projectId) {
        if (projectId != null) {
            projectService.syncStatusFromTasks(projectId);
        }
    }

    private Task buildTask(Task task, TaskRequest req) {
        task.setTitle(req.title());
        task.setDescription(req.description());

        // Spring ya ha convertido el String a TaskStatus/TaskPriority
        if (req.status() != null) {
            task.setStatus(req.status());
        } else if (task.getStatus() == null) {
            task.setStatus(TaskStatus.TODO);
        }

        if (req.priority() != null) {
            task.setPriority(req.priority());
        } else if (task.getPriority() == null) {
            task.setPriority(TaskPriority.MEDIUM);
        }

        if (req.projectId() != null) {
            task.setProject(projectRepository.findById(req.projectId())
                .orElseThrow(() -> new NoSuchElementException("Proyecto no encontrado: " + req.projectId())));
        } else {
            task.setProject(null);
        }

        if (req.assigneeIds() != null && !req.assigneeIds().isEmpty()) {
            task.setAssignees(memberRepository.findAllById(req.assigneeIds()));
        } else {
            task.setAssignees(new ArrayList<>());
        }

        task.setStartDate(req.startDate());
        task.setDueDate(req.dueDate());

        if (req.progressActual() != null) {
            task.setProgressActual(Math.max(0, Math.min(100, req.progressActual())));
        } else if (task.getProgressActual() == null) {
            task.setProgressActual(0);
        }

        if (req.parentId() != null) {
            Task parent = taskRepository.findById(req.parentId())
                .orElseThrow(() -> new NoSuchElementException("Tarea padre no encontrada: " + req.parentId()));
            if (!Objects.equals(req.projectId(), parent.getProject()==null?null:parent.getProject().getId()))
                throw new IllegalArgumentException("La tarea padre debe pertenecer al mismo proyecto");
            if (isAncestorOf(task.getId(), parent))
                throw new IllegalArgumentException("Referencia circular: la tarea no puede ser padre de sí misma o de sus antecesores");
            task.setParent(parent);
        } else {
            task.setParent(null);
        }

        if (req.comments() != null) {
            task.getComments().clear();
            for (CommentDTO cDto : req.comments()) {
                Comment comment = new Comment();
                comment.setAuthor(cDto.author() != null ? cDto.author() : "Usuario");
                comment.setText(cDto.text());
                comment.setDate(cDto.date() != null ? cDto.date() : java.time.LocalDateTime.now());
                comment.setTask(task);
                task.getComments().add(comment);
            }
        }

        return task;
    }

    private boolean isAncestorOf(Long candidateId, Task node) {
        if (candidateId == null) return false;
        Task cursor = node;
        while (cursor != null) {
            if (cursor.getId() != null && cursor.getId().equals(candidateId)) return true;
            cursor = cursor.getParent();
        }
        return false;
    }

    // ── DTO conversion ────────────────────────────────────────────────────────

    private TaskDTO toDTO(Task t) {
        boolean hasChildren = t.getChildren() != null && !t.getChildren().isEmpty();

        // Apply the same completion rule to leaves and groups. Older completed
        // rows may retain a partial stored percentage; reading them must not
        // create false delay alerts or disagree with their parent's progress.
        int progressActual = computeProgressActual(t);

        LocalDate startDate = hasChildren ? computeStartDate(t) : t.getStartDate();
        LocalDate dueDate   = hasChildren ? computeDueDate(t)   : t.getDueDate();

        // For parent tasks: expected = avg of children's expected (same basis as actual).
        // This ensures real ≈ expected when each child is on track, avoiding false alerts.
        Integer progressExpected = hasChildren
            ? computeProgressExpectedFromChildren(t)
            : computeProgressExpected(t, startDate, dueDate);

        String status   = computeStatus(t).name();
        String priority = hasChildren ? computePriority(t).name() : (t.getPriority() != null ? t.getPriority().name() : null);

        List<Long>   assigneeIds   = hasChildren ? computeAssigneeIds(t)   : t.getAssignees().stream().map(TeamMember::getId).toList();
        List<String> assigneeNames = hasChildren ? computeAssigneeNames(t) : t.getAssignees().stream().map(TeamMember::getName).toList();

        List<CommentDTO> comments = t.getComments().stream()
            .map(c -> new CommentDTO(c.getId(), c.getAuthor(), c.getText(), c.getDate()))
            .sorted(Comparator.comparing(CommentDTO::date))
            .toList();

        return new TaskDTO(
            t.getId(),
            t.getTitle(),
            t.getDescription(),
            status,
            priority,
            t.getProject() != null ? t.getProject().getId()    : null,
            t.getProject() != null ? t.getProject().getName()  : null,
            t.getProject() != null ? t.getProject().getColor() : null,
            assigneeIds,
            assigneeNames,
            startDate,
            dueDate,
            t.getCreatedAt(),
            t.getUpdatedAt(),
            progressActual,
            progressExpected,
            t.getParent() != null ? t.getParent().getId() : null,
            hasChildren,
            comments
        );
    }

    // ── Derived property helpers (recursive) ──────────────────────────────────

    private int computeProgressActual(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty()) {
            if (t.getStatus() == TaskStatus.DONE) return 100;
            return t.getProgressActual() != null ? t.getProgressActual() : 0;
        }
        return (int) Math.round(children.stream()
            .mapToInt(this::computeProgressActual)
            .average().orElse(0));
    }

    private LocalDate computeStartDate(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty()) return t.getStartDate();
        return children.stream()
            .map(this::computeStartDate)
            .filter(Objects::nonNull)
            .min(Comparator.naturalOrder())
            .orElse(null);
    }

    private LocalDate computeDueDate(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty()) return t.getDueDate();
        return children.stream()
            .map(this::computeDueDate)
            .filter(Objects::nonNull)
            .max(Comparator.naturalOrder())
            .orElse(null);
    }

    private TaskStatus computeStatus(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty()) {
            if (t.getProgressActual() != null && t.getProgressActual() >= 100) return TaskStatus.DONE;
            return t.getStatus() != null ? t.getStatus() : TaskStatus.TODO;
        }
        Set<TaskStatus> childStatuses = children.stream().map(this::computeStatus).collect(java.util.stream.Collectors.toSet());
        if (childStatuses.size() == 1) {
            return childStatuses.iterator().next();
        }
        if (childStatuses.contains(TaskStatus.IN_REVIEW)) {
            return TaskStatus.IN_REVIEW;
        }
        if (childStatuses.contains(TaskStatus.IN_PROGRESS)) {
            return TaskStatus.IN_PROGRESS;
        }
        if (childStatuses.contains(TaskStatus.BLOCKED)) {
            return TaskStatus.BLOCKED;
        }
        if (childStatuses.stream().allMatch(s -> s == TaskStatus.DONE)) {
            return TaskStatus.DONE;
        }
        if (childStatuses.stream().allMatch(s -> s == TaskStatus.STOPPED)) {
            return TaskStatus.STOPPED;
        }
        if (childStatuses.stream().allMatch(s -> s == TaskStatus.TODO)) {
            return TaskStatus.TODO;
        }
        // Solo quedan estados propios mezclados con otros.
        return childStatuses.stream().filter(TaskStatus::isCustom).findFirst().orElse(TaskStatus.TODO);
    }

    private TaskPriority computePriority(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty())
            return t.getPriority() != null ? t.getPriority() : TaskPriority.MEDIUM;
        return children.stream()
            .map(this::computePriority)
            .max(Comparator.comparingInt(TaskPriority::rank))
            .orElse(TaskPriority.MEDIUM);
    }

    private List<Long> computeAssigneeIds(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty())
            return t.getAssignees().stream().map(TeamMember::getId).toList();
        return children.stream()
            .flatMap(c -> computeAssigneeIds(c).stream())
            .distinct()
            .toList();
    }

    private List<String> computeAssigneeNames(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty())
            return t.getAssignees().stream().map(TeamMember::getName).toList();
        return children.stream()
            .flatMap(c -> computeAssigneeNames(c).stream())
            .distinct()
            .toList();
    }

    private Integer computeProgressExpectedFromChildren(Task t) {
        List<Task> children = t.getChildren();
        if (children == null || children.isEmpty()) {
            return computeProgressExpected(t, t.getStartDate(), t.getDueDate());
        }
        List<Integer> childExpected = children.stream()
            .map(c -> computeProgressExpectedFromChildren(c))
            .filter(Objects::nonNull)
            .toList();
        if (childExpected.isEmpty()) return null;
        return (int) Math.round(childExpected.stream().mapToInt(Integer::intValue).average().orElse(0));
    }

    private Integer computeProgressExpected(Task t, LocalDate startDate, LocalDate dueDate) {
        if (dueDate == null) return null;
        LocalDate start = startDate != null ? startDate
                        : (t.getCreatedAt() != null ? t.getCreatedAt().toLocalDate() : null);
        if (start == null) return null;
        LocalDate today = LocalDate.now();
        long totalDays = ChronoUnit.DAYS.between(start, dueDate);
        if (totalDays == 0) return !today.isBefore(dueDate) ? 100 : 0;
        if (totalDays < 0)  return 100;
        long elapsed = ChronoUnit.DAYS.between(start, today);
        return Math.max(0, Math.min(100, (int) Math.round((double) elapsed / totalDays * 100.0)));
    }
}
