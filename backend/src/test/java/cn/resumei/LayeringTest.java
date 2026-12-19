package cn.resumei;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

class LayeringTest {
  private List<Class<?>> annotated(Class<? extends Annotation> annotation) throws Exception {
    var scan = new ClassPathScanningCandidateComponentProvider(false);
    scan.addIncludeFilter(new AnnotationTypeFilter(annotation));
    var types = new ArrayList<Class<?>>();
    for (var bean : scan.findCandidateComponents("cn.resumei"))
      types.add(Class.forName(bean.getBeanClassName()));
    assertFalse(types.isEmpty());
    return types;
  }

  @Test
  void controllersOnlyInjectServices() throws Exception {
    var controllers = annotated(RestController.class);
    controllers.addAll(annotated(RestControllerAdvice.class));
    for (var type : controllers) {
      assertEquals("cn.resumei.controller", type.getPackageName());
      for (var constructor : type.getDeclaredConstructors())
        for (var parameter : constructor.getParameterTypes())
          assertTrue(
              parameter.isAnnotationPresent(Service.class), type + " depends on " + parameter);
    }
  }

  @Test
  void servicesCannotBypassRepositories() throws Exception {
    for (var type : annotated(Service.class)) {
      assertEquals("cn.resumei.service", type.getPackageName());
      for (var field : type.getDeclaredFields()) {
        var name = field.getType().getName();
        assertFalse(
            name.startsWith("org.springframework.jdbc.")
                || name.startsWith("cn.resumei.controller.")
                || name.equals("cn.resumei.repository.JdbcStore"),
            type + " depends on " + name);
      }
    }
  }

  @Test
  void repositoriesMustNotDependOnHigherLayers() throws Exception {
    for (var type : annotated(Repository.class)) {
      assertEquals("cn.resumei.repository", type.getPackageName());
      for (var field : type.getDeclaredFields()) {
        var name = field.getType().getName();
        assertFalse(
            name.startsWith("cn.resumei.service.") || name.startsWith("cn.resumei.controller."),
            type + " depends on " + name);
      }
    }
  }
}
