package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/tasks")
class Tasks {
  final Core c;
  final Models models;
  final Matching matching;
  final TransactionTemplate tx;
  final Semaphore workers = new Semaphore(4);
  static final Pattern forbidden =
      Pattern.compile("性别|婚|育|怀孕|民族|宗教|户籍|年龄|生孩|小孩|女朋友|男朋友|孩子|政治|籍贯|残疾|星座|种族|父母|家庭|男女|伴侣|健康|性取向");

  Tasks(Core c, Models models, Matching matching, TransactionTemplate tx) {
    this.c = c;
    this.models = models;
    this.matching = matching;
    this.tx = tx;
  }

  Map<String, Object> enqueue(String kind, long id, String input) {
    String key =
        sha(
            uid()
                + ":"
                + kind
                + ":"
                + id
                + ":"
                + input
                + ":"
                + c.db.queryForList(
                    "select provider,updated_at,suffix from model_config order by provider"));
    var old = c.find("select id,status from ai_task where dedupe=?", key);
    if (old == null) {
      c.db.update(
          "insert ignore into ai_task(owner,kind,target,dedupe,status) values(?,?,?,?,'WAITING')",
          uid(),
          kind,
          id,
          key);
    } else if (val(old, "status").equals("FAILED"))
      c.db.update(
          "update ai_task set status='WAITING',attempts=0,error=null where dedupe=? and"
              + " status='FAILED'",
          key);
    if (!kind.startsWith("WARM_"))
      ((org.springframework.web.context.request.ServletRequestAttributes)
              org.springframework.web.context.request.RequestContextHolder
                  .currentRequestAttributes())
          .getResponse()
          .setStatus(202);
    return new HashMap<>(Map.of("taskId", c.count("select id from ai_task where dedupe=?", key)));
  }

  @GetMapping("/{id}")
  Object read(@PathVariable long id) {
    var r =
        c.one(
            "select id,kind,target,status,error,result from ai_task where id=? and owner=? and"
                + " (kind<>'ASSESSMENT' or exists (select 1 from match_report m join application a"
                + " on a.id=m.application_id join job_member jm on jm.job_id=a.job_id join job j on"
                + " j.id=a.job_id join company co on co.id=j.company_id where m.id=ai_task.target"
                + " and jm.user_id=ai_task.owner and co.status='APPROVED'))",
            id,
            uid());
    if (r.get("result") != null) r.put("result", json(c.open(r.get("result"))));
    return r;
  }

  @Scheduled(fixedDelay = 650)
  void tick() {
    if (!workers.tryAcquire()) return;
    var job =
        c.find(
            "select * from ai_task where status='WAITING' or (status='RUNNING' and"
                + " updated_at<now()-interval 8 minute) order by id limit 1");
    if (job == null
        || c.db.update(
                "update ai_task set status='RUNNING',attempts=attempts+1,updated_at=now() where"
                    + " id=? and attempts=?",
                job.get("id"),
                job.get("attempts"))
            != 1) {
      workers.release();
      return;
    }
    Thread.startVirtualThread(
        () -> {
          long id = num(job, "id"), target = num(job, "target"), attempt = num(job, "attempts") + 1;
          try {
            var result = run(val(job, "kind"), target, "task-" + id);
            tx.executeWithoutResult(
                t -> {
                  conflict(
                      c.db.update(
                              "update ai_task set"
                                  + " status='DONE',result=?,error=null,updated_at=now() where id=?"
                                  + " and attempts=?",
                              c.seal(result.toString()),
                              id,
                              attempt)
                          == 1);
                  if ("QUESTIONS".equals(job.get("kind")))
                    for (var q : result)
                      c.insert(
                          "insert into interview_question(report,draft,status) values(?,?,'DRAFT')",
                          target,
                          q.toString());
                });
          } catch (Exception e) {
            boolean retry =
                attempt < 3
                    && e instanceof Problem p
                    && (p.code == 502 || p.code == 503 || p.code == 429)
                    && !p.getMessage().contains("未配置");
            String msg = e instanceof Problem ? e.getMessage() : "任务处理失败";
            c.db.update(
                "update ai_task set status=?,error=?,updated_at=now() where id=? and attempts=?",
                retry ? "WAITING" : "FAILED",
                msg,
                id,
                attempt);
            if (!retry && "MATCH".equals(job.get("kind")))
              c.db.update(
                  "update match_report set status='ERROR' where id=? and status='WAITING'", target);
          } finally {
            workers.release();
          }
        });
  }

