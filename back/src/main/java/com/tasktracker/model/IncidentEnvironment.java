package com.tasktracker.model;

import com.fasterxml.jackson.annotation.JsonCreator;

public final class IncidentEnvironment extends OpenCode {
    public static final IncidentEnvironment DESA=builtin(IncidentEnvironment.class,"DESA",IncidentEnvironment::new);
    public static final IncidentEnvironment CERT=builtin(IncidentEnvironment.class,"CERT",IncidentEnvironment::new);
    public static final IncidentEnvironment UAT=builtin(IncidentEnvironment.class,"UAT",IncidentEnvironment::new);
    public static final IncidentEnvironment PROD=builtin(IncidentEnvironment.class,"PROD",IncidentEnvironment::new);
    public static java.util.List<IncidentEnvironment> values(){return builtins(IncidentEnvironment.class);}
    private IncidentEnvironment(String code){super(code);}
    @JsonCreator public static IncidentEnvironment valueOf(String code){return parse(IncidentEnvironment.class,code,IncidentEnvironment::new);}
    public static IncidentEnvironment stored(String code){return code==null?null:of(IncidentEnvironment.class,code,IncidentEnvironment::new);}
}
