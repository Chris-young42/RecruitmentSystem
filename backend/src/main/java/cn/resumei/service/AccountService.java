package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.request;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.repository.AccountRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AccountService {
  private final AccountRepository repository;
  private final AuditService audit;
  private final SessionService sessions;
  private final TransactionTemplate tx;
  private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
  private final String dummy = encoder.encode(random());

  public AccountService(
      AccountRepository repository,
      AuditService audit,
      SessionService sessions,
      TransactionTemplate tx) {
    this.repository = repository;
    this.audit = audit;
    this.sessions = sessions;
    this.tx = tx;
  }

  @Bean
  ApplicationRunner bootstrap(@Value("${admin_password:}") String secret) {
    return args -> {
      if (repository.adminCount() == 0) {
        check(secret.strip().length() >= 16, "缺少初始化密码");
        repository.createAdmin(encoder.encode(secret.strip()));
      }
    };
  }

  private String username(JsonNode b) {
    String s = str(b, "username").toLowerCase(Locale.ROOT);
    check(s.matches("[a-z0-9_]{4,32}"), "用户名需为 4–32 位字母、数字或下划线");
    return s;
  }

  private String password(JsonNode b) {
    String p = b.path("password").asText("");
    check(
        !p.isBlank()
            && p.codePointCount(0, p.length()) >= 12
            && p.getBytes(StandardCharsets.UTF_8).length <= 72,
        "密码至少 12 个字符，最长 72 字节");
    check(p.equals(b.path("confirm").asText()), "两次密码不一致");
    return p;
  }

  private void limit(String op, String name) {
    long now = System.currentTimeMillis();
    for (String key : List.of("user:" + name, "ip:" + request().getRemoteAddr())) {
      String bucket = sha(op + key);
      repository.recordAttempt(bucket, now + 600000, now);
      long hits = repository.attempts(bucket);
      if (hits > (key.startsWith("ip") ? 80 : 8)) {
        throw new Problem(429, "操作频繁，请十分钟后重试");
      }
    }
  }

  private Map<String, String> issue(long id) {
    String code = random();
    repository.replaceRecovery(id, sha(code));
    return Map.of("recovery", code);
  }

  public Object register(JsonNode b) {
    String name = username(b), role = str(b, "role");
    allow(Set.of("CANDIDATE", "EMPLOYER").contains(role));
    limit("register", name);
    String hash = encoder.encode(password(b));
    return tx.execute(t -> issue(repository.register(name, hash, role)));
  }

  public Map<String, Object> authenticate(JsonNode b) {
    String name = username(b);
    limit("login", name);
    var u = repository.byUsername(name);
    String p = b.path("password").asText("");
    if (p.getBytes(StandardCharsets.UTF_8).length > 72
        || !encoder.matches(p, u == null ? dummy : val(u, "password_hash"))
        || u == null
        || !Boolean.TRUE.equals(u.get("enabled"))) throw new Problem(401, "用户名或密码错误，或账号不可用");
    repository.clearAttempts(sha("loginuser:" + name));
    u.remove("password_hash");
    return u;
  }

  @Scheduled(fixedDelay = 600000)
  void expireAttempts() {
    repository.expireAttempts(System.currentTimeMillis());
  }

  @Transactional
  public void logout(boolean allSessions) {
    audit.record(allSessions ? "退出全部设备" : "退出", uid());
    if (allSessions) sessions.revoke(uid());
  }

  public Object reset(JsonNode b) {
    String name = username(b);
    limit("reset", name);
    String p = password(b);
    return tx.execute(
        t -> {
          var u = repository.lockByRecovery(name, sha(str(b, "recovery")));
          check(u != null, "用户名或恢复码无效");
          long userId = num(u, "id");
          audit.recovered(userId);
          return change(userId, p);
        });
  }

  private Object change(long id, String p) {
    repository.changePassword(encoder.encode(p), id);
    sessions.revoke(id);
    return issue(id);
  }

  public Object changePassword(JsonNode b, boolean rotate) {
    long id = uid();
    limit("change", "" + id);
    return tx.execute(
        t -> {
          var u = repository.lockCredentials(id);
          String current = b.path("current").asText("");
          check(
              current.getBytes(StandardCharsets.UTF_8).length <= 72
                  && encoder.matches(current, val(u, "password_hash")),
              "原密码错误");
          audit.record(rotate ? "换发恢复码" : "修改密码", id);
          if (rotate) return issue(id);
          String next = password(b);
          check(!current.equals(next), "新密码不能与原密码相同");
          return change(id, next);
        });
  }
}
