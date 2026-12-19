package cn.resumei.controller;

import cn.resumei.service.VerificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/applications/{id}/verification")
public class VerificationController {
  private final VerificationService service;

  public VerificationController(VerificationService service) {
    this.service = service;
  }

  @PostMapping
  public Object record(
      @PathVariable long id,
      @RequestParam long reportId,
      @RequestParam String item,
      @RequestParam long previousId,
      @RequestParam String action,
      @RequestParam String note,
      @RequestParam(defaultValue = "false") boolean share,
      @RequestParam(required = false) MultipartFile file)
      throws Exception {
    var result = service.record(id, reportId, item, previousId, action, note, share, file);
    return ResponseEntity.status(result.containsKey("taskId") ? 202 : 200).body(result);
  }

  @GetMapping("/{event}/file")
  public ResponseEntity<byte[]> proof(@PathVariable long id, @PathVariable long event) {
    var download = service.proof(id, event);
    return ResponseEntity.ok()
        .header("Cache-Control", "private, no-store")
        .header("Content-Type", "application/octet-stream")
        .header("Content-Disposition", "attachment; filename=" + download.filename())
        .body(download.content());
  }
}
