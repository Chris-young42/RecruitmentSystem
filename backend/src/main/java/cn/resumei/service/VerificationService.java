package cn.resumei.service;

import static cn.resumei.Core.*;
import static cn.resumei.support.RequestIdentity.is;
import static cn.resumei.support.RequestIdentity.role;
import static cn.resumei.support.RequestIdentity.uid;

import cn.resumei.repository.VerificationRepository;
import cn.resumei.support.DataCipher;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.apache.pdfbox.Loader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class VerificationService {
  private final VerificationRepository repository;
  private final AuditService audit;
  private final DataCipher cipher;
  private final ApplicationService pipeline;
  static final Map<String, String> actions =
      Map.of("REQUEST", "请求补充", "REPLY", "提交补充", "PASS", "确认符合", "FAIL", "确认不符合", "REOPEN", "重新核实");

  public VerificationService(
      AuditService audit,
      DataCipher cipher,
      VerificationRepository repository,
      ApplicationService pipeline) {
    this.audit = audit;
    this.cipher = cipher;
    this.repository = repository;
    this.pipeline = pipeline;
  }

  static boolean allowed(String last, String action, boolean employer) {
    if (!employer) return last.equals("REQUEST") && action.equals("REPLY");
    if (last.equals("PASS") || last.equals("FAIL")) return action.equals("REOPEN");
    return action.equals("PASS")
        || action.equals("FAIL")
        || (action.equals("REQUEST") && !last.equals("REQUEST"));
  }

  @Transactional
  public Map<String, Object> record(
      long id,
      long reportId,
      String item,
      long previousId,
      String action,
      String note,
      boolean share,
      MultipartFile file)
      throws Exception {
    boolean employer = is("EMPLOYER");
    if (!employer) role("CANDIDATE");
    allow(employer ? !"REPLY".equals(action) : "REPLY".equals(action));
    check(actions.containsKey(action), "无效的核实操作");
    note = note.strip();
    check(!note.isEmpty() && note.length() <= 1000, "请填写 1 至 1000 字的说明或依据");
    if (action.equals("REQUEST"))
      check(!TaskService.forbidden.matcher(note.replace("教育", "")).find(), "请仅请求与岗位能力有关的材料");
    boolean attached = file != null && !file.isEmpty();
    if (attached) check(!employer && share, "请确认已遮盖个人信息并同意分享附件");
    var app = pipeline.lockActive(id);
    conflict(num(app, "report_id") == reportId);
    var r = repository.report(reportId, id);
    conflict(r.get("details") != null && !"WAITING".equals(r.get("status")));
    JsonNode target = null;
    for (var it : json(val(r, "details")).path("items"))
      if (str(it, "id").equals(item)
          && it.path("dimension").asInt() == -1
          && ("待核实".equals(str(it, "judgment")) || it.has("verificationId"))) target = it;
    check(target != null, "仅可处理该报告中需要人工核实的硬性条件");
    String requirement = str(target, "requirement");
    var last = repository.latest(id, item);
    conflict(
        previousId == (last == null ? 0 : num(last, "id"))
            && (last == null || requirement.equals(last.get("requirement"))));
    conflict(allowed(last == null ? "" : val(last, "action"), action, employer));
    byte[] bytes = attached ? file.getBytes() : null;
    String format = attached ? fileType(bytes) : null;
    long event =
        repository.append(
            id,
            reportId,
            item,
            requirement,
            uid(),
            action,
            cipher.seal(note),
            format,
            attached ? cipher.encrypt(bytes) : null);
    audit.record("条件核实·" + actions.get(action), event);
    if (action.equals("REQUEST") || action.equals("REPLY")) return Map.of("eventId", event);

    // A changed human decision invalidates the previous result, including a previous score.
    var result =
        pipeline.report(
            id, num(app, "job_version"), num(app, "matchVersion"), num(app, "candidate_id"));
    repository.replaceReport(num(result, "reportId"), id);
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

  public cn.resumei.dto.Download proof(long id, long event) {
    pipeline.access(id);
    var row = repository.attachment(id, event);
    String type = val(row, "file_type");
    audit.record("查看核实材料", event);
    return new cn.resumei.dto.Download(
        "proof-" + event + "." + type, cipher.decrypt((byte[]) row.get("attachment")));
  }
}
