package cn.resumei.controller;

import cn.resumei.dto.ReviewDecision;
import cn.resumei.service.ReviewService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {
  private final ReviewService service;

  public ReviewController(ReviewService service) {
    this.service = service;
  }

  @GetMapping("/admin/reviews")
  public Object pending(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String kind) {
    return service.pending(page, size, kind);
  }

  @GetMapping("/admin/review-history")
  public Object history(
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String kind) {
    return service.history(page, size, kind);
  }

  @PostMapping("/admin/reviews")
  public void review(@Valid @RequestBody ReviewDecision decision) {
    service.review(decision);
  }

  @GetMapping("/admin/audits")
  public Object audits(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q) {
    return service.audits(page, size, q);
  }

  @GetMapping("/admin/model-calls")
  public Object calls(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q) {
    return service.calls(page, size, q);
  }
}
