package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.role;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.repository.ResumeFileStore;
import cn.resumei.repository.ResumeRepository;
import cn.resumei.support.DataCipher;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ResumeService {
  private final ResumeRepository repository;
  private final AuditService audit;
  private final DataCipher cipher;
  private final TaskService tasks;
  private final ResumeFileStore files;
  static final List<String> KINDS = List.of("学历", "工作", "项目", "技能", "证书", "岗位", "城市", "薪资");
  final Semaphore slots = new Semaphore(2);

  public ResumeService(
      AuditService audit,
      DataCipher cipher,
      ResumeRepository repository,
      TaskService tasks,
      ResumeFileStore files) {
    this.audit = audit;
    this.cipher = cipher;
    this.repository = repository;
    this.tasks = tasks;
    this.files = files;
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

  @Transactional(rollbackFor = Exception.class)
  public Object upload(String title, String text, MultipartFile file) throws Exception {
    role("CANDIDATE");
    check(!title.isBlank() && title.length() <= 120, "请填写简历名称");
    List<String> blocks;
    String key = null;
    byte[] encrypted = null;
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
      encrypted = cipher.encrypt(bytes);
    } else {
      check(!text.isBlank(), "请上传文件或输入简历原文");
      blocks = List.of(text.split("\\R"));
    }
    check(
        blocks.size() <= 1000 && blocks.stream().mapToInt(String::length).sum() <= 40000,
        "简历过长，请精简");
    if (key != null) files.create(key, encrypted);
    String original = om.valueToTree(blocks).toString();
    long id = repository.create(uid(), title, key, sha(original), cipher.seal(original));
    long v = repository.firstVersion(id, cipher.seal("[]"));
    audit.record("新建简历", id);
    return Map.of("id", v, "resumeId", id);
  }

  @Transactional(readOnly = true)
  public Object list(Integer page, int size, String state, boolean options) {
    role("CANDIDATE");
    return repository.list(uid(), page, size, state, options);
  }

  public cn.resumei.dto.Download file(long id, boolean preview) throws Exception {
    role("CANDIDATE");
    var r = repository.ownedFile(uid(), id);
    var key = val(r, "file_key");
    if (preview) check(key.endsWith(".pdf"), "仅支持 PDF 预览");
    audit.record(preview ? "预览本人简历" : "下载本人简历", id);
    return new cn.resumei.dto.Download(
        "resume" + key.substring(key.lastIndexOf('.')), cipher.decrypt(files.read(key)));
  }

  Map<String, Object> version(long id) {
    role("CANDIDATE");
    var r = repository.ownedVersion(id, uid());
    r.put("original", json(cipher.open(r.get("original"))));
    r.put("fields", json(cipher.open(r.get("fields"))));
    return r;
  }

  public Object get(long id) {
    return version(id);
  }

  public Object extract(long id) {
    var r = version(id);
    return tasks.enqueue("RESUME", id, "skills-v2:" + r.get("original"));
  }

  @Transactional
  public Object confirm(long id, JsonNode b) {
    return Map.of("id", saveConfirmed(id, b, true));
  }

  @Transactional
  long saveConfirmed(long id, JsonNode b, boolean precompute) {
    var v = version(id);
    long rid = num(v, "resume_id");
    var blocks = (JsonNode) v.get("original");
    repository.lockResume(rid);
    if (Boolean.TRUE.equals(v.get("confirmed")))
      id = repository.createVersion(rid, 1 + repository.versionCount(rid));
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
          repository.addEvidence(
              id, kind, n, start, end, cipher.seal(text), n == 0 ? "本人补充" : "原文");
      fields.addObject().put("kind", kind).put("text", text).put("block", n).put("eid", eid);
    }
    conflict(repository.confirm(cipher.seal(fields.toString()), id) == 1);
    if (precompute && tasks.modelReady("bailian")) tasks.enqueue("WARM_RESUME", id, "v1");
    audit.record("确认简历", id);
    return id;
  }
}
