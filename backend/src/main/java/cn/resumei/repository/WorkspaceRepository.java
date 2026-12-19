package cn.resumei.repository;

import cn.resumei.dto.Worklist.Interview;
import cn.resumei.dto.Worklist.Queue;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class WorkspaceRepository {
  private static final String FROM_APPLICATION =
      " from application a join job j on j.id=a.job_id join company co on co.id=j.company_id ";
  private final JdbcStore store;

  public WorkspaceRepository(JdbcStore store) {
    this.store = store;
  }

  public record Stage(String status, long count, long firstId) {}

  public List<Stage> stages(boolean own, long userId) {
    return store.db.query(
        "select a.status,count(*) amount,min(a.id) first_id"
            + FROM_APPLICATION
            + "where "
            + ApplicationRepository.scope(own)
            + " group by a.status",
        (rs, n) -> new Stage(rs.getString("status"), rs.getLong("amount"), rs.getLong("first_id")),
        userId);
  }

  public Queue verification(boolean own, long userId) {
    return store.db.queryForObject(
        "select count(*) amount,min(a.id) first_id " + ApplicationRepository.todo(own),
        (rs, n) -> new Queue(rs.getLong("amount"), rs.getObject("first_id", Long.class)),
        own ? "REQUEST" : "REPLY",
        userId);
  }

  // Interview times are Shanghai wall times, stored as ISO local date-time strings.
  public List<Interview> interviews(boolean own, long userId, LocalDateTime now) {
    String sql =
        "select a.id,v.title,co.name,i.scheduled,i.mode, (i.scheduled < ?) past"
            + FROM_APPLICATION
            + "join job_version v on a.job_version=v.id join interview i on i.application_id=a.id "
            + "where a.status='SCHEDULED' and "
            + ApplicationRepository.scope(own)
            + " order by past, if(past, null, i.scheduled), i.scheduled desc, a.id limit 3";
    return store.db.query(
        sql,
        (rs, n) ->
            new Interview(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("name"),
                rs.getString("scheduled"),
                rs.getString("mode"),
                rs.getBoolean("past")),
        now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
        userId);
  }
}
