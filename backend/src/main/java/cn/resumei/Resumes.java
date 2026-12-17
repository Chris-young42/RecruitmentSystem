package cn.resumei;

import static cn.resumei.Core.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.xwpf.usermodel.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
class Resumes {
  final Core c;
  final Tasks tasks;
  final Path folder;
  static final List<String> KINDS = List.of("学历", "工作", "项目", "技能", "证书", "岗位", "城市", "薪资");
  final Semaphore slots = new Semaphore(2);

  Resumes(Core c, Tasks tasks, @Value("${RESUME_DIR:/data/resumes}") String dir) {
    this.c = c;
    this.tasks = tasks;
    folder = Path.of(dir);
  }

  static List<String> extract(byte[] raw, String ext) throws Exception {
    List<String> blocks = new ArrayList<>();
    if (ext.equals("pdf") && new String(raw, 0, 4, StandardCharsets.US_ASCII).equals("%PDF")) {
      try (var pdf = Loader.loadPDF(raw)) {
        check(pdf.getNumberOfPages() <= 40, "最多 40 页");
        var stripper = new PDFTextStripper();
        for (int i = 1; i <= pdf.getNumberOfPages(); i++) {
          stripper.setStartPage(i);
          stripper.setEndPage(i);
          blocks.add(stripper.getText(pdf).strip());
        }
      }
    } else if (ext.equals("docx") && raw[0] == 80 && raw[1] == 75) {
      try (var doc = new XWPFDocument(new java.io.ByteArrayInputStream(raw))) {
        for (var el : doc.getBodyElements()) {
          if (el instanceof XWPFParagraph p) blocks.add(p.getText());
          if (el instanceof XWPFTable t)
            for (var row : t.getRows())
              for (var cell : row.getTableCells()) blocks.add(cell.getText());
        }
      }
    } else if (ext.equals("doc") && raw[0] == (byte) 0xd0 && raw[1] == (byte) 0xcf) {
      try (var doc = new HWPFDocument(new java.io.ByteArrayInputStream(raw))) {
        var range = doc.getRange();
        for (int i = 0; i < range.numParagraphs(); i++)
          blocks.add(range.getParagraph(i).text().strip());
      }
    } else throw new Problem(400, "文件格式与扩展名不符");
    return blocks;
  }

  @PostMapping("/resumes")
  @Transactional
  Object upload(
      @RequestParam String title,
      @RequestParam(defaultValue = "") String text,
      @RequestParam(required = false) MultipartFile file)
      throws Exception {
    role("CANDIDATE");
    check(!title.isBlank() && title.length() <= 120, "请填写简历名称");
    List<String> blocks;
    String key = null;
    if (file != null && !file.isEmpty()) {
      var name = Objects.toString(file.getOriginalFilename(), "");
      String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
      byte[] bytes = file.getBytes();
      check(bytes.length >= 8, "文件不可读");
      if (!slots.tryAcquire()) throw new Problem(429, "文件解析繁忙，请稍后重试");
      try {
        var parser =
            new FutureTask<>(
                () -> {
                  try {
                    return extract(bytes, ext);
                  } finally {
                    slots.release();
                  }
                });
        Thread.startVirtualThread(parser);
        try {
          blocks = parser.get(15, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
          parser.cancel(true);
          throw new Problem(400, "文件解析超时");
        }
      } catch (ExecutionException e) {
        throw new Problem(400, "请上传可读取且未加密的 PDF、DOC 或 DOCX");
      }
      key = random() + "." + ext;
      Files.createDirectories(folder);
      Files.write(folder.resolve(key), c.crypt(bytes, 1), StandardOpenOption.CREATE_NEW);
    } else {
      check(!text.isBlank(), "请上传文件或输入简历原文");
      blocks = List.of(text.split("\\R"));
    }
    check(
        blocks.size() <= 1000 && blocks.stream().mapToInt(String::length).sum() <= 40000,
        "简历过长，请精简");
    String original = om.valueToTree(blocks).toString();
    long id =
        c.insert(
            "insert into resume(owner,title,file_key,digest,original) values(?,?,?,?,?)",
            uid(),
            title,
            key,
            sha(original),
            c.seal(original));
    long v =
        c.insert(
            "insert into resume_version(resume_id,version_no,fields) values(?,1,?)",
            id,
            c.seal("[]"));
    c.audit("新建简历", id);
    return Map.of("id", v, "resumeId", id);
  }

  @GetMapping("/resumes")
  @Transactional(readOnly = true)
  Object list(
      @RequestParam(required = false) Integer page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "false") boolean options) {
    role("CANDIDATE");
    String scope = "from resume r join resume_version v on r.id=v.resume_id where r.owner=?";
    if (options)
      return c.db.queryForList(
          "select v.id,r.title,v.version_no,(select group_concat(distinct e.field_name order by"
              + " e.field_name) from evidence e where e.version_id=v.id) fieldKinds "
              + scope
              + " and v.confirmed=true order by v.id desc",
          uid());
    return Pages.read(
            c,
            page,
            size,
            "select r.id resumeId,r.title,r.file_key is not null"
                + " hasFile,substring_index(r.file_key,'.',-1)"
                + " fileType,v.id,v.version_no,v.confirmed,v.created_at",
            scope,
            "v.id desc",
            "if(v.confirmed,'已确认','待校对')",
            state.strip(),
            uid())
        .response();
  }

