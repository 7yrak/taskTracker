package com.tasktracker.service;

import com.tasktracker.dto.MemberUsageDTO;
import com.tasktracker.dto.TeamMemberDTO;
import com.tasktracker.dto.TeamMemberRequest;
import com.tasktracker.model.Task;
import com.tasktracker.model.TaskStatus;
import com.tasktracker.model.TeamMember;
import com.tasktracker.repository.TaskRepository;
import com.tasktracker.repository.TeamMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
@Transactional
public class TeamMemberService {

    private final TeamMemberRepository memberRepository;
    private final TaskRepository taskRepository;
    private final JdbcTemplate db;

    @Transactional(readOnly = true)
    public List<TeamMemberDTO> findAll() {
        return memberRepository.findAll().stream().map(this::toDTO).toList();
    }

    @Transactional(readOnly = true)
    public TeamMemberDTO findById(Long id) {
        return memberRepository.findById(id).map(this::toDTO)
            .orElseThrow(() -> new NoSuchElementException("Miembro no encontrado: " + id));
    }

    public TeamMemberDTO create(TeamMemberRequest req) {
        if (memberRepository.existsByEmail(req.email()))
            throw new IllegalArgumentException("Ya existe un miembro con email: " + req.email());
        TeamMember member = TeamMember.builder()
            .name(req.name())
            .email(req.email())
            .role(req.role())
            .build();
        return toDTO(memberRepository.save(member));
    }

    public TeamMemberDTO update(Long id, TeamMemberRequest req) {
        TeamMember member = memberRepository.findById(id)
            .orElseThrow(() -> new NoSuchElementException("Miembro no encontrado: " + id));
        member.setName(req.name());
        member.setEmail(req.email());
        member.setRole(req.role());
        return toDTO(memberRepository.save(member));
    }

    @Transactional(readOnly = true)
    public MemberUsageDTO usage(Long id) {
        TeamMember member = require(id);
        List<Task> tasks = taskRepository.findByAssigneesId(id);
        var pending = tasks.stream().filter(t -> !TaskStatus.DONE.equals(t.getStatus()))
            .map(t -> new MemberUsageDTO.PendingTask(t.getId(), t.getTitle(), t.getProject().getName()))
            .toList();
        var projects = member.getProjects().stream().map(p -> p.getName()).sorted().toList();
        int future = count("SELECT count(*) FROM capacity_range WHERE member_id=? AND ends_on>=?", id, today());
        boolean deletable = tasks.isEmpty() && projects.isEmpty()
            && count("SELECT count(*) FROM capacity_range WHERE member_id=?", id) == 0
            && count("SELECT count(*) FROM capacity_absence WHERE member_id=?", id) == 0;
        return new MemberUsageDTO(pending, tasks.size() - pending.size(), projects, future, deletable);
    }

    /**
     * Da de baja sin borrar historial. Las tareas sin completar pasan a {@code reassignTo}
     * (o quedan sin esa persona) y, si se pide, sus asignaciones de Capacidad terminan ayer.
     */
    public TeamMemberDTO deactivate(Long id, Long reassignTo, boolean endAssignments) {
        TeamMember member = require(id);
        TeamMember replacement = null;
        if (reassignTo != null) {
            replacement = require(reassignTo);
            if (reassignTo.equals(id) || !replacement.isActive())
                throw new IllegalArgumentException("Elige a otra persona activa para recibir las tareas.");
        }
        for (Task task : taskRepository.findByAssigneesId(id)) {
            if (TaskStatus.DONE.equals(task.getStatus())) continue;
            task.getAssignees().removeIf(m -> m.getId().equals(id));
            if (replacement != null && task.getAssignees().stream().noneMatch(m -> m.getId().equals(reassignTo)))
                task.getAssignees().add(replacement);
        }
        member.setActive(false);
        memberRepository.saveAndFlush(member);
        if (endAssignments) {
            LocalDate today = today();
            db.update("DELETE FROM capacity_range WHERE member_id=? AND starts_on>=?", id, today);
            db.update("UPDATE capacity_range SET ends_on=? WHERE member_id=? AND ends_on>=?", today.minusDays(1), id, today);
            db.update("DELETE FROM capacity_rule WHERE member_id=? AND effective_date>=?", id, today);
        }
        db.update("DELETE FROM capacity_roster WHERE member_id=?", id);
        return toDTO(member);
    }

    public TeamMemberDTO reactivate(Long id) {
        TeamMember member = require(id);
        member.setActive(true);
        return toDTO(memberRepository.save(member));
    }

    /** Solo para quien no tiene historial (por ejemplo, creado por error): el borrado no se puede deshacer. */
    public void delete(Long id) {
        if (!usage(id).deletable())
            throw new IllegalArgumentException(
                "No se puede eliminar porque tiene historial (tareas, proyectos, asignaciones o ausencias). Usa «Dar de baja».");
        memberRepository.deleteById(id);
    }

    private TeamMember require(Long id) {
        return memberRepository.findById(id)
            .orElseThrow(() -> new NoSuchElementException("Miembro no encontrado: " + id));
    }

    private int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("America/Santiago"));
    }

    private TeamMemberDTO toDTO(TeamMember m) {
        List<String> projectNames = m.getProjects().stream()
            .map(p -> p.getName())
            .toList();
        long taskCount = taskRepository.findByAssigneesId(m.getId()).size();
        return new TeamMemberDTO(
            m.getId(), m.getName(), m.getEmail(), m.getRole(),
            m.getCreatedAt(), projectNames, taskCount, m.isActive()
        );
    }
}
