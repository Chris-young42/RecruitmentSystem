package cn.resumei.config;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.trace;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.service.AuditService;
import cn.resumei.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class SecurityConfig implements WebMvcConfigurer, HandlerInterceptor {
  private final SessionService sessions;

  private final AuditService audit;

  SecurityConfig(SessionService sessions, AuditService audit) {
    this.audit = audit;
    this.sessions = sessions;
  }

  @Bean
  SecurityFilterChain chain(HttpSecurity http) throws Exception {
    return http.authorizeHttpRequests(
            a ->
                a.requestMatchers(
                        "/api/v1/auth/csrf",
                        "/api/v1/auth/login",
                        "/api/v1/auth/register",
                        "/api/v1/auth/password/reset",
                        "/actuator/health",
                        "/error")
                    .permitAll()
                    .requestMatchers(
                        org.springframework.http.HttpMethod.GET, "/api/v1/jobs", "/api/v1/jobs/*")
                    .permitAll()
                    .requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    .anyRequest()
                    .authenticated())
        .logout(l -> l.disable())
        .requestCache(r -> r.disable())
        .exceptionHandling(
            e ->
                e.authenticationEntryPoint((req, res, x) -> res.setStatus(401))
                    .accessDeniedHandler(
                        (req, res, x) -> {
                          audit.denied(
                              req.getUserPrincipal() == null ? null : uid(),
                              req.getRequestURI(),
                              UUID.randomUUID().toString());
                          res.setStatus(403);
                        }))
        .build();
  }

  public void addInterceptors(InterceptorRegistry r) {
    r.addInterceptor(this).addPathPatterns("/api/v1/**");
  }

  public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
    req.setAttribute("trace", UUID.randomUUID().toString());
    res.setHeader("X-Trace-Id", trace());
    res.setHeader("Cache-Control", "no-store");
    if (req.getUserPrincipal() == null) return true;
    var s = req.getSession(false);
    var user = sessions.validate(s, uid());
    String path = req.getRequestURI().substring(7);
    if (Boolean.TRUE.equals(user.get("must_change"))
        && !Set.of("/me", "/auth/csrf", "/auth/logout", "/auth/password/change").contains(path))
      throw new Problem(403, "请先修改初始密码");
    req.setAttribute("user", user);
    return true;
  }

  public void postHandle(
      HttpServletRequest req, HttpServletResponse res, Object h, ModelAndView m) {
    String path = req.getRequestURI();
    if (req.getAttribute("user") != null
        && res.getStatus() < 400
        && !path.matches(".*/(me|tasks/.*|auth/.*)$")
        && !"1".equals(req.getHeader("X-Background-Poll"))
        && req.getSession(false) != null)
      req.getSession().setAttribute("active", System.currentTimeMillis());
  }
}
