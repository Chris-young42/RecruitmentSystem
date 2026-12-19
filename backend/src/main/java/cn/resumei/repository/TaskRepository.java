package cn.resumei.repository;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class TaskRepository {
  private final JdbcStore store;

  public TaskRepository(JdbcStore store) {
    this.store = store;
  }

  public List<Map<String, Object>> modelRevisions() {
    return store.db.queryForList(
        "select provider,updated_at,suffix from model_config order by provider");
  }

  public Map<String, Object> byKey(String key) {
    return store.find("select id,status from ai_task where dedupe=?", key);
  }

  public int enqueue(long owner, String kind, long target, String key) {
    return store.db.update(
        "insert ignore into ai_task(owner,kind,target,dedupe,status) values(?,?,?,?,'WAITING')",
        owner,
        kind,
        target,
        key);
  }

  public int retry(String key) {
    return store.db.update(
        "update ai_task set status='WAITING',attempts=0,error=null where dedupe=? and"
            + " status='FAILED'",
        key);
  }

  public long taskId(String key) {
    return store.count("select id from ai_task where dedupe=?", key);
  }

  public Map<String, Object> ownedTask(long id, long owner) {
    return store.one(
        "select id,kind,target,status,error,result from ai_task where id=? and owner=? and"
            + " (kind<>'ASSESSMENT' or exists (select 1 from match_report m join application a"
            + " on a.id=m.application_id join job_member jm on jm.job_id=a.job_id join job j on"
            + " j.id=a.job_id join company co on co.id=j.company_id where m.id=ai_task.target"
            + " and jm.user_id=ai_task.owner and co.status='APPROVED'))",
        id,
        owner);
  }

  // Attempts are reset by a manual retry. Ownership is never reset, so that a late response from
  // an older generation cannot complete an identically numbered attempt.
  public record Pending(long id, String kind, long target, int attempts, long claimVersion) {}

  private static final String AVAILABLE =
      """
      ((status='WAITING' and (attempts=0 or timestampadd(second,2*attempts,updated_at)<=now()))
        or (status='RUNNING' and updated_at<now()-interval 8 minute))
      """;

  public List<Pending> pending(int limit) {
    return store.db.query(
        "select id,kind,target,attempts,claim_version from ai_task where "
            + AVAILABLE
            + " order by id limit ?",
        (rs, row) ->
            new Pending(
                rs.getLong("id"),
                rs.getString("kind"),
                rs.getLong("target"),
                rs.getInt("attempts"),
                rs.getLong("claim_version")),
        limit);
  }

  public boolean claim(Pending task) {
    return store.db.update(
            "update ai_task set"
                + " status='RUNNING',attempts=attempts+1,claim_version=claim_version+1,updated_at=now()"
                + " where id=? and claim_version=? and "
                + AVAILABLE,
            task.id(),
            task.claimVersion())
        == 1;
  }

  public int complete(String result, long id, long claimVersion) {
    return store.db.update(
        "update ai_task set"
            + " status='DONE',result=?,error=null,updated_at=now() where id=?"
            + " and claim_version=? and status='RUNNING'",
        result,
        id,
        claimVersion);
  }

  public long insertQuestion(long report, String draft) {
    return store.insert(
        "insert into interview_question(report,draft,status) values(?,?,'DRAFT')", report, draft);
  }

  public int fail(String status, String error, long id, long claimVersion) {
    return store.db.update(
        "update ai_task set status=?,error=?,updated_at=now() where id=? and claim_version=? and"
            + " status='RUNNING'",
        status,
        error,
        id,
        claimVersion);
  }

  public int markReportError(long report) {
    return store.db.update(
        "update match_report set status='ERROR' where id=? and status='WAITING'", report);
  }

  public Map<String, Object> jobProfile(long version) {
    return store.one("select profile from job_version where id=?", version);
  }

  public Map<String, Object> confirmedFields(long version) {
    return store.one("select fields from resume_version where id=? and confirmed=true", version);
  }

  public Map<String, Object> jobSource(long version) {
    return store.one("select original from job_version where id=?", version);
  }

  public Map<String, Object> resumeSource(long version) {
    return store.one(
        "select original from resume r join resume_version v on r.id=v.resume_id" + " where v.id=?",
        version);
  }

  public Map<String, Object> assessmentInput(long report) {
    return store.one(
        "select v.title,v.category,v.original,v.profile,r.fields from match_report m join"
            + " job_version v on m.job_version=v.id join resume_version r on"
            + " r.id=m.resume_version where m.id=?",
        report);
  }

  public Map<String, Object> questionInput(long report) {
    return store.one("select details,resume_version from match_report where id=?", report);
  }

  public List<Map<String, Object>> evidence(long version) {
    return store.db.queryForList("select id,quote from evidence where version_id=?", version);
  }

  public Map<String, Object> snapshot(long id) {
    return store.one("select metrics from metric_snapshot where id=?", id);
  }
}
