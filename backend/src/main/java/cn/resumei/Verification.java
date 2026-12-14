package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.apache.pdfbox.Loader;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/applications/{id}/verification")
class Verification {
  final Core c;
  final Pipeline pipeline;
  static final Map<String, String> actions =
      Map.of("REQUEST", "请求补充", "REPLY", "提交补充", "PASS", "确认符合", "FAIL", "确认不符合", "REOPEN", "重新核实");

  Verification(Core c, Pipeline pipeline) {
    this.c = c;
    this.pipeline = pipeline;
  }

  static List<Map<String, Object>> history(Core c, long id) {
    var rows =
        c.db.queryForList(
            """
            select id, report_id, item_code, requirement, actor, action, note, file_type, created_at
            from verification_event where application_id=? order by id
            """,
            id);
    for (var row : rows) {
      String note = c.open(row.get("note"));
      boolean own = num(row, "actor") == uid();
      row.put("note", own ? note : mask(note));
      if (!is("EMPLOYER") || "REPLY".equals(row.get("action"))) row.remove("actor");
    }
    return rows;
  }

  static boolean allowed(String last, String action, boolean employer) {
    if (!employer) return last.equals("REQUEST") && action.equals("REPLY");
    if (last.equals("PASS") || last.equals("FAIL")) return action.equals("REOPEN");
    return action.equals("PASS")
        || action.equals("FAIL")
        || (action.equals("REQUEST") && !last.equals("REQUEST"));
  }

  @PostMapping
  @Transactional
  Object record(
      @PathVariable long id,
      @RequestParam long reportId,
      @RequestParam String item,
      @RequestParam long previousId,
      @RequestParam String action,
      @RequestParam String note,
      @RequestParam(defaultValue = "false") boolean share,
      @RequestParam(required = false) MultipartFile file)
      throws Exception {
    boolean employer = is("EMPLOYER");
    if (!employer) role("CANDIDATE");
    allow(employer ? !"REPLY".equals(action) : "REPLY".equals(action));
    check(actions.containsKey(action), "无效的核实操作");
    note = note.strip();
    check(!note.isEmpty() && note.length() <= 1000, "请填写 1 至 1000 字的说明或依据");
    if (action.equals("REQUEST"))
      check(!Tasks.forbidden.matcher(note.replace("教育", "")).find(), "请仅请求与岗位能力有关的材料");
    boolean attached = file != null && !file.isEmpty();
    if (attached) check(!employer && share, "请确认已遮盖个人信息并同意分享附件");
    var app = pipeline.lockActive(id);
    conflict(num(app, "report_id") == reportId);
    var r =
        c.one(
            "select details,status from match_report where id=? and application_id=?",
            reportId,
            id);
    conflict(r.get("details") != null && !"WAITING".equals(r.get("status")));
    JsonNode target = null;
    for (var it : json(val(r, "details")).path("items"))
      if (str(it, "id").equals(item)
          && it.path("dimension").asInt() == -1
          && ("待核实".equals(str(it, "judgment")) || it.has("verificationId"))) target = it;
    check(target != null, "仅可处理该报告中需要人工核实的硬性条件");
    String requirement = str(target, "requirement");
    var last =
        c.find(
            "select id,action,requirement from verification_event where application_id=? and"
                + " item_code=? order by id desc limit 1",
            id,
            item);
    conflict(
        previousId == (last == null ? 0 : num(last, "id"))
            && (last == null || requirement.equals(last.get("requirement"))));
    conflict(allowed(last == null ? "" : val(last, "action"), action, employer));
    byte[] bytes = attached ? file.getBytes() : null;
    String format = attached ? fileType(bytes) : null;
    long event =
        c.insert(
            """
insert into verification_event(application_id,report_id,item_code,requirement,actor,action,note,file_type,attachment)
values(?,?,?,?,?,?,?,?,?)
""",
            id,
            reportId,
            item,
            requirement,
            uid(),
            action,
            c.seal(note),
            format,
            attached ? c.crypt(bytes, 1) : null);
    c.audit("条件核实·" + actions.get(action), event);
    if (action.equals("REQUEST") || action.equals("REPLY")) return Map.of("eventId", event);

    // A changed human decision invalidates the previous result, including a previous score.
    var result =
        pipeline.report(
            id, num(app, "job_version"), num(app, "matchVersion"), num(app, "candidate_id"));
    c.db.update("update application set report_id=? where id=?", result.get("reportId"), id);
    return result;
  }

  static String fileType(byte[] bytes) {
    check(bytes.length >= 8 && bytes.length <= 4 * 1024 * 1024, "证明材料须为 4 MB 以内的 PDF、PNG 或 JPEG");
    try {
      if (bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F') {
        try (var pdf = Loader.loadPDF(bytes)) {
          check(
              !pdf.isEncrypted() && pdf.getNumberOfPages() > 0 && pdf.getNumberOfPages() <= 10,
              "请提交未加密且不超过 10 页的 PDF");
          return "pdf";
        }
      }
      try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
        var readers = ImageIO.getImageReaders(stream);
        if (readers.hasNext()) {
          var reader = readers.next();
          try {
            String type = reader.getFormatName().toLowerCase(Locale.ROOT);
            if (type.equals("png") || type.equals("jpeg")) {
              reader.setInput(stream);
              check((long) reader.getWidth(0) * reader.getHeight(0) <= 16000000, "图片不能超过 1600 万像素");
              reader.read(0);
              return type;
            }
          } finally {
            reader.dispose();
          }
        }
      }
    } catch (Problem p) {
      throw p;
    } catch (Exception e) {
      throw new Problem(400, "附件无法读取，请检查文件是否损坏或加密");
    }
    throw new Problem(400, "仅支持 PDF、PNG 或 JPEG 证明材料");
  }

  @GetMapping("/{event}/file")
  ResponseEntity<byte[]> proof(@PathVariable long id, @PathVariable long event) {
    pipeline.access(id);
    var row =
        c.one(
            "select file_type,attachment from verification_event where application_id=? and id=?"
                + " and action='REPLY' and attachment is not null",
            id,
            event);
    String type = val(row, "file_type");
    c.audit("查看核实材料", event);
    return ResponseEntity.ok()
        .header("Cache-Control", "private, no-store")
        .header("Content-Type", "application/octet-stream")
        .header("Content-Disposition", "attachment; filename=proof-" + event + "." + type)
        .body(c.crypt((byte[]) row.get("attachment"), 2));
  }
}
