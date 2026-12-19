package cn.resumei.repository;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class ModelRepository {
  private final JdbcStore store;

  public ModelRepository(JdbcStore store) {
    this.store = store;
  }

  public List<Map<String, Object>> summaries() {
    return store.db.queryForList(
        "select provider,suffix,workspace,region,updated_at from model_config");
  }

  public int save(String provider, String secret, String suffix, String workspace, String region) {
    return store.db.update(
        "replace into model_config(provider,ciphertext,suffix,workspace,region) values(?,?,?,?,?)",
        provider,
        secret,
        suffix,
        workspace,
        region);
  }

  public int delete(String provider) {
    return store.db.update("delete from model_config where provider=?", provider);
  }

  public long configured(String provider) {
    return store.count("select count(*) from model_config where provider=?", provider);
  }

  public Map<String, Object> configuration(String provider) {
    return store.find("select * from model_config where provider=?", provider);
  }

  public int recordCall(
      String provider,
      String model,
      String purpose,
      String trace,
      long elapsed,
      String status,
      int tokens,
      String digest) {
    return store.db.update(
        "insert into model_call_log(provider,model,purpose,trace,elapsed_ms,status,tokens,digest)"
            + " values(?,?,?,?,?,?,?,?)",
        provider,
        model,
        purpose,
        trace,
        elapsed,
        status,
        tokens,
        digest);
  }

  public Map<String, Object> embedding(String key) {
    return store.find("select vec from text_embedding where cache_key=?", key);
  }

  public int saveEmbedding(String key, byte[] vector) {
    return store.db.update(
        "insert ignore into text_embedding(cache_key,vec) values(?,?)", key, vector);
  }
}
