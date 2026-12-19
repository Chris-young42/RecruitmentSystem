package cn.resumei.repository;

import cn.resumei.dto.JobSearch;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;

@Repository
public class JobRepository {
  private final JdbcStore store;

  public JobRepository(JdbcStore store) {
    this.store = store;
  }

  static final String PUBLIC_FIELDS =
      "select j.id,j.status,v.id"
          + " versionId,v.title,v.category,v.city,v.low,v.high,v.original,v.profile,v.weights,v.version_no,co.name"
          + " company,j.created_at";
  private static final String PUBLIC_TABLES =
      "from job j join job_version v on j.current_version=v.id join company co on"
          + " co.id=j.company_id";
  private static final String VISIBLE = " where j.status='OPEN' and co.status='APPROVED'";
  private static final String PUBLIC_FROM = PUBLIC_TABLES + VISIBLE;
  static final String PUBLIC = PUBLIC_FIELDS + " " + PUBLIC_FROM;

  public List<String> cities() {
    return store.db.queryForList(
        "select distinct v.city " + PUBLIC_FROM + " order by v.city", String.class);
  }

  public List<String> directions() {
    return store.db.queryForList(
        "select v.category "
            + PUBLIC_FROM
            + " and v.category<>'' group by v.category order by max(j.id) desc limit 5",
        String.class);
  }

  public Map<String, Object> publicJob(long job) {
    return store.one(PUBLIC + " and j.id=?", job);
  }

  public Map<String, Object> existingApplication(long job, long user) {
    return store.find(
        "select id,status from application where job_id=? and candidate_id=?", job, user);
  }

  public int recordView(long job, long version, Long visitor) {
    return store.db.update(
        "insert into job_view(job_id,version_id,visitor) values(?,?,?)", job, version, visitor);
  }

  public Map<String, Object> lockCompany(long owner) {
    return store.find("select * from company where owner=? for update", owner);
  }

  public long createCompany(long owner, String name, String description) {
    return store.insert(
        "insert into company(owner,name,description,status) values(?,?,?,'PENDING')",
        owner,
        name,
        description);
  }

  public int resubmitCompany(String name, String description, long owner) {
    return store.db.update(
        "update company set name=?,description=?,status='PENDING',note=null where owner=?"
            + " and status='REJECTED'",
        name,
        description,
        owner);
  }

  public Map<String, Object> approvedCompany(long owner) {
    return store.find("select id from company where owner=? and status='APPROVED'", owner);
  }

  public Map<String, Object> lockMemberJob(long job, long company, long user) {
    return store.find(
        "select j.* from job j join job_member jm on jm.job_id=j.id where j.id=? and"
            + " j.company_id=? and jm.user_id=? for update",
        job,
        company,
        user);
  }

  public long createJob(long company) {
    return store.insert("insert into job(company_id,status) values(?,'DRAFT')", company);
  }

  public int addMember(long job, long user) {
    return store.db.update("insert into job_member values(?,?)", job, user);
  }

  public long createDraft(long job, long version) {
    return store.insert(
        "insert into job_version(job_id,version_no,state,rule_id) values(?,?,'DRAFT',(select"
            + " max(id) from rule_version))",
        job,
        version);
  }

  public long versionCount(long job) {
    return store.count("select count(*) from job_version where job_id=?", job);
  }

  public int attachDraft(long version, long job) {
    return store.db.update("update job set draft=? where id=?", version, job);
  }

  public long jobForVersion(long version) {
    return store.count("select coalesce(max(job_id),0) from job_version where id=?", version);
  }

  public int updateDraft(
      String title,
      String city,
      String category,
      int low,
      int high,
      String original,
      String profile,
      String weights,
      long version) {
    return store.db.update(
        "update job_version set"
            + " title=?,city=?,category=?,low=?,high=?,original=?,profile=?,weights=? where"
            + " id=? and state='DRAFT'",
        title,
        city,
        category,
        low,
        high,
        original,
        profile,
        weights,
        version);
  }

  public Map<String, Object> draftSource(long version) {
    return store.one("select original,state from job_version where id=?", version);
  }

