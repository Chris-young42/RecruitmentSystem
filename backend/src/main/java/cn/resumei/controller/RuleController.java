package cn.resumei.controller;

import cn.resumei.service.RuleService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class RuleController {
  private final RuleService service;

  public RuleController(RuleService service) {
    this.service = service;
  }

  @GetMapping("/rules")
  public JsonNode defaults() {
    return service.defaults();
  }

  @GetMapping("/admin/rule-versions")
  public Object versions(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int size) {
    return service.history(page, size);
  }

  @PostMapping("/admin/rule-versions")
  public Map<String, Long> publish(
      @RequestBody JsonNode weights, @RequestParam(required = false) Long baseVersion) {
    return Map.of("id", service.publish(weights, baseVersion));
  }
}
