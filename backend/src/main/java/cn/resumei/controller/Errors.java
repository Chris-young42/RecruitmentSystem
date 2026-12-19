package cn.resumei.controller;

import static cn.resumei.Core.*;

import cn.resumei.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class Errors {
  final AuditService audit;

  Errors(AuditService audit) {
    this.audit = audit;
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> handle(Exception e, HttpServletRequest request) {
    Problem p =
        switch (e) {
          case Problem problem -> problem;
          case org.springframework.dao.DuplicateKeyException d -> new Problem(409, "记录已存在，请勿重复提交");
          case org.springframework.web.multipart.MaxUploadSizeExceededException u ->
              new Problem(413, "文件不得超过 8 MB");
          case org.springframework.web.bind.MethodArgumentNotValidException invalid ->
              new Problem(
                  400,
                  invalid.getBindingResult().getAllErrors().stream()
                      .findFirst()
                      .map(
                          org.springframework.context.support.DefaultMessageSourceResolvable
                              ::getDefaultMessage)
                      .orElse("提交参数无效"));
          case org.springframework.http.converter.HttpMessageNotReadableException unreadable ->
              new Problem(400, "请检查提交内容的格式");
          case org.springframework.beans.TypeMismatchException mismatch ->
              new Problem(400, "请求参数类型有误");
          case org.springframework.web.ErrorResponse r ->
              new Problem(r.getStatusCode().value(), "请求格式或地址不正确");
          case IllegalArgumentException a -> new Problem(400, "参数格式有误");
          default -> new Problem(500, "服务暂时不可用");
        };
    if (p.code == 500)
      org.slf4j.LoggerFactory.getLogger(Errors.class)
          .error(
              "Request {} failed: {} at {}",
              request.getAttribute("trace"),
              e.getClass().getSimpleName(),
              Arrays.stream(e.getStackTrace())
                  .filter(x -> x.getClassName().startsWith("cn.resumei"))
                  .findFirst()
                  .orElse(null));
    if (p.code == 403 && request.getUserPrincipal() != null)
      audit.record(
          "拒绝越权访问",
          request.getRequestURI().substring(0, Math.min(120, request.getRequestURI().length())));
    var response = ResponseEntity.status(p.code);
    if (p.code == 429 && request.getRequestURI().startsWith("/api/v1/auth/"))
      response.header("Retry-After", "600");
    return response.body(
        Map.of(
            "message",
            p.getMessage(),
            "trace",
            Objects.toString(request.getAttribute("trace"), "")));
  }
}
