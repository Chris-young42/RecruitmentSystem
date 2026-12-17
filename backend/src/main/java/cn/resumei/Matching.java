package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

@Component
class Matching {
  final Core c;
  final Models models;

  Matching(Core c, Models models) {
    this.c = c;
    this.models = models;
  }

  static List<String> split(String s) {
    return Arrays.stream(s.split("[,，、;；\\n]+"))
        .map(String::strip)
        .filter(x -> !x.isBlank())
        .distinct()
        .toList();
  }

  static double cosine(double[] a, double[] b) {
    double x = 0, y = 0, z = 0;
    for (int i = 0; i < a.length; i++) {
      x += a[i] * b[i];
      y += a[i] * a[i];
      z += b[i] * b[i];
    }
    if (y == 0 || z == 0) throw new Problem(502, "无效向量");
    return Math.clamp(x / Math.sqrt(y * z), 0, 1);
  }

  static BigDecimal score(JsonNode weights, Double[] scores) {
    double total = 0;
    int covered = 0;
    for (int i = 0; i < 4; i++) {
      if (scores[i] == null) continue;
      int weight = weights.get(i).asInt();
      total += weight * scores[i];
      covered += weight;
    }
    if (covered == 0) return null;
    return BigDecimal.valueOf(total)
        .multiply(BigDecimal.valueOf(100))
        .divide(BigDecimal.valueOf(covered), 2, RoundingMode.HALF_UP);
  }

  // Only fully evaluated reports participate in the employer's score ranking.
  static BigDecimal summarize(ObjectNode details, Double[] scores) {
    details.set("scores", om.valueToTree(scores));
    var total = score(details.path("weights"), scores);
    if (details.path("ratedCount").asInt() == details.path("criteriaCount").asInt()) return total;
    if (total != null) details.put("referenceScore", total);
    return null;
  }