  @GetMapping("/resumes/{id}/file")
  ResponseEntity<byte[]> file(
      @PathVariable long id, @RequestParam(defaultValue = "false") boolean preview)
      throws Exception {
    role("CANDIDATE");
    var r =
        c.one(
            "select file_key from resume where owner=? and id=? and file_key is not null",
            uid(),
            id);
    var key = val(r, "file_key");
    if (preview) check(key.endsWith(".pdf"), "仅支持 PDF 预览");
    c.audit(preview ? "预览本人简历" : "下载本人简历", id);
    return ResponseEntity.ok()
        .header("Cache-Control", "private, no-store")
        .header(
            "Content-Disposition",
            "attachment; filename=resume" + key.substring(key.lastIndexOf('.')))
        .body(c.crypt(Files.readAllBytes(folder.resolve(key)), 2));
  }

  Map<String, Object> version(long id) {
    role("CANDIDATE");
    var r =
        c.one(
            "select v.*,r.original,r.title,substring_index(r.file_key,'.',-1) fileType from"
                + " resume_version v join resume r on v.resume_id=r.id where v.id=? and r.owner=?",
            id,
            uid());
    r.put("original", json(c.open(r.get("original"))));
    r.put("fields", json(c.open(r.get("fields"))));
    return r;
  }

  @GetMapping("/resume-versions/{id}")
  Object get(@PathVariable long id) {
    return version(id);
  }

  @PostMapping("/resume-versions/{id}/extract")
  Object extract(@PathVariable long id) {
    var r = version(id);
    return tasks.enqueue("RESUME", id, "skills-v2:" + r.get("original"));
  }

  @PostMapping("/resume-versions/{id}/confirm")
  @Transactional
  Object confirm(@PathVariable long id, @RequestBody JsonNode b) {
    return Map.of("id", saveConfirmed(id, b, true));
  }

  @Transactional
  long saveConfirmed(long id, JsonNode b, boolean precompute) {
    var v = version(id);
    long rid = num(v, "resume_id");
    var blocks = (JsonNode) v.get("original");
    c.one("select id from resume where id=? for update", rid);
    if (Boolean.TRUE.equals(v.get("confirmed")))
      id =
          c.insert(
              "insert into resume_version(resume_id,version_no) values(?,?)",
              rid,
              1 + c.count("select count(*) from resume_version where resume_id=?", rid));
    check(b.isArray() && !b.isEmpty() && b.size() <= 80, "请核对至少一条简历字段");
    var fields = arr();
    for (JsonNode item : b) {
      String kind = str(item, "kind"), text = req(item, "text", 1000);
      check(KINDS.contains(kind), "字段类型无效");
      int n = item.path("block").asInt(0), start = 0, end = 0;
      if (n != 0) {
        String src = blocks.path(n - 1).asText("");
        int offset = src.indexOf(text);
        check(
            offset >= 0 && offset == src.lastIndexOf(text), "「" + kind + "」不能唯一定位，请选择对应原文或标为本人补充");
        start = src.codePointCount(0, offset);
        end = start + text.codePointCount(0, text.length());
      }
      long eid =
          c.insert(
              "insert into evidence(version_id,field_name,block_no,start_pos,end_pos,quote,source)"
                  + " values(?,?,?,?,?,?,?)",
              id,
              kind,
              n,
              start,
              end,
              c.seal(text),
              n == 0 ? "本人补充" : "原文");
      fields.addObject().put("kind", kind).put("text", text).put("block", n).put("eid", eid);
    }
    conflict(
        c.db.update(
                "update resume_version set fields=?,confirmed=true where id=? and confirmed=false",
                c.seal(fields.toString()),
                id)
            == 1);
    if (precompute && tasks.models.ready("bailian")) tasks.enqueue("WARM_RESUME", id, "v1");
    c.audit("确认简历", id);
    return id;
  }
}
