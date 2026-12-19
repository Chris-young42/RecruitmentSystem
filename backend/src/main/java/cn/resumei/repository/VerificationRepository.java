package cn.resumei.repository;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class VerificationRepository {
  private final JdbcStore store;

  public VerificationRepository(JdbcStore store) {
    this.store = store;
  }

  public List<Map<String, Object>> history(long application) {
    return store.db.queryForList(
        """
        select id, report_id, item_code, requirement, actor, action, note, file_type, created_at
        from verification_event where application_id=? order by id
        """,
        application);
  }

  public Map<String, Object> report(long report, long application) {
    return store.one(
        "select details,status from match_report where id=? and application_id=?",
        report,
        application);
  }

  public Map<String, Object> latest(long application, String item) {
    return store.find(
        "select id,action,requirement from verification_event where application_id=? and"
            + " item_code=? order by id desc limit 1",
        application,
        item);
  }

  public long append(
      long application,
      long report,
      String item,
      String requirement,
      long actor,
      String action,
      String note,
      String format,
      byte[] attachment) {
    return store.insert(
        """
insert into verification_event(application_id,report_id,item_code,requirement,actor,action,note,file_type,attachment)
values(?,?,?,?,?,?,?,?,?)
""",
        application,
        report,
        item,
        requirement,
        actor,
        action,
        note,
        format,
        attachment);
  }

  public int replaceReport(long report, long application) {
    return store.db.update("update application set report_id=? where id=?", report, application);
  }

  public Map<String, Object> attachment(long application, long event) {
    return store.one(
        "select file_type,attachment from verification_event where application_id=? and id=?"
            + " and action='REPLY' and attachment is not null",
        application,
        event);
  }
}
