package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class Pipeline {
  final Core c;
  final Tasks tasks;

  final Resumes resumes;

  Pipeline(Core c, Tasks tasks, Resumes resumes) {
    this.resumes = resumes;
    this.c = c;
    this.tasks = tasks;
  }

  static final Map<String, String> STEPS =
      Map.of(
          "APPLIED", "SCREENED", "SCREENED", "SCHEDULED", "SCHEDULED", "PASSED", "PASSED", "HIRED");

  @PostMapping({"/applications", "/matches/preview"})
  @Transactional
  Object apply(@RequestBody JsonNode b, HttpServletRequest request) {
    role("CANDIDATE");
    boolean preview = request.getRequestURI().endsWith("preview");
    long job = b.path("jobId").asLong(),
        v = b.path("jobVersion").asLong(),
        r = b.path("resumeVersion").asLong();
    var data = c.one("select status,current_version from job where id=? for update", job);
    conflict("OPEN".equals(data.get("status")) && num(data, "current_version") == v);
    allow(
        c.count(
                "select count(*) from resume_version v join resume r on v.resume_id=r.id where"
                    + " v.id=? and v.confirmed=1 and r.owner=?",
                r,
                uid())
            == 1);
    Long app = null;
    if (!preview) {
      app =
          c.insert(
              "insert into application(job_id,job_version,candidate_id,resume_version,status)"
                  + " values(?,?,?,?,'APPLIED')",
              job,
              v,
              uid(),
              r);
      c.db.update(
          "insert into application_event(application_id,seq_no,actor,to_status,note)"
              + " values(?,0,?,'APPLIED','')",
          app,
          uid());
      c.audit("投递", app);
    }
    return report(app, v, r, uid());
  }

  Map<String, Object> report(Long app, long v, long r, long candidate) {
    long id =
        c.insert(
            "insert into"
                + " match_report(application_id,candidate_id,job_version,resume_version,status,model)"
                + " values(?,?,?,?,'WAITING',?)",
            app,
            candidate,
            v,
            r,
            AiScoring.VERSION);
    if (app != null)
      c.db.update("update application set report_id=? where id=? and report_id is null", id, app);
    var result = tasks.enqueue("MATCH", id, AiScoring.VERSION);
    result.put("reportId", id);
    if (app != null) result.put("applicationId", app);
    return result;
  }

  Map<String, Object> access(long app) {
    var a = c.one("select * from application where id=?", app);
    if (is("CANDIDATE")) allow(num(a, "candidate_id") == uid());
    else {
      role("EMPLOYER");
      allow(
          c.count(
                  "select count(*) from job_member jm join job j on jm.job_id=j.id join company co"
                      + " on j.company_id=co.id where jm.user_id=? and jm.job_id=? and"
                      + " co.status='APPROVED'",
                  uid(),
                  a.get("job_id"))
              == 1);
    }
    return a;
  }

  // Serialize review writes and rematches with the application status transition.
  Map<String, Object> lockActive(long id) {
    c.one("select id from application where id=? for update", id);
    var a = access(id);
    conflict(STEPS.containsKey(val(a, "status")));
    var latest =
        c.one(
            "select status from match_report where application_id=? order by id desc limit 1", id);
    conflict(!"WAITING".equals(latest.get("status")));
    var current =
        c.one(
            "select resume_version,status from match_report where id=? and application_id=?",
            a.get("report_id"),
            id);
    a.put("matchVersion", current.get("resume_version"));
    a.put("matchStatus", current.get("status"));
    return a;
  }

  boolean canSupplement(long app, String status) {
    return Set.of("SCORED", "PARTIAL", "LEGACY", "ERROR").contains(status)
        || ("VERIFY".equals(status)
            && c.count("select count(*) from verification_event where application_id=?", app) == 0);
  }

  @GetMapping("/matches/{id}/skill-suggestions")
  Object suggestions(@PathVariable long id) {
    role("CANDIDATE");
    var report = match(id);
    allow(num(report, "candidate_id") == uid());
    var cv = resumes.version(num(report, "resume_version"));
    var job = c.one("select profile from job_version where id=?", report.get("job_version"));
    return SkillMatcher.suggestions(
        json(val(job, "profile")), (JsonNode) cv.get("fields"), (JsonNode) cv.get("original"));
  }

  // Bind the new, explicitly shared version to this application only.
  @PostMapping("/applications/{id}/supplement")
  @Transactional
  Object supplement(@PathVariable long id, @RequestBody JsonNode body) {
    role("CANDIDATE");
    var a = lockActive(id);
    conflict(
        num(a, "report_id") == body.path("reportId").asLong()
            && canSupplement(id, val(a, "matchStatus")));
    long before = num(a, "matchVersion");
    long version = resumes.saveConfirmed(before, body.path("fields"), false);
    conflict(version != before);
    var result = report(id, num(a, "job_version"), version, uid());
    c.db.update("update application set report_id=? where id=?", result.get("reportId"), id);
    c.audit("补全匹配资料", id);
    return result;
  }

  @PostMapping("/applications/{id}/rematch")
  @Transactional
  Object repeat(@PathVariable long id) {
    var a = lockActive(id);
    c.audit("重新匹配", id);
    return report(id, num(a, "job_version"), num(a, "matchVersion"), num(a, "candidate_id"));
  }

  private static String scope(boolean own) {
    return own
        ? "a.candidate_id=?"
        : "co.status='APPROVED' and exists(select 1 from job_member jm where jm.job_id=a.job_id and"
            + " jm.user_id=?)";
  }

  private static String todo(boolean own) {
    return """
from application a join job j on j.id=a.job_id join company co on co.id=j.company_id
where a.status in ('APPLIED','SCREENED','SCHEDULED','PASSED')
  and exists(select 1 from verification_event e where e.application_id=a.id and e.action=?
    and not exists(select 1 from verification_event n where n.application_id=a.id and n.item_code=e.item_code and n.id>e.id))
  and
"""
        + scope(own);
  }

  @GetMapping("/applications/verification-count")
  long verificationCount() {
    boolean own = is("CANDIDATE");
    allow(own || is("EMPLOYER"));
    return c.count("select count(*) " + todo(own), own ? "REQUEST" : "REPLY", uid());
  }

  // Keep the original report for audit, but never rank a legacy zero as an assessed score.
  static final String MATCH_STATUS =
      "case when m.status='SCORED' and m.score=0 then 'LEGACY' else m.status end";

  @GetMapping("/applications")
  @Transactional(readOnly = true)
  Object list(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "0") long jobVersion,
      @RequestParam(defaultValue = "0") long focus) {
    boolean own = is("CANDIDATE");
    allow(own || is("EMPLOYER"));
    String fields =
        """
select a.*,v.title,v.version_no,co.name company,nullif(m.score,0) score,%s matchStatus,m.model,i.scheduled,i.mode,m.resume_version<>a.resume_version supplemented,
(select max(id) from verification_event where application_id=a.id) verificationSeq,
(select count(*) from verification_event e where e.application_id=a.id and e.action='REQUEST'
 and not exists (select 1 from verification_event n where n.application_id=a.id and n.item_code=e.item_code and n.id>e.id)) requestCount,
(select count(*) from verification_event e where e.application_id=a.id and e.action='REPLY'
 and not exists (select 1 from verification_event n where n.application_id=a.id and n.item_code=e.item_code and n.id>e.id)) replyCount
"""
            .formatted(MATCH_STATUS);
    String from =
        """
        from application a join job_version v on a.job_version=v.id join job j on j.id=a.job_id
        join company co on co.id=j.company_id left join match_report m on a.report_id=m.id
        left join interview i on i.application_id=a.id where
        """
            + scope(own);
    String order =
        own
            ? "a.id desc"
            : "a.job_version desc,(m.status='SCORED' and m.score>0) desc,m.model,"
                + MATCH_STATUS
                + ",nullif(m.score,0) desc,a.created_at,a.id";
    if (page == null) return c.db.queryForList(fields + from + " order by " + order, uid());
    Pages.clamp(page, size, 0);
    List<Map<String, Object>> jobs = List.of();
    var args = new ArrayList<Object>();
    args.add(uid());
    if (!own) {
      jobs =
          c.db.queryForList(
              "select distinct a.job_version,v.title,v.version_no "
                  + from
                  + " order by a.job_version desc",
              uid());
      if (focus > 0) {
        var target = c.find("select a.job_version " + from + " and a.id=?", uid(), focus);
        if (target != null) jobVersion = num(target, "job_version");
      }
      if (jobVersion == 0 && !jobs.isEmpty()) jobVersion = num(jobs.getFirst(), "job_version");
      from += " and a.job_version=?";
      args.add(jobVersion);
    }
    // Deep links and pending reviews can target an application outside the current page.
    if (focus > 0) {
      state = "";
      args.add(focus);
      var position =
          c.find(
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
            c,
            page,
            size,
            fields,
            from,
            order,
            own ? "a.status" : MATCH_STATUS,
            state.strip(),
            args.toArray());
    var tasks =
        c.db.queryForList(
            "select a.id,count(*) over() amount " + todo(own) + " order by a.id desc limit 2",
            own ? "REQUEST" : "REPLY",
            uid());
    result.extra().put("jobs", jobs);
    result.extra().put("jobVersion", own ? 0 : jobVersion);
    result.extra().put("todoCount", tasks.isEmpty() ? 0 : num(tasks.getFirst(), "amount"));
    result.extra().put("priorities", tasks.stream().map(t -> num(t, "id")).toList());
    return result;
  }

  @GetMapping("/applications/{id}/events")
  Object events(@PathVariable long id) {
    access(id);
    return c.db.queryForList(
        "select to_status,occurred_at,"
            + (is("EMPLOYER")
                ? "note,actor"
                : "case when to_status='REJECTED' then note else '' end note")
            + " from application_event where application_id=? order by seq_no",
        id);
  }

  @PostMapping("/applications/{id}/transitions")
  @Transactional
  void transition(@PathVariable long id, @RequestBody JsonNode b) {
    var a = access(id);
    String old = val(a, "status"), next = str(b, "status"), note = str(b, "note");
    int rev = b.path("revision").asInt(-1);
    conflict(STEPS.containsKey(old) && rev == num(a, "revision"));
    if (is("CANDIDATE")) allow(next.equals("WITHDRAWN"));
    else conflict(next.equals("REJECTED") || next.equals(STEPS.get(old)));
    if (next.equals("REJECTED") || old.equals("SCHEDULED") && !next.equals("WITHDRAWN"))
      check(!note.isBlank(), "请填写原因或面试结果");
    check(note.length() <= 1000, "备注最长 1000 字");
    if (next.equals("SCHEDULED")) {
      String when = req(b, "scheduled", 50), mode = req(b, "mode", 160);
      try {
        check(
            LocalDateTime.parse(when).isAfter(LocalDateTime.now(ZoneId.of("Asia/Shanghai"))),
            "请选择未来时间");
      } catch (java.time.format.DateTimeParseException ex) {
        throw new Problem(400, "无效面试时间");
      }
      c.insert(
          "insert into interview(application_id,scheduled,mode) values(?,?,?)", id, when, mode);
    }
    if (old.equals("SCHEDULED"))
      c.db.update("update interview set result=? where application_id=?", note, id);
    conflict(
        c.db.update(
                "update application set status=?,revision=revision+1 where id=? and status=? and"
                    + " revision=?",
                next,
                id,
                old,
                rev)
            == 1);
    c.db.update(
        "insert into application_event(application_id,seq_no,actor,from_status,to_status,note)"
            + " values(?,?,?,?,?,?)",
        id,
        rev + 1,
        uid(),
        old,
        next,
        note);
    c.audit("投递" + next, id);
  }

  Map<String, Object> match(long id) {
    var r =
        c.one(
            """
            select m.*, v.version_no as resumeVersionNo, j.version_no as jobVersionNo,
              case when r.file_key like '%.pdf' then '页' else '段' end as sourceUnit
            from match_report m join resume_version v on v.id=m.resume_version
            join resume r on r.id=v.resume_id join job_version j on j.id=m.job_version
            where m.id=?
            """,
            id);
    if (r.get("application_id") == null) allow(is("CANDIDATE") && num(r, "candidate_id") == uid());
    else access(num(r, "application_id"));
    return r;
  }

  @GetMapping("/matches/{id}")
  Object detail(@PathVariable long id) {
    var r = match(id);
    if ("SCORED".equals(r.get("status"))
        && r.get("score") instanceof Number n
        && n.doubleValue() == 0) {
      r.put("score", null);
      r.put("status", "LEGACY");
    }
    if (r.get("details") != null) r.put("details", json(val(r, "details")));
    var profile = c.one("select title,profile from job_version where id=?", r.get("job_version"));
    r.put("jobTitle", profile.get("title"));
    r.put("hardSkills", json(val(profile, "profile")).path("skillsRequired").asBoolean());
    r.put(
        "fieldTypes",
        c.db.queryForList(
            "select distinct field_name from evidence where version_id=?",
            String.class,
            r.get("resume_version")));
    if (r.get("application_id") != null) {
      long app = num(r, "application_id");
      var info = c.one("select report_id,status,resume_version from application where id=?", app);
      boolean current = num(info, "report_id") == id;
      r.put("current", current);
      r.put("supplemented", num(info, "resume_version") != num(r, "resume_version"));
      r.put(
          "canSupplement",
          current
              && is("CANDIDATE")
              && STEPS.containsKey(val(info, "status"))
              && canSupplement(app, val(r, "status")));
      r.put(
          "canVerify",
          current && STEPS.containsKey(val(info, "status")) && !"WAITING".equals(r.get("status")));
      if (current) {
        r.put("verification", Verification.history(c, app));
        r.put(
            "previousReports",
            c.db.queryForList(
                "select id,"
                    + MATCH_STATUS
                    + " status,nullif(score,0) score,created_at from match_report m where"
                    + " application_id=? and id<? order by id desc",
                app,
                id));
      }
    }
    if (is("EMPLOYER")) {
      var qs = c.db.queryForList("select * from interview_question where report=? order by id", id);
      qs.forEach(q -> q.put("draft", json(val(q, "draft"))));
      r.put("questions", qs);
      var assessment =
          c.find(
              "select id,status,result,updated_at from ai_task where kind='ASSESSMENT' and target=?"
                  + " and owner=? order by id desc limit 1",
              id,
              uid());
      if (assessment != null) {
        if ("DONE".equals(assessment.get("status")))
          r.put("assessment", json(c.open(assessment.get("result"))));
        else if (Set.of("WAITING", "RUNNING").contains(val(assessment, "status")))
          r.put("assessmentTask", assessment.get("id"));
      }
      var fields =
          c.db.queryForList(
              "select id,field_name,quote,source,block_no,start_pos,end_pos from evidence where"
                  + " version_id=? order by id",
              r.get("resume_version"));
      fields.forEach(f -> f.put("quote", mask(c.open(f.get("quote")))));
      r.put("fields", fields);
    }
    return r;
  }

  @GetMapping("/matches/{id}/evidence/{eid}")
  Object evidence(@PathVariable long id, @PathVariable long eid) {
    var r = match(id);
    var e =
        c.one("select * from evidence where id=? and version_id=?", eid, r.get("resume_version"));
    String quote = c.open(e.get("quote"));
    e.put("quote", is("EMPLOYER") ? mask(quote) : quote);
    c.audit("查看证据", eid);
    return e;
  }

  @PostMapping("/matches/{id}/feedback")
  void feedback(@PathVariable long id, @RequestBody JsonNode b) {
    role("EMPLOYER");
    match(id);
    c.insert(
        "insert into feedback(report,actor,reason) values(?,?,?)",
        id,
        uid(),
        mask(req(b, "reason", 1000)));
    c.audit("解释反馈", id);
  }

  @GetMapping("/admin/feedback")
  @Transactional(readOnly = true)
  Object feedbacks(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q) {
    return Pages.logs(c, page, size, q, "feedback", "report,actor,reason,outcome");
  }

  @PutMapping("/admin/feedback/{id}")
  void resolve(@PathVariable long id, @RequestBody JsonNode b) {
    c.db.update("update feedback set outcome=? where id=?", req(b, "outcome", 500), id);
    c.audit("处理反馈", id);
  }

  @PostMapping("/matches/{id}/assessment")
  Object assess(@PathVariable long id) {
    role("EMPLOYER");
    var report = match(id);
    check(
        c.count(
                "select count(*) from application where id=? and report_id=?",
                report.get("application_id"),
                id)
            == 1,
        "请打开最新的匹配报告");
    check(tasks.models.ready("deepseek"), "未配置 DeepSeek，请联系管理员");
    c.audit("生成候选人简历评价", id);
    return tasks.enqueue("ASSESSMENT", id, "review-v1");
  }

  @PostMapping("/matches/{id}/questions")
  Object questions(@PathVariable long id) {
    role("EMPLOYER");
    var m = match(id);
    check(m.get("details") != null, "等待匹配计算");
    return tasks.enqueue("QUESTIONS", id, val(m, "details"));
  }

  @PatchMapping("/questions/{id}")
  void edit(@PathVariable long id, @RequestBody JsonNode b) {
    role("EMPLOYER");
    match(num(c.one("select report from interview_question where id=?", id), "report"));
    String edited = req(b, "edited", 1000), status = str(b, "status");
    check(
        !Tasks.forbidden.matcher(edited).find()
            && Set.of("DRAFT", "USED", "DISCARDED").contains(status),
        "请仅保留与岗位能力有关的问题");
    c.db.update("update interview_question set edited=?,status=? where id=?", edited, status, id);
    c.audit("面试题" + status, id);
  }
}
