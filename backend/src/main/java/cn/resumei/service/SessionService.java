package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.is;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.repository.AccountRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SessionService {
  private final AccountRepository repository;
  private final AuditService audit;
  private final long idleMillis;
  private final long maxMillis;

  public SessionService(
      AccountRepository repository,
      AuditService audit,
      @Value("${SESSION_IDLE_MINUTES:30}") long idle,
      @Value("${SESSION_MAX_HOURS:12}") long max) {
    this.repository = repository;
    this.audit = audit;
    this.idleMillis = idle * 60_000;
    this.maxMillis = max * 3_600_000;
  }

  long deadline(HttpSession session) {
    return (long) session.getAttribute("login") + maxMillis;
  }

  long expiresAt(HttpSession session) {
    return Math.min(deadline(session), (long) session.getAttribute("active") + idleMillis);
  }

  public Map<String, Object> validate(HttpSession s, long userId) {
    long now = System.currentTimeMillis();
    var user = repository.sessionUser(userId);
    if (s == null
        || user == null
        || !Boolean.TRUE.equals(user.get("enabled"))
        || !Objects.equals(s.getAttribute("revision"), user.get("auth_version"))
        || !(s.getAttribute("login") instanceof Long)
        || !(s.getAttribute("active") instanceof Long)
        || now >= expiresAt(s)) {
      if (s != null) s.invalidate();
      throw new Problem(401, "登录已过期，请重新登录");
    }

    return user;
  }

  public Map<String, Object> start(
      Map<String, Object> u, HttpServletRequest req, HttpServletResponse res) {
    var old = req.getSession(false);
    if (old != null) old.invalidate();
    var s = req.getSession(true);
    long now = System.currentTimeMillis();
    s.setAttribute("login", now);
    s.setAttribute("active", now);
    s.setAttribute("revision", u.get("auth_version"));
    var ctx = SecurityContextHolder.createEmptyContext();
    ctx.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            u.get("id").toString(),
            null,
            List.of(new SimpleGrantedAuthority("ROLE_" + u.get("role")))));
    SecurityContextHolder.setContext(ctx);
    new HttpSessionSecurityContextRepository().saveContext(ctx, req, res);
    audit.record("登录", uid());
    return info(u, s);
  }

  private Map<String, Object> info(Map<String, Object> u, HttpSession s) {
    long end = deadline(s);
    u.put("expiresAt", expiresAt(s));
    u.put("absoluteEnd", end);
    if (is("EMPLOYER")) u.put("company", repository.companyForOwner(uid()));
    return u;
  }

  @SuppressWarnings("unchecked")
  public Object me(HttpServletRequest r) {
    return info((Map<String, Object>) r.getAttribute("user"), r.getSession());
  }

  public Object renew(HttpServletRequest r) {
    r.getSession().setAttribute("active", System.currentTimeMillis());
    return me(r);
  }

  @Transactional
  public void revoke(long id) {
    repository.incrementRevision(id);
    repository.deleteSessions(Long.toString(id));
  }

  // Spring Session opens its own transaction. Invalidate only after a credential change commits.
  public void invalidate(HttpServletRequest req) {
    var session = req.getSession(false);
    if (session != null) session.invalidate();
    SecurityContextHolder.clearContext();
  }
}
