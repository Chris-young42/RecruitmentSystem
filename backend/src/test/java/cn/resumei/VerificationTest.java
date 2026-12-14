package cn.resumei;

import static cn.resumei.Core.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class VerificationTest {
  static Map<String, Object> event(long id, String action) {
    return Map.of("id", id, "item_code", "J1", "action", action, "requirement", "技能");
  }

  @Test
  void decisionsOnlyResolveMissingRequirements() {
    var items = arr();
    var skill = Matching.item(items, -1, "技能", 0, List.of(), "待核实");
    var pass = event(7, "PASS");
    assertEquals("SCORED", Matching.applyDecisions(items, List.of(pass)));
    assertEquals(7, skill.path("verificationId").asInt());
    assertTrue(skill.path("evidence").isEmpty());
    var other = arr();
    Matching.item(other, -1, "证书", 0, List.of(), "待核实");
    assertEquals("VERIFY", Matching.applyDecisions(other, List.of(pass)));
    var conflict = arr();
    Matching.item(conflict, -1, "技能", 0, List.of(), "条件冲突");
    assertEquals("CONFLICT", Matching.applyDecisions(conflict, List.of(pass)));
  }

  @Test
  void latestDecisionWinsAndConflictsTakePriority() {
    var items = arr();
    Matching.item(items, -1, "技能", 0, List.of(), "待核实");
    Matching.item(items, -1, "证书", 0, List.of(), "待核实");
    assertEquals(
        "VERIFY", Matching.applyDecisions(items, List.of(event(1, "PASS"), event(2, "REOPEN"))));
    assertEquals("CONFLICT", Matching.applyDecisions(items, List.of(event(3, "FAIL"))));
  }

  @Test
  void actionsRequireTheCorrectParticipantAndState() {
    assertTrue(Verification.allowed("REQUEST", "REPLY", false));
    assertFalse(Verification.allowed("REPLY", "REPLY", false));
    assertFalse(Verification.allowed("REQUEST", "PASS", false));
    assertFalse(Verification.allowed("REQUEST", "REQUEST", true));
    assertTrue(Verification.allowed("REPLY", "REQUEST", true));
    assertTrue(Verification.allowed("FAIL", "REOPEN", true));
    assertFalse(Verification.allowed("PASS", "FAIL", true));
    assertFalse(Verification.allowed("REQUEST", "REPLY", true));
  }

  @Test
  void invalidProofIsRejected() {
    assertThrows(Problem.class, () -> Verification.fileType("fakeimage.png".getBytes()));
    assertThrows(Problem.class, () -> Verification.fileType(new byte[4194305]));
  }
}
