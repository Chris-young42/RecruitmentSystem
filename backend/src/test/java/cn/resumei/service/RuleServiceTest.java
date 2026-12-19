package cn.resumei.service;

import static cn.resumei.Core.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.resumei.repository.RuleRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RuleServiceTest {
  private final RuleRepository rules = mock(RuleRepository.class);
  private final AuditService audit = mock(AuditService.class);
  private final RuleService service = new RuleService(rules, audit);

  @Test
  void refusesMalformedWeightsBeforeLocking() {
    for (String body :
        new String[] {
          "[]", "[1,2,3,4]", "[45,55,1,-1]", "[25,25,25.0,25]", "[0,0,0,100,0]", "null"
        }) {
      assertEquals(400, assertThrows(Problem.class, () -> service.publish(json(body), 1L)).code);
    }
    verifyNoInteractions(rules, audit);
  }

  @Test
  void staleEditCannotReplaceAnotherAdminsVersion() {
    when(rules.lockCurrent()).thenReturn(Map.of("id", 9L, "weights", "[40,20,20,20]"));
    assertEquals(
        409, assertThrows(Problem.class, () -> service.publish(json("[30,20,30,20]"), 8L)).code);
    verify(rules, never()).insertRule(any());
    verifyNoInteractions(audit);
  }

  @Test
  void replayIsIdempotentAndNewVersionsAreAudited() {
    when(rules.lockCurrent()).thenReturn(Map.of("id", 9L, "weights", "[40,20,20,20]"));
    assertEquals(9L, service.publish(json("[40, 20, 20, 20]"), 8L));
    verifyNoInteractions(audit);
    when(rules.insertRule("[35,25,20,20]")).thenReturn(10L);
    assertEquals(10L, service.publish(json("[35,25,20,20]"), 9L));
    verify(rules, times(1)).insertRule(any());
    verify(audit).record("调整默认权重", 10L);
  }
}
