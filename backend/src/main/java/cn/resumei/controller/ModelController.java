package cn.resumei.controller;

import cn.resumei.service.ModelService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class ModelController {
  private final ModelService service;

  public ModelController(ModelService service) {
    this.service = service;
  }

  @GetMapping("/models")
  public List<Map<String, Object>> list() {
    return service.list();
  }

  @PutMapping("/models/{provider}")
  public Object save(@PathVariable String provider, @RequestBody JsonNode b) {
    return service.save(provider, b);
  }

  @DeleteMapping("/models/{provider}")
  public Object clear(@PathVariable String provider) {
    return service.clear(provider);
  }

  @PostMapping("/models/{provider}/test")
  public Object test(@PathVariable String provider) {
    return service.test(provider);
  }
}
