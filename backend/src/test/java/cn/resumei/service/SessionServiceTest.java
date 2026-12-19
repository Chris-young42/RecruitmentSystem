package cn.resumei.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.resumei.Core;
import cn.resumei.repository.AccountRepository;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

class SessionServiceTest {
  private final AccountRepository repository = mock(AccountRepository.class);
  private final SessionService sessions =
      new SessionService(repository, mock(AuditService.class), 30, 12);

  private MockHttpSession session(long login, long active) {
    var session = new MockHttpSession();
    session.setAttribute("revision", 7L);
    session.setAttribute("login", login);
    session.setAttribute("active", active);
    return session;
  }

  @Test
  void idleDeadlineCannotExceedAbsoluteLimit() {
    var s = session(0, 0);
    assertEquals(30 * 60_000L, sessions.expiresAt(s));
    s.setAttribute("active", 11 * 3600_000L + 55 * 60_000L);
    assertEquals(12 * 3600_000L, sessions.expiresAt(s));
  }

  @Test
  void validLoginChecksRevisionAndAllowsBoundUser() {
    long now = System.currentTimeMillis();
    Map<String, Object> profile = Map.of("enabled", true, "auth_version", 7L);
    when(repository.sessionUser(3L)).thenReturn(profile);
    var s = session(now, now);
    assertSame(profile, sessions.validate(s, 3L));
    assertFalse(s.isInvalid());
    when(repository.sessionUser(3L)).thenReturn(Map.of("enabled", true, "auth_version", 8L));
    assertEquals(401, assertThrows(Core.Problem.class, () -> sessions.validate(s, 3L)).code);
    assertTrue(s.isInvalid());
  }

  @Test
  void idleAndAbsoluteExpirationBothInvalidateTheSession() {
    long now = System.currentTimeMillis();
    when(repository.sessionUser(3L)).thenReturn(Map.of("enabled", true, "auth_version", 7L));
    for (var s :
        new MockHttpSession[] {
          session(now - 40 * 60_000, now - 35 * 60_000),
          session(now - 13 * 3600_000L, now),
          new MockHttpSession()
        }) {
      assertEquals(401, assertThrows(Core.Problem.class, () -> sessions.validate(s, 3L)).code);
      assertTrue(s.isInvalid());
    }
  }
}
