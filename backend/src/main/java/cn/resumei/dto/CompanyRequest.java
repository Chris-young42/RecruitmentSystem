package cn.resumei.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Objects;

public record CompanyRequest(
    @NotBlank(message = "请填写企业全称") @Size(max = 120, message = "企业全称最多 120 字") String name,
    @NotBlank(message = "请填写企业介绍与认证信息") @Size(max = 2000, message = "认证资料最多 2000 字")
        String description) {
  public CompanyRequest {
    name = Objects.toString(name, "").strip();
    description = Objects.toString(description, "").strip();
  }
}
