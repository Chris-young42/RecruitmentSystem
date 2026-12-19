package cn.resumei.controller;

import cn.resumei.dto.Worklist;
import cn.resumei.service.WorkspaceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WorkspaceController {
  private final WorkspaceService workspace;

  public WorkspaceController(WorkspaceService workspace) {
    this.workspace = workspace;
  }

  @GetMapping("/api/v1/workspace")
  public Worklist current() {
    return workspace.current();
  }
}
