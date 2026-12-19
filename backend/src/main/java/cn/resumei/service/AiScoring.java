package cn.resumei.service;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class AiScoring {
  static final String VERSION = ModelService.CHAT + ":rubric-v2";
  static final String PURPOSE = "AI人岗评分";
  static final int BATCH = 16;
  static final List<String> DIMENSIONS = List.of("技能语义", "项目相关性", "工作经历", "求职意向");
  static final String RUBRIC =
      """
      你是岗位匹配评估助手。逐项评估 criteria 里的要求，结合岗位上下文和所有已确认的简历证据。
      简历字段分类可能不准确，跨栏目阅读实际工作、项目职责、方法、成果和使用场景。不要机械匹配关键词。
      同义描述、技术别名、相同原理或相似业务任务均可作为证据。可迁移能力可得部分分，并解释差异。
      技能看实际运用和深度，项目看职责、成果与复杂度，工作看相关经历和有效月数，意向看明确目标、岗位族和月薪区间。
      不得把否定、学习计划、岗位要求或关键词堆砌当作实际经历。不能从经历推断期望薪资。重叠月份不重复计算。
      hints 是可选的参考证据编号，不代表分数或结论。证据可跨字段引用，只有 evidence 中的 id 才能引用。
      每项有可评价的相关证据时给整数分 1 到 100。1至39 为弱相关，40至69 为部分相关或可迁移，
      70至89 为基本胜任但有差距，90至100 为直接且充分的证据。有证据时写明事实及与要求的关系，非满分说明差距。
      不根据姓名、联系方式、性别、民族、年龄、婚育、健康等个人属性评价，不输出录用建议、排名、总分和个人信息。
      仅返回 JSON {"ratings":[{"id":"J1","score":78,"evidence":[12],"reason":"说明证据与要求的联系和差距"}]}。
      criteria 每个 id 恰好返回一次。reason 用一句简洁中文，最多120字，不写编号。正分必须引用1至3个相关证据整数编号。
      不得给零分。无法评价时 score 必须为 JSON null，不能用最低分代替。缺少信息时 evidence 为空数组，
      指出需要补充的具体内容，不能断言求职者没有能力。有明确冲突时 score 也为 null，引用冲突原文并说明需核对之处。
      """;

  static void addCriteria(
      ArrayNode items, JsonNode profile, JsonNode weights, Map<String, Object> job) {
    var skills =
        MatchingService.split(
            (profile.path("skillsRequired").asBoolean() ? "" : str(profile, "skills"))
                + "，"
                + str(profile, "bonus"));
    var projects = MatchingService.split(str(profile, "projects"));
    int target = profile.path("months").asInt();
    var groups =
        List.of(
            skills,
            projects,
            target > 0 ? List.of("相关经验 " + target + " 个月") : projects,
            List.of(val(job, "category"), job.get("low") + "–" + job.get("high") + " 元/月"));
    for (int dim = 0; dim < 4; dim++) {
      if (weights.get(dim).asInt() == 0) continue;
      if (groups.get(dim).isEmpty()) throw new Problem(422, "岗位缺少" + DIMENSIONS.get(dim) + "的评分要求");
      for (int i = 0; i < groups.get(dim).size(); i++) {
        var row = MatchingService.item(items, dim, groups.get(dim).get(i), 0, List.of(), "待计算");
        row.putNull("value");
        if (dim == 3) row.put("intentKind", i == 0 ? "岗位" : "薪资");
      }
    }
  }

  static Map<String, List<Long>> hints(
      ModelService models, List<ObjectNode> criteria, JsonNode fields, String trace) {
    var texts = new LinkedHashSet<String>();
    for (var row : criteria) texts.add(str(row, "requirement"));
    var candidates = MatchingService.of(fields, "技能项目工作岗位");
    if (candidates.isEmpty()) return Map.of();
    for (var f : candidates) texts.add(str(f, "text"));
    var embeddings = models.vectors(List.copyOf(texts), trace, true).iterator();
    Map<String, double[]> vectors = new HashMap<>();
    for (String text : texts) vectors.put(text, embeddings.next());
    var result = new HashMap<String, List<Long>>();
    for (var row : criteria) {
      var v = vectors.get(str(row, "requirement"));
      Map<Long, Double> scores = new LinkedHashMap<>();
      for (var f : candidates)
        scores.put(f.path("eid").asLong(), MatchingService.cosine(v, vectors.get(str(f, "text"))));
      result.put(
          str(row, "id"),
          scores.entrySet().stream()
              .sorted(Map.Entry.<Long, Double>comparingByValue().reversed())
              .limit(3)
              .map(Map.Entry::getKey)
              .toList());
    }
    return result;
  }

  static void require(boolean valid) {
    if (!valid) throw new Problem(502, "AI 评分不完整、分值无效或引用了无法核对的证据，请重新匹配");
  }

  record Rating(Integer score, String reason, List<Long> evidence) {}

  static Map<String, Rating> validate(JsonNode response, Set<String> ids, Set<Long> evidence) {
    JsonNode ratings = response.path("ratings");
    require(ratings.isArray() && ratings.size() == ids.size());
    Map<String, Rating> result = new LinkedHashMap<>();
    for (var row : ratings) {
      String id = str(row, "id");
      require(ids.contains(id) && !result.containsKey(id));
      var number = row.path("score");
      require(
          number.isNull()
              || (number.isIntegralNumber()
                  && number.canConvertToInt()
                  && number.intValue() >= 0
                  && number.intValue() <= 100));
      // A model returning a legacy zero cannot turn uncertainty into a numeric penalty.
      Integer score = number.isNull() || number.intValue() == 0 ? null : number.intValue();
      var refs = row.path("evidence");
      require(refs.isArray() && refs.size() <= 3 && (score == null || !refs.isEmpty()));
      var seen = new LinkedHashSet<Long>();
      for (var ref : refs)
        require(
            ref.isIntegralNumber()
                && ref.canConvertToLong()
                && evidence.contains(ref.longValue())
                && seen.add(ref.longValue()));
      var reason = mask(str(row, "reason")).replaceAll("\\s+", " ");
      require(
          row.path("reason").isTextual()
              && !reason.isBlank()
              && reason.length() <= 240
              && !sensitive(reason));
      result.put(id, new Rating(score, reason, List.copyOf(seen)));
    }
    return result;
  }

  static Double[] evaluate(
      ModelService models,
      Map<String, Object> job,
      JsonNode fields,
      ObjectNode details,
      String trace) {
    List<ObjectNode> criteria = new ArrayList<>();
    for (var row : details.path("items"))
      if (row.path("dimension").asInt() >= 0) criteria.add((ObjectNode) row);
    require(!criteria.isEmpty());
    ObjectNode input = obj();
    var context = input.putObject("job");
    for (String k : List.of("title", "category", "city", "low", "high", "original"))
      context.put(k, mask(val(job, k)));
    if (job.get("created_at") != null) {
      int months =
          MatchingService.months(
              MatchingService.of(fields, "工作").stream().map(f -> str(f, "text")).toList(),
              java.time.YearMonth.parse(val(job, "created_at").substring(0, 7)));
      if (months > 0) context.put("documentedWorkMonths", months);
    }
    if (MatchingService.of(fields, "薪资").stream()
        .anyMatch(f -> MatchingService.salary(str(f, "text"), num(job, "low"), num(job, "high"))))
      context.put("declaredMonthlySalaryOverlaps", true);
    var evidence = input.putArray("evidence");
    Set<Long> allowed = new HashSet<>();
    for (var f : fields) {
      long eid = f.path("eid").asLong();
      String text = mask(str(f, "text"));
      if (eid <= 0 || text.replace("[已隐藏]", "").isBlank()) continue;
      allowed.add(eid);
      evidence.addObject().put("id", eid).put("field", str(f, "kind")).put("text", text);
    }
    require(!allowed.isEmpty());
    Map<String, List<Long>> hints = Map.of();
    if (models.ready("bailian")) {
      try {
        hints = hints(models, criteria, fields, trace);
      } catch (Problem ex) {
        details.put("retrievalWarning", "百炼检索暂不可用，DeepSeek 已直接阅读全部已确认字段。");
      }
    }
    if (!hints.isEmpty()) details.put("retriever", ModelService.VEC);
    Map<String, Rating> ratings = new LinkedHashMap<>();
    for (int start = 0; start < criteria.size(); start += BATCH) {
      var batch = input.putArray("criteria");
      var ids = new LinkedHashSet<String>();
      for (var row : criteria.subList(start, Math.min(start + BATCH, criteria.size()))) {
        String id = str(row, "id");
        ids.add(id);
        var request =
            batch
                .addObject()
                .put("id", id)
                .put("dimension", DIMENSIONS.get(row.path("dimension").asInt()))
                .put("requirement", mask(str(row, "requirement")));
        if (row.has("intentKind")) request.put("intentKind", str(row, "intentKind"));
        if (hints.containsKey(id))
          request.set(
              "hints", om.valueToTree(hints.get(id).stream().filter(allowed::contains).toList()));
      }
      var response = models.chat(PURPOSE, RUBRIC, input.toString(), trace);
      ratings.putAll(validate(response, ids, allowed));
    }
    // Publish only after every batch and citation is valid.
    Double[] averages = new Double[4];
    int[] sums = new int[4];
    int[] count = new int[4];
    var highlights = details.putArray("highlightIds");
    for (var row : criteria) {
      String id = str(row, "id");
      Rating rating = ratings.get(id);
      int dim = row.path("dimension").asInt();
      row.put("reason", rating.reason());
      row.set("evidence", om.valueToTree(rating.evidence()));
      if (rating.score() == null) {
        row.putNull("value").put("judgment", rating.evidence().isEmpty() ? "待补充" : "待核对");
        continue;
      }
      int points = rating.score();
      row.put("value", points / 100.0)
          .put("judgment", points >= 90 ? "充分匹配" : points >= 70 ? "基本匹配" : "部分相关");
      sums[dim] += points;
      count[dim]++;
      if ((points >= 90 || points < 40) && highlights.size() < 4) highlights.add(id);
    }
    for (int i = 0; i < 4; i++) if (count[i] > 0) averages[i] = sums[i] / (100.0 * count[i]);
    details.put("ratedCount", Arrays.stream(count).sum()).put("criteriaCount", criteria.size());
    return averages;
  }

  static final String REVIEW =
      """
为企业招聘人员评价整份已分享简历，结合目标岗位，先概括经历主线、承担的职责和成果，再指出可迁移能力、依据不完整的地方和需要面试核对的问题。
跨字段理解事实，不以技术名称是否完全相同作为判断标准。未提及不等于不会。不得编造年限、成果、项目规模或性格特质，不给录用结论。
不输出身份信息、性别、年龄、民族、婚育、健康等无关属性。每条判断都需要真实证据，缺口只写尚待核对之处。不得输出 Markdown。
只返回 JSON，例如 {"overview":{"text":"综合评价","evidence":[12]},"strengths":[{"text":"具体亮点","evidence":[12]}],"gaps":[{"text":"需核实的经历","evidence":[12]}],"questions":[{"text":"结合原文的追问","evidence":[12]}]}。
overview 为一段 60 至 160 字的中文。其余每组最多 3 条，证据不足可返回空数组，每条一句不超过 100 字。每条含 1 至 3 个整数 evidence 编号。
""";

  static JsonNode assess(
      ModelService models, Map<String, Object> job, JsonNode fields, String trace) {
    var input = obj();
    input.put("title", mask(val(job, "title"))).put("description", mask(val(job, "original")));
    var profile = json(val(job, "profile"));
    for (String k : List.of("skills", "bonus", "projects")) input.put(k, mask(str(profile, k)));
    var evidence = input.putArray("evidence");
    var allowed = new LinkedHashSet<Long>();
    for (var f : fields) {
      long eid = f.path("eid").asLong();
      String text = mask(str(f, "text"));
      if (eid <= 0 || text.replace("[已隐藏]", "").isBlank()) continue;
      allowed.add(eid);
      evidence.addObject().put("id", eid).put("field", str(f, "kind")).put("text", text);
    }
    if (allowed.isEmpty()) throw new Problem(422, "当前版本缺少可评价的简历片段");
    JsonNode response = models.chat("简历综合评价", REVIEW, input.toString(), trace);
    var result = obj().put("model", ModelService.CHAT);
    result.set("overview", reviewPoint(response.path("overview"), allowed));
    for (String name : List.of("strengths", "gaps", "questions")) {
      var group = response.path(name);
      if (!group.isArray() || group.size() > 3) throw new Problem(502, "评价结构无效，请重试");
      var list = result.putArray(name);
      for (var entry : group) list.add(reviewPoint(entry, allowed));
    }
    return result;
  }

  static ObjectNode reviewPoint(JsonNode entry, Set<Long> allowed) {
    var refs = entry.path("evidence");
    var text = mask(str(entry, "text")).replaceAll("\\s+", " ");
    if (!entry.path("text").isTextual()
        || text.isBlank()
        || text.length() > 360
        || sensitive(text)
        || !refs.isArray()
        || refs.isEmpty()
        || refs.size() > 3) throw new Problem(502, "评价内容或证据无效，请重试");
    Set<Long> seen = new LinkedHashSet<>();
    for (var ref : refs)
      if (!ref.isIntegralNumber()
          || !ref.canConvertToLong()
          || !allowed.contains(ref.longValue())
          || !seen.add(ref.longValue())) throw new Problem(502, "评价引用与简历版本不一致，请重试");
    return obj().put("text", text).set("evidence", om.valueToTree(seen));
  }

  static boolean sensitive(String text) {
    return text.matches(".*(?:性别|民族|婚育|结婚|生育|怀孕|年龄|宗教|户籍|残疾|出生年份|录用|淘汰|拒聘).*");
  }
}
