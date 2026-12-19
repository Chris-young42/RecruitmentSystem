package cn.resumei.controller;

import cn.resumei.dto.ApplicationRequest;
import cn.resumei.dto.TransitionRequest;
import cn.resumei.service.ApplicationService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ApplicationController {
  private final ApplicationService service;

  public ApplicationController(ApplicationService service) {
    this.service = service;
  }

  @PostMapping("/applications")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object apply(@Valid @RequestBody ApplicationRequest request) {
    return service.apply(request, false);
  }

  @PostMapping("/matches/preview")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object preview(@Valid @RequestBody ApplicationRequest request) {
    return service.apply(request, true);
  }

  @PostMapping("/applications/{id}/supplement")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object supplement(@PathVariable long id, @RequestBody JsonNode body) {
    return service.supplement(id, body);
  }

  @PostMapping("/applications/{id}/rematch")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object repeat(@PathVariable long id) {
    return service.repeat(id);
  }

  @GetMapping("/applications/verification-count")
  public long verificationCount() {
    return service.verificationCount();
  }

  @GetMapping("/applications")
  public Object list(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "0") long jobVersion,
      @RequestParam(defaultValue = "0") long focus,
      @RequestParam(defaultValue = "") String stage) {
    return service.list(page, size, state, jobVersion, focus, stage);
  }

  @GetMapping("/applications/{id}/events")
  public Object events(@PathVariable long id) {
    return service.events(id);
  }

  @PostMapping("/applications/{id}/transitions")
  public void transition(@PathVariable long id, @Valid @RequestBody TransitionRequest b) {
    service.transition(id, b);
  }
}
