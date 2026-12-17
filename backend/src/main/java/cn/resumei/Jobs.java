package cn.resumei;

import static cn.resumei.Core.*;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.time.*;
import java.util.*;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@TableName("rule_version")
class RuleVersion {
  @TableId(type = IdType.AUTO)
  public Long id;

  public String weights;
}

@Mapper
interface RuleMapper extends BaseMapper<RuleVersion> {}

@RestController
@RequestMapping("/api/v1")
class Jobs {
  final Core c;
  final RuleMapper rules;
  final Tasks tasks;

  Jobs(Core c, RuleMapper rules, Tasks tasks) {
    this.c = c;
    this.rules = rules;
    this.tasks = tasks;
  }

  static final String PUBLIC_FIELDS =
      "select j.id,j.status,v.id"
          + " versionId,v.title,v.category,v.city,v.low,v.high,v.original,v.profile,v.weights,v.version_no,co.name"
          + " company,j.created_at";
  static final String PUBLIC_FROM =
      "from job j join job_version v on j.current_version=v.id join company co on"
          + " co.id=j.company_id where j.status='OPEN' and co.status='APPROVED'";
  static final String PUBLIC = PUBLIC_FIELDS + " " + PUBLIC_FROM;

  static Map<String, Object> parse(Map<String, Object> row) {
    for (String k : List.of("weights", "profile")) row.put(k, json(val(row, k)));
    return row;
  }

  @GetMapping("/jobs")
  @Transactional(readOnly = true)
  Object jobs(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String city,
      @RequestParam(defaultValue = "0") int salary,
      @RequestParam(defaultValue = "new") String sort) {
    String keyword = "%" + q + "%";
    var result =
        Pages.read(
            c,
            page,
            size,
            PUBLIC_FIELDS,
            PUBLIC_FROM
                + " and (v.title like ? or co.name like ? or v.category like ?"
                + " or v.profile->>'$.skills' like ? or v.profile->>'$.bonus' like ?)"
                + " and v.city like ?"
                + " and v.high>=?",
            "pay".equals(sort) ? "v.high desc,j.id desc" : "j.id desc",
            null,
            "",
            keyword,
            keyword,
            keyword,
            keyword,
            keyword,
            "%" + city + "%",
            salary);
    result.items().forEach(Jobs::parse);
    if (page != null) {
      result
          .extra()
          .put(
              "cities",
              c.db.queryForList(
                  "select distinct v.city " + PUBLIC_FROM + " order by v.city", String.class));
      result
          .extra()
          .put(
              "directions",
              c.db.queryForList(
                  "select v.category "
                      + PUBLIC_FROM
                      + " and v.category<>'' group by v.category order by max(j.id) desc limit 5",
                  String.class));
    }
    return result.response();
  }

  @GetMapping("/jobs/{id}")
  Object detail(@PathVariable long id) {
    var job = parse(c.one(PUBLIC + " and j.id=?", id));
    if (is("CANDIDATE")) {
      var application =
          c.find("select id,status from application where job_id=? and candidate_id=?", id, uid());
      if (application != null) job.put("application", application);
    }
    c.db.update(
        "insert into job_view(job_id,version_id,visitor) values(?,?,?)",
        id,
        job.get("versionId"),
        is("CANDIDATE") ? uid() : null);
    return job;
  }

  @PostMapping("/companies/review-requests")
  @Transactional
  void company(@RequestBody JsonNode b) {
    role("EMPLOYER");
    var existing = c.find("select * from company where owner=? for update", uid());
    String name = req(b, "name", 120), description = req(b, "description", 2000);
    if (existing == null)
      c.insert(
          "insert into company(owner,name,description,status) values(?,?,?,'PENDING')",
          uid(),
          name,
          description);
    else
      conflict(
          c.db.update(
                  "update company set name=?,description=?,status='PENDING',note=null where owner=?"
                      + " and status='REJECTED'",
                  name,
                  description,
                  uid())
              == 1);
    c.audit("企业申请", uid());
  }

  long employer() {
    role("EMPLOYER");
    var row = c.find("select id from company where owner=? and status='APPROVED'", uid());
    allow(row != null);
    return num(row, "id");
  }

  Map<String, Object> own(long job) {
    long co = employer();
    var row =
        c.find(
            "select j.* from job j join job_member jm on jm.job_id=j.id where j.id=? and"
                + " j.company_id=? and jm.user_id=? for update",
            job,
            co,
            uid());
    allow(row != null);
    return row;
  }

