package com.tasktracker.dto;
import jakarta.validation.constraints.*;
import java.util.List;
public record OvertimeStatusRequest(@NotEmpty List<@NotNull Long> ids,@NotNull Boolean sentToManagement) {}
