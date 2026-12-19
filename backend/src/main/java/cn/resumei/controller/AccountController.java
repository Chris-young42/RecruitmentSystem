package cn.resumei.controller;

import cn.resumei.dto.AccountEvent;
import cn.resumei.service.AccountService;
import cn.resumei.service.AuditService;
import cn.resumei.service.SessionService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AccountController {
  private final AccountService service;

  private final SessionService sessions;
  private final AuditService audit;

  public AccountController(AccountService service, SessionService sessions, AuditService audit) {
    this.sessions = sessions;
    this.audit = audit;
    this.service = service;
  }

  @GetMapping("/auth/csrf")
  public Object csrf(CsrfToken token) {
    return Map.of("token", token.getToken());
  }

  @PostMapping("/auth/register")
  public Object register(@RequestBody JsonNode b) {
    return service.register(b);
  }

  @PostMapping("/auth/login")
  public Object login(@RequestBody JsonNode b, HttpServletRequest req, HttpServletResponse res) {
    return sessions.start(service.authenticate(b), req, res);
  }

  @GetMapping("/me/activity")
  public List<AccountEvent> recentActivity() {
    return audit.recentForUser();
  }

  @GetMapping("/me")
  public Object me(HttpServletRequest r) {
    return sessions.me(r);
  }

  @PostMapping("/auth/renew")
  public Object renew(HttpServletRequest r) {
    return sessions.renew(r);
  }

  @PostMapping({"/auth/logout", "/auth/logout-all"})
  public void logout(HttpServletRequest req) {
    service.logout(req.getRequestURI().endsWith("-all"));
    sessions.invalidate(req);
  }

  @PostMapping("/auth/password/reset")
  public Object reset(@RequestBody JsonNode b) {
    return service.reset(b);
  }

  @PostMapping({"/auth/password/change", "/auth/recovery/rotate"})
  public Object changePassword(@RequestBody JsonNode b, HttpServletRequest req) {
    var recovery = service.changePassword(b, req.getRequestURI().endsWith("rotate"));
    sessions.invalidate(req);
    return recovery;
  }
}
