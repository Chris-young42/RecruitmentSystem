package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
class Security implements WebMvcConfigurer, HandlerInterceptor {
  final Core c;

  @Value("${SESSION_IDLE_MINUTES:30}")
  long idle;

  @Value("${SESSION_MAX_HOURS:12}")
  long max;

  Security(Core c) {
    this.c = c;
  }

  @Bean
  SecurityFilterChain chain(HttpSecurity http) throws Exception {
    return http.authorizeHttpRequests(
            a ->
                a.requestMatchers(
                        "/api/v1/auth/csrf",
                        "/api/v1/auth/login",
                        "/api/v1/auth/register",
                        "/api/v1/auth/password/reset",
                        "/actuator/health",
                        "/error")
                    .permitAll()
                    .requestMatchers(
                        org.springframework.http.HttpMethod.GET, "/api/v1/jobs", "/api/v1/jobs/*")
                    .permitAll()
                    .requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    .anyRequest()
                    .authenticated())
        .logout(l -> l.disable())
        .requestCache(r -> r.disable())
        .exceptionHandling(
            e ->
                e.authenticationEntryPoint((req, res, x) -> res.setStatus(401))
                    .accessDeniedHandler(
                        (req, res, x) -> {
                          c.db.update(
                              "insert into audit_log(actor,action,target,trace) values(?,?,?,?)",
                              req.getUserPrincipal() == null ? null : uid(),
                              "拒绝访问",
                              req.getRequestURI()
                                  .substring(0, Math.min(120, req.getRequestURI().length())),
                              UUID.randomUUID().toString());
                          res.setStatus(403);
                        }))
        .build();
  }

  public void addInterceptors(InterceptorRegistry r) {
    r.addInterceptor(this).addPathPatterns("/api/v1/**");
  }

  public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
    req.setAttribute("trace", UUID.randomUUID().toString());
    res.setHeader("X-Trace-Id", trace());
    res.setHeader("Cache-Control", "no-store");
    if (req.getUserPrincipal() == null) return true;
    var s = req.getSession(false);
    long now = System.currentTimeMillis();
    var user =
        c.find(
            "select id,username,role,enabled,must_change,auth_version from user_account where id=?",
            uid());
    if (s == null
        || user == null
        || !Boolean.TRUE.equals(user.get("enabled"))
        || !Objects.equals(s.getAttribute("revision"), user.get("auth_version"))
        || now >= deadline(s)
        || now >= (long) s.getAttribute("active") + idle * 60000) {
      if (s != null) s.invalidate();
      throw new Problem(401, "登录已过期，请重新登录");
    }
    String path = req.getRequestURI().substring(7);
    if (Boolean.TRUE.equals(user.get("must_change"))
        && !Set.of("/me", "/auth/csrf", "/auth/logout", "/auth/password/change").contains(path))
      throw new Problem(403, "请先修改初始密码");
    req.setAttribute("user", user);
    return true;
  }

  long deadline(HttpSession s) {
    return (long) s.getAttribute("login") + max * 3600000;
  }

  public void postHandle(
      HttpServletRequest req, HttpServletResponse res, Object h, ModelAndView m) {
    String path = req.getRequestURI();
    if (req.getAttribute("user") != null
        && res.getStatus() < 400
        && !path.matches(".*/(me|tasks/.*|auth/.*)$")
        && !"1".equals(req.getHeader("X-Background-Poll"))
        && req.getSession(false) != null)
      req.getSession().setAttribute("active", System.currentTimeMillis());
  }

  @Scheduled(fixedDelay = 600000)
  void expire() {
    c.db.update("delete from auth_attempt where expires<?", System.currentTimeMillis());
  }
}

@RestController
@RequestMapping("/api/v1")
class Accounts {
  final Core c;
  final Security security;
  final TransactionTemplate tx;
  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
  final String dummy = encoder.encode(random());

  Accounts(Core c, Security security, TransactionTemplate tx) {
    this.c = c;
    this.security = security;
    this.tx = tx;
  }

  @Bean
  ApplicationRunner bootstrap(@Value("${admin_password:}") String secret) {
    return args -> {
      if (c.count("select count(*) from user_account where role='ADMIN'") == 0) {
        check(secret.strip().length() >= 16, "缺少初始化密码");
        c.db.update(
            "insert into user_account(username,password_hash,role,must_change)"
                + " values('admin',?,'ADMIN',true)",
            encoder.encode(secret.strip()));
      }
    };
  }

  @GetMapping("/auth/csrf")
  Object csrf(CsrfToken token) {
    return Map.of("token", token.getToken());
  }

  String username(JsonNode b) {
    String s = str(b, "username").toLowerCase(Locale.ROOT);
    check(s.matches("[a-z0-9_]{4,32}"), "用户名需为 4–32 位字母、数字或下划线");
    return s;
  }

  String password(JsonNode b) {
    String p = b.path("password").asText("");
    check(
        !p.isBlank()
            && p.codePointCount(0, p.length()) >= 12
            && p.getBytes(StandardCharsets.UTF_8).length <= 72,
        "密码至少 12 个字符，最长 72 字节");
    check(p.equals(b.path("confirm").asText()), "两次密码不一致");
    return p;
  }

