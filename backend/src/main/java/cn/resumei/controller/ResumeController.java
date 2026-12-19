package cn.resumei.controller;

import cn.resumei.service.ResumeService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class ResumeController {
  private final ResumeService service;

  public ResumeController(ResumeService service) {
    this.service = service;
  }

  @PostMapping("/resumes")
  public Object upload(
      @RequestParam String title,
      @RequestParam(defaultValue = "") String text,
      @RequestParam(required = false) MultipartFile file)
      throws Exception {
    return service.upload(title, text, file);
  }

  @GetMapping("/resumes")
  public Object list(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "false") boolean options) {
    return service.list(page, size, state, options);
  }

  @GetMapping("/resumes/{id}/file")
  public ResponseEntity<byte[]> file(
      @PathVariable long id, @RequestParam(defaultValue = "false") boolean preview)
      throws Exception {
    var download = service.file(id, preview);
    return ResponseEntity.ok()
        .header("Cache-Control", "private, no-store")
        .header("Content-Type", "application/octet-stream")
        .header("Content-Disposition", "attachment; filename=" + download.filename())
        .body(download.content());
  }

  @GetMapping("/resume-versions/{id}")
  public Object get(@PathVariable long id) {
    return service.get(id);
  }

  @PostMapping("/resume-versions/{id}/extract")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object extract(@PathVariable long id) {
    return service.extract(id);
  }

  @PostMapping("/resume-versions/{id}/confirm")
  public Object confirm(@PathVariable long id, @RequestBody JsonNode b) {
    return service.confirm(id, b);
  }
}
