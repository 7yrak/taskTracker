package com.tasktracker.model;

import com.fasterxml.jackson.annotation.JsonCreator;

public final class ProjectStatus extends OpenCode {
    public static final ProjectStatus INITIATED=builtin(ProjectStatus.class,"INITIATED",ProjectStatus::new);
    public static final ProjectStatus PLANNING=builtin(ProjectStatus.class,"PLANNING",ProjectStatus::new);
    public static final ProjectStatus IN_PROGRESS=builtin(ProjectStatus.class,"IN_PROGRESS",ProjectStatus::new);
    public static final ProjectStatus ON_HOLD=builtin(ProjectStatus.class,"ON_HOLD",ProjectStatus::new);
    public static final ProjectStatus MONITORING=builtin(ProjectStatus.class,"MONITORING",ProjectStatus::new);
    public static final ProjectStatus COMPLETED=builtin(ProjectStatus.class,"COMPLETED",ProjectStatus::new);
    public static final ProjectStatus CLOSED=builtin(ProjectStatus.class,"CLOSED",ProjectStatus::new);
    public static java.util.List<ProjectStatus> values(){return builtins(ProjectStatus.class);}
    private ProjectStatus(String code){super(code);}
    @JsonCreator public static ProjectStatus valueOf(String code){return parse(ProjectStatus.class,code,ProjectStatus::new);}
    public static ProjectStatus stored(String code){return code==null?null:of(ProjectStatus.class,code,ProjectStatus::new);}
}
