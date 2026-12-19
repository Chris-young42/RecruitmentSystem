package cn.resumei.service;

import static cn.resumei.Core.*;

import cn.resumei.repository.Pages;
import cn.resumei.repository.RuleRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RuleService {
  private final RuleRepository repository;
  private final AuditService audit;

  public RuleService(RuleRepository repository, AuditService audit) {
    this.repository = repository;
    this.audit = audit;
  }

  static void checkWeights(JsonNode w) {
    check(w != null && w.isArray() && w.size() == 4, "请配置四个维度");
    int total = 0;
    for (var n : w) {
      check(n.isInt() && n.asInt() >= 0 && n.asInt() <= 100, "权重应为 0 至 100 的整数");
      total += n.asInt();
    }
    check(total == 100, "四项权重合计需为 100%");
  }

  public JsonNode defaults() {
    return json(repository.defaultWeights());
  }

  @Transactional(readOnly = true)
  public Pages history(int page, int size) {
    var versions = repository.history(page, size);
    for (var row : versions.items()) row.put("weights", json(val(row, "weights")));
    var latest = repository.current();
    latest.put("weights", json(val(latest, "weights")));
    versions.extra().put("current", latest);
    return versions;
  }

  @Transactional
  public long publish(JsonNode weights, Long baseVersion) {
    checkWeights(weights);
    var current = repository.lockCurrent();
    long id = num(current, "id");
    if (weights.equals(json(val(current, "weights")))) return id;
    conflict(baseVersion == null || baseVersion == id);
    long next = repository.insertRule(weights.toString());
    audit.record("调整默认权重", next);
    return next;
  }
}