  static int months(List<String> entries, YearMonth cutoff) {
    var seen = new HashSet<YearMonth>();
    var pattern =
        Pattern.compile(
            "(\\d{4})[./年-](\\d{1,2})月?\\s*(?:-|至|—|~|–)\\s*(?:(\\d{4})[./年-](\\d{1,2})|今|至今)");
    for (String entry : entries) {
      var m = pattern.matcher(entry);
      while (m.find()) {
        try {
          YearMonth
              start = YearMonth.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))),
              end =
                  m.group(3) == null
                      ? cutoff
                      : YearMonth.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
          if (start.getYear() >= 1950)
            for (var d = start; !d.isAfter(end) && !d.isAfter(cutoff); d = d.plusMonths(1))
              seen.add(d);
        } catch (DateTimeException ignored) {
        }
      }
    }
    return seen.size();
  }

  static List<JsonNode> of(JsonNode fields, String kinds) {
    var list = new ArrayList<JsonNode>();
    for (var f : fields) if (kinds.contains(str(f, "kind"))) list.add(f);
    return list;
  }

  static int degree(String s) {
    var levels = List.of("高中", "大专", "本科", "硕士", "博士");
    for (int i = 4; i >= 0; i--) if (s.contains(levels.get(i))) return i;
    return -1;
  }

  static ObjectNode item(
      ArrayNode items, int dim, String name, double value, List<JsonNode> sources, String message) {
    var n =
        items
            .addObject()
            .put("id", "J" + items.size())
            .put("dimension", dim)
            .put("requirement", name)
            .put("value", value)
            .put("judgment", message);
    var refs = n.putArray("evidence");
    sources.forEach(f -> refs.add(f.path("eid").asLong()));
    return n;
  }

  static final Pattern PAY =
      Pattern.compile(
          "(?i)(?<![\\d.])(\\d+(?:\\.\\d+)?)\\s*([k千万元]?)\\s*(?:-|~|至|–|—|～)\\s*(\\d+(?:\\.\\d+)?)\\s*([k千万元]?)(?![\\d.])");

  static double amount(String value, String unit) {
    return Double.parseDouble(value)
        * switch (unit.toLowerCase(Locale.ROOT)) {
          case "千", "k" -> 1000;
          case "万" -> 10000;
          default -> 1;
        };
  }

  static boolean salary(String s, long low, long high) {
    if (s.contains("年薪") || s.contains("/年") || s.contains("美元")) return false;
    var m = PAY.matcher(s);
    if (!m.find()) return false;
    double from = amount(m.group(1), m.group(2).isEmpty() ? m.group(4) : m.group(2));
    double to = amount(m.group(3), m.group(4).isEmpty() ? m.group(2) : m.group(4));
    return from > 0 && from <= to && from <= high && to >= low;
  }

  // Only an unresolved hard requirement of the same application can be reviewed.
  // Scores and original resume evidence remain independent of a recruiter's decision.
  static String applyDecisions(ArrayNode items, List<Map<String, Object>> decisions) {
    String state = "SCORED";
    Map<String, Map<String, Object>> latest = new HashMap<>();
    for (var row : decisions) latest.put(val(row, "item_code"), row);
    for (var node : items) {
      var item = (ObjectNode) node;
      String judgment = str(item, "judgment");
      var event = latest.get(str(item, "id"));
      // A new spelling rule must not bypass an existing human review.
      if ("满足".equals(judgment)
          && event != null
          && str(item, "requirement").equals(event.get("requirement"))) {
        judgment = "待核实";
        item.put("value", 0).put("judgment", judgment);
      }
      if ("待核实".equals(judgment)
          && event != null
          && str(item, "requirement").equals(event.get("requirement"))
          && Set.of("PASS", "FAIL").contains(val(event, "action"))) {
        boolean pass = "PASS".equals(event.get("action"));
        item.put("verificationId", num(event, "id"));
        item.put("judgment", pass ? "人工确认符合" : "人工确认不符合");
        item.put("value", pass ? 1 : 0);
        if (!pass) state = "CONFLICT";
      } else if ("条件冲突".equals(judgment)) state = "CONFLICT";
      else if ("待核实".equals(judgment) && !"CONFLICT".equals(state)) state = "VERIFY";
    }
    return state;
  }

  JsonNode calculate(long id, String trace) {
    var data =
        c.one(
            "select"
                + " m.*,v.profile,v.original,v.title,v.category,v.city,v.low,v.high,v.weights,r.fields"
                + " from match_report m join job_version v on v.id=m.job_version join"
                + " resume_version r on r.id=m.resume_version where m.id=?",
            id);
    var fields = json(c.open(data.get("fields")));
    var p = json(val(data, "profile"));
    var w = json(val(data, "weights"));
    var details = obj();
    details.set("weights", w);
    details.put("scoring", AiScoring.VERSION);
    details.put("skillRule", "v2");
    var items = details.putArray("items");
    if (p.path("skillsRequired").asBoolean()) {
      for (String skill : split(str(p, "skills"))) {
        var matcher = new SkillMatcher(skill);
        var proof =
            of(fields, "技能项目工作").stream()
                .filter(f -> matcher.find(str(f, "text")).matched())
                .toList();
        var result =
            item(
                items,
                -1,
                "必备技能 · " + skill,
                proof.isEmpty() ? 0 : 1,
                proof,
                proof.isEmpty() ? "待核实" : "满足");
        if (!proof.isEmpty()) explainSkill(result, matcher, proof.getFirst());
      }
    }
    for (String kind : List.of("学历", "城市", "证书")) {
      String target =
          switch (kind) {
            case "学历" -> str(p, "degree");
            case "城市" -> p.path("cityRequired").asBoolean() ? val(data, "city") : "";
            default -> str(p, "certificate");
          };
      if (target.isEmpty() || target.equals("不限")) continue;
      var sources = of(fields, kind);
      boolean ok =
          sources.stream()
              .anyMatch(
                  f ->
                      kind.equals("学历")
                          ? degree(target) >= 0 && degree(str(f, "text")) >= degree(target)
                          : str(f, "text").contains(target));
      boolean unknown =
          sources.isEmpty()
              || kind.equals("证书")
              || kind.equals("学历") && sources.stream().noneMatch(f -> degree(str(f, "text")) >= 0)
              || kind.equals("城市") && sources.stream().noneMatch(f -> str(f, "text").contains("仅"));
      item(
          items,
          -1,
          kind + " · " + target,
          ok ? 1 : 0,
          sources,
          ok ? "满足" : unknown ? "待核实" : "条件冲突");
    }
    var decisions =
        data.get("application_id") == null
            ? List.<Map<String, Object>>of()
            : c.db.queryForList(
                "select id,item_code,requirement,action from verification_event where"
                    + " application_id=? order by id",
                data.get("application_id"));
    String state = applyDecisions(items, decisions);
    if (!state.equals("SCORED")) return save(id, state, details, null);
    try {
      AiScoring.addCriteria(items, p, w, data);
      if (!models.ready("deepseek")) throw new Problem(503, "未配置 DeepSeek，请联系管理员配置后重新匹配");
      var scores = AiScoring.evaluate(models, data, fields, details, trace);
      var total = summarize(details, scores);
      return save(id, total == null ? "PARTIAL" : state, details, total);
    } catch (Problem ex) {
      details.put("warning", ex.getMessage());
      return save(id, "ERROR", details, null);
    }
  }

  static void explainSkill(ObjectNode item, SkillMatcher matcher, JsonNode field) {
    var match = matcher.find(str(field, "text"));
    item.put("matchedTerm", mask(match.text())).put("matchedField", str(field, "kind"));
  }

  JsonNode save(long id, String state, JsonNode details, BigDecimal total) {
    c.db.update(
        "update match_report set status=?,score=?,details=? where id=?",
        state,
        total,
        details.toString(),
        id);
    c.db.update(
        "update application a join match_report m on a.id=m.application_id set a.report_id=m.id"
            + " where m.id=? and (a.report_id is null or a.report_id<m.id) and (m.status<>'ERROR'"
            + " or a.report_id is null)",
        id);
    return obj().put("reportId", id).put("status", state);
  }
}
