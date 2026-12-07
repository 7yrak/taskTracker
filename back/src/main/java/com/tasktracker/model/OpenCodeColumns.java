package com.tasktracker.model;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Cada valor se guarda como su código de texto. */
public final class OpenCodeColumns {
    private OpenCodeColumns(){}
    @Converter(autoApply=true) public static class IncidentStatusColumn implements AttributeConverter<IncidentStatus,String> {
        public String convertToDatabaseColumn(IncidentStatus value){return value==null?null:value.name();}
        public IncidentStatus convertToEntityAttribute(String code){return IncidentStatus.stored(code);}
    }
    @Converter(autoApply=true) public static class IncidentEnvironmentColumn implements AttributeConverter<IncidentEnvironment,String> {
        public String convertToDatabaseColumn(IncidentEnvironment value){return value==null?null:value.name();}
        public IncidentEnvironment convertToEntityAttribute(String code){return IncidentEnvironment.stored(code);}
    }
    @Converter(autoApply=true) public static class ProjectStatusColumn implements AttributeConverter<ProjectStatus,String> {
        public String convertToDatabaseColumn(ProjectStatus value){return value==null?null:value.name();}
        public ProjectStatus convertToEntityAttribute(String code){return ProjectStatus.stored(code);}
    }
    @Converter(autoApply=true) public static class TaskStatusColumn implements AttributeConverter<TaskStatus,String> {
        public String convertToDatabaseColumn(TaskStatus value){return value==null?null:value.name();}
        public TaskStatus convertToEntityAttribute(String code){return TaskStatus.stored(code);}
    }
    @Converter(autoApply=true) public static class TaskPriorityColumn implements AttributeConverter<TaskPriority,String> {
        public String convertToDatabaseColumn(TaskPriority value){return value==null?null:value.name();}
        public TaskPriority convertToEntityAttribute(String code){return TaskPriority.stored(code);}
    }
    @Converter(autoApply=true) public static class ReminderStatusColumn implements AttributeConverter<ReminderStatus,String> {
        public String convertToDatabaseColumn(ReminderStatus value){return value==null?null:value.name();}
        public ReminderStatus convertToEntityAttribute(String code){return ReminderStatus.stored(code);}
    }
}