  void limit(String op, String name) {
    long now = System.currentTimeMillis();
    for (String key : List.of("user:" + name, "ip:" + request().getRemoteAddr())) {
      String bucket = sha(op + key);
      c.db.update(
          "insert into auth_attempt values(?,1,?) on duplicate key update"
              + " hits=if(expires<=?,1,hits+1), expires=if(expires<=?,?,expires)",
          bucket,
          now + 600000,
          now,
          now,
          now + 600000);
      long hits = c.count("select hits from auth_attempt where bucket=?", bucket);
      if (hits > (key.startsWith("ip") ? 80 : 8)) {
        ((org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder
                    .currentRequestAttributes())
            .getResponse()
            .setHeader("Retry-After", "600");
        throw new Problem(429, "操作频繁，请十分钟后重试");
      }
    }
  }

  Map<String, String> issue(long id) {
    String code = random();
    c.db.update(
        "insert into account_recovery values(?,?) on duplicate key update digest=?",
        id,
        sha(code),
        sha(code));
    return Map.of("recovery", code);
  }

  @PostMapping("/auth/register")
  Object register(@RequestBody JsonNode b) {
    String name = username(b), role = str(b, "role");
    allow(Set.of("CANDIDATE", "EMPLOYER").contains(role));
    limit("register", name);
    String hash = encoder.encode(password(b));
    return tx.execute(
        t ->
            issue(
                c.insert(
                    "insert into user_account(username,password_hash,role) values(?,?,?)",
                    name,
                    hash,
                    role)));
  }

  @PostMapping("/auth/login")
  Object login(@RequestBody JsonNode b, HttpServletRequest req, HttpServletResponse res) {
    String name = username(b);
    limit("login", name);
    var u = c.find("select * from user_account where username=?", name);
    String p = b.path("password").asText("");
    if (p.getBytes(StandardCharsets.UTF_8).length > 72
        || !encoder.matches(p, u == null ? dummy : val(u, "password_hash"))
        || u == null
        || !Boolean.TRUE.equals(u.get("enabled"))) throw new Problem(401, "用户名或密码错误，或账号不可用");
    c.db.update("delete from auth_attempt where bucket=?", sha("loginuser:" + name));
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
    c.audit("登录", uid());
    u.remove("password_hash");
    return info(u, s);
  }

  Object info(Map<String, Object> u, HttpSession s) {
    long end = security.deadline(s);
    u.put("expiresAt", Math.min(end, (long) s.getAttribute("active") + security.idle * 60000));
    u.put("absoluteEnd", end);
    if (is("EMPLOYER")) u.put("company", c.find("select * from company where owner=?", uid()));
    return u;
  }

  @GetMapping("/me")
  @SuppressWarnings("unchecked")
  Object me(HttpServletRequest r) {
    return info((Map<String, Object>) r.getAttribute("user"), r.getSession());
  }

  @PostMapping("/auth/renew")
  Object renew(HttpServletRequest r) {
    r.getSession().setAttribute("active", System.currentTimeMillis());
    return me(r);
  }

  void revoke(long id) {
    c.db.update("update user_account set auth_version=auth_version+1 where id=?", id);
    c.db.update("delete from SPRING_SESSION where PRINCIPAL_NAME=?", Long.toString(id));
  }

  @PostMapping({"/auth/logout", "/auth/logout-all"})
  void logout(HttpServletRequest req) {
    c.audit("退出", uid());
    if (req.getRequestURI().endsWith("-all")) revoke(uid());
    req.getSession().invalidate();
    SecurityContextHolder.clearContext();
  }

  @PostMapping("/auth/password/reset")
  Object reset(@RequestBody JsonNode b) {
    String name = username(b);
    limit("reset", name);
    String p = password(b);
    return tx.execute(
        t -> {
          var u =
              c.find(
                  "select u.id from user_account u join account_recovery r on r.user_id=u.id where"
                      + " username=? and digest=? and enabled=1 for update",
                  name,
                  sha(str(b, "recovery")));
          check(u != null, "用户名或恢复码无效");
          return change(num(u, "id"), p);
        });
  }

  Object change(long id, String p) {
    c.db.update(
        "update user_account set password_hash=?,must_change=0 where id=?", encoder.encode(p), id);
    revoke(id);
    return issue(id);
  }

  @PostMapping({"/auth/password/change", "/auth/recovery/rotate"})
  Object changePassword(@RequestBody JsonNode b, HttpServletRequest req) {
    long id = uid();
    limit("change", "" + id);
    Object result =
        tx.execute(
            t -> {
              var u = c.one("select password_hash from user_account where id=? for update", id);
              String current = b.path("current").asText("");
              check(
                  current.getBytes(StandardCharsets.UTF_8).length <= 72
                      && encoder.matches(current, val(u, "password_hash")),
                  "原密码错误");
              c.audit("修改账户凭证", id);
              if (req.getRequestURI().endsWith("rotate")) return issue(id);
              check(!current.equals(password(b)), "新密码不能与原密码相同");
              return change(id, password(b));
            });
    // Spring Session opens its own transaction. Invalidate only after the revocation commits.
    if (!req.getRequestURI().endsWith("rotate")) {
      req.getSession().invalidate();
      SecurityContextHolder.clearContext();
    }
    return result;
  }
}
