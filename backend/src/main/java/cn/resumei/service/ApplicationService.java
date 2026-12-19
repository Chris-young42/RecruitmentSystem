package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.is;
import static cn.resumei.support.RequestIdentity.role;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.dto.ApplicationRequest;
import cn.resumei.dto.TransitionRequest;
import cn.resumei.repository.ApplicationRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplicationService {
  private final ApplicationRepository repository;
  private final AuditService audit;
  private final TaskService tasks;

  private final ResumeService resumes;

  public ApplicationService(
      AuditService audit,
      ApplicationRepository repository,
      TaskService tasks,
      ResumeService resumes) {

    this.resumes = resumes;
    this.audit = audit;
    this.repository = repository;
    this.tasks = tasks;
  }

  static final Map<String, String> STEPS =
      Map.of(
          "APPLIED", "SCREENED", "SCREENED", "SCHEDULED", "SCHEDULED", "PASSED", "PASSED", "HIRED");

  @Transactional
  public Object apply(ApplicationRequest request, boolean preview) {
    role("CANDIDATE");
    long job = request.jobId(), v = request.jobVersion(), r = request.resumeVersion();
    var data = repository.lockJob(job);
    conflict("OPEN".equals(data.get("status")) && num(data, "current_version") == v);
    allow(repository.confirmedVersionCount(r, uid()) == 1);
    Long app = null;
    if (!preview) {
      app = repository.createApplication(job, v, uid(), r);
      repository.recordSubmission(app, uid());
      audit.record("投递", app);
    }
    return report(app, v, r, uid());
  }

  Map<String, Object> report(Long app, long v, long r, long candidate) {
    long id = repository.createReport(app, candidate, v, r, AiScoring.VERSION);
    if (app != null) repository.linkInitialReport(id, app);
    var result = tasks.enqueue("MATCH", id, AiScoring.VERSION);
    result.put("reportId", id);
    if (app != null) result.put("applicationId", app);
    return result;
  }

  Map<String, Object> access(long app) {
    var a = repository.application(app);
    if (is("CANDIDATE")) allow(num(a, "candidate_id") == uid());
    else {
      role("EMPLOYER");
      allow(repository.membershipCount(uid(), num(a, "job_id")) == 1);
    }
    return a;
  }

  // Serialize review writes and rematches with the application status transition.
  Map<String, Object> lockActive(long id) {
    repository.lockApplication(id);
    var a = access(id);
    conflict(STEPS.containsKey(val(a, "status")));
    var latest = repository.latestReport(id);
    conflict(!"WAITING".equals(latest.get("status")));
    var current = repository.currentReport(num(a, "report_id"), id);
    a.put("matchVersion", current.get("resume_version"));
    a.put("matchStatus", current.get("status"));
    return a;
  }

  boolean canSupplement(long app, String status) {
    return Set.of("SCORED", "PARTIAL", "LEGACY", "ERROR").contains(status)
        || ("VERIFY".equals(status) && repository.verificationCount(app) == 0);
  }

  // Bind the new, explicitly shared version to this application only.
  @Transactional
  public Object supplement(long id, JsonNode body) {
    role("CANDIDATE");
    var a = lockActive(id);
    conflict(
        num(a, "report_id") == body.path("reportId").asLong()
            && canSupplement(id, val(a, "matchStatus")));
    long before = num(a, "matchVersion");
    long version = resumes.saveConfirmed(before, body.path("fields"), false);
    conflict(version != before);
    var result = report(id, num(a, "job_version"), version, uid());
    repository.replaceReport(num(result, "reportId"), id);
    audit.record("补全匹配资料", id);
    return result;
  }

  @Transactional
  public Object repeat(long id) {
    var a = lockActive(id);
    audit.record("重新匹配", id);
    return report(id, num(a, "job_version"), num(a, "matchVersion"), num(a, "candidate_id"));
  }

  public long verificationCount() {
    boolean own = is("CANDIDATE");
    allow(own || is("EMPLOYER"));
    return repository.pendingVerifications(own, uid());
  }

  @Transactional(readOnly = true)
  public Object list(
      Integer page, int size, String state, long jobVersion, long focus, String stage) {
    boolean own = is("CANDIDATE");
    allow(own || is("EMPLOYER"));
    check(
        stage.isBlank()
            || (!own
                && page != null
                && (STEPS.containsKey(stage) || "HIRED".equals(stage) || "CLOSED".equals(stage))),
        "招聘进度筛选条件无效");
    return repository.list(own, uid(), page, size, state, jobVersion, focus, stage);
  }

  public Object events(long id) {
    access(id);
    return repository.events(id, is("EMPLOYER"));
  }

  @Transactional
  public void transition(long id, TransitionRequest request) {
    var a = access(id);
    String old = val(a, "status"), next = request.status(), note = request.note();
    int rev = request.revision();
    conflict(STEPS.containsKey(old) && rev == num(a, "revision"));
    if (is("CANDIDATE")) allow(next.equals("WITHDRAWN"));
    else conflict(next.equals("REJECTED") || next.equals(STEPS.get(old)));
    if (next.equals("REJECTED") || old.equals("SCHEDULED") && !next.equals("WITHDRAWN"))
      check(!note.isBlank(), "请填写原因或面试结果");
    check(note.length() <= 1000, "备注最长 1000 字");
    if (next.equals("SCHEDULED")) {
      String when = request.scheduled(), mode = request.mode();
      check(!mode.isBlank(), "请填写面试方式或地点");
      try {
        check(
            LocalDateTime.parse(when).isAfter(LocalDateTime.now(ZoneId.of("Asia/Shanghai"))),
            "请选择未来时间");
      } catch (java.time.format.DateTimeParseException ex) {
        throw new Problem(400, "无效面试时间");
      }
      repository.schedule(id, when, mode);
    }
    if (old.equals("SCHEDULED")) repository.interviewResult(note, id);
    conflict(repository.transition(next, id, old, rev) == 1);
    repository.appendEvent(id, rev + 1, uid(), old, next, note);
    audit.record("投递" + next, id);
  }
}
