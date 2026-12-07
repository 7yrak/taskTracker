package com.tasktracker.model;

import com.fasterxml.jackson.annotation.JsonCreator;

public final class ReminderStatus extends OpenCode {
    public static final ReminderStatus PENDING=builtin(ReminderStatus.class,"PENDING",ReminderStatus::new);
    public static final ReminderStatus IN_PROGRESS=builtin(ReminderStatus.class,"IN_PROGRESS",ReminderStatus::new);
    public static final ReminderStatus COMPLETED=builtin(ReminderStatus.class,"COMPLETED",ReminderStatus::new);
    public static final ReminderStatus OVERDUE=builtin(ReminderStatus.class,"OVERDUE",ReminderStatus::new);
    public static java.util.List<ReminderStatus> values(){return builtins(ReminderStatus.class);}
    private ReminderStatus(String code){super(code);}
    @JsonCreator public static ReminderStatus valueOf(String code){return parse(ReminderStatus.class,code,ReminderStatus::new);}
    public static ReminderStatus stored(String code){return code==null?null:of(ReminderStatus.class,code,ReminderStatus::new);}
}
