package cn.resumei.service;

import static cn.resumei.Core.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AiScoringTest {
  final ModelService models = mock(ModelService.class);
  final Map<String, Object> job =
      Map.of(
          "title",
          "后端开发",
          "category",
          "后端",
          "original",
          "分布式缓存",
          "low",
          15000,
          "high",
          20000,
          "profile",
          "{}");
  final JsonNode fields =
      json(
          """
          [{"eid":41,"kind":"工作","text":"维护热点商品读写和失效机制，13812345678"},
           {"eid":42,"kind":"岗位","text":"后端岗位，15-20K"}]
          """);

  @Test
  void scoresAllDimensionsFromCitedModelOutputEvenWithZeroCosine() {
    var d = obj();
    var weights = json("[35,25,20,20]");
    AiScoring.addCriteria(
        d.putArray("items"),
        json("{\"skills\":\"Redis\",\"projects\":\"电商缓存\",\"months\":24}"),
        weights,
        job);
    when(models.ready("bailian")).thenReturn(true);
    when(models.vectors(anyList(), eq("run"), eq(true)))
        .thenAnswer(
            inv -> {
              List<String> texts = inv.getArgument(0);
              return texts.stream()
                  .map(t -> t.startsWith("维护") ? new double[] {1, 0} : new double[] {0, 1})
                  .toList();
            });
    when(models.chat(eq(AiScoring.PURPOSE), anyString(), anyString(), eq("run")))
        .thenAnswer(
            inv -> {
              String input = inv.getArgument(2);
              assertFalse(input.contains("13812345678"));
              assertTrue(input.contains("失效机制"));
              assertTrue(input.contains("hints"));
              return json(
                  """
                  {"ratings":[
                    {"id":"J3","score":50,"reason":"有相关职责，未交代年限","evidence":[41]},
                    {"id":"J1","score":74,"reason":"有缓存失效处理经验，具体工具待核对","evidence":[41]},
                    {"id":"J2","score":92,"reason":"直接负责商品热点读写","evidence":[41]},
                    {"id":"J4","score":100,"reason":"岗位族一致","evidence":[42]},
                    {"id":"J5","score":90,"reason":"月薪区间重合","evidence":[42]}]}
                  """);
            });
    var scores = AiScoring.evaluate(models, job, fields, d, "run");
    assertArrayEquals(new Double[] {.74, .92, .50, .95}, scores);
    d.set("weights", weights);
    assertEquals("77.90", MatchingService.summarize(d, scores).toPlainString());
    assertFalse(d.has("referenceScore"));
    assertEquals(41, d.at("/items/0/evidence/0").asInt());
  }

  @Test
  void rejectsFabricatedReferencesMissingRatingsDuplicatesAndUnsafeComments() {
    for (String row :
        List.of(
            "{\"id\":\"J1\",\"score\":88,\"reason\":\"好\",\"evidence\":[99]}",
            "{\"id\":\"J1\",\"score\":88,\"reason\":\"好\",\"evidence\":[]}",
            "{\"id\":\"J1\",\"score\":101,\"reason\":\"好\",\"evidence\":[41]}",
            "{\"id\":\"J1\",\"reason\":\"未提及\",\"evidence\":[]}",
            "{\"id\":\"J1\",\"score\":-1,\"reason\":\"未提及\",\"evidence\":[]}",
            "{\"id\":\"J1\",\"score\":null,\"reason\":\"需核对\",\"evidence\":[99]}",
            "{\"id\":\"J1\",\"score\":95,\"reason\":\"年龄合适\",\"evidence\":[41]}",
            "{\"id\":\"J2\",\"score\":75,\"reason\":\"好\",\"evidence\":[41]}",
            "")) {
      assertThrows(
          Problem.class,
          () -> AiScoring.validate(json("{\"ratings\":[" + row + "]}"), Set.of("J1"), Set.of(41L)));
    }
    var duplicate = json("{\"id\":\"J1\",\"score\":85,\"reason\":\"有缓存经验\",\"evidence\":[41]}");
    var response = obj();
    response.putArray("ratings").add(duplicate).add(duplicate);
    assertThrows(
        Problem.class, () -> AiScoring.validate(response, Set.of("J1", "J2"), Set.of(41L)));
  }

  @Test
  void unavailableVectorsStillAllowCitedAiScoreButChatFailureDoesNot() {
    var d = obj();
    AiScoring.addCriteria(
        d.putArray("items"), json("{\"skills\":\"数据库\"}"), json("[100,0,0,0]"), job);
    when(models.ready("bailian")).thenReturn(true);
    when(models.vectors(anyList(), anyString(), eq(true))).thenThrow(new Problem(503, "timeout"));
    when(models.chat(anyString(), anyString(), anyString(), anyString()))
        .thenThrow(new Problem(502, "无效"))
        .thenReturn(
            json(
                """
                {"ratings":[{"id":"J1","score":0,"reason":"未提供数据库使用信息","evidence":[]}]}
                """));
    assertThrows(Problem.class, () -> AiScoring.evaluate(models, job, fields, d, "t"));
    assertEquals("待计算", d.at("/items/0/judgment").asText());
    d.set("weights", json("[100,0,0,0]"));
    var scores = AiScoring.evaluate(models, job, fields, d, "t");
    assertNull(MatchingService.summarize(d, scores));
    assertTrue(d.at("/items/0/value").isNull());
    assertEquals("待补充", d.at("/items/0/judgment").asText());
    assertTrue(d.at("/scores/0").isNull());
    assertFalse(d.has("referenceScore"));
    assertTrue(d.has("retrievalWarning"));
  }

  @Test
  void incompleteEvidenceOnlyGivesAnUnrankedReferenceWithCoverage() {
    var d = obj();
    var weights = json("[35,25,20,20]");
    d.set("weights", weights);
    AiScoring.addCriteria(
        d.putArray("items"),
        json("{\"skills\":\"缓存,队列\",\"projects\":\"订单\",\"months\":24}"),
        weights,
        job);
    when(models.chat(anyString(), anyString(), anyString(), anyString()))
        .thenReturn(
            json(
                """
                {"ratings":[
                  {"id":"J1","score":80,"reason":"有相关经验","evidence":[41]},
                  {"id":"J2","score":null,"reason":"请补充队列经验","evidence":[]},
                  {"id":"J3","score":0,"reason":"请补充项目职责","evidence":[]},
                  {"id":"J4","score":60,"reason":"有相关工作","evidence":[41]},
                  {"id":"J5","score":100,"reason":"岗位方向一致","evidence":[42]},
                  {"id":"J6","score":0,"reason":"薪资范围需核对","evidence":[42]}]}
                """));
    var scores = AiScoring.evaluate(models, job, fields, d, "t");
    assertNull(MatchingService.summarize(d, scores));
    assertArrayEquals(new Double[] {.8, null, .6, 1.0}, scores);
    assertEquals(80, d.path("referenceScore").asInt());
    assertEquals(3, d.path("ratedCount").asInt());
    assertEquals(6, d.path("criteriaCount").asInt());
    assertEquals("待核对", d.at("/items/5/judgment").asText());
    assertTrue(d.at("/items/5/value").isNull());
    assertEquals(42, d.at("/items/5/evidence/0").asInt());
  }

  @Test
  void assessmentHasOnlyValidatedJobSpecificContent() {
    when(models.chat(eq("简历综合评价"), anyString(), anyString(), anyString()))
        .thenAnswer(
            inv -> {
              String input = inv.getArgument(2);
              assertFalse(input.contains("13812345678"));
              return json(
                  """
{"overview":{"text":"有热点商品读写经验","evidence":[41]},"strengths":[{"text":"负责失效机制","evidence":[41]}],
  "gaps":[],"questions":[{"text":"缓存更新失败时如何处理？","evidence":[41]}],"extra":"discard"}
""");
            });
    var result = AiScoring.assess(models, job, fields, "t");
    assertFalse(result.has("extra"));
    assertEquals(41, result.at("/questions/0/evidence/0").asInt());
    assertThrows(
        Problem.class,
        () -> AiScoring.reviewPoint(json("{\"text\":\"其他人的记录\",\"evidence\":[45]}"), Set.of(41L)));
  }
}
