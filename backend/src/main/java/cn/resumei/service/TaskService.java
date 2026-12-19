package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.repository.TaskRepository;
import cn.resumei.support.DataCipher;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class TaskService {
  private final TaskRepository repository;
  private final DataCipher cipher;
  private final ModelService models;
  static final Pattern forbidden =
      Pattern.compile("性别|婚|育|怀孕|民族|宗教|户籍|年龄|生孩|小孩|女朋友|男朋友|孩子|政治|籍贯|残疾|星座|种族|父母|家庭|男女|伴侣|健康|性取向");

  public TaskService(DataCipher cipher, TaskRepository repository, ModelService models) {
    this.cipher = cipher;
    this.repository = repository;
    this.models = models;
  }

  boolean modelReady(String provider) {
    return models.ready(provider);
  }

  Map<String, Object> enqueue(String kind, long id, String input) {
    String key =
        sha(uid() + ":" + kind + ":" + id + ":" + input + ":" + repository.modelRevisions());
    var old = repository.byKey(key);
    if (old == null) {
      repository.enqueue(uid(), kind, id, key);
    } else if (val(old, "status").equals("FAILED")) repository.retry(key);
    return new HashMap<>(Map.of("taskId", repository.taskId(key)));
  }

  public Object read(long id) {
    var r = repository.ownedTask(id, uid());
    if (r.get("result") != null) r.put("result", json(cipher.open(r.get("result"))));
    return r;
  }

  JsonNode run(String kind, long id, String trace) {

    if (kind.startsWith("WARM_")) {
      List<String> texts = new ArrayList<>();
      if (kind.equals("WARM_JOB")) {
        var p = json(val(repository.jobProfile(id), "profile"));
        for (String field : List.of("skills", "bonus", "projects"))
          texts.addAll(MatchingService.split(str(p, field)));
      } else {
        var fields = json(cipher.open(repository.confirmedFields(id).get("fields")));
        for (var f : MatchingService.of(fields, "技能项目工作")) texts.add(str(f, "text"));
      }
      models.vectors(texts, trace, true);
      return obj().put("count", texts.size());
    }
    if (kind.equals("JOB")) {
      var r = repository.jobSource(id);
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
      var blocks = json(cipher.open(repository.resumeSource(id).get("original")));
      var safe = arr();
      for (var block : blocks) safe.add(mask(block.asText()));
      var out = arr();
      var allowed = ResumeService.KINDS;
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
      var data = repository.assessmentInput(id);
      return AiScoring.assess(models, data, json(cipher.open(data.get("fields"))), trace);
    }
    if (kind.equals("QUESTIONS")) {
      var r = repository.questionInput(id);
      var d = json(val(r, "details"));
      var permitted = new HashSet<String>();
      for (var it : d.path("items")) permitted.add(str(it, "id"));
      var input = obj();
      input.set("items", d.path("items"));
      var evidence = input.putArray("evidence");
      for (var ev : repository.evidence(num(r, "resume_version")))
        evidence
            .addObject()
            .put("id", num(ev, "id"))
            .put("quote", mask(cipher.open(ev.get("quote"))));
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
      var data = val(repository.snapshot(id), "metrics");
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
