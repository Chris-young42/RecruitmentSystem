package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
class Metrics {
  final Core c;
  final Tasks tasks;

  Metrics(Core c, Tasks tasks) {
    this.c = c;
    this.tasks = tasks;
  }

  @GetMapping("/funnel")
  Object funnel(
      @RequestParam LocalDate from,
      @RequestParam LocalDate to,
      @RequestParam(defaultValue = "") String company,
      @RequestParam(defaultValue = "") String category) {
    check(!to.isBefore(from), "请检查日期");
    var end = to.plusDays(1);
    String sql =
        """
with versions as (
select v.id from job_version v join job j on v.job_id=j.id join company co on j.company_id=co.id
where co.name like ? and v.category like ?),
views as (select w.* from job_view w join versions v on v.id=w.version_id where w.created_at<?),
first_view as (select job_id,visitor,min(created_at) seen from views where visitor is not null group by job_id,visitor),
apps as (
select a.id,a.job_id,a.candidate_id,a.created_at,
min(if(e.to_status='SCREENED',e.occurred_at,null)) screened,
min(if(e.to_status='SCHEDULED',e.occurred_at,null)) scheduled,
min(if(e.from_status='SCHEDULED' and e.to_status in ('PASSED','REJECTED'),e.occurred_at,null)) interviewed,
min(if(e.to_status='HIRED',e.occurred_at,null)) hired,
min(if(e.to_status in ('SCREENED','REJECTED'),e.occurred_at,null)) processed,
min(if(e.to_status='WITHDRAWN',e.occurred_at,null)) withdrawn
from application a join versions v on v.id=a.job_version join application_event e on a.id=e.application_id and e.occurred_at<?
group by a.id),
cohort as (select f.job_id,f.visitor,a.id,a.screened,a.scheduled,a.hired from first_view f left join apps a
on f.job_id=a.job_id and f.visitor=a.candidate_id and f.seen<=a.created_at where f.seen>=?)
select (select count(*) from views where created_at>=?) views,
(select count(distinct visitor) from views where created_at>=?) visitors,
(select count(*) from apps where created_at>=?) applications,
(select count(*) from apps where screened>=?) screened,
(select count(*) from apps where scheduled>=?) scheduled,
(select count(*) from apps where interviewed>=?) interviewed,
(select count(*) from apps where hired>=?) hired,
(select count(*) from apps a where a.created_at>=? and not exists(select 1 from first_view f where f.job_id=a.job_id and f.visitor=a.candidate_id and f.seen<=a.created_at)) untracked,
(select round(avg(timestampdiff(second,created_at,processed))/3600,2) from apps where created_at>=?) hours,
(select count(*) from apps where created_at>=? and processed is null and withdrawn is null) pending,
count(*) c0,count(id) c1,count(screened) c2,count(scheduled) c3,count(hired) c4 from cohort
""";
    var r =
        c.one(
            sql,
            "%" + company + "%",
            "%" + category + "%",
            end,
            end,
            from,
            from,
            from,
            from,
            from,
            from,
            from,
            from,
            from,
            from,
            from);
    var metrics = om.<ObjectNode>valueToTree(r);
    metrics
        .put("from", from.toString())
        .put("to", to.toString())
        .put("company", company)
        .put("category", category)
        .put("queryVersion", "1");
    metrics.put(
        "snapshotId",
        c.insert(
            "insert into metric_snapshot(owner,metrics) values(?,?)", uid(), metrics.toString()));
    return metrics;
  }

  @PostMapping("/metric-snapshots/{id}/analysis")
  Object analysis(@PathVariable long id) {
    var r = c.one("select metrics from metric_snapshot where id=? and owner=?", id, uid());
    return tasks.enqueue("ANALYSIS", id, val(r, "metrics"));
  }
}
