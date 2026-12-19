package cn.resumei.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Preserve strict boolean decisions even if Jackson would coerce "false" or zero. */
public record ReviewDecision(
    @Positive(message = "请选择待审记录") long id,
    @Pattern(regexp = "company|job", message = "请选择企业或岗位") String kind,
    boolean approve,
    @Size(max = 500, message = "审核意见最多 500 字") String note) {
  @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
  public static ReviewDecision from(JsonNode node) {
    var id = node.path("id");
    var approve = node.path("approve");
    if (!id.isIntegralNumber() || !id.canConvertToLong() || !approve.isBoolean())
      throw new IllegalArgumentException("请选择审核对象和审核结果");
    return new ReviewDecision(
        id.asLong(),
        node.path("kind").asText("").strip(),
        approve.asBoolean(),
        node.path("note").asText("").strip());
  }
}
