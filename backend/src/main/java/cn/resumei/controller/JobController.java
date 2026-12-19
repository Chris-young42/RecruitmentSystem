package cn.resumei.controller;

import cn.resumei.dto.CompanyRequest;
import cn.resumei.dto.JobDraftRequest;
import cn.resumei.dto.JobSearch;
import cn.resumei.service.JobService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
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
public class JobController {
  private final JobService service;

  public JobController(JobService service) {
    this.service = service;
  }

  @GetMapping("/jobs")
  public Object jobs(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String city,
      @RequestParam(defaultValue = "0") int salary,
      @RequestParam(defaultValue = "new") String sort,
      @RequestParam(defaultValue = "false") boolean savedOnly) {
    return service.jobs(new JobSearch(page, size, q, city, salary, sort, savedOnly));
  }

  @PutMapping("/jobs/{id}/bookmark")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void bookmark(@PathVariable long id) {
    service.bookmark(id);
  }

  @DeleteMapping("/jobs/{id}/bookmark")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void removeBookmark(@PathVariable long id) {
    service.removeBookmark(id);
  }

  @GetMapping("/jobs/{id}")
  public Object detail(@PathVariable long id) {
    return service.detail(id);
  }

  @PostMapping("/companies/review-requests")
  public void company(@Valid @RequestBody CompanyRequest request) {
    service.company(request);
  }

  @GetMapping("/employer/jobs")
  public Object mine(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String state) {
    return service.mine(page, size, state);
  }

  @PostMapping("/jobs")
  public Object create(@Valid @RequestBody JobDraftRequest request) {
    return service.create(request);
  }

  @PutMapping("/job-versions/{id}")
  public void edit(@PathVariable long id, @Valid @RequestBody JobDraftRequest request) {
    service.edit(id, request);
  }

  @PostMapping("/jobs/{id}/extract")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object extract(@PathVariable long id) {
    return service.extract(id);
  }

  @PostMapping("/jobs/{id}/transitions")
  public void transition(@PathVariable long id, @RequestBody JsonNode b) {
    service.transition(id, b);
  }
}
