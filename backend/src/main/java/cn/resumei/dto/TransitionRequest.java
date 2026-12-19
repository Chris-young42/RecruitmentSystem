package cn.resumei.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Objects;

public record TransitionRequest(
    @NotBlank(message = "请选择目标状态") String status,
    @NotNull(message = "缺少投递版本，请刷新后重试") Integer revision,
    @Size(max = 1000, message = "备注最长 1000 字") String note,
    @Size(max = 50, message = "面试时间过长") String scheduled,
    @Size(max = 160, message = "面试方式最长 160 字") String mode) {
  public TransitionRequest {
    status = Objects.toString(status, "").strip();
    note = Objects.toString(note, "").strip();
    scheduled = Objects.toString(scheduled, "").strip();
    mode = Objects.toString(mode, "").strip();
  }
}