  @GetMapping("/employer/jobs")
  @Transactional(readOnly = true)
  Object mine(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String state) {
    var result =
        Pages.read(
            c,
            page,
            size,
            "select j.id,j.status,j.draft,j.note,j.current_version,(select count(*) from"
                + " application a where a.job_id=j.id and a.job_version=j.current_version)"
                + " applicationCount,v.id"
                + " versionId,v.title,v.category,v.city,v.low,v.high,v.original,v.profile,v.weights,v.state,v.version_no",
            "from job j join job_version v on v.id=coalesce(j.draft,j.current_version) join"
                + " job_member jm on jm.job_id=j.id where j.company_id=? and jm.user_id=?",
            "j.id desc",
            "case when j.status='CLOSED' or j.draft is null then j.status else v.state end",
            state.strip(),
            employer(),
            uid());
    result.items().forEach(Jobs::parse);
    return result.response();
  }

  static void weights(JsonNode w) {
    check(w.isArray() && w.size() == 4, "请配置四个维度");
    int total = 0;
    for (var n : w) {
      check(n.isInt() && n.asInt() >= 0 && n.asInt() <= 100, "权重应为 0 至 100 的整数");
      total += n.asInt();
    }
    check(total == 100, "四项权重合计需为 100%");
  }

  @GetMapping("/rules")
  Object defaults() {
    return json(
        rules.selectOne(
                new QueryWrapper<RuleVersion>()
                    .select("id", "weights")
                    .orderByDesc("id")
                    .last("limit 1"))
            .weights);
  }

  @PostMapping("/admin/rule-versions")
  @Transactional
  void rules(@RequestBody JsonNode b) {
    weights(b);
    var r = new RuleVersion();
    r.weights = b.toString();
    rules.insert(r);
    c.audit("调整默认权重", r.id);
  }

  @PostMapping("/jobs")
  @Transactional
  Object create(@RequestBody JsonNode b) {
    long co = employer(), id = b.path("id").asLong();
    if (id == 0) {
      id = c.insert("insert into job(company_id,status) values(?,'DRAFT')", co);
      c.db.update("insert into job_member values(?,?)", id, uid());
    }
    var j = own(id);
    conflict(j.get("draft") == null && !"CLOSED".equals(j.get("status")));
    long version =
        c.insert(
            "insert into job_version(job_id,version_no,state,rule_id) values(?,?,'DRAFT',(select"
                + " max(id) from rule_version))",
            id,
            1 + c.count("select count(*) from job_version where job_id=?", id));
    c.db.update("update job set draft=? where id=?", version, id);
    edit(version, b);
    return Map.of("id", id, "versionId", version);
  }

  @PutMapping("/job-versions/{id}")
  @Transactional
  void edit(@PathVariable long id, @RequestBody JsonNode b) {
    var j = own(c.count("select coalesce(max(job_id),0) from job_version where id=?", id));
    conflict(num(j, "draft") == id);
    var w = b.path("weights");
    weights(w);
    int low = b.path("low").asInt(), high = b.path("high").asInt();
    check(low > 0 && high >= low && high <= 10000000, "请核对月薪范围");
    var p = b.path("profile");
    check(p.isObject() && p.toString().length() <= 8000, "岗位画像格式无效");
    conflict(
        c.db.update(
                "update job_version set"
                    + " title=?,city=?,category=?,low=?,high=?,original=?,profile=?,weights=? where"
                    + " id=? and state='DRAFT'",
                req(b, "title", 120),
                req(b, "city", 80),
                req(b, "category", 60),
                low,
                high,
                req(b, "original", 12000),
                p.toString(),
                w.toString(),
                id)
            == 1);
    c.audit("编辑岗位版本", id);
  }

  @PostMapping("/jobs/{id}/extract")
  Object extract(@PathVariable long id) {
    var j = own(id);
    long v = num(j, "draft");
    var d = c.one("select original,state from job_version where id=?", v);
    conflict("DRAFT".equals(d.get("state")));
    return tasks.enqueue("JOB", v, "skills-v2:" + val(d, "original"));
  }

