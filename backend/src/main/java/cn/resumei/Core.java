package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Statement;
import java.time.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.*;

@Component
class Core {
  static final ObjectMapper om = new ObjectMapper();
  static final SecureRandom rng = new SecureRandom();
  final JdbcTemplate db;
  final SecretKeySpec key;

  Core(JdbcTemplate db, @Value("${data_key}") String secret) {
    this.db = db;
    key = new SecretKeySpec(HexFormat.of().parseHex(secret.trim()), "AES");
  }

  static class Problem extends RuntimeException {
    final int code;

    Problem(int code, String message) {
      super(message);
      this.code = code;
    }
  }

  static void check(boolean ok, String msg) {
    if (!ok) throw new Problem(400, msg);
  }

  static void allow(boolean ok) {
    if (!ok) throw new Problem(403, "无权执行此操作");
  }

  static void conflict(boolean ok) {
    if (!ok) throw new Problem(409, "记录已更新或状态不允许，请刷新后重试");
  }

  static String str(JsonNode n, String k) {
    return n.path(k).asText("").strip();
  }

  static String req(JsonNode n, String k, int limit) {
    String v = str(n, k);
    check(!v.isBlank() && v.length() <= limit, "请检查必填字段 " + k + " 和长度限制");
    return v;
  }

  static long num(Map<String, Object> m, String k) {
    return m.get(k) instanceof Number n ? n.longValue() : 0;
  }

  static String val(Map<String, Object> m, String k) {
    return Objects.toString(m.get(k), "");
  }

  static ObjectNode obj() {
    return om.createObjectNode();
  }

  static ArrayNode arr() {
    return om.createArrayNode();
  }

  static JsonNode json(String text) {
    try {
      return om.readTree(text);
    } catch (Exception e) {
      throw new Problem(400, "数据格式不正确");
    }
  }

  static String sha(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String random() {
    return HexFormat.of().formatHex(rng.generateSeed(24));
  }

  byte[] crypt(byte[] input, int mode) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      byte[] iv = mode == Cipher.ENCRYPT_MODE ? rng.generateSeed(12) : Arrays.copyOf(input, 12);
      cipher.init(mode, key, new GCMParameterSpec(128, iv));
      if (mode == Cipher.DECRYPT_MODE) return cipher.doFinal(input, 12, input.length - 12);
      return java.nio.ByteBuffer.allocate(input.length + 28)
          .put(iv)
          .put(cipher.doFinal(input))
          .array();
    } catch (Exception e) {
      throw new IllegalStateException("无法处理加密数据");
    }
  }

  String seal(String s) {
    return Base64.getEncoder().encodeToString(crypt(s.getBytes(StandardCharsets.UTF_8), 1));
  }

  String open(Object encrypted) {
    return new String(
        crypt(Base64.getDecoder().decode(encrypted.toString()), 2), StandardCharsets.UTF_8);
  }

  static String mask(String s) {
    return s.replaceAll("(?m)^[\\p{IsHan}]{2,4}(?=\\s+(?:1[3-9]\\d{9}|\\S+@))", "[已隐藏]")
        .replaceAll(
            "(?i)[\\w.+-]+@[\\w.-]+|(?<!\\d)(?:\\+?86[- ]?)?1[3-9](?:[-"
                + " ]?\\d){9}(?!\\d)|\\d{17}[0-9Xx]|(?:姓名|电话|微信|身份证|住址|邮箱)\\s*[:：]?\\s*[^\\n"
                + "，,；;]+",
            "[已隐藏]");
  }

  long insert(String sql, Object... args) {
    var keys = new GeneratedKeyHolder();
    db.update(
        c -> {
          var ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
          for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
          return ps;
        },
        keys);
    return keys.getKey().longValue();
  }

  Map<String, Object> find(String sql, Object... args) {
    var rows = db.queryForList(sql, args);
    return rows.isEmpty() ? null : rows.getFirst();
  }

  Map<String, Object> one(String sql, Object... args) {
    var row = find(sql, args);
    if (row == null) throw new Problem(404, "记录不存在");
    return row;
  }

  long count(String sql, Object... args) {
    return db.queryForObject(sql, Long.class, args);
  }

  static HttpServletRequest request() {
    return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
        .getRequest();
  }

  static String trace() {
    return Objects.toString(request().getAttribute("trace"), "");
  }

  static long uid() {
    return Long.parseLong(
        org.springframework.security.core.context.SecurityContextHolder.getContext()
            .getAuthentication()
            .getName());
  }

  static boolean is(String role) {
    var auth =
        org.springframework.security.core.context.SecurityContextHolder.getContext()
            .getAuthentication();
    return auth != null
        && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
  }

  static void role(String role) {
    allow(is(role));
  }

  void audit(String action, Object target) {
    db.update(
        "insert into audit_log(actor,action,target,trace) values(?,?,?,?)",
        uid(),
        action,
        target.toString(),
        trace());
  }
}

@RestControllerAdvice
class Errors {
  final Core core;

  Errors(Core core) {
    this.core = core;
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> handle(Exception e, HttpServletRequest request) {
    Problem p =
        switch (e) {
          case Problem problem -> problem;
          case org.springframework.dao.DuplicateKeyException d -> new Problem(409, "记录已存在，请勿重复提交");
          case org.springframework.web.multipart.MaxUploadSizeExceededException u ->
              new Problem(413, "文件不得超过 8 MB");
          case org.springframework.web.ErrorResponse r ->
              new Problem(r.getStatusCode().value(), "请求格式或地址不正确");
          case IllegalArgumentException a -> new Problem(400, "参数格式有误");
          default -> new Problem(500, "服务暂时不可用");
        };
    if (p.code == 500)
      org.slf4j.LoggerFactory.getLogger(Errors.class)
          .error(
              "Request {} failed: {} at {}",
              request.getAttribute("trace"),
              e.getClass().getSimpleName(),
              Arrays.stream(e.getStackTrace())
                  .filter(x -> x.getClassName().startsWith("cn.resumei"))
                  .findFirst()
                  .orElse(null));
    if (p.code == 403 && request.getUserPrincipal() != null)
      core.audit(
          "拒绝越权访问",
          request.getRequestURI().substring(0, Math.min(120, request.getRequestURI().length())));
    return ResponseEntity.status(p.code)
        .body(
            Map.of(
                "message",
                p.getMessage(),
                "trace",
                Objects.toString(request.getAttribute("trace"), "")));
  }
}
