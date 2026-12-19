package cn.resumei.repository;

import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {
  private final JdbcStore store;

  public AccountRepository(JdbcStore store) {
    this.store = store;
  }

  public Map<String, Object> sessionUser(long user) {
    return store.find(
        "select id,username,role,enabled,must_change,auth_version from user_account where id=?",
        user);
  }

  public int expireAttempts(long before) {
    return store.db.update("delete from auth_attempt where expires<?", before);
  }

  public long adminCount() {
    return store.count("select count(*) from user_account where role='ADMIN'");
  }

  public int createAdmin(String hash) {
    return store.db.update(
        "insert into user_account(username,password_hash,role,must_change)"
            + " values('admin',?,'ADMIN',true)",
        hash);
  }

  public int recordAttempt(String bucket, long expires, long now) {
    return store.db.update(
        "insert into auth_attempt values(?,1,?) on duplicate key update"
            + " hits=if(expires<=?,1,hits+1), expires=if(expires<=?,?,expires)",
        bucket,
        expires,
        now,
        now,
        expires);
  }

  public long attempts(String bucket) {
    return store.count("select hits from auth_attempt where bucket=?", bucket);
  }

  public int replaceRecovery(long user, String digest) {
    return store.db.update(
        "insert into account_recovery values(?,?) on duplicate key update digest=?",
        user,
        digest,
        digest);
  }

  public long register(String username, String passwordHash, String role) {
    return store.insert(
        "insert into user_account(username,password_hash,role) values(?,?,?)",
        username,
        passwordHash,
        role);
  }

  public Map<String, Object> byUsername(String username) {
    return store.find("select * from user_account where username=?", username);
  }

  public int clearAttempts(String bucket) {
    return store.db.update("delete from auth_attempt where bucket=?", bucket);
  }

  public Map<String, Object> companyForOwner(long owner) {
    return store.find("select * from company where owner=?", owner);
  }

  public int incrementRevision(long user) {
    return store.db.update("update user_account set auth_version=auth_version+1 where id=?", user);
  }

  public int deleteSessions(String principal) {
    return store.db.update("delete from SPRING_SESSION where PRINCIPAL_NAME=?", principal);
  }

  public Map<String, Object> lockByRecovery(String username, String digest) {
    return store.find(
        "select u.id from user_account u join account_recovery r on r.user_id=u.id where"
            + " username=? and digest=? and enabled=1 for update",
        username,
        digest);
  }

  public int changePassword(String hash, long user) {
    return store.db.update(
        "update user_account set password_hash=?,must_change=0 where id=?", hash, user);
  }

  public Map<String, Object> lockCredentials(long user) {
    return store.one("select password_hash from user_account where id=? for update", user);
  }
}
