package com.tasktracker.model;

import com.fasterxml.jackson.annotation.JsonCreator;

public final class TaskStatus extends OpenCode {
    public static final TaskStatus TODO=builtin(TaskStatus.class,"TODO",TaskStatus::new);
    public static final TaskStatus IN_PROGRESS=builtin(TaskStatus.class,"IN_PROGRESS",TaskStatus::new);
    public static final TaskStatus IN_REVIEW=builtin(TaskStatus.class,"IN_REVIEW",TaskStatus::new);
    public static final TaskStatus DONE=builtin(TaskStatus.class,"DONE",TaskStatus::new);
    public static final TaskStatus BLOCKED=builtin(TaskStatus.class,"BLOCKED",TaskStatus::new);
    public static final TaskStatus STOPPED=builtin(TaskStatus.class,"STOPPED",TaskStatus::new);
    public static java.util.List<TaskStatus> values(){return builtins(TaskStatus.class);}
    private TaskStatus(String code){super(code);}
    @JsonCreator public static TaskStatus valueOf(String code){return parse(TaskStatus.class,code,TaskStatus::new);}
    public static TaskStatus stored(String code){return code==null?null:of(TaskStatus.class,code,TaskStatus::new);}
}
