package cn.resumei;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

public final class Core {
  public static final ObjectMapper om = new ObjectMapper();
  private static final SecureRandom rng = new SecureRandom();

  private Core() {}

  public static class Problem extends RuntimeException {
    public final int code;

    public Problem(int code, String message) {
      super(message);
      this.code = code;
    }
  }

  public static void check(boolean ok, String msg) {
    if (!ok) throw new Problem(400, msg);
  }

  public static void allow(boolean ok) {
    if (!ok) throw new Problem(403, "无权执行此操作");
  }

  public static void conflict(boolean ok) {
    if (!ok) throw new Problem(409, "记录已更新或状态不允许，请刷新后重试");
  }

  public static String str(JsonNode n, String k) {
    return n.path(k).asText("").strip();
  }

  public static String req(JsonNode n, String k, int limit) {
    String v = str(n, k);
    check(!v.isBlank() && v.length() <= limit, "请检查必填字段 " + k + " 和长度限制");
    return v;
  }

  public static long num(Map<String, Object> m, String k) {
    return m.get(k) instanceof Number n ? n.longValue() : 0;
  }

  public static String val(Map<String, Object> m, String k) {
    return Objects.toString(m.get(k), "");
  }

  public static ObjectNode obj() {
    return om.createObjectNode();
  }

  public static ArrayNode arr() {
    return om.createArrayNode();
  }

  public static JsonNode json(String text) {
    try {
      return om.readTree(text);
    } catch (Exception e) {
      throw new Problem(400, "数据格式不正确");
    }
  }

  public static String sha(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public static String random() {
    return HexFormat.of().formatHex(rng.generateSeed(24));
  }

  public static String mask(String s) {
    return s.replaceAll("(?m)^[\\p{IsHan}]{2,4}(?=\\s+(?:1[3-9]\\d{9}|\\S+@))", "[已隐藏]")
        .replaceAll(
            "(?i)[\\w.+-]+@[\\w.-]+|(?<!\\d)(?:\\+?86[- ]?)?1[3-9](?:[-"
                + " ]?\\d){9}(?!\\d)|\\d{17}[0-9Xx]|(?:姓名|电话|微信|身份证|住址|邮箱)\\s*[:：]?\\s*[^\\n"
                + "，,；;]+",
            "[已隐藏]");
  }
}
