package cn.resumei.service;

import static cn.resumei.Core.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.resumei.Core;
import cn.resumei.repository.Pages;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class KeywordTest {
  @Test
  void spellingAndVersion() {
    for (String text :
        List.of(
            "使用 SpringBoot 3 完成开发",
            "技术栈 SPRING-BOOT",
            "Spring\n Boot",
            "ＳｐｒｉｎｇＢｏｏｔ",
            "SpringBoot3.2")) {
      assertTrue(new SkillMatcher("Spring Boot").find(text).matched(), text);
    }
    assertTrue(new SkillMatcher("熟悉 Kubernetes").find("负责 K8s 集群").matched());
    assertTrue(new SkillMatcher("Java").find("Java17 后端开发").matched());
    assertTrue(new SkillMatcher("Node.js").find("NodeJS").matched());
    assertTrue(new SkillMatcher("Vue").find("Vue3 + TypeScript").matched());
    assertTrue(new SkillMatcher("C++").find("C++17").matched());
    assertTrue(new SkillMatcher("Postgres").find("PostgreSQL").matched());
  }

  @Test
  void relatedOrDeniedIsNotAnExactHit() {
    for (String s :
        List.of(
            "JavaScript",
            "未使用 Java",
            "没有 Java 项目经验",
            "计划学习 Java",
            "不熟悉Java",
            "Java：无经验",
            "未使用过Java")) {
      var hit = new SkillMatcher("Java").find(s);
      assertTrue(hit.excluded(), s);
      assertFalse(hit.matched(), s);
    }
    assertFalse(new SkillMatcher("C").find("使用 C++ 和 C# 开发").matched());
    assertFalse(new SkillMatcher("SQL").find("NoSQL").matched());
    assertFalse(new SkillMatcher("Redis").find("Redisson").matched());
    assertFalse(new SkillMatcher("Spring Boot").find("Spring MVC").matched());
    assertFalse(new SkillMatcher("Java 17").find("Java 8").matched());
    assertTrue(new SkillMatcher("Java").find("一期没有 Java，二期使用 Java").matched());
  }

  @Test
  void suggestOnlyUniqueUnconfirmedQuotes() {
    var result =
        SkillMatcher.suggestions(
            json("{\"skills\":\"Spring Boot，Redis\",\"bonus\":\"Kubernetes，Java\"}"),
            json("[{\"kind\":\"工作\",\"text\":\"SpringBoot 项目\"}]"),
            json("[\"熟悉 JavaScript，未使用 Redis\",\"负责 K8s 部署。处理升级问题。\"]"));
    assertEquals(
        List.of(Map.of("requirement", "Kubernetes", "block", 2, "text", "负责 K8s 部署")), result);
  }

  @Test
  void preserveOpenReviewAfterNewHit() {
    var items = arr();
    var skill = MatchingService.item(items, -1, "必备技能 · K8s", 1, List.of(), "满足");
    var event =
        Map.<String, Object>of(
            "item_code", "J1", "requirement", "必备技能 · K8s", "action", "REQUEST", "id", 2);
    assertEquals("VERIFY", MatchingService.applyDecisions(items, List.of(event)));
    assertEquals(0, skill.path("value").asInt());
  }

  @Test
  void validatePageAndClampAfterRemoval() {
    assertEquals(2, Pages.clamp(3, 10, 20));
    assertEquals(1, Pages.clamp(4, 5, 0));
    assertThrows(Core.Problem.class, () -> Pages.clamp(1, 101, 20));
    assertThrows(Core.Problem.class, () -> Pages.clamp(0, 10, 20));
  }
}
