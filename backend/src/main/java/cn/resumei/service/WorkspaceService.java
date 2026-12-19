package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.is;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.dto.Worklist;
import cn.resumei.dto.Worklist.Queue;
import cn.resumei.repository.WorkspaceRepository;
import cn.resumei.repository.WorkspaceRepository.Stage;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceService {
  private final WorkspaceRepository workspace;

  public WorkspaceService(WorkspaceRepository workspace) {
    this.workspace = workspace;
  }

  private static Queue queue(List<Stage> stages, String status) {
    return stages.stream()
        .filter(s -> status.equals(s.status()))
        .findFirst()
        .map(s -> new Queue(s.count(), s.firstId()))
        .orElse(new Queue(0, null));
  }

  @Transactional(readOnly = true)
  public Worklist current() {
    boolean own = is("CANDIDATE");
    allow(own || is("EMPLOYER"));
    long userId = uid();
    var stages = workspace.stages(own, userId);
    long total = 0, active = 0;
    for (var stage : stages) {
      total += stage.count();
      if (ApplicationService.STEPS.containsKey(stage.status())) active += stage.count();
    }
    long scheduled = queue(stages, "SCHEDULED").count();
    var now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
    return new Worklist(
        total,
        active,
        queue(stages, "APPLIED"),
        queue(stages, "SCREENED"),
        workspace.verification(own, userId),
        scheduled,
        scheduled > 0 ? workspace.interviews(own, userId, now) : List.of());
  }
}
