package cn.resumei.repository;

import static cn.resumei.Core.*;

import java.sql.Statement;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

@Component
public class JdbcStore {
  final JdbcTemplate db;

  public JdbcStore(JdbcTemplate db) {
    this.db = db;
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
}
