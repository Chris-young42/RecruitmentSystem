package cn.resumei.repository;

import static cn.resumei.Core.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class ApplicationRepository {
  private final JdbcStore store;

  public ApplicationRepository(JdbcStore store) {
    this.store = store;
  }

  static String scope(boolean own) {
    return own
        ? "a.candidate_id=?"
        : "co.status='APPROVED' and exists(select 1 from job_member jm where jm.job_id=a.job_id and"
            + " jm.user_id=?)";
  }

  static String todo(boolean own) {
    return """
from application a join job j on j.id=a.job_id join company co on co.id=j.company_id
where a.status in ('APPLIED','SCREENED','SCHEDULED','PASSED')
  and exists(select 1 from verification_event e where e.application_id=a.id and e.action=?
    and not exists(select 1 from verification_event n where n.application_id=a.id and n.item_code=e.item_code and n.id>e.id))
  and
"""
        + scope(own);
  }

  // Keep the original report for audit, but never rank a legacy zero as an assessed score.
  static final String MATCH_STATUS =
      "case when m.status='SCORED' and m.score=0 then 'LEGACY' else m.status end";

  public Map<String, Object> lockJob(long job) {
    return store.one("select status,current_version from job where id=? for update", job);
  }

  public long confirmedVersionCount(long version, long owner) {
    return store.count(
        "select count(*) from resume_version v join resume r on v.resume_id=r.id where"
            + " v.id=? and v.confirmed=1 and r.owner=?",
        version,
        owner);
  }

  public long createApplication(long job, long version, long candidate, long resume) {
    return store.insert(
        "insert into application(job_id,job_version,candidate_id,resume_version,status)"
            + " values(?,?,?,?,'APPLIED')",
        job,
        version,
        candidate,
        resume);
  }

  public int recordSubmission(long application, long actor) {
    return store.db.update(
        "insert into application_event(application_id,seq_no,actor,to_status,note)"
            + " values(?,0,?,'APPLIED','')",
        application,
        actor);
  }

  public long createReport(
      Long application, long candidate, long jobVersion, long resumeVersion, String model) {
    return store.insert(
        "insert into"
            + " match_report(application_id,candidate_id,job_version,resume_version,status,model)"
            + " values(?,?,?,?,'WAITING',?)",
        application,
        candidate,
        jobVersion,
        resumeVersion,
        model);
  }

  public int linkInitialReport(long report, long application) {
    return store.db.update(
        "update application set report_id=? where id=? and report_id is null", report, application);
  }

  public Map<String, Object> application(long id) {
    return store.one("select * from application where id=?", id);
  }

  public long membershipCount(long user, long job) {
    return store.count(
        "select count(*) from job_member jm join job j on jm.job_id=j.id join company co"
            + " on j.company_id=co.id where jm.user_id=? and jm.job_id=? and"
            + " co.status='APPROVED'",
        user,
        job);
  }

  public Map<String, Object> lockApplication(long id) {
    return store.one("select id from application where id=? for update", id);
  }

  public Map<String, Object> latestReport(long application) {
    return store.one(
        "select status from match_report where application_id=? order by id desc limit 1",
        application);
  }

  public Map<String, Object> currentReport(long report, long application) {
    return store.one(
        "select resume_version,status from match_report where id=? and application_id=?",
        report,
        application);
  }

  public long verificationCount(long application) {
    return store.count(
        "select count(*) from verification_event where application_id=?", application);
  }

  public int replaceReport(long report, long application) {
    return store.db.update("update application set report_id=? where id=?", report, application);
  }

  public List<Map<String, Object>> events(long application, boolean employer) {
    return store.db.queryForList(
        "select to_status,occurred_at,"
            + (employer
                ? "note,actor"
                : "case when to_status='REJECTED' then note else '' end note")
            + " from application_event where application_id=? order by seq_no",
        application);
  }

  public long schedule(long application, String scheduled, String mode) {
    return store.insert(
        "insert into interview(application_id,scheduled,mode) values(?,?,?)",
        application,
        scheduled,
        mode);
  }

  public int interviewResult(String note, long application) {
    return store.db.update(
        "update interview set result=? where application_id=?", note, application);
  }

  public int transition(String status, long application, String previous, int revision) {
    return store.db.update(
        "update application set status=?,revision=revision+1 where id=? and status=? and"
            + " revision=?",
        status,
        application,
        previous,
        revision);
  }

  public int appendEvent(
      long application, int sequence, long actor, String previous, String next, String note) {
    return store.db.update(
        "insert into application_event(application_id,seq_no,actor,from_status,to_status,note)"
            + " values(?,?,?,?,?,?)",
        application,
        sequence,
        actor,
        previous,
        next,
        note);
  }

  public Object list(
      boolean own,
      long userId,
      Integer page,
      int size,
      String state,
      long jobVersion,
      long focus,
      String stage) {
    String fields =
        """
select a.id,a.status,a.revision,a.created_at,a.job_id,a.report_id,a.job_version,a.resume_version,v.title,v.version_no,co.name company,nullif(m.score,0) score,%s matchStatus,m.model,i.scheduled,i.mode,m.resume_version<>a.resume_version supplemented,
(select max(id) from verification_event where application_id=a.id) verificationSeq,
(select count(*) from verification_event e where e.application_id=a.id and e.action='REQUEST'
 and not exists (select 1 from verification_event n where n.application_id=a.id and n.item_code=e.item_code and n.id>e.id)) requestCount,
(select count(*) from verification_event e where e.application_id=a.id and e.action='REPLY'
 and not exists (select 1 from verification_event n where n.application_id=a.id and n.item_code=e.item_code and n.id>e.id)) replyCount
"""
            .formatted(MATCH_STATUS);
    // A personal resume title may contain a name or other identifying details.
    // Only the candidate's own list joins this information.
    if (own) fields += ",a.candidate_id, r.title matchingResume, rv.version_no matchingVersion ";
    String resumeJoin =
        own
            ? """
            left join resume_version rv on rv.id=coalesce(m.resume_version,a.resume_version)
            left join resume r on r.id=rv.resume_id and r.owner=a.candidate_id
            """
            : "";
    String from =
        """
        from application a join job_version v on a.job_version=v.id join job j on j.id=a.job_id
        join company co on co.id=j.company_id left join match_report m on a.report_id=m.id
        left join interview i on i.application_id=a.id
        """
            + resumeJoin
            + " where "
            + scope(own);
    String order =
        own
            ? "a.id desc"
            : "a.job_version desc,(m.status='SCORED' and m.score>0) desc,m.model,"
                + MATCH_STATUS
                + ",nullif(m.score,0) desc,a.created_at,a.id";
    if (page == null) return store.db.queryForList(fields + from + " order by " + order, userId);
    Pages.clamp(page, size, 0);
    List<Map<String, Object>> jobs = List.of();
    var args = new ArrayList<Object>();
    args.add(userId);
    if (!own) {
      jobs =
          store.db.queryForList(
              "select distinct a.job_version,v.title,v.version_no "
                  + from
                  + " order by a.job_version desc",
              userId);
      if (focus > 0) {
        var target = store.find("select a.job_version " + from + " and a.id=?", userId, focus);
        if (target != null) jobVersion = num(target, "job_version");
      }
      if (jobVersion == 0 && !jobs.isEmpty()) jobVersion = num(jobs.getFirst(), "job_version");
      from += " and a.job_version=?";
      args.add(jobVersion);
    }
    // Counts for the entire selected version, before filtering or pagination.
    Map<String, Long> progress = new java.util.LinkedHashMap<>();
    if (!own) {
      for (var row :
          store.db.queryForList(
              "select a.status,count(*) amount " + from + " group by a.status", args.toArray())) {
        progress.put(val(row, "status"), num(row, "amount"));
      }
      if (focus == 0 && !stage.isBlank()) {
        if ("CLOSED".equals(stage)) from += " and a.status in ('REJECTED','WITHDRAWN')";
        else {
          from += " and a.status=?";
          args.add(stage);
        }
      }
    }
    // Deep links and pending reviews can target an application outside the current page.
    if (focus > 0) {
      state = "";
      args.add(focus);
      var position =
          store.find(
              "select rn from (select a.id,row_number() over(order by "
                  + order
                  + ") rn "
                  + from
                  + ") ranked where id=?",
              args.toArray());
      args.removeLast();
      if (position != null) page = Math.toIntExact((num(position, "rn") - 1) / size + 1);
    }
    var result =
        Pages.read(
            store,
            page,
            size,
            fields,
            from,
            order,
            own ? "a.status" : MATCH_STATUS,
            state.strip(),
            args.toArray());
    var tasks =
        store.db.queryForList(
            "select a.id,count(*) over() amount " + todo(own) + " order by a.id desc limit 2",
            own ? "REQUEST" : "REPLY",
            userId);
    result.extra().put("jobs", jobs);
    if (!own) result.extra().put("progress", progress);
    result.extra().put("jobVersion", own ? 0 : jobVersion);
    result.extra().put("todoCount", tasks.isEmpty() ? 0 : num(tasks.getFirst(), "amount"));
    result.extra().put("priorities", tasks.stream().map(t -> num(t, "id")).toList());
    return result;
  }

  public long pendingVerifications(boolean own, long userId) {
    return store.count("select count(*) " + todo(own), own ? "REQUEST" : "REPLY", userId);
  }
}
