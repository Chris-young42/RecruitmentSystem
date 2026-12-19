package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.is;
import static cn.resumei.support.RequestIdentity.role;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.repository.ReportRepository;
import cn.resumei.repository.VerificationRepository;
import cn.resumei.support.DataCipher;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportService {
  private final ApplicationService applications;
  private final ReportRepository repository;
  private final AuditService audit;
  private final DataCipher cipher;
  private final TaskService tasks;

  private final ResumeService resumes;
  private final VerificationRepository verifications;

  public ReportService(
      AuditService audit,
      DataCipher cipher,
      ApplicationService applications,
      ReportRepository repository,
      TaskService tasks,
      ResumeService resumes,
      VerificationRepository verifications) {
    this.applications = applications;
    this.verifications = verifications;
    this.resumes = resumes;
    this.audit = audit;
    this.cipher = cipher;
    this.repository = repository;
    this.tasks = tasks;
  }

  public Object suggestions(long id) {
    role("CANDIDATE");
    var report = match(id);
    allow(num(report, "candidate_id") == uid());
    var cv = resumes.version(num(report, "resume_version"));
    var job = repository.jobProfile(num(report, "job_version"));
    return SkillMatcher.suggestions(
        json(val(job, "profile")), (JsonNode) cv.get("fields"), (JsonNode) cv.get("original"));
  }

  Map<String, Object> match(long id) {
    var r = repository.report(id);
    if (r.get("application_id") == null) allow(is("CANDIDATE") && num(r, "candidate_id") == uid());
    else applications.access(num(r, "application_id"));
    return r;
  }

  @Transactional(readOnly = true)
  public Object detail(long id) {
    var r = match(id);
    if ("SCORED".equals(r.get("status"))
        && r.get("score") instanceof Number n
        && n.doubleValue() == 0) {
      r.put("score", null);
      r.put("status", "LEGACY");
    }
    if (r.get("details") != null) r.put("details", json(val(r, "details")));
    var profile = repository.jobDescription(num(r, "job_version"));
    r.put("jobTitle", profile.get("title"));
    r.put("hardSkills", json(val(profile, "profile")).path("skillsRequired").asBoolean());
    r.put("fieldTypes", repository.evidenceKinds(num(r, "resume_version")));
    if (r.get("application_id") != null) {
      long app = num(r, "application_id");
      var info = repository.applicationStatus(app);
      boolean current = num(info, "report_id") == id;
      r.put("current", current);
      r.put("supplemented", num(info, "resume_version") != num(r, "resume_version"));
      r.put(
          "canSupplement",
          current
              && is("CANDIDATE")
              && ApplicationService.STEPS.containsKey(val(info, "status"))
              && applications.canSupplement(app, val(r, "status")));
      r.put(
          "canVerify",
          current
              && ApplicationService.STEPS.containsKey(val(info, "status"))
              && !"WAITING".equals(r.get("status")));
      if (current) {
        r.put("verification", verificationHistory(app));
        r.put("previousReports", repository.previousReports(app, id));
      }
    }
    if (is("EMPLOYER")) {
      var qs = repository.questions(id);
      qs.forEach(q -> q.put("draft", json(val(q, "draft"))));
      r.put("questions", qs);
      var assessment = repository.latestAssessment(id, uid());
      if (assessment != null) {
        if ("DONE".equals(assessment.get("status")))
          r.put("assessment", json(cipher.open(assessment.get("result"))));
        else if (Set.of("WAITING", "RUNNING").contains(val(assessment, "status")))
          r.put("assessmentTask", assessment.get("id"));
      }
      var fields = repository.evidenceList(num(r, "resume_version"));
      fields.forEach(f -> f.put("quote", mask(cipher.open(f.get("quote")))));
      r.put("fields", fields);
    }
    return r;
  }

  public Object evidence(long id, long eid) {
    var r = match(id);
    var e = repository.evidence(eid, num(r, "resume_version"));
    String quote = cipher.open(e.get("quote"));
    e.put("quote", is("EMPLOYER") ? mask(quote) : quote);
    audit.record("查看证据", eid);
    return e;
  }

  @Transactional
  public void feedback(long id, JsonNode b) {
    role("EMPLOYER");
    match(id);
    repository.createFeedback(id, uid(), mask(req(b, "reason", 1000)));
    audit.record("解释反馈", id);
  }

  @Transactional(readOnly = true)
  public Object feedbacks(Integer page, int size, String q) {
    return repository.feedbacks(page, size, q);
  }

  @Transactional
  public void resolve(long id, JsonNode b) {
    repository.resolveFeedback(req(b, "outcome", 500), id);
    audit.record("处理反馈", id);
  }

  @Transactional
  public Object assess(long id) {
    role("EMPLOYER");
    var report = match(id);
    check(repository.currentReportCount(num(report, "application_id"), id) == 1, "请打开最新的匹配报告");
    check(tasks.modelReady("deepseek"), "未配置 DeepSeek，请联系管理员");
    audit.record("生成候选人简历评价", id);
    return tasks.enqueue("ASSESSMENT", id, "review-v1");
  }

  public Object questions(long id) {
    role("EMPLOYER");
    var m = match(id);
    check(m.get("details") != null, "等待匹配计算");
    return tasks.enqueue("QUESTIONS", id, val(m, "details"));
  }

  @Transactional
  public void edit(long id, JsonNode b) {
    role("EMPLOYER");
    match(num(repository.questionReport(id), "report"));
    String edited = req(b, "edited", 1000), status = str(b, "status");
    check(
        !TaskService.forbidden.matcher(edited).find()
            && Set.of("DRAFT", "USED", "DISCARDED").contains(status),
        "请仅保留与岗位能力有关的问题");
    repository.editQuestion(edited, status, id);
    audit.record("面试题" + status, id);
  }

  private List<Map<String, Object>> verificationHistory(long id) {
    var rows = verifications.history(id);
    for (var row : rows) {
      String note = cipher.open(row.get("note"));
      boolean own = num(row, "actor") == uid();
      row.put("note", own ? note : mask(note));
      if (!is("EMPLOYER") || "REPLY".equals(row.get("action"))) row.remove("actor");
    }
    return rows;
  }
}
