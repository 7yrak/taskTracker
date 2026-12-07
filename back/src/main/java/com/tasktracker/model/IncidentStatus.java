package com.tasktracker.model;

import com.fasterxml.jackson.annotation.JsonCreator;

public final class IncidentStatus extends OpenCode {
    public static final IncidentStatus REGISTERED=builtin(IncidentStatus.class,"REGISTERED",IncidentStatus::new);
    public static final IncidentStatus DEVELOPMENT=builtin(IncidentStatus.class,"DEVELOPMENT",IncidentStatus::new);
    public static final IncidentStatus CERT=builtin(IncidentStatus.class,"CERT",IncidentStatus::new);
    public static final IncidentStatus QA_APPROVED=builtin(IncidentStatus.class,"QA_APPROVED",IncidentStatus::new);
    public static final IncidentStatus UAT=builtin(IncidentStatus.class,"UAT",IncidentStatus::new);
    public static final IncidentStatus CLIENT_APPROVED=builtin(IncidentStatus.class,"CLIENT_APPROVED",IncidentStatus::new);
    public static final IncidentStatus CLOSED=builtin(IncidentStatus.class,"CLOSED",IncidentStatus::new);
    public static final IncidentStatus CANCELLED=builtin(IncidentStatus.class,"CANCELLED",IncidentStatus::new);
    public static java.util.List<IncidentStatus> values(){return builtins(IncidentStatus.class);}
    private IncidentStatus(String code){super(code);}
    @JsonCreator public static IncidentStatus valueOf(String code){return parse(IncidentStatus.class,code,IncidentStatus::new);}
    public static IncidentStatus stored(String code){return code==null?null:of(IncidentStatus.class,code,IncidentStatus::new);}
}
