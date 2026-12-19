package cn.resumei.repository;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRepository {
  private final JdbcStore store;

  public ReviewRepository(JdbcStore store) {
    this.store = store;
  }

  public List<Map<String, Object>> pendingCompanies() {
    return store.db.queryForList("select * from company where status='PENDING'");
  }

  public List<Map<String, Object>> pendingJobs() {
    return store.db.queryForList(
        "select v.*,co.name company from job_version v join job j on v.job_id=j.id join"
            + " company co on co.id=j.company_id where v.state='PENDING'");
  }

  public int reviewCompany(String status, String note, long company) {
    return store.db.update(
        "update company set status=?,note=? where id=? and status='PENDING'",
        status,
        note,
        company);
  }

  public int expireOwnerSession(long company) {
    return store.db.update(
        "update user_account set auth_version=auth_version+1 where id=(select owner from company"
            + " where id=?)",
        company);
  }

  public Map<String, Object> lockForReview(long version) {
    return store.one("select id,current_version from job where draft=? for update", version);
  }

  public int reviewVersion(String status, long version) {
    return store.db.update(
        "update job_version set state=? where id=? and state='PENDING'", status, version);
  }

  public int publishDraft(String note, long job) {
    return store.db.update(
        "update job set current_version=draft,draft=null,status='OPEN',note=? where id=?",
        note,
        job);
  }

  public int reviewNote(String note, long job) {
    return store.db.update("update job set note=? where id=?", note, job);
  }

  public int insertReview(long actor, String kind, long target, String decision, String note) {
    String fields =
        "insert into review_record(actor,kind,target,decision,note,company_name,job_title) ";
    if ("company".equals(kind))
      return store.db.update(
          fields + "select ?, 'company', c.id, ?, ?, c.name, null from company c where c.id=?",
          actor,
          decision,
          note,
          target);
    return store.db.update(
        fields
            + """
            select ?, 'job', v.id, ?, ?, c.name, v.title
              from job_version v join job j on v.job_id=j.id join company c on j.company_id=c.id
             where v.id=?
            """,
        actor,
        decision,
        note,
        target);
  }

  public Pages pending(int page, int size, String kind) {
    return Pages.read(
        store,
        page,
        size,
        "select *",
        """
from (
  select 'company' kind,id,name,description,null title,null company,null original,null city,null low,null high,null category,null profile,null weights
    from company where status='PENDING'
  union all
  select 'job',v.id,null,null,v.title,co.name,v.original,v.city,v.low,v.high,v.category,cast(v.profile as char),cast(v.weights as char)
    from job_version v join job j on v.job_id=j.id join company co on co.id=j.company_id where v.state='PENDING'
) queue where 1=1
""",
        "kind,id",
        "kind",
        kind);
  }

  private static final String HISTORY_FIELDS =
      "select r.id,r.kind,r.target,r.decision,r.note,r.created_at,r.actor,"
          + " coalesce(r.company_name,c.name,employer.name) company,coalesce(r.job_title,v.title)"
          + " title,v.version_no,r.company_name is null legacy ";
  private static final String HISTORY_FROM =
      """
      from review_record r
      left join company c on r.kind='company' and c.id=r.target
      left join job_version v on r.kind='job' and v.id=r.target
      left join job j on v.job_id=j.id
      left join company employer on employer.id=j.company_id
      where 1=1
      """;

  public List<Map<String, Object>> recent() {
    return store.db.queryForList(HISTORY_FIELDS + HISTORY_FROM + " order by r.id desc limit 3");
  }

  public Pages history(int page, int size, String kind) {
    return Pages.read(store, page, size, HISTORY_FIELDS, HISTORY_FROM, "r.id desc", "r.kind", kind);
  }

  public Object audits(Integer page, int size, String q) {
    return Pages.logs(store, page, size, q, "audit_log", "actor,action,target,trace");
  }

  public Object calls(Integer page, int size, String q) {
    return Pages.logs(
        store,
        page,
        size,
        q,
        "model_call_log",
        "provider,model,purpose,trace,elapsed_ms,status,tokens,digest");
  }
}
