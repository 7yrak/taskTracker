package com.tasktracker.model;

import com.fasterxml.jackson.annotation.JsonCreator;

public final class TaskPriority extends OpenCode {
    public static final TaskPriority LOW=builtin(TaskPriority.class,"LOW",TaskPriority::new);
    public static final TaskPriority MEDIUM=builtin(TaskPriority.class,"MEDIUM",TaskPriority::new);
    public static final TaskPriority HIGH=builtin(TaskPriority.class,"HIGH",TaskPriority::new);
    public static final TaskPriority CRITICAL=builtin(TaskPriority.class,"CRITICAL",TaskPriority::new);
    public static java.util.List<TaskPriority> values(){return builtins(TaskPriority.class);}
    private TaskPriority(String code){super(code);}
    @JsonCreator public static TaskPriority valueOf(String code){return parse(TaskPriority.class,code,TaskPriority::new);}
    public static TaskPriority stored(String code){return code==null?null:of(TaskPriority.class,code,TaskPriority::new);}
}
