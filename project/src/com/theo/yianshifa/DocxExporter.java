package com.theo.yianshifa;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 手写最小可用 .docx（OOXML）。纯 java.util.zip，无第三方依赖。 */
public class DocxExporter {

    static final String CONTENT_TYPES =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
            + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
            + "<Override PartName=\"/word/footer1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml\"/>"
            + "</Types>";

    static final String RELS =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
            + "</Relationships>";

    static final String DOC_RELS =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
            + "</Relationships>";

    static final String STYLES =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
            + "<w:docDefaults><w:rPrDefault><w:rPr>"
            + "<w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:eastAsia=\"宋体\" w:cs=\"Times New Roman\"/>"
            + "<w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/><w:lang w:val=\"en-US\" w:eastAsia=\"zh-CN\"/>"
            + "</w:rPr></w:rPrDefault>"
            + "<w:pPrDefault><w:pPr><w:spacing w:line=\"360\" w:lineRule=\"auto\" w:after=\"80\"/></w:pPr></w:pPrDefault>"
            + "</w:docDefaults></w:styles>";

    public static String escapeXml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&apos;"); break;
                default:
                    // XML 1.0 不允许的控制字符直接丢弃
                    if (c == '\t' || c == '\n' || c == '\r') sb.append(' ');
                    else if (c < 0x20 || c == 0xFFFE || c == 0xFFFF) { /* skip */ }
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 一个段落：runs 为若干 {文本, 是否加粗}；sizeHalfPt 为字号（半磅，如 32=16pt）。 */
    static String para(String style, int sizeHalfPt, String colorHex, boolean bold,
                       boolean center, int indentLeftTwips, String... lines) {
        StringBuilder p = new StringBuilder();
        p.append("<w:p><w:pPr>");
        if (style != null) p.append("<w:pStyle w:val=\"").append(style).append("\"/>");
        if (center) p.append("<w:jc w:val=\"center\"/>");
        if (indentLeftTwips > 0) p.append("<w:ind w:left=\"").append(indentLeftTwips).append("\"/>");
        p.append("<w:spacing w:line=\"360\" w:lineRule=\"auto\" w:after=\"80\"/>");
        p.append("</w:pPr>");
        for (String line : lines) {
            if (line == null) continue;
            String[] parts = line.split("\n", -1);
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    p.append("<w:r><w:br/></w:r>");
                }
                if (parts[i].isEmpty()) continue;
                p.append("<w:r><w:rPr>");
                if (bold) p.append("<w:b/><w:bCs/>");
                if (colorHex != null && !colorHex.isEmpty()) {
                    p.append("<w:color w:val=\"").append(colorHex).append("\"/>");
                }
                p.append("<w:sz w:val=\"").append(sizeHalfPt).append("\"/><w:szCs w:val=\"").append(sizeHalfPt).append("\"/>");
                p.append("</w:rPr><w:t xml:space=\"preserve\">").append(escapeXml(parts[i])).append("</w:t></w:r>");
            }
        }
        p.append("</w:p>");
        return p.toString();
    }

    static String heading(String text) {
        return para(null, 28, "1F3A6E", true, false, 0, text);
    }

    static String body(String text) {
        return para(null, 22, null, false, false, 0, text);
    }

    public static byte[] build(CaseItem c) {
        StringBuilder doc = new StringBuilder();
        doc.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        doc.append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">");
        doc.append("<w:body>");

        // 标题：加粗大字号
        doc.append(para(null, 36, "1A1A1A", true, true, 0, c.title));

        // 元信息行
        StringBuilder meta = new StringBuilder();
        meta.append("地区：").append(emptyAs(c.region, "—"));
        meta.append("    分类：").append(c.categoriesText());
        doc.append(para(null, 20, "666666", false, false, 0, meta.toString()));
        doc.append(para(null, 20, "666666", false, false, 0, "时间：" + emptyAs(c.timeText, "—")));
        doc.append(para(null, 20, "666666", false, false, 0, "（以案释法 · 导出日期 " + today() + "）"));

        doc.append(heading("一、案情"));
        doc.append(body(emptyAs(c.facts, "暂无")));

        doc.append(heading("二、法律依据"));
        doc.append(body(emptyAs(c.law, "暂无")));

        doc.append(heading("三、引用条例"));
        List<String> cits = c.displayCitations();
        if (cits.isEmpty()) {
            doc.append(body("（无）"));
        } else {
            for (int i = 0; i < cits.size(); i++) {
                doc.append(para(null, 22, null, false, false, 420, (i + 1) + ". " + cits.get(i)));
            }
        }

        doc.append(heading("四、处理结果"));
        doc.append(body(emptyAs(c.result, "暂无")));

        doc.append(heading("五、释法要点"));
        doc.append(body(emptyAs(c.keyPoint, "暂无")));

        doc.append(heading("六、来源"));
        doc.append(body("来源名称：" + emptyAs(c.sourceName, "—")));
        if (!c.sourceUrl.isEmpty()) {
            doc.append(body("原文链接：" + c.sourceUrl));
        }
        if (c.attachmentName != null && !c.attachmentName.isEmpty()) {
            doc.append(body("附件原件：" + c.attachmentName));
        }
        doc.append(body("说明：本文件由「以案释法」App 导出，内容以官方发布为准。"));

        // 页面设置 A4 + 页脚页码
        doc.append("<w:sectPr>"
                + "<w:footerReference w:type=\"default\" r:id=\"rId2\"/>"
                + "<w:pgSz w:w=\"11906\" w:h=\"16838\"/>"
                + "<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"851\" w:footer=\"992\" w:gutter=\"0\"/>"
                + "</w:sectPr>");
        doc.append("</w:body></w:document>");

        // 页脚带页码
        String footer = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<w:ftr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>"
                + "<w:r><w:rPr><w:color w:val=\"888888\"/><w:sz w:val=\"18\"/></w:rPr><w:t xml:space=\"preserve\">第 </w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> PAGE </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>"
                + "<w:r><w:t>1</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
                + "<w:r><w:rPr><w:color w:val=\"888888\"/><w:sz w:val=\"18\"/></w:rPr><w:t xml:space=\"preserve\"> 页</w:t></w:r>"
                + "</w:p></w:ftr>";

        String docRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer\" Target=\"footer1.xml\"/>"
                + "</Relationships>";

        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ZipOutputStream zos = new ZipOutputStream(bos);
            put(zos, "[Content_Types].xml", CONTENT_TYPES);
            put(zos, "_rels/.rels", RELS);
            put(zos, "word/document.xml", doc.toString());
            put(zos, "word/_rels/document.xml.rels", docRels);
            put(zos, "word/styles.xml", STYLES);
            put(zos, "word/footer1.xml", footer);
            zos.close();
            return bos.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("生成 Word 失败：" + e.getMessage(), e);
        }
    }

    static void put(ZipOutputStream zos, String name, String content) throws Exception {
        ZipEntry e = new ZipEntry(name);
        e.setTime(0L);
        zos.putNextEntry(e);
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    static void write(OutputStream out, CaseItem c) throws Exception {
        byte[] data = build(c);
        out.write(data);
        out.flush();
    }

    static String emptyAs(String s, String def) {
        return (s == null || s.trim().isEmpty()) ? def : s.trim();
    }

    static String today() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(new java.util.Date());
    }
}
