package cn.resumei.service;

import static org.junit.jupiter.api.Assertions.*;

import cn.resumei.Core;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

class DocumentsTest {
  @Test
  void docxParagraphAndCell() throws Exception {
    try (var doc = new XWPFDocument();
        var out = new ByteArrayOutputStream()) {
      doc.createParagraph().createRun().setText("本科");
      doc.createTable(1, 1).getRow(0).getCell(0).setText("订单开发");
      doc.write(out);
      var text = ResumeService.extract(out.toByteArray(), "docx");
      assertEquals("本科", text.get(0));
      assertEquals("订单开发", text.get(1));
    }
  }

  @Test
  void pdfPreservesPages() throws Exception {
    try (var doc = new PDDocument();
        var out = new ByteArrayOutputStream()) {
      for (String line : new String[] {"Java", "Spring Boot"}) {
        var page = new PDPage();
        doc.addPage(page);
        try (var writer = new PDPageContentStream(doc, page)) {
          writer.beginText();
          writer.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
          writer.newLineAtOffset(45, 500);
          writer.showText(line);
          writer.endText();
        }
      }
      doc.save(out);
      assertEquals("Spring Boot", ResumeService.extract(out.toByteArray(), "pdf").get(1));
    }
  }

  @Test
  void maskContact() {
    assertFalse(Core.mask("电话：13812345678, me@domain.com").contains("13812345678"));
    assertFalse(Core.mask("me@domain.com").contains("@"));
  }
}