  public Map<String, Object> version(long version) {
    return store.one("select * from job_version where id=?", version);
  }

  public int submitDraft(long version) {
    return store.db.update(
        "update job_version set state='PENDING' where id=? and state='DRAFT'", version);
  }

  public int clearNote(long job) {
    return store.db.update("update job set note=null where id=?", job);
  }

  public int changeStatus(String status, long job) {
    return store.db.update("update job set status=? where id=?", status, job);
  }

  public void lockPublicJob(long job) {
    store.one("select j.id " + PUBLIC_FROM + " and j.id=? for share", job);
  }

  public void saveBookmark(long candidate, long job) {
    store.db.update(
        "insert into job_bookmark(candidate_id,job_id) values(?,?) on duplicate key update"
            + " job_id=job_id",
        candidate,
        job);
  }

  public void removeBookmark(long candidate, long job) {
    store.db.update("delete from job_bookmark where candidate_id=? and job_id=?", candidate, job);
  }

  public boolean isSaved(long candidate, long job) {
    return store.count(
            "select count(*) from job_bookmark where candidate_id=? and job_id=?", candidate, job)
        > 0;
  }

  public long savedCount(long candidate) {
    return store.count(
        "select count(*) "
            + PUBLIC_TABLES
            + " join job_bookmark b on b.job_id=j.id "
            + VISIBLE
            + " and b.candidate_id=?",
        candidate);
  }

  public Pages search(JobSearch search, Long candidate) {
    String fields = PUBLIC_FIELDS;
    String tables = PUBLIC_TABLES;
    var args = new java.util.ArrayList<Object>();
    if (candidate != null) {
      fields += ", b.job_id is not null saved, a.id applicationId";
      tables +=
          (search.savedOnly() ? " join" : " left join")
              + " job_bookmark b on b.job_id=j.id and b.candidate_id=?"
              + " left join application a on a.job_id=j.id and a.candidate_id=?";
      args.add(candidate);
      args.add(candidate);
    }
    var where = new StringBuilder(VISIBLE);
    if (!search.q().isBlank()) {
      where.append(
          " and (v.title like ? or co.name like ? or v.category like ?"
              + " or v.profile->>'$.skills' like ? or v.profile->>'$.bonus' like ?)");
      for (int i = 0; i < 5; i++) args.add("%" + search.q().strip() + "%");
    }
    if (!search.city().isBlank()) {
      where.append(" and v.city like ?");
      args.add("%" + search.city().strip() + "%");
    }
    if (search.salary() > 0) {
      where.append(" and v.high>=?");
      args.add(search.salary());
    }
    String order =
        "pay".equals(search.sort())
            ? "v.high desc,j.id desc"
            : search.savedOnly() ? "b.created_at desc,j.id desc" : "j.id desc";
    return Pages.read(
        store,
        search.page(),
        search.size(),
        fields,
        tables + where,
        order,
        null,
        "",
        args.toArray());
  }

  public Pages mine(Integer page, int size, String state, long company, long userId) {
    var result =
        Pages.read(
            store,
            page,
            size,
            "select j.id,j.status,j.draft,j.note,j.current_version,(select count(*) from"
                + " application a where a.job_id=j.id and a.job_version=j.current_version)"
                + " applicationCount,(select count(*) from application a where a.job_id=j.id and"
                + " a.job_version=j.current_version and a.status='APPLIED') screeningCount, (select"
                + " count(*) from application a where a.job_id=j.id and"
                + " a.job_version=j.current_version and a.status='SCHEDULED') scheduledCount, v.id"
                + " versionId,v.title,v.category,v.city,v.low,v.high,v.original,v.profile,v.weights,v.state,v.version_no",
            "from job j join job_version v on v.id=coalesce(j.draft,j.current_version) join"
                + " job_member jm on jm.job_id=j.id where j.company_id=? and jm.user_id=?",
            "j.id desc",
            "case when j.status='CLOSED' or j.draft is null then j.status else v.state end",
            state.strip(),
            company,
            userId);
    return result;
  }
}
