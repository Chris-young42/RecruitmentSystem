package cn.resumei.repository;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class ReportRepository {
  private final JdbcStore store;

  public ReportRepository(JdbcStore store) {
    this.store = store;
  }

  public Map<String, Object> jobProfile(long version) {
    return store.one("select profile from job_version where id=?", version);
  }

  public Map<String, Object> report(long id) {
    return store.one(
        """
        select m.*, v.version_no as resumeVersionNo, j.version_no as jobVersionNo,
          case when r.file_key like '%.pdf' then '页' else '段' end as sourceUnit
        from match_report m join resume_version v on v.id=m.resume_version
        join resume r on r.id=v.resume_id join job_version j on j.id=m.job_version
        where m.id=?
        """,
        id);
  }

  public Map<String, Object> jobDescription(long version) {
    return store.one("select title,profile from job_version where id=?", version);
  }

  public List<String> evidenceKinds(long version) {
    return store.db.queryForList(
        "select distinct field_name from evidence where version_id=?", String.class, version);
  }

  public Map<String, Object> applicationStatus(long application) {
    return store.one(
        "select report_id,status,resume_version from application where id=?", application);
  }

  public List<Map<String, Object>> previousReports(long application, long before) {
    return store.db.queryForList(
        "select id,"
            + ApplicationRepository.MATCH_STATUS
            + " status,nullif(score,0) score,created_at from match_report m where"
            + " application_id=? and id<? order by id desc",
        application,
        before);
  }

  public List<Map<String, Object>> questions(long report) {
    return store.db.queryForList(
        "select * from interview_question where report=? order by id", report);
  }

  public Map<String, Object> latestAssessment(long report, long owner) {
    return store.find(
        "select id,status,result,updated_at from ai_task where kind='ASSESSMENT' and target=?"
            + " and owner=? order by id desc limit 1",
        report,
        owner);
  }

  public List<Map<String, Object>> evidenceList(long version) {
    return store.db.queryForList(
        "select id,field_name,quote,source,block_no,start_pos,end_pos from evidence where"
            + " version_id=? order by id",
        version);
  }

  public Map<String, Object> evidence(long id, long version) {
    return store.one("select * from evidence where id=? and version_id=?", id, version);
  }

  public long createFeedback(long report, long actor, String reason) {
    return store.insert(
        "insert into feedback(report,actor,reason) values(?,?,?)", report, actor, reason);
  }

  public int resolveFeedback(String outcome, long id) {
    return store.db.update("update feedback set outcome=? where id=?", outcome, id);
  }

  public long currentReportCount(Long application, long report) {
    return store.count(
        "select count(*) from application where id=? and report_id=?", application, report);
  }

  public Map<String, Object> questionReport(long question) {
    return store.one("select report from interview_question where id=?", question);
  }

  public int editQuestion(String text, String status, long question) {
    return store.db.update(
        "update interview_question set edited=?,status=? where id=?", text, status, question);
  }

  public Object feedbacks(Integer page, int size, String q) {
    return Pages.logs(store, page, size, q, "feedback", "report,actor,reason,outcome");
  }
}
