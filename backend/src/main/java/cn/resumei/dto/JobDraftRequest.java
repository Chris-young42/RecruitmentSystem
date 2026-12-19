package cn.resumei.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.Objects;

/**
 * Only editable fields are accepted. Publication status, membership and version are server-owned.
 */
public record JobDraftRequest(
    Long id,
    @NotBlank(message = "请填写岗位名称") @Size(max = 120, message = "岗位名称最多 120 字") String title,
    @NotBlank(message = "请填写工作城市") @Size(max = 80, message = "工作城市最多 80 字") String city,
    @NotBlank(message = "请填写岗位类别") @Size(max = 60, message = "岗位类别最多 60 字") String category,
    @Positive(message = "月薪下限须为正数") int low,
    @Positive(message = "月薪上限须为正数") int high,
    @NotBlank(message = "请填写岗位职责和要求") @Size(max = 12000, message = "岗位原文最多 12000 字")
        String original,
    @NotNull(message = "请填写岗位画像") JsonNode profile,
    @NotNull(message = "请配置匹配权重") JsonNode weights) {
  public JobDraftRequest {
    title = Objects.toString(title, "").strip();
    city = Objects.toString(city, "").strip();
    category = Objects.toString(category, "").strip();
    original = Objects.toString(original, "").strip();
  }
}
