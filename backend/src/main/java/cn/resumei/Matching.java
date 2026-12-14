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

  static BigDecimal score(JsonNode weights, double[] scores) {
    double total = 0;
    for (int i = 0; i < 4; i++) total += weights.get(i).asDouble() * scores[i];
    return BigDecimal.valueOf(total).setScale(2, RoundingMode.HALF_UP);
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

  static String norm(String text) {
    return text.replace(" ", "").toLowerCase(Locale.ROOT);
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

  static final double THRESHOLD = 0.60;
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
            "select m.*,v.profile,v.title,v.category,v.city,v.low,v.high,v.weights,r.fields from"
                + " match_report m join job_version v on v.id=m.job_version join resume_version r"
                + " on r.id=m.resume_version where m.id=?",
            id);
    var fields = json(c.open(data.get("fields")));
    var p = json(val(data, "profile"));
    var w = json(val(data, "weights"));
    var details = obj();
    details.set("weights", w);
    details.put("threshold", THRESHOLD);
    var items = details.putArray("items");
    if (p.path("skillsRequired").asBoolean()) {
      for (String skill : split(str(p, "skills"))) {
        var proof =
            of(fields, "技能项目工作").stream().filter(f -> hasSkill(str(f, "text"), skill)).toList();
        item(
            items,
            -1,
            "必备技能 · " + skill,
            proof.isEmpty() ? 0 : 1,
            proof,
            proof.isEmpty() ? "待核实" : "满足");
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
    int target = p.path("months").asInt();
    var skills =
        split(
            (p.path("skillsRequired").asBoolean() ? "" : str(p, "skills")) + "，" + str(p, "bonus"));
    var projects = split(str(p, "projects"));
    var groups = List.of(skills, projects, target > 0 ? List.<String>of() : projects);
    // Resolve literal matches first. A missing field or an exact hit needs no cloud comparison.
    record Comparison(int dimension, String requirement, List<JsonNode> sources, JsonNode exact) {}
    var comparisons = new ArrayList<Comparison>();
    var texts = new LinkedHashSet<String>();
    for (int dim = 0; dim < groups.size(); dim++) {
      if (w.get(dim).asInt() == 0) continue;
      var sources = of(fields, List.of("技能项目", "项目", "工作").get(dim));
      for (String requirement : groups.get(dim)) {
        JsonNode exact = null;
        for (var f : sources) {
          String text = str(f, "text");
          if (dim == 0 ? hasSkill(text, requirement) : text.equals(requirement)) {
            exact = f;
            break;
          }
        }
        comparisons.add(new Comparison(dim, requirement, sources, exact));
        if (exact == null && !sources.isEmpty()) {
          texts.add(requirement);
          for (var f : sources) texts.add(str(f, "text"));
        }
      }
    }
    var vectors = new HashMap<String, double[]>();
    boolean unavailable = false;
    if (!texts.isEmpty()) {
      var strings = List.copyOf(texts);
      try {
        var vs = models.vectors(strings, trace, true);
        for (int i = 0; i < strings.size(); i++) vectors.put(strings.get(i), vs.get(i));
      } catch (Problem e) {
        unavailable = true;
        details.put("warning", e.getMessage());
      }
    }
    for (var pair : comparisons) {
      var sources = pair.sources();
      var requirement = pair.requirement();
      int dim = pair.dimension();
      JsonNode chosen = pair.exact();
      double best = chosen == null ? 0 : 1;
      if (chosen == null && !unavailable) {
        for (var f : sources) {
          double v = cosine(vectors.get(str(f, "text")), vectors.get(requirement));
          if (v > best) {
            best = v;
            chosen = f;
          }
        }
      }
      boolean hit = chosen != null && best >= THRESHOLD;
      item(
              items,
              dim,
              requirement,
              hit ? best : 0,
              hit ? List.of(chosen) : List.of(),
              hit
                  ? (best >= .9999 ? "明确命中" : "语义相关")
                  : sources.isEmpty() ? "简历中未提及" : unavailable ? "待计算" : "未找到足够依据")
          .put("similarity", best);
    }
    if (target > 0 && w.get(2).asInt() > 0) {
      var work = of(fields, "工作");
      int m =
          months(
              work.stream().map(f -> str(f, "text")).toList(),
              YearMonth.parse(val(data, "created_at").substring(0, 7)));
      item(
          items,
          2,
          "相关经验 " + target + " 个月",
          Math.min(1, (double) m / target),
          work,
          m > 0 ? "可核实 " + m + " 个月" : "未找到明确起止月份");
    }
    if (w.get(3).asInt() > 0)
      for (String kind : List.of("岗位", "薪资")) {
        var sources = of(fields, kind);
        boolean isRole = kind.equals("岗位");
        String category = val(data, "category");
        boolean ok =
            sources.stream()
                .anyMatch(
                    f ->
                        isRole
                            ? norm(str(f, "text")).contains(norm(category))
                                || norm(str(f, "text")).contains(norm(val(data, "title")))
                            : salary(str(f, "text"), num(data, "low"), num(data, "high")));
        item(
                items,
                3,
                isRole ? category : data.get("low") + "–" + data.get("high") + " 元/月",
                ok ? 1 : 0,
                sources,
                ok ? "符合意向" : sources.isEmpty() ? "简历中未提及" : "未确认一致")
            .put("intentKind", kind);
      }
    double[] scores = new double[4];
    int[] cnt = new int[4];
    for (var it : items) {
      int d = it.path("dimension").asInt();
      if (d >= 0) {
        cnt[d]++;
        scores[d] += it.path("value").asDouble();
      }
    }
    for (int i = 0; i < 4; i++) if (cnt[i] > 0) scores[i] /= cnt[i];
    details.set("scores", om.valueToTree(scores));
    if (unavailable) return save(id, "ERROR", details, null);
    var total = score(w, scores);
    details.put("summary", "匹配度 " + total + " 分。请逐项核对岗位要求和原文，未提及的经历可在面试中确认。");
    if (models.ready("deepseek")) {
      try {
        var result =
            models.chat(
                "匹配说明",
                "从提供的条目挑选重点，输出 JSON 示例"
                    + " {\"highlights\":[{\"id\":\"J1\",\"evidence\":[1]}]}。引用必须与输入一致。",
                items.toString(),
                trace);
        var lines = new LinkedHashSet<String>();
        var highlights = new LinkedHashSet<String>();
        for (JsonNode h : result.path("highlights"))
          for (var it : items)
            if (str(it, "id").equals(str(h, "id"))
                && it.path("evidence").toString().equals(h.path("evidence").toString())
                && lines.size() < 4) {
              highlights.add(str(it, "id"));
              lines.add(
                  str(it, "requirement")
                      + "："
                      + str(it, "judgment")
                      + "（"
                      + str(it, "id")
                      + "，"
                      + (it.has("verificationId")
                          ? "核实记录 #" + it.path("verificationId").asLong()
                          : it.path("evidence").isEmpty() ? "未提及" : "依据 " + it.path("evidence"))
                      + "）");
            }
        if (!lines.isEmpty()) {
          details.put("summary", String.join("。", lines));
          details.set("highlightIds", om.valueToTree(highlights));
        }
      } catch (Problem ignored) {
        details.put("fallback", true);
      }
    }
    return save(id, state, details, total);
  }

  static boolean hasSkill(String text, String skill) {
    return Pattern.compile("(?iu)(?<![a-z0-9])" + Pattern.quote(skill) + "(?![a-z0-9])")
        .matcher(text)
        .find();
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
