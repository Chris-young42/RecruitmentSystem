package cn.resumei.service;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

// Equivalent spellings only. Related products (e.g. Redis and MySQL) are not aliases.
final class SkillMatcher {
  private static final List<List<String>> GROUPS =
      List.of(
          List.of("Spring Boot", "SpringBoot", "Spring-Boot"),
          List.of("Spring Cloud", "SpringCloud", "Spring-Cloud"),
          List.of("Spring MVC", "SpringMVC", "Spring-MVC"),
          List.of("MyBatis-Plus", "MyBatis Plus", "MyBatisPlus"),
          List.of("Kubernetes", "K8s"),
          List.of("JavaScript", "JS"),
          List.of("TypeScript", "TS"),
          List.of("Node.js", "NodeJS", "Node JS"),
          List.of("Vue.js", "VueJS", "Vue"),
          List.of("React.js", "ReactJS", "React"),
          List.of("PostgreSQL", "Postgres"),
          List.of("RabbitMQ", "Rabbit MQ"),
          List.of("RocketMQ", "Rocket MQ"),
          List.of("MongoDB", "Mongo DB"),
          List.of("Elasticsearch", "Elastic Search"),
          List.of("Go", "Golang", "Go语言"),
          List.of("C#", "C Sharp", "CSharp"),
          List.of("C++", "CPP"),
          List.of("CI/CD", "持续集成与持续交付"),
          List.of("机器学习", "Machine Learning"),
          List.of("深度学习", "Deep Learning"),
          List.of("自然语言处理", "NLP", "Natural Language Processing"),
          List.of("大语言模型", "LLM", "Large Language Model"));
  private static final Set<String> VERSIONED =
      Set.of(
          "java",
          "python",
          "vue.js",
          "react.js",
          "spring boot",
          "mysql",
          "redis",
          "node.js",
          "html",
          "css",
          "kubernetes",
          "c++",
          "c#");
  private static final Pattern NEGATIVE =
      Pattern.compile(
          "(?:不熟悉|未掌握|不了解|不会|不懂|没有|未曾|未接触|未用过|没用过|未使用|未参与|无实际|尚未|计划学习|希望学习|准备学习|从未|no experience"
              + " (?:in|with)|never used|not familiar with)[^，,。；;\\n"
              + "]{0,9}$",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern AFTER =
      Pattern.compile("^\\s*(?:[:：]\\s*)?(?:不熟悉|未使用|不了解|无经验|无实战|未掌握|暂无经验|仅了解概念)");
  private static final Pattern QUALIFIER =
      Pattern.compile("^(?:熟悉|掌握|熟练使用|熟练掌握|了解|具备|有)\\s*(.*?)\\s*(?:的?开发经验|使用经验|相关经验|技术栈)?$");
  private final Pattern pattern;
  private final String canonical;

  static String normalized(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFKC)
        .replaceAll("[\\u200B\\u00AD\\uFEFF]", "")
        .strip();
  }

  SkillMatcher(String requirement) {
    String required = normalized(requirement);
    var m = QUALIFIER.matcher(required);
    String term =
        m.matches() && !m.group(1).isBlank() && m.group(1).matches("[a-zA-Z0-9+#. /-]+")
            ? m.group(1)
            : required;
    var variants =
        GROUPS.stream()
            .filter(g -> g.stream().anyMatch(a -> a.equalsIgnoreCase(term)))
            .findFirst()
            .orElse(List.of(term));
    canonical = variants.getFirst().toLowerCase(Locale.ROOT);
    String alternatives =
        String.join(
            "|",
            variants.stream()
                .map(
                    x ->
                        String.join(
                            "\\s+", Arrays.stream(x.split("\\s+")).map(Pattern::quote).toList()))
                .toList());
    String version = VERSIONED.contains(canonical) ? "(?:\\d+(?:\\.\\d+)*)?" : "";
    String end = canonical.equals("c") ? "(?![a-z0-9+#])" : "(?![a-z0-9])";
    pattern = Pattern.compile("(?iu)(?<![a-z0-9])(?:" + alternatives + ")" + version + end);
  }

  record Hit(String text, boolean excluded) {
    boolean matched() {
      return !text.isBlank();
    }
  }

  Hit find(String source) {
    String text = normalized(source);
    var m = pattern.matcher(text);
    boolean blocked = false;
    while (m.find()) {
      String before = text.substring(Math.max(0, m.start() - 38), m.start());
      String after = text.substring(m.end(), Math.min(text.length(), m.end() + 24));
      if (NEGATIVE.matcher(before).find()
          || AFTER.matcher(after).find()
          || (before.stripTrailing().endsWith("无") && after.matches("^\\s*(?:开发|使用|项目|实战)?经验.*"))) {
        blocked = true;
        continue;
      }
      return new Hit(m.group().replaceAll("\\s+", " "), false);
    }
    String lower = text.toLowerCase(Locale.ROOT);
    if (canonical.equals("java") && lower.contains("javascript")
        || canonical.equals("javascript") && lower.matches("(?s).*\\bjava\\d*\\b.*")
        || canonical.equals("c") && (lower.contains("c++") || lower.contains("c#"))
        || canonical.equals("sql") && (lower.contains("nosql") || lower.contains("mysql")))
      blocked = true;
    return new Hit("", blocked);
  }

  // Only the owner sees suggested excerpts. They are never inserted into a report without
  // confirmation.
  static List<Map<String, Object>> suggestions(JsonNode profile, JsonNode fields, JsonNode blocks) {
    var result = new ArrayList<Map<String, Object>>();
    var confirmed = MatchingService.of(fields, "技能项目工作");
    for (String name :
        MatchingService.split(str(profile, "skills") + "，" + str(profile, "bonus"))) {
      var matcher = new SkillMatcher(name);
      if (confirmed.stream().anyMatch(f -> matcher.find(str(f, "text")).matched())) continue;
      for (int i = 0; i < blocks.size(); i++) {
        String block = blocks.get(i).asText();
        if (!matcher.find(block).matched()) continue;
        String found = "";
        for (String part : block.split("[\\n\\r。；;]+")) {
          var quote = part.strip();
          if (quote.length() <= 300
              && matcher.find(quote).matched()
              && block.indexOf(quote) == block.lastIndexOf(quote)) {
            found = quote;
            break;
          }
        }
        if (found.isEmpty() && block.strip().length() <= 300) found = block.strip();
        if (!found.isEmpty()) {
          result.add(Map.of("requirement", name, "text", found, "block", i + 1));
          break;
        }
      }
    }
    return result;
  }
}