  JsonNode run(String kind, long id, String trace) {
    if (kind.equals("MATCH")) return matching.calculate(id, trace);
    if (kind.startsWith("WARM_")) {
      List<String> texts = new ArrayList<>();
      if (kind.equals("WARM_JOB")) {
        var p = json(val(c.one("select profile from job_version where id=?", id), "profile"));
        for (String field : List.of("skills", "bonus", "projects"))
          texts.addAll(Matching.split(str(p, field)));
      } else {
        var fields =
            json(
                c.open(
                    c.one("select fields from resume_version where id=? and confirmed=true", id)
                        .get("fields")));
        for (var f : Matching.of(fields, "技能项目工作")) texts.add(str(f, "text"));
      }
      models.vectors(texts, trace, true);
      return obj().put("count", texts.size());
    }
    if (kind.equals("JOB")) {
      var r = c.one("select original from job_version where id=?", id);
      var p =
          models.chat(
              "岗位画像",
              "输出 JSON 示例"
                  + " {\"skills\":\"必备技能，逗号分隔\",\"bonus\":\"加分技能\",\"degree\":\"本科\",\"certificate\":\"\",\"months\":12,\"city\":\"\",\"salary\":\"\",\"projects\":\"职责关键词，逗号分隔\",\"suggestions\":\"指出职责重复、矛盾和模糊点\"}。技能和加分项请逐项保留技术名，去掉熟悉、掌握等引导语，不能合并多个技能，不能补充原文没有的要求。未提及用空串或0。",
              val(r, "original"),
              trace);
      if (!p.path("skills").isTextual()
          || !p.path("months").isInt()
          || !p.path("projects").isTextual()) throw new Problem(502, "画像返回结构无效");
      return p;
    }
    if (kind.equals("RESUME")) {
      var blocks =
          json(
              c.open(
                  c.one(
                          "select original from resume r join resume_version v on r.id=v.resume_id"
                              + " where v.id=?",
                          id)
                      .get("original")));
      var safe = arr();
      for (var block : blocks) safe.add(mask(block.asText()));
      var out = arr();
      var allowed = Resumes.KINDS;
      var result =
          models.chat(
              "简历提取",
              "按从1起的文本块序号提取。每条 text"
                  + " 需为块内唯一、连续的逐字原文，重复短词请带上相邻上下文。注意从项目和工作描述保留实际使用的技术栈与别名，不能将否定表述或学习计划当作已掌握技能。按类型分开提取，禁止把整页当技能。项目保留真实职责，工作包含日期范围，岗位和薪资仅提取明确求职意向，缺失则跳过。类型限"
                  + " "
                  + allowed
                  + "。JSON 示例 {\"fields\":[{\"kind\":\"技能\",\"text\":\"Java\",\"block\":1}]}。",
              safe.toString(),
              trace);
      if (!result.path("fields").isArray()) throw new Problem(502, "解析结构无效");
      for (var f : result.path("fields")) {
        int i = f.path("block").asInt() - 1;
        String text = str(f, "text"), src = blocks.path(i).asText("");
        if (!text.isBlank()
            && text.length() <= 1000
            && allowed.contains(str(f, "kind"))
            && src.contains(text)
            && src.indexOf(text) == src.lastIndexOf(text)
            && out.size() < 80)
          out.addObject().put("kind", str(f, "kind")).put("text", text).put("block", i + 1);
      }
      return out;
    }
    if (kind.equals("ASSESSMENT")) {
      var data =
          c.one(
              "select v.title,v.category,v.original,v.profile,r.fields from match_report m join"
                  + " job_version v on m.job_version=v.id join resume_version r on"
                  + " r.id=m.resume_version where m.id=?",
              id);
      return AiScoring.assess(models, data, json(c.open(data.get("fields"))), trace);
    }
    if (kind.equals("QUESTIONS")) {
      var r = c.one("select details,resume_version from match_report where id=?", id);
      var d = json(val(r, "details"));
      var permitted = new HashSet<String>();
      for (var it : d.path("items")) permitted.add(str(it, "id"));
      var input = obj();
      input.set("items", d.path("items"));
      var evidence = input.putArray("evidence");
      for (var ev :
          c.db.queryForList(
              "select id,quote from evidence where version_id=?", r.get("resume_version")))
        evidence.addObject().put("id", num(ev, "id")).put("quote", mask(c.open(ev.get("quote"))));
      var list =
          models.chat(
              "面试辅助",
              "分层生成技术能力、项目真实性与情境处理问题，每题引用真实要求编号。JSON 示例"
                  + " {\"questions\":[{\"ref\":\"J1\",\"type\":\"基础 ·"
                  + " 技术能力\",\"question\":\"问题\",\"focus\":\"考察点\",\"follow\":\"追问\"}]}",
              input.toString(),
              trace);
      var out = arr();
      for (var q : list.path("questions"))
        if (permitted.contains(str(q, "ref"))
            && !forbidden.matcher(q.toString()).find()
            && !str(q, "question").isEmpty()
            && !str(q, "focus").isEmpty()
            && !str(q, "follow").isEmpty()
            && out.size() < 10) out.add(q);
      if (out.isEmpty()) throw new Problem(502, "无符合要求的面试题");
      return out;
    }
    if (kind.equals("ANALYSIS")) {
      var data = val(c.one("select metrics from metric_snapshot where id=?", id), "metrics");
      var a =
          models.chat(
              "漏斗解读",
              "根据漏斗选择值得关注的一对相邻阶段。JSON 示例"
                  + " {\"index\":1,\"hypothesis\":\"简短待验证原因及验证方法，不提供数字、不声称趋势或因果\"}。index是前一阶段的索引，从0到3。",
              data,
              trace);
      String reason = str(a, "hypothesis");
      int index = a.path("index").asInt(-1);
      if (reason.matches("(?s).*[0-9%％].*") || reason.isEmpty() || index < 0 || index > 3)
        throw new Problem(502, "解读缺少有效指标依据");
      return obj().put("hypothesis", reason).put("index", index);
    }
    throw new Problem(400, "未知任务");
  }
}
