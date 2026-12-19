package cn.resumei.repository;

import static cn.resumei.Core.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public record Pages(
    List<Map<String, Object>> items,
    long total,
    long page,
    int size,
    Map<String, Long> counts,
    Map<String, Object> extra) {
  // Preserve the array response for older clients that omit page.
  public Object response() {
    return page == 0 ? items : this;
  }

  public static long clamp(long page, int size, long total) {
    check(page > 0 && size > 0 && size <= 100, "页码需大于 0，每页可选 1 至 100 条");
    return Math.min(page, Math.max(1, (total + size - 1) / size));
  }

  // All SQL fragments are server constants. User input is bound as parameters only.
  static Pages read(
      JdbcStore c,
      Integer page,
      int size,
      String select,
      String from,
      String order,
      String stage,
      String filter,
      Object... args) {
    var counts = new HashMap<String, Long>();
    var extra = new HashMap<String, Object>();
    var params = new ArrayList<>(Arrays.asList(args));
    long total = 0;
    if (page != null && stage != null) {
      for (var row :
          c.db.queryForList(
              "select " + stage + " as bucket, count(*) as amount " + from + " group by bucket",
              args)) counts.put(val(row, "bucket"), num(row, "amount"));
      counts.put("", counts.values().stream().mapToLong(Long::longValue).sum());
      total = counts.getOrDefault(filter, 0L);
    }
    if (stage != null && !filter.isBlank()) {
      from += " and (" + stage + ")=?";
      params.add(filter);
    }
    String sql = select + " " + from + " order by " + order;
    if (page == null)
      return new Pages(c.db.queryForList(sql, params.toArray()), 0, 0, size, counts, extra);
    if (stage == null) total = c.count("select count(*) " + from, args);
    long current = clamp(page, size, total);
    params.add(size);
    params.add((current - 1) * size);
    return new Pages(
        c.db.queryForList(sql + " limit ? offset ?", params.toArray()),
        total,
        current,
        size,
        counts,
        extra);
  }

  static Object logs(
      JdbcStore c, Integer page, int size, String query, String table, String columns) {
    if (page == null)
      return c.db.queryForList("select * from " + table + " order by id desc limit 200");
    check(query.length() <= 150, "检索内容过长");
    String from = "from " + table;
    Object[] args = {};
    if (!query.isBlank()) {
      from += " where locate(lower(?),lower(concat_ws(' ',id,created_at," + columns + ")))>0";
      args = new Object[] {query.strip()};
    }
    return read(c, page, size, "select *", from, "id desc", null, "", args);
  }
}
