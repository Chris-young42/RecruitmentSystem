package cn.resumei.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class RuleRepository {
  private final JdbcStore store;
  private final RuleMapper rules;

  public RuleRepository(JdbcStore store, RuleMapper rules) {
    this.store = store;
    this.rules = rules;
  }

  public Pages history(int page, int size) {
    return Pages.read(
        store,
        page,
        size,
        "select id,weights,created_at",
        "from rule_version",
        "id desc",
        null,
        "");
  }

  public Map<String, Object> current() {
    return store.one("select id,weights from rule_version order by id desc limit 1");
  }

  public Map<String, Object> lockCurrent() {
    // All writers serialize on the same initial row, even as the newest id changes.
    store.one("select id from rule_version order by id limit 1 for update");
    return store.one("select id,weights from rule_version order by id desc limit 1 for update");
  }

  public String defaultWeights() {
    return rules.selectOne(
            new QueryWrapper<RuleVersion>()
                .select("id", "weights")
                .orderByDesc("id")
                .last("limit 1"))
        .weights;
  }

  public long insertRule(String weights) {
    var r = new RuleVersion();
    r.weights = weights;
    rules.insert(r);
    return r.id;
  }
}