  @PostMapping("/jobs/{id}/transitions")
  @Transactional
  void transition(@PathVariable long id, @RequestBody JsonNode b) {
    var j = own(id);
    String next = str(b, "status"), old = val(j, "status");
    if (next.equals("PENDING")) {
      long v = num(j, "draft");
      var d = c.one("select * from job_version where id=?", v);
      var p = json(val(d, "profile"));
      var w = json(val(d, "weights"));
      check(
          w.get(0).asInt() == 0
              || (!p.path("skillsRequired").asBoolean() && !str(p, "skills").isBlank())
              || !str(p, "bonus").isBlank(),
          "技能维度没有软评分项，请填写技能、取消硬条件或调整权重");
      check(p.path("months").asInt() >= 0 && p.path("months").asInt() <= 720, "请核对经验目标");
      check(
          Matching.split(str(p, "skills") + "，" + str(p, "bonus") + "，" + str(p, "projects")).size()
              <= 60,
          "请将技能与职责控制在 60 项内");
      check(
          Collections.disjoint(Matching.split(str(p, "skills")), Matching.split(str(p, "bonus"))),
          "同一技能不能同时设为必备和加分项");
      check(w.get(1).asInt() == 0 || !str(p, "projects").isBlank(), "请确认项目职责");
      check(
          w.get(2).asInt() == 0 || p.path("months").asInt() > 0 || !str(p, "projects").isBlank(),
          "请确认经验要求");
      conflict(
          c.db.update("update job_version set state='PENDING' where id=? and state='DRAFT'", v)
              == 1);
      c.db.update("update job set note=null where id=?", id);
    } else {
      conflict(
          Set.of("OPEN:PAUSED", "PAUSED:OPEN", "OPEN:CLOSED", "PAUSED:CLOSED")
                  .contains(old + ":" + next)
              && j.get("draft") == null);
      c.db.update("update job set status=? where id=?", next, id);
    }
    c.audit("岗位" + next, id);
  }

  @GetMapping("/admin/reviews")
  @Transactional(readOnly = true)
  Object pending(
      @RequestParam(required = false) Integer page, @RequestParam(defaultValue = "10") int size) {
    if (page != null) {
      var result =
          Pages.read(
              c,
              page,
              size,
              "select *",
              """
from (
  select 'company' kind,id,name,description,null title,null company,null original,null city,null low,null high,null category,null profile,null weights
    from company where status='PENDING'
  union all
  select 'job',v.id,null,null,v.title,co.name,v.original,v.city,v.low,v.high,v.category,cast(v.profile as char),cast(v.weights as char)
    from job_version v join job j on v.job_id=j.id join company co on co.id=j.company_id where v.state='PENDING'
) queue
""",
              "kind,id",
              null,
              "");
      for (var row : result.items()) if ("job".equals(row.get("kind"))) parse(row);
      return result;
    }
    return Map.of(
        "companies",
        c.db.queryForList("select * from company where status='PENDING'"),
        "jobs",
        c
            .db
            .queryForList(
                "select v.*,co.name company from job_version v join job j on v.job_id=j.id join"
                    + " company co on co.id=j.company_id where v.state='PENDING'")
            .stream()
            .map(Jobs::parse)
            .toList());
  }

  @PostMapping("/admin/reviews")
  @Transactional
  void review(@RequestBody JsonNode b) {
    long id = b.path("id").asLong();
    String kind = str(b, "kind"), note = str(b, "note");
    boolean pass = b.path("approve").asBoolean();
    check(
        b.path("approve").isBoolean() && (pass || !note.isEmpty()) && note.length() <= 500,
        "请填写退回意见");
    if (kind.equals("company")) {
      conflict(
          c.db.update(
                  "update company set status=?,note=? where id=? and status='PENDING'",
                  pass ? "APPROVED" : "REJECTED",
                  note,
                  id)
              == 1);
      c.db.update(
          "update user_account set auth_version=auth_version+1 where id=(select owner from company"
              + " where id=?)",
          id);
    } else {
      check(kind.equals("job"), "类型错误");
      var j = c.one("select id,current_version from job where draft=? for update", id);
      conflict(
          c.db.update(
                  "update job_version set state=? where id=? and state='PENDING'",
                  pass ? "PUBLISHED" : "DRAFT",
                  id)
              == 1);
      if (pass) {
        c.db.update(
            "update job set current_version=draft,draft=null,status='OPEN',note=? where id=?",
            note,
            j.get("id"));
        if (tasks.models.ready("bailian")) tasks.enqueue("WARM_JOB", id, "v1");
      } else c.db.update("update job set note=? where id=?", note, j.get("id"));
    }
    c.db.update(
        "insert into review_record(actor,kind,target,decision,note) values(?,?,?,?,?)",
        uid(),
        kind,
        id,
        pass ? "APPROVED" : "REJECTED",
        note);
    c.audit("审核" + kind, id);
  }

  @GetMapping("/admin/audits")
  @Transactional(readOnly = true)
  Object audits(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q) {
    return Pages.logs(c, page, size, q, "audit_log", "actor,action,target,trace");
  }

  @GetMapping("/admin/model-calls")
  @Transactional(readOnly = true)
  Object calls(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String q) {
    return Pages.logs(
        c,
        page,
        size,
        q,
        "model_call_log",
        "provider,model,purpose,trace,elapsed_ms,status,tokens,digest");
  }
}
