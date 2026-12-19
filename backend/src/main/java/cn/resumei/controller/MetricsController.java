package cn.resumei.controller;

import cn.resumei.service.MetricsService;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class MetricsController {
  private final MetricsService service;

  public MetricsController(MetricsService service) {
    this.service = service;
  }

  @GetMapping("/funnel")
  public Object funnel(
      @RequestParam LocalDate from,
      @RequestParam LocalDate to,
      @RequestParam(defaultValue = "") String company,
      @RequestParam(defaultValue = "") String category) {
    return service.funnel(from, to, company, category);
  }

  @PostMapping("/metric-snapshots/{id}/analysis")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Object analysis(@PathVariable long id) {
    return service.analysis(id);
  }
}
