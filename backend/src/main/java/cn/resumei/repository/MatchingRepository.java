package cn.resumei.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class MatchingRepository {
  private final JdbcStore store;

  public MatchingRepository(JdbcStore store) {
    this.store = store;
  }

  public Map<String, Object> input(long report) {
    return store.one(
        "select"
            + " m.*,v.profile,v.original,v.title,v.category,v.city,v.low,v.high,v.weights,r.fields"
            + " from match_report m join job_version v on v.id=m.job_version join"
            + " resume_version r on r.id=m.resume_version where m.id=?",
        report);
  }

  public List<Map<String, Object>> decisions(long application) {
    return store.db.queryForList(
        "select id,item_code,requirement,action from verification_event where"
            + " application_id=? order by id",
        application);
  }

  public int saveReport(String status, BigDecimal score, String details, long report) {
    return store.db.update(
        "update match_report set status=?,score=?,details=? where id=? and status='WAITING'",
        status,
        score,
        details,
        report);
  }

  public int publishReport(long report) {
    return store.db.update(
        "update application a join match_report m on a.id=m.application_id set a.report_id=m.id"
            + " where m.id=? and (a.report_id is null or a.report_id<m.id) and (m.status<>'ERROR'"
            + " or a.report_id is null)",
        report);
  }
}
