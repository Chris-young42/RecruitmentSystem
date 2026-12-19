package cn.resumei.service;

import static cn.resumei.Core.*;

import cn.resumei.repository.TaskRepository;
import cn.resumei.repository.TaskRepository.Pending;
import cn.resumei.support.DataCipher;
import java.util.concurrent.Semaphore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Database-backed leases. Model calls never hold a transaction or a row lock. */
@Component
class TaskWorker {
  private final DataCipher cipher;
  private final TaskRepository tasks;
  private final TaskService service;
  private final MatchingService matching;
  private final TransactionTemplate tx;
  private final Semaphore workers = new Semaphore(4);

  TaskWorker(
      DataCipher cipher,
      TaskRepository tasks,
      TaskService service,
      MatchingService matching,
      TransactionTemplate tx) {
    this.cipher = cipher;
    this.tasks = tasks;
    this.service = service;
    this.matching = matching;
    this.tx = tx;
  }

  @Scheduled(fixedDelay = 650)
  void tick() {
    int available = workers.availablePermits();
    if (available == 0) return;
    for (var task : tasks.pending(available)) {
      if (!workers.tryAcquire()) return;
      boolean started = false;
      try {
        if (!tasks.claim(task)) continue;
        Thread.startVirtualThread(
            () -> {
              try {
                process(task);
              } finally {
                workers.release();
              }
            });
        started = true;
      } finally {
        if (!started) workers.release();
      }
    }
  }

  void process(Pending task) {
    long id = task.id(), target = task.target(), version = task.claimVersion() + 1;
    int attempt = task.attempts() + 1;
    String kind = task.kind();
    boolean match = "MATCH".equals(kind);
    String trace = "task-" + id;
    try {
      var calculation = match ? matching.calculate(target, trace) : null;
      var result = match ? calculation.receipt() : service.run(kind, target, trace);
      String sealed = cipher.seal(result.toString());
      tx.executeWithoutResult(
          t -> {
            // A reclaimed attempt cannot publish its stale report or duplicate questions.
            if (tasks.complete(sealed, id, version) != 1) return;
            if (match) matching.publish(calculation);
            if ("QUESTIONS".equals(kind))
              for (var question : result) tasks.insertQuestion(target, question.toString());
          });
    } catch (Exception failure) {
      boolean retry =
          attempt < 3
              && failure instanceof Problem p
              && (p.code == 502 || p.code == 503 || p.code == 429)
              && !p.getMessage().contains("未配置");
      if (!(failure instanceof Problem))
        org.slf4j.LoggerFactory.getLogger(TaskWorker.class)
            .error(
                "Task {} ({}) failed on attempt {} [{}]",
                id,
                kind,
                attempt,
                failure.getClass().getSimpleName());
      String message = failure instanceof Problem ? failure.getMessage() : "任务处理失败";
      tx.executeWithoutResult(
          t -> {
            int changed = tasks.fail(retry ? "WAITING" : "FAILED", message, id, version);
            if (changed == 1 && !retry && match) tasks.markReportError(target);
          });
    }
  }
}
