package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.is;
import static cn.resumei.support.RequestIdentity.role;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.dto.CompanyRequest;
import cn.resumei.dto.JobDraftRequest;
import cn.resumei.dto.JobSearch;
import cn.resumei.repository.JobRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobService {
  private final JobRepository repository;
  private final AuditService audit;
  private final TaskService tasks;

  public JobService(AuditService audit, JobRepository repository, TaskService tasks) {
    this.audit = audit;
    this.repository = repository;
    this.tasks = tasks;
  }

  static Map<String, Object> parse(Map<String, Object> row) {
    for (String k : List.of("weights", "profile")) row.put(k, json(val(row, k)));
    return row;
  }

  @Transactional(readOnly = true)
  public Object jobs(JobSearch search) {
    if (search.savedOnly()) role("CANDIDATE");
    check(search.q().length() <= 120 && search.city().length() <= 80, "搜索条件过长");
    check(search.salary() >= 0, "薪资下限不能为负数");
    Long candidate = is("CANDIDATE") ? uid() : null;
    var result = repository.search(search, candidate);
    for (var item : result.items()) {
      parse(item);
      if (item.get("saved") instanceof Number saved) item.put("saved", saved.intValue() != 0);
    }
    if (search.page() != null) {
      if (candidate != null) result.extra().put("savedCount", repository.savedCount(candidate));
      result.extra().put("cities", repository.cities());
      result.extra().put("directions", repository.directions());
    }
    return result.response();
  }

  @Transactional
  public void bookmark(long id) {
    role("CANDIDATE");
    repository.lockPublicJob(id);
    repository.saveBookmark(uid(), id);
  }

  @Transactional
  public void removeBookmark(long id) {
    role("CANDIDATE");
    repository.removeBookmark(uid(), id);
  }

  @Transactional
  public Object detail(long id) {
    var job = parse(repository.publicJob(id));
    if (is("CANDIDATE")) {
      job.put("saved", repository.isSaved(uid(), id));
      var application = repository.existingApplication(id, uid());
      if (application != null) job.put("application", application);
    }
    repository.recordView(id, num(job, "versionId"), is("CANDIDATE") ? uid() : null);
    return job;
  }

  @Transactional
  public void company(CompanyRequest request) {
    role("EMPLOYER");
    var existing = repository.lockCompany(uid());
    String name = request.name(), description = request.description();
    if (existing == null) repository.createCompany(uid(), name, description);
    else conflict(repository.resubmitCompany(name, description, uid()) == 1);
    audit.record("企业申请", uid());
  }

  long employer() {
    role("EMPLOYER");
    var row = repository.approvedCompany(uid());
    allow(row != null);
    return num(row, "id");
  }

  Map<String, Object> own(long job) {
    long co = employer();
    var row = repository.lockMemberJob(job, co, uid());
    allow(row != null);
    return row;
  }

  @Transactional(readOnly = true)
  public Object mine(Integer page, int size, String state) {
    var result = repository.mine(page, size, state, employer(), uid());
    for (var item : result.items()) {
      parse(item);
      if (item.get("saved") instanceof Number saved) item.put("saved", saved.intValue() != 0);
    }
    return result.response();
  }

  @Transactional
  public Map<String, Long> create(JobDraftRequest request) {
    long id = request.id() == null ? 0 : request.id();
    if (id == 0) {
      id = repository.createJob(employer());
      repository.addMember(id, uid());
    } else {
      var job = own(id);
      conflict(job.get("draft") == null && !"CLOSED".equals(job.get("status")));
    }
    long version = repository.createDraft(id, 1 + repository.versionCount(id));
    conflict(repository.attachDraft(version, id) == 1);
    saveDraft(version, request);
    return Map.of("id", id, "versionId", version);
  }

  @Transactional
  public void edit(long id, JobDraftRequest request) {
    var job = own(repository.jobForVersion(id));
    conflict(num(job, "draft") == id);
    saveDraft(id, request);
  }

  private void saveDraft(long id, JobDraftRequest request) {
    RuleService.checkWeights(request.weights());
    check(request.high() >= request.low() && request.high() <= 10000000, "请核对月薪范围");
    var profile = request.profile();
    check(profile.isObject() && profile.toString().length() <= 8000, "岗位画像格式无效");
    conflict(
        repository.updateDraft(
                request.title(),
                request.city(),
                request.category(),
                request.low(),
                request.high(),
                request.original(),
                profile.toString(),
                request.weights().toString(),
                id)
            == 1);
    audit.record("编辑岗位版本", id);
  }

  @Transactional
  public Object extract(long id) {
    var j = own(id);
    long v = num(j, "draft");
    var d = repository.draftSource(v);
    conflict("DRAFT".equals(d.get("state")));
    return tasks.enqueue("JOB", v, "skills-v2:" + val(d, "original"));
  }

  @Transactional
  public void transition(long id, JsonNode b) {
    var j = own(id);
    String next = str(b, "status"), old = val(j, "status");
    if (next.equals("PENDING")) {
      long v = num(j, "draft");
      var d = repository.version(v);
      var p = json(val(d, "profile"));
      var w = json(val(d, "weights"));
      check(
          w.get(0).asInt() == 0
              || (!p.path("skillsRequired").asBoolean() && !str(p, "skills").isBlank())
              || !str(p, "bonus").isBlank(),
          "技能维度没有软评分项，请填写技能、取消硬条件或调整权重");
      check(p.path("months").asInt() >= 0 && p.path("months").asInt() <= 720, "请核对经验目标");
      check(
          MatchingService.split(str(p, "skills") + "，" + str(p, "bonus") + "，" + str(p, "projects"))
                  .size()
              <= 60,
          "请将技能与职责控制在 60 项内");
      check(
          Collections.disjoint(
              MatchingService.split(str(p, "skills")), MatchingService.split(str(p, "bonus"))),
          "同一技能不能同时设为必备和加分项");
      check(w.get(1).asInt() == 0 || !str(p, "projects").isBlank(), "请确认项目职责");
      check(
          w.get(2).asInt() == 0 || p.path("months").asInt() > 0 || !str(p, "projects").isBlank(),
          "请确认经验要求");
      conflict(repository.submitDraft(v) == 1);
      repository.clearNote(id);
    } else {
      conflict(
          Set.of("OPEN:PAUSED", "PAUSED:OPEN", "OPEN:CLOSED", "PAUSED:CLOSED")
                  .contains(old + ":" + next)
              && j.get("draft") == null);
      repository.changeStatus(next, id);
    }
    audit.record("岗位" + next, id);
  }
}
