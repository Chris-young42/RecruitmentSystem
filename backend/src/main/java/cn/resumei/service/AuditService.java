package cn.resumei.service;

import static cn.resumei.support.RequestIdentity.*;
import static cn.resumei.support.RequestIdentity.trace;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.dto.AccountEvent;
import cn.resumei.repository.AuditRepository;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AuditService {
  private final AuditRepository repository;

  public AuditService(AuditRepository repository) {
    this.repository = repository;
  }

  public void record(String action, Object target) {
    repository.record(uid(), action, target.toString(), trace());
  }

  void recovered(long userId) {
    repository.record(userId, "重置密码", Long.toString(userId), trace());
  }

  public void denied(Long user, String path, String trace) {
    repository.record(user, "拒绝访问", path.substring(0, Math.min(120, path.length())), trace);
  }

  public List<AccountEvent> recentForUser() {
    return repository.recentForUser(uid());
  }
}
