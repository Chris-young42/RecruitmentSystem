package cn.resumei.support;

import static cn.resumei.Core.allow;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Request-scoped security information. Jobs receive IDs explicitly and never read this context. */
public final class RequestIdentity {
  private RequestIdentity() {}

  public static HttpServletRequest request() {
    return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
        .getRequest();
  }

  public static String trace() {
    return Objects.toString(request().getAttribute("trace"), "");
  }

  public static long uid() {
    return Long.parseLong(SecurityContextHolder.getContext().getAuthentication().getName());
  }

  public static boolean is(String role) {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null
        && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_" + role));
  }

  public static void role(String role) {
    allow(is(role));
  }
}
