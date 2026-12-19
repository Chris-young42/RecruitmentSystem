package cn.resumei.repository;

import cn.resumei.dto.AccountEvent;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {
  private final JdbcStore store;

  public AuditRepository(JdbcStore store) {
    this.store = store;
  }

  public List<AccountEvent> recentForUser(long actor) {
    return store.db.query(
        """
        select action,created_at from audit_log where actor=?
         and action in ('登录','退出','退出全部设备','修改账户凭证','修改密码','重置密码','换发恢复码')
         order by id desc limit 5
        """,
        (rs, n) ->
            new AccountEvent(rs.getString("action"), rs.getTimestamp("created_at").toInstant()),
        actor);
  }

  public void record(Long actor, String action, String target, String trace) {
    store.db.update(
        "insert into audit_log(actor,action,target,trace) values(?,?,?,?)",
        actor,
        action,
        target,
        trace);
  }
}
