package com.tasktracker.dto;

import java.util.List;

/** Qué arrastra una persona: decide qué avisar al darla de baja y si se puede eliminar. */
public record MemberUsageDTO(
    List<PendingTask> pendingTasks,
    long doneTasks,
    List<String> projectNames,
    int futureAssignments,
    boolean deletable
) {
    public record PendingTask(Long id, String title, String project) {}
}
