package cn.resumei.repository;

import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class ResumeRepository {
  private final JdbcStore store;

  public ResumeRepository(JdbcStore store) {
    this.store = store;
  }

  public long create(long owner, String title, String key, String digest, String original) {
    return store.insert(
        "insert into resume(owner,title,file_key,digest,original) values(?,?,?,?,?)",
        owner,
        title,
        key,
        digest,
        original);
  }

  public long firstVersion(long resume, String fields) {
    return store.insert(
        "insert into resume_version(resume_id,version_no,fields) values(?,1,?)", resume, fields);
  }

  public Map<String, Object> ownedFile(long owner, long resume) {
    return store.one(
        "select file_key from resume where owner=? and id=? and file_key is not null",
        owner,
        resume);
  }

  public Map<String, Object> ownedVersion(long version, long owner) {
    return store.one(
        "select v.*,r.original,r.title,substring_index(r.file_key,'.',-1) fileType from"
            + " resume_version v join resume r on v.resume_id=r.id where v.id=? and r.owner=?",
        version,
        owner);
  }

  public Map<String, Object> lockResume(long id) {
    return store.one("select id from resume where id=? for update", id);
  }

  public long createVersion(long resume, long number) {
    return store.insert(
        "insert into resume_version(resume_id,version_no) values(?,?)", resume, number);
  }

  public long versionCount(long resume) {
    return store.count("select count(*) from resume_version where resume_id=?", resume);
  }

  public long addEvidence(
      long version, String kind, int block, int start, int end, String quote, String source) {
    return store.insert(
        "insert into evidence(version_id,field_name,block_no,start_pos,end_pos,quote,source)"
            + " values(?,?,?,?,?,?,?)",
        version,
        kind,
        block,
        start,
        end,
        quote,
        source);
  }

  public int confirm(String fields, long version) {
    return store.db.update(
        "update resume_version set fields=?,confirmed=true where id=? and confirmed=false",
        fields,
        version);
  }

  public Object list(long userId, Integer page, int size, String state, boolean options) {
    String scope = "from resume r join resume_version v on r.id=v.resume_id where r.owner=?";
    if (options)
      return store.db.queryForList(
          "select v.id,r.title,v.version_no,(select group_concat(distinct e.field_name order by"
              + " e.field_name) from evidence e where e.version_id=v.id) fieldKinds "
              + scope
              + " and v.confirmed=true order by v.id desc",
          userId);
    return Pages.read(
            store,
            page,
            size,
            "select r.id resumeId,r.title,r.file_key is not null"
                + " hasFile,substring_index(r.file_key,'.',-1)"
                + " fileType,v.id,v.version_no,v.confirmed,v.created_at, (select count(*) from"
                + " evidence e where e.version_id=v.id) evidenceCount, (select"
                + " group_concat(distinct e.field_name order by e.field_name) from evidence e where"
                + " e.version_id=v.id) fieldKinds, (select count(*) from application a where"
                + " a.resume_version=v.id and a.candidate_id=r.owner) applicationCount",
            scope,
            "v.id desc",
            "if(v.confirmed,'已确认','待校对')",
            state.strip(),
            userId)
        .response();
  }
}
