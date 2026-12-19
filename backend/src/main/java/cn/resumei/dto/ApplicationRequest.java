package cn.resumei.dto;

import jakarta.validation.constraints.Positive;

public record ApplicationRequest(
    @Positive(message = "请选择岗位") long jobId,
    @Positive(message = "缺少岗位版本") long jobVersion,
    @Positive(message = "请选择已确认的简历版本") long resumeVersion) {}
