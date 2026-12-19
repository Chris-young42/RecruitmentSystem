package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.repository.MetricsRepository;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

@Service
public class MetricsService {
  private final MetricsRepository repository;
  private final TaskService tasks;

  public MetricsService(MetricsRepository repository, TaskService tasks) {
    this.repository = repository;
    this.tasks = tasks;
  }

  public Object funnel(LocalDate from, LocalDate to, String company, String category) {
    check(!to.isBefore(from), "请检查日期");
    var r = repository.funnel(from, to, company, category);
    var metrics = om.<ObjectNode>valueToTree(r);
    metrics
        .put("from", from.toString())
        .put("to", to.toString())
        .put("company", company)
        .put("category", category)
        .put("queryVersion", "1");
    metrics.put("snapshotId", repository.snapshot(uid(), metrics.toString()));
    return metrics;
  }

  public Object analysis(long id) {
    var r = repository.ownedSnapshot(id, uid());
    return tasks.enqueue("ANALYSIS", id, val(r, "metrics"));
  }
}
