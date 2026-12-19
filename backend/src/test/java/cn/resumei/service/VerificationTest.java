package cn.resumei.service;

import static cn.resumei.Core.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VerificationTest {
  static Map<String, Object> event(long id, String action) {
    return Map.of("id", id, "item_code", "J1", "action", action, "requirement", "技能");
  }

  @Test
  void decisionsOnlyResolveMissingRequirements() {
    var items = arr();
    var skill = MatchingService.item(items, -1, "技能", 0, List.of(), "待核实");
    var pass = event(7, "PASS");
    assertEquals("SCORED", MatchingService.applyDecisions(items, List.of(pass)));
    assertEquals(7, skill.path("verificationId").asInt());
    assertTrue(skill.path("evidence").isEmpty());
    var other = arr();
    MatchingService.item(other, -1, "证书", 0, List.of(), "待核实");
    assertEquals("VERIFY", MatchingService.applyDecisions(other, List.of(pass)));
    var conflict = arr();
    MatchingService.item(conflict, -1, "技能", 0, List.of(), "条件冲突");
    assertEquals("CONFLICT", MatchingService.applyDecisions(conflict, List.of(pass)));
  }

  @Test
  void latestDecisionWinsAndConflictsTakePriority() {
    var items = arr();
    MatchingService.item(items, -1, "技能", 0, List.of(), "待核实");
    MatchingService.item(items, -1, "证书", 0, List.of(), "待核实");
    assertEquals(
        "VERIFY",
        MatchingService.applyDecisions(items, List.of(event(1, "PASS"), event(2, "REOPEN"))));
    assertEquals("CONFLICT", MatchingService.applyDecisions(items, List.of(event(3, "FAIL"))));
  }

  @Test
  void actionsRequireTheCorrectParticipantAndState() {
    assertTrue(VerificationService.allowed("REQUEST", "REPLY", false));
    assertFalse(VerificationService.allowed("REPLY", "REPLY", false));
    assertFalse(VerificationService.allowed("REQUEST", "PASS", false));
    assertFalse(VerificationService.allowed("REQUEST", "REQUEST", true));
    assertTrue(VerificationService.allowed("REPLY", "REQUEST", true));
    assertTrue(VerificationService.allowed("FAIL", "REOPEN", true));
    assertFalse(VerificationService.allowed("PASS", "FAIL", true));
    assertFalse(VerificationService.allowed("REQUEST", "REPLY", true));
  }

  @Test
  void invalidProofIsRejected() {
    assertThrows(Problem.class, () -> VerificationService.fileType("fakeimage.png".getBytes()));
    assertThrows(Problem.class, () -> VerificationService.fileType(new byte[4194305]));
  }
}
