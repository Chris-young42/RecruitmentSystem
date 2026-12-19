package cn.resumei.controller;

import cn.resumei.service.ReportService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ReportController {
  private final ReportService service;

  public ReportController(ReportService service) {
    this.service = service;
  }

  @GetMapping("/matches/{id}/skill-suggestions")
  public Object suggestions(@PathVariable long id) {
    return service.suggestions(id);
  }

  @GetMapping("/matches/{id}")
  public Object detail(@PathVariable long id) {
    return service.detail(id);
  }

  @GetMapping("/matches/{id}/evidence/{eid}")
  public Object evidence(@PathVariable long id, @PathVariable long eid) {
    return service.evidence(id, eid);
  }

  @PostMapping("/matches/{id}/feedback")
  public void feedback(@PathVariable long id, @RequestBody JsonNode b) {
    service.feedback(id, b);
  }

  @GetMapping("/admin/feedback")
  public Object feedbacks(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q) {
    return service.feedbacks(page, size, q);
  }

  @PutMapping("/admin/feedback/{id}")
  public void resolve(@PathVariable long id, @RequestBody JsonNode b) {
    service.resolve(id, b);
  }

  @PostMapping("/matches/{id}/assessment")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object assess(@PathVariable long id) {
    return service.assess(id);
  }

  @PostMapping("/matches/{id}/questions")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object questions(@PathVariable long id) {
    return service.questions(id);
  }

  @PatchMapping("/questions/{id}")
  public void edit(@PathVariable long id, @RequestBody JsonNode b) {
    service.edit(id, b);
  }
}
