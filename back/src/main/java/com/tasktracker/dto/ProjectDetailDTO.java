package com.tasktracker.dto;

import java.util.List;

public record ProjectDetailDTO(ProjectDTO project, List<TaskDTO> tasks,
    List<TeamMemberDTO> members, List<OvertimeDTO> overtime) {}
