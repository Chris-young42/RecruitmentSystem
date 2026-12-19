package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.dto.ReviewDecision;
import cn.resumei.repository.ReviewRepository;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewService {
  private final ReviewRepository repository;
  private final AuditService audit;
  private final TaskService tasks;

  public ReviewService(AuditService audit, ReviewRepository repository, TaskService tasks) {
    this.audit = audit;
    this.repository = repository;
    this.tasks = tasks;
  }

  @Transactional(readOnly = true)
  public Object history(int page, int size, String kind) {
    return repository.history(page, size, checkKind(kind));
  }

  private static String checkKind(String kind) {
    check(kind.isEmpty() || "company".equals(kind) || "job".equals(kind), "请选择企业或岗位");
    return kind;
  }

  @Transactional(readOnly = true)
  public Object pending(Integer page, int size, String kind) {
    if (page != null) {
      var result = repository.pending(page, size, checkKind(kind));
      if (result.total() == 0 && kind.isBlank()) result.extra().put("recent", repository.recent());
      for (var row : result.items()) if ("job".equals(row.get("kind"))) JobService.parse(row);
      return result;
    }
    return Map.of(
        "companies",
        repository.pendingCompanies(),
        "jobs",
        repository.pendingJobs().stream().map(JobService::parse).toList());
  }

  @Transactional
  public void review(ReviewDecision decision) {
    long id = decision.id();
    String kind = decision.kind(), note = decision.note();
    boolean pass = decision.approve();
    check(pass || !note.isBlank(), "请填写退回意见");
    if (kind.equals("company")) {
      conflict(repository.reviewCompany(pass ? "APPROVED" : "REJECTED", note, id) == 1);
      repository.expireOwnerSession(id);
    } else {
      check(kind.equals("job"), "类型错误");
      var j = repository.lockForReview(id);
      conflict(repository.reviewVersion(pass ? "PUBLISHED" : "DRAFT", id) == 1);
      if (pass) {
        repository.publishDraft(note, num(j, "id"));
        if (tasks.modelReady("bailian")) tasks.enqueue("WARM_JOB", id, "v1");
      } else repository.reviewNote(note, num(j, "id"));
    }
    conflict(repository.insertReview(uid(), kind, id, pass ? "APPROVED" : "REJECTED", note) == 1);
    audit.record("审核" + kind, id);
  }

  @Transactional(readOnly = true)
  public Object audits(Integer page, int size, String q) {
    return repository.audits(page, size, q);
  }

  @Transactional(readOnly = true)
  public Object calls(Integer page, int size, String q) {
    return repository.calls(page, size, q);
  }
}
