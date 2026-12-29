package com.theo.yianshifa;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 上传文件识别（纯 Java，无第三方库）：
 *   .docx -> ZipInputStream 读 word/document.xml 的 w:t
 *   .doc  -> OLE 二进制启发式抽 UTF-16LE 文本段（市长热线旧系统文件）
 *   .txt  -> UTF-8 优先，失败 GBK
 *   .pdf  -> 找 stream/endstream，FlateDecode 用 Inflater 解压，从 Tj/TJ 提字符串（含十六进制 + ToUnicode CMap）
 * 以及字段启发式拆分、同步包 zip 生成。
 */
public class CaseImporter {

    public static final int MAX_TEXT_BYTES = 25 * 1024 * 1024; // 文本/PDF 解析上限 25MB

    public static class ImportResult {
        public boolean ok;
        public boolean unrecognized; // 扫描件/图片/抽不到文字
        public String text = "";
        public String error = "";
        public CaseItem item;
    }

    // ================= 入口 =================

    /** 根据文件名后缀和 MIME 抽文字。 */
    public static ImportResult importFile(File file, String displayName, String mime) {
        ImportResult r = new ImportResult();
        try {
            if (file == null || !file.isFile()) {
                r.error = "文件不存在或无法读取";
                return r;
            }
            String name = displayName == null ? "" : displayName;
            String lower = name.toLowerCase(Locale.US);
            String lm = mime == null ? "" : mime.toLowerCase(Locale.US);
            if (file.length() > MAX_TEXT_BYTES) {
                r.error = "文件太大（超过 25MB），暂时无法自动识别";
                return r;
            }
            String text = null;
            if (lower.endsWith(".docx") || lm.contains("wordprocessingml")) {
                text = extractDocx(file);
                if (text == null || text.trim().isEmpty()) {
                    // 有些文件后缀不对但内容其实是 zip
                    if (isZip(file)) text = extractDocx(file);
                }
            } else if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv")
                    || lm.startsWith("text/")) {
                text = extractTxt(file);
            } else if (lower.endsWith(".pdf") || lm.equals("application/pdf")) {
                text = extractPdf(file);
            } else if (isImage(lower, lm)) {
                r.unrecognized = true;
                r.error = "这个文件识别不了（扫描件/图片），可以一键分享发给 Somi 处理";
                return r;
            } else if (lower.endsWith(".doc") || lm.equals("application/msword") || isOle(file)) {
                text = extractDoc(file);
            } else {
                r.error = "暂不支持这种文件类型（支持 doc / docx / pdf / txt / 图片），可以一键分享发给 Somi 处理";
                return r;
            }
            text = normalizeText(text);
            if (!hasEnoughText(text)) {
                r.unrecognized = true;
                r.error = "这个文件识别不了（扫描件/图片），可以一键分享发给 Somi 处理";
                return r;
            }
            r.text = text;
            r.item = parseFields(text, stripExt(name));
            r.ok = true;
            return r;
        } catch (OutOfMemoryError e) {
            r.error = "文件太大，内存不足，无法识别";
            return r;
        } catch (Throwable e) {
            r.error = "识别失败：" + msg(e);
            return r;
        }
    }

    static boolean isImage(String lower, String lm) {
        if (lm.startsWith("image/")) return true;
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp")
                || lower.endsWith(".heic") || lower.endsWith(".heif") || lower.endsWith(".tif")
                || lower.endsWith(".tiff");
    }

    static boolean isZip(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] b = new byte[4];
                if (in.read(b) < 4) return false;
                return (b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4);
            } finally { in.close(); }
        } catch (Exception e) { return false; }
    }

    static boolean isOle(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] b = new byte[8];
                if (in.read(b) < 8) return false;
                int[] magic = {0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1};
                for (int i = 0; i < 8; i++) if ((b[i] & 0xFF) != magic[i]) return false;
                return true;
            } finally { in.close(); }
        } catch (Exception e) { return false; }
    }

    // ================= DOC（旧版 Word 二进制） =================

    /**
     * 旧版 .doc（OLE Compound File）启发式抽取：正文通常以 UTF-16LE 存储，
     * 按偶/奇两种对齐各扫一遍可打印文本段，取中文最多的一遍；
     * 中文太少时再补扫 GBK 字节段。过滤 OLE 目录名、字体/样式噪声、
     * 长十六进制/base64 串，连续重复行去重。
     */
    public static String extractDoc(File file) throws Exception {
        if (isZip(file)) return extractDocx(file); // 后缀 .doc 内容其实是 docx
        byte[] data = readFile(file, MAX_TEXT_BYTES);
        return extractDoc(data);
    }

    public static String extractDoc(byte[] data) {
        String best = "";
        int bestCjk = -1;
        for (int offset = 0; offset <= 1; offset++) {
            String t = scanUtf16Runs(data, offset);
            int cjk = countCjk(t);
            if (cjk > bestCjk) { bestCjk = cjk; best = t; }
        }
        if (bestCjk < 20) {
            String gbk = scanGbkRuns(data);
            if (countCjk(gbk) > bestCjk) best = gbk;
        }
        return best;
    }

    static int countCjk(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) n++;
        }
        return n;
    }

    static boolean isDocPrintable(char c) {
        return (c >= 0x20 && c < 0x7F)
                || (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0x3000 && c <= 0x30FF)
                || (c >= 0xFF00 && c <= 0xFFEF)
                || c == 0x201C || c == 0x201D || c == 0x2018 || c == 0x2019
                || c == 0x2014 || c == 0x00B7 || c == 0x00D7 || c == 0x2264 || c == 0x2265;
    }

    static String scanUtf16Runs(byte[] data, int offset) {
        StringBuilder out = new StringBuilder();
        StringBuilder cur = new StringBuilder();
        String lastLine = null;
        for (int i = offset; i + 1 < data.length; i += 2) {
            char c = (char) ((data[i] & 0xFF) | ((data[i + 1] & 0xFF) << 8));
            if (c == 0x0D || c == 0x0B || c == 0x07) {
                cur.append('\n');
            } else if (c == 0x09) {
                cur.append(' ');
            } else if (isDocPrintable(c)) {
                cur.append(c);
            } else {
                lastLine = flushDocRun(cur, out, lastLine);
            }
        }
        flushDocRun(cur, out, lastLine);
        return out.toString();
    }

    /** 把一段抽出的文本按行过滤噪声后拼进 out，返回最后一行（去重用）。 */
    static String flushDocRun(StringBuilder cur, StringBuilder out, String lastLine) {
        if (cur.length() < 4) { cur.setLength(0); return lastLine; }
        String run = cur.toString();
        cur.setLength(0);
        for (String raw : run.split("\n", -1)) {
            String line = raw.trim();
            if (line.length() < 2) continue;
            if (isDocNoise(line)) continue;
            if (line.equals(lastLine)) continue;
            if (out.length() > 0) out.append('\n');
            out.append(line);
            lastLine = line;
        }
        return lastLine;
    }

    static final String[] DOC_NOISE_EXACT = {
            "Root Entry", "SummaryInformation", "DocumentSummaryInformation",
            "WordDocument", "0Table", "1Table", "Data", "WpsCustomData",
            "AppVersion", "KSOProductBuildVer", "KSOTemplateDocerSaveRecord",
            "Normal", "Normal.dotm", "Private chat"
    };

    static boolean isDocNoise(String line) {
        for (String n : DOC_NOISE_EXACT) if (line.equals(n)) return true;
        if (line.startsWith("WPS Office_") || line.startsWith("Microsoft Word")
                || line.startsWith("MSWordDoc") || line.startsWith("Word.Document")) return true;
        // 长十六进制 / base64 噪声串（无中文、无空格）
        if (countCjk(line) == 0 && line.indexOf(' ') < 0 && line.length() >= 24
                && line.matches("[A-Za-z0-9+/=_\\-]+")) return true;
        // 纯 ASCII 且像字体名/样式名：无数字、无句末标点、词数少
        if (countCjk(line) == 0 && !line.matches(".*[0-9].*")
                && line.matches("[A-Za-z][A-Za-z \\-]{2,40}")) {
            String low = line.toLowerCase(Locale.US);
            if (low.contains("font") || low.contains("style") || low.contains("heading")
                    || low.contains("times") || low.contains("arial") || low.contains("calibri")
                    || low.contains("simsun") || low.contains("simhei") || low.contains("fangsong")
                    || low.contains("kaiti") || low.contains("yahei") || low.contains("default")
                    || low.contains("paragraph") || low.contains("table") || low.contains("header")
                    || low.contains("footer") || low.contains("toc") || low.contains("caption")) {
                return true;
            }
        }
        return false;
    }

    /** 补充：扫 GBK 双字节中文段（8-bit 压缩文本的老文件）。 */
    static String scanGbkRuns(byte[] data) {
        StringBuilder out = new StringBuilder();
        String lastLine = null;
        int i = 0;
        while (i < data.length) {
            int start = i;
            int cjk = 0;
            while (i < data.length) {
                int b = data[i] & 0xFF;
                if (b >= 0x81 && b <= 0xFE && i + 1 < data.length) {
                    int b2 = data[i + 1] & 0xFF;
                    if (b2 >= 0x40 && b2 <= 0xFE && b2 != 0x7F) { i += 2; cjk++; continue; }
                }
                if (b == '\n' || b == '\r' || b == '\t' || (b >= 0x20 && b < 0x7F)) { i++; continue; }
                break;
            }
            if (i - start >= 8 && cjk >= 4) {
                try {
                    String s = new String(data, start, i - start, Charset.forName("GBK"));
                    StringBuilder cur = new StringBuilder(s);
                    lastLine = flushDocRun(cur, out, lastLine);
                } catch (Exception ignore) { }
            }
            i++;
        }
        return out.toString();
    }

    static boolean hasEnoughText(String t) {
        if (t == null) return false;
        int cnt = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetterOrDigit(c) || (c >= 0x4E00 && c <= 0x9FFF)) cnt++;
            if (cnt >= 8) return true;
        }
        return false;
    }

    static String normalizeText(String s) {
        if (s == null) return "";
        s = s.replace("\r\n", "\n").replace('\r', '\n').replace(" ", " ");
        s = s.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "");
        StringBuilder sb = new StringBuilder();
        int blank = 0;
        for (String line : s.split("\n", -1)) {
            String t = line.replaceAll("[ \\t\\u3000]+$", "").trim();
            if (t.isEmpty()) {
                blank++;
                if (blank > 1) continue;
            } else {
                blank = 0;
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        return sb.toString().trim();
    }

    // ================= DOCX =================

    public static String extractDocx(File file) throws Exception {
        ZipInputStream zis = new ZipInputStream(new FileInputStream(file), StandardCharsets.UTF_8);
        try {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zis.getNextEntry()) != null) {
                String name = e.getName();
                if (name.equals("word/document.xml") || name.equals("word/document2.xml")) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    int n;
                    int total = 0;
                    while ((n = zis.read(buf)) != -1) {
                        total += n;
                        if (total > 12 * 1024 * 1024) break;
                        bos.write(buf, 0, n);
                    }
                    String xml = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                    return parseWordXml(xml);
                }
            }
        } finally {
            try { zis.close(); } catch (Exception ignore) { }
        }
        return "";
    }

    /** 解析 word/document.xml：w:t 文本、w:p 换行、w:tab/w:br。 */
    static String parseWordXml(String xml) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        int n = xml.length();
        while (i < n) {
            int lt = xml.indexOf('<', i);
            if (lt < 0) break;
            // 跳过注释 / CDATA / 处理指令
            if (xml.startsWith("<!--", lt)) {
                int end = xml.indexOf("-->", lt + 4);
                i = end < 0 ? n : end + 3;
                continue;
            }
            int gt = xml.indexOf('>', lt);
            if (gt < 0) break;
            String tag = xml.substring(lt + 1, gt);
            boolean closing = tag.startsWith("/");
            String tname = tag;
            if (closing) tname = tag.substring(1);
            int sp = tname.indexOf(' ');
            if (sp > 0) tname = tname.substring(0, sp);
            int tabIdx = tname.indexOf('\t');
            if (tabIdx > 0) tname = tname.substring(0, tabIdx);
            boolean selfClose = tag.endsWith("/");

            if (tname.equals("w:t") || tname.equals("t")) {
                if (!closing && !selfClose) {
                    int close = xml.indexOf("</" + tname + ">", gt + 1);
                    if (close < 0) { i = gt + 1; continue; }
                    String txt = decodeXmlEntities(xml.substring(gt + 1, close));
                    out.append(txt);
                    i = close + tname.length() + 3;
                    continue;
                }
            } else if (tname.equals("w:tab") || tname.equals("tab")) {
                if (!closing) out.append(' ');
            } else if (tname.equals("w:br") || tname.equals("w:cr") || tname.equals("br")) {
                if (!closing) out.append('\n');
            } else if (tname.equals("w:p") || tname.equals("p")) {
                if (closing || selfClose) {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                }
            } else if (tname.equals("w:tbl") || tname.equals("tr")) {
                if (closing) {
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                }
            }
            i = gt + 1;
        }
        return out.toString();
    }

    static String decodeXmlEntities(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '&') {
                int semi = s.indexOf(';', i + 1);
                if (semi > i && semi - i <= 10) {
                    String ent = s.substring(i + 1, semi);
                    String rep = null;
                    if (ent.equals("amp")) rep = "&";
                    else if (ent.equals("lt")) rep = "<";
                    else if (ent.equals("gt")) rep = ">";
                    else if (ent.equals("quot")) rep = "\"";
                    else if (ent.equals("apos")) rep = "'";
                    else if (ent.startsWith("#x") || ent.startsWith("#X")) {
                        try { rep = new String(Character.toChars(Integer.parseInt(ent.substring(2), 16))); } catch (Exception ignore) { }
                    } else if (ent.startsWith("#")) {
                        try { rep = new String(Character.toChars(Integer.parseInt(ent.substring(1)))); } catch (Exception ignore) { }
                    }
                    if (rep != null) {
                        sb.append(rep);
                        i = semi + 1;
                        continue;
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    // ================= TXT =================

    public static String extractTxt(File file) throws Exception {
        byte[] data = readFile(file, 8 * 1024 * 1024);
        if (data.length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
            return new String(data, 3, data.length - 3, StandardCharsets.UTF_8);
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xFE) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16LE);
        }
        if (data.length >= 2 && (data[0] & 0xFF) == 0xFE && (data[1] & 0xFF) == 0xFF) {
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16BE);
        }
        String utf8 = decodeStrict(data, StandardCharsets.UTF_8);
        if (utf8 != null) return utf8;
        try {
            return new String(data, Charset.forName("GBK"));
        } catch (Exception e) {
            return new String(data, StandardCharsets.ISO_8859_1);
        }
    }

    static String decodeStrict(byte[] data, Charset cs) {
        try {
            java.nio.charset.CharsetDecoder dec = cs.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return dec.decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    // ================= PDF =================

    public static String extractPdf(File file) throws Exception {
        byte[] data = readFile(file, MAX_TEXT_BYTES);
        return extractPdf(data);
    }

    public static String extractPdf(byte[] data) {
        try {
            // 1. 收集并解压所有 stream
            List<byte[]> decoded = new ArrayList<byte[]>();
            int n = data.length;
            int pos = 0;
            while (pos < n - 8) {
                int s = indexOf(data, "stream", pos);
                if (s < 0) break;
                // 跳过 endstream
                if (s >= 3 && data[s - 3] == 'e' && data[s - 2] == 'n' && data[s - 1] == 'd') {
                    pos = s + 6;
                    continue;
                }
                // stream 前必须是 EOL 或 '>'（有些生成器紧跟 >>）
                int before = s - 1;
                if (before >= 0 && data[before] != '\n' && data[before] != '\r' && data[before] != '>' && data[before] != ' ') {
                    pos = s + 6;
                    continue;
                }
                int start = s + 6;
                if (start < n && data[start] == '\r') start++;
                if (start < n && data[start] == '\n') start++;
                int e = indexOf(data, "endstream", start);
                if (e < 0) break;
                int end = e;
                while (end > start && (data[end - 1] == '\n' || data[end - 1] == '\r' || data[end - 1] == ' ')) end--;
                // 字典
                int dictStart = Math.max(0, s - 4000);
                String dict = new String(data, dictStart, s - dictStart, StandardCharsets.ISO_8859_1);
                int objIdx = dict.lastIndexOf(" obj");
                if (objIdx >= 0) dict = dict.substring(objIdx);
                byte[] raw = new byte[Math.max(0, end - start)];
                System.arraycopy(data, start, raw, 0, raw.length);
                pos = e + 9;

                boolean isImage = dict.contains("/Image") || dict.contains("/DCTDecode") || dict.contains("/JPXDecode")
                        || dict.contains("/CCITTFaxDecode") || dict.contains("/JBIG2Decode");
                if (isImage) continue;
                if (dict.contains("/FlateDecode")) {
                    // 可能是 [/FlateDecode] 或者只此一个 filter
                    byte[] inf = inflate(raw, 8 * 1024 * 1024);
                    if (inf != null && inf.length > 0) decoded.add(inf);
                } else if (!dict.contains("/Filter")) {
                    if (raw.length > 0) decoded.add(raw);
                } else if (dict.contains("/ASCIIHexDecode")) {
                    byte[] ah = asciiHexDecode(raw);
                    if (ah != null && ah.length > 0) decoded.add(ah);
                }
            }

            // 2. 解析 ToUnicode CMap（全局合并，尽力而为）
            HashMap<Integer, String> cmap = new HashMap<Integer, String>();
            for (byte[] st : decoded) {
                String s = new String(st, StandardCharsets.ISO_8859_1);
                if (s.contains("beginbfchar") || s.contains("beginbfrange")) {
                    parseCMap(s, cmap);
                }
            }

            // 3. 从内容流提取文字
            StringBuilder out = new StringBuilder();
            for (byte[] st : decoded) {
                String s = new String(st, StandardCharsets.ISO_8859_1);
                if (!s.contains("BT") && !s.contains("Tj") && !s.contains("TJ")) continue;
                if (s.contains("beginbfchar") || s.contains("beginbfrange")) continue;
                extractFromContent(s, cmap, out);
                if (out.length() > 0) out.append('\n');
            }
            return out.toString();
        } catch (Throwable e) {
            return "";
        }
    }

    static int indexOf(byte[] data, String needle, int from) {
        byte[] p = needle.getBytes(StandardCharsets.ISO_8859_1);
        int max = data.length - p.length;
        outer:
        for (int i = Math.max(0, from); i <= max; i++) {
            for (int j = 0; j < p.length; j++) {
                if (data[i + j] != p[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    static byte[] inflate(byte[] d, int maxOut) {
        byte[] r = inflateWith(d, false, maxOut);
        if (r == null) r = inflateWith(d, true, maxOut);
        return r;
    }

    static byte[] inflateWith(byte[] d, boolean nowrap, int maxOut) {
        Inflater inf = new Inflater(nowrap);
        try {
            inf.setInput(d);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int guard = 0;
            while (!inf.finished() && guard++ < 100000) {
                int k = inf.inflate(buf);
                if (k == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                } else {
                    int allow = Math.min(k, maxOut - out.size());
                    if (allow > 0) out.write(buf, 0, allow);
                    if (out.size() >= maxOut) break;
                }
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            inf.end();
        }
    }

    static byte[] asciiHexDecode(byte[] d) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int hi = -1;
        for (byte b : d) {
            int c = b & 0xFF;
            if (c == '>') break;
            int v = Character.digit((char) c, 16);
            if (v < 0) continue;
            if (hi < 0) hi = v;
            else { out.write((hi << 4) | v); hi = -1; }
        }
        if (hi >= 0) out.write(hi << 4);
        return out.toByteArray();
    }

    // --- CMap ---

    static void parseCMap(String s, HashMap<Integer, String> cmap) {
        try {
            Pattern pChar = Pattern.compile("beginbfchar(.*?)endbfchar", Pattern.DOTALL);
            Matcher m = pChar.matcher(s);
            while (m.find()) {
                String body = m.group(1);
                Matcher hp = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").matcher(body);
                while (hp.find()) {
                    String src = hp.group(1);
                    String dst = hp.group(2);
                    if (src.length() % 2 != 0) continue;
                    int code = Integer.parseInt(src, 16);
                    cmap.put((src.length() / 2 << 16) | code, hexToUnicode(dst));
                }
            }
            Pattern pRange = Pattern.compile("beginbfrange(.*?)endbfrange", Pattern.DOTALL);
            m = pRange.matcher(s);
            while (m.find()) {
                String body = m.group(1);
                // <start> <end> <dst>  或  <start> <end> [<d1> <d2> ...]
                Matcher hp = Pattern.compile("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(<([0-9A-Fa-f]+)>|\\[([^\\]]*)\\])").matcher(body);
                while (hp.find()) {
                    String st = hp.group(1);
                    String en = hp.group(2);
                    try {
                        int c1 = Integer.parseInt(st, 16);
                        int c2 = Integer.parseInt(en, 16);
                        if (c2 < c1 || c2 - c1 > 65535) continue;
                        int len = st.length() / 2;
                        if (hp.group(4) != null) {
                            String dst = hp.group(4);
                            long base = Long.parseLong(dst, 16);
                            int dlen = dst.length() / 2;
                            if (dlen <= 2 && base + (c2 - c1) <= 0xFFFF) {
                                int dbase = (int) base;
                                for (int c = c1; c <= c2; c++) {
                                    cmap.put((len << 16) | c, new String(Character.toChars(dbase + (c - c1))));
                                }
                            } else if (dlen == 2) {
                                for (int c = c1; c <= c2; c++) {
                                    int v = (int) (base + (c - c1));
                                    cmap.put((len << 16) | c, new String(Character.toChars(v)));
                                }
                            }
                        } else if (hp.group(5) != null) {
                            Matcher dm = Pattern.compile("<([0-9A-Fa-f]+)>").matcher(hp.group(5));
                            int c = c1;
                            while (dm.find() && c <= c2) {
                                cmap.put((len << 16) | c, hexToUnicode(dm.group(1)));
                                c++;
                            }
                        }
                    } catch (Exception ignore) { }
                }
            }
        } catch (Exception ignore) { }
    }

    static String hexToUnicode(String hex) {
        if (hex.length() % 2 != 0) hex = "0" + hex;
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        if (b.length >= 2) {
            return new String(b, StandardCharsets.UTF_16BE);
        }
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    // --- 内容流解析 ---

    static class Tok {
        static final int STR = 1, HEX = 2, ARR = 3, NUM = 4, OP = 5, NAME = 6, DICT = 7, OTHER = 8;
        int type;
        byte[] bytes;
        String str;
        List<Tok> arr;
        Tok(int type) { this.type = type; }
    }

    static void extractFromContent(String s, HashMap<Integer, String> cmap, StringBuilder out) {
        List<Tok> operands = new ArrayList<Tok>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\f' || c == 0) { i++; continue; }
            if (c == '%') {
                while (i < n && s.charAt(i) != '\n' && s.charAt(i) != '\r') i++;
                continue;
            }
            if (c == '(') {
                int[] next = new int[1];
                byte[] b = readLiteral(s, i, next);
                i = next[0];
                Tok t = new Tok(Tok.STR);
                t.bytes = b;
                operands.add(t);
                continue;
            }
            if (c == '<') {
                if (i + 1 < n && s.charAt(i + 1) == '<') {
                    // 跳过字典 << ... >>
                    int depth = 0;
                    i += 2;
                    depth = 1;
                    while (i < n && depth > 0) {
                        if (s.charAt(i) == '<' && i + 1 < n && s.charAt(i + 1) == '<') { depth++; i += 2; }
                        else if (s.charAt(i) == '>' && i + 1 < n && s.charAt(i + 1) == '>') { depth--; i += 2; }
                        else if (s.charAt(i) == '(') { int[] nx = new int[1]; readLiteral(s, i, nx); i = nx[0]; }
                        else i++;
                    }
                    continue;
                }
                int close = s.indexOf('>', i + 1);
                if (close < 0) break;
                String hex = s.substring(i + 1, close).replaceAll("[^0-9A-Fa-f]", "");
                i = close + 1;
                Tok t = new Tok(Tok.HEX);
                t.bytes = hexToBytes(hex);
                operands.add(t);
                continue;
            }
            if (c == '[') {
                i++;
                List<Tok> arr = new ArrayList<Tok>();
                while (i < n) {
                    char ch = s.charAt(i);
                    if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t' || ch == '\f' || ch == 0) { i++; continue; }
                    if (ch == '%') { while (i < n && s.charAt(i) != '\n' && s.charAt(i) != '\r') i++; continue; }
                    if (ch == ']') { i++; break; }
                    if (ch == '(') {
                        int[] nx = new int[1];
                        byte[] b = readLiteral(s, i, nx);
                        i = nx[0];
                        Tok t = new Tok(Tok.STR); t.bytes = b; arr.add(t);
                    } else if (ch == '<') {
                        int close = s.indexOf('>', i + 1);
                        if (close < 0) { i = n; break; }
                        String hex = s.substring(i + 1, close).replaceAll("[^0-9A-Fa-f]", "");
                        i = close + 1;
                        Tok t = new Tok(Tok.HEX); t.bytes = hexToBytes(hex); arr.add(t);
                    } else {
                        int j = i;
                        while (j < n && !isDelim(s.charAt(j)) && !isWs(s.charAt(j))) j++;
                        if (j == i) { i++; continue; }
                        String w = s.substring(i, j);
                        i = j;
                        try {
                            Double.parseDouble(w);
                            Tok t = new Tok(Tok.NUM); t.str = w; arr.add(t);
                        } catch (Exception ignore) { }
                    }
                }
                Tok t = new Tok(Tok.ARR);
                t.arr = arr;
                operands.add(t);
                continue;
            }
            if (c == '/') {
                int j = i + 1;
                while (j < n && !isDelim(s.charAt(j)) && !isWs(s.charAt(j))) j++;
                Tok t = new Tok(Tok.NAME);
                t.str = s.substring(i + 1, j);
                operands.add(t);
                i = j;
                continue;
            }
            if (c == ')' || c == '>' || c == ']' || c == '}' || c == '{') { i++; continue; }
            // 普通 token：数字或操作符
            int j = i;
            while (j < n && !isDelim(s.charAt(j)) && !isWs(s.charAt(j))) j++;
            if (j == i) { i++; continue; }
            String w = s.substring(i, j);
            i = j;
            boolean isNum = true;
            for (int k = 0; k < w.length(); k++) {
                char ch = w.charAt(k);
                if (!((ch >= '0' && ch <= '9') || ch == '.' || ch == '-' || ch == '+' || ch == 'e' || ch == 'E')) {
                    isNum = false; break;
                }
            }
            if (isNum) {
                Tok t = new Tok(Tok.NUM); t.str = w; operands.add(t);
                continue;
            }
            // 操作符
            String op = w;
            if (op.equals("Tj")) {
                Tok t = popLastString(operands);
                if (t != null) out.append(decodePdfBytes(t.bytes, cmap));
            } else if (op.equals("TJ")) {
                Tok arrTok = null;
                for (int k = operands.size() - 1; k >= 0; k--) {
                    if (operands.get(k).type == Tok.ARR) { arrTok = operands.get(k); break; }
                }
                if (arrTok != null && arrTok.arr != null) {
                    for (Tok t : arrTok.arr) {
                        if (t.type == Tok.STR || t.type == Tok.HEX) {
                            out.append(decodePdfBytes(t.bytes, cmap));
                        } else if (t.type == Tok.NUM) {
                            try {
                                double v = Double.parseDouble(t.str);
                                if (v < -180 && out.length() > 0 && out.charAt(out.length() - 1) != ' '
                                        && out.charAt(out.length() - 1) != '\n') {
                                    out.append(' ');
                                }
                            } catch (Exception ignore) { }
                        }
                    }
                }
            } else if (op.equals("'") || op.equals("\"")) {
                Tok t = popLastString(operands);
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                if (t != null) out.append(decodePdfBytes(t.bytes, cmap));
            } else if (op.equals("Td") || op.equals("TD") || op.equals("T*") || op.equals("ET") || op.equals("Tm")) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
            } else if (op.equals("BT")) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
            } else if (op.equals("ID")) {
                // 内联图片：跳过到 EI
                int ei = s.indexOf("EI", i);
                if (ei > 0) i = ei + 2;
            }
            operands.clear();
        }
    }

    static boolean isWs(char c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\f' || c == 0;
    }

    static boolean isDelim(char c) {
        return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']'
                || c == '{' || c == '}' || c == '/' || c == '%';
    }

    static Tok popLastString(List<Tok> ops) {
        for (int k = ops.size() - 1; k >= 0; k--) {
            Tok t = ops.get(k);
            if (t.type == Tok.STR || t.type == Tok.HEX) return t;
        }
        return null;
    }

    /** 读字面量字符串 ( ... )，处理转义；next[0] 为结束后位置。 */
    static byte[] readLiteral(String s, int start, int[] next) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = start + 1;
        int n = s.length();
        int depth = 1;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
                if (i >= n) break;
                char e = s.charAt(i);
                if (e == 'n') { out.write('\n'); i++; }
                else if (e == 'r') { out.write('\r'); i++; }
                else if (e == 't') { out.write('\t'); i++; }
                else if (e == 'b') { out.write('\b'); i++; }
                else if (e == 'f') { out.write('\f'); i++; }
                else if (e == '(' || e == ')' || e == '\\') { out.write(e); i++; }
                else if (e == '\r') { i++; if (i < n && s.charAt(i) == '\n') i++; }
                else if (e == '\n') { i++; }
                else if (e >= '0' && e <= '7') {
                    int v = 0, cnt = 0;
                    while (i < n && cnt < 3 && s.charAt(i) >= '0' && s.charAt(i) <= '7') {
                        v = v * 8 + (s.charAt(i) - '0');
                        i++; cnt++;
                    }
                    out.write(v & 0xFF);
                } else { out.write(e & 0xFF); i++; }
                continue;
            }
            if (c == '(') { depth++; out.write('('); i++; continue; }
            if (c == ')') {
                depth--;
                i++;
                if (depth == 0) break;
                out.write(')');
                continue;
            }
            // PDFDocEncoding / 单字节；直接把 char 低字节写入（ISO-8859-1 流）
            out.write(c & 0xFF);
            i++;
        }
        next[0] = i;
        return out.toByteArray();
    }

    static byte[] hexToBytes(String hex) {
        if (hex.length() % 2 != 0) hex = hex + "0";
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) {
            try {
                b[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            } catch (Exception e) { b[i] = 0; }
        }
        return b;
    }

    static String decodePdfBytes(byte[] b, HashMap<Integer, String> cmap) {
        if (b == null || b.length == 0) return "";
        // UTF-16BE BOM
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF) {
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        }
        if (cmap != null && !cmap.isEmpty()) {
            // 先试 2 字节码
            if (b.length % 2 == 0) {
                StringBuilder sb = new StringBuilder();
                int hits = 0;
                for (int i = 0; i < b.length; i += 2) {
                    int code = ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF);
                    String u = cmap.get((2 << 16) | code);
                    if (u != null) { sb.append(u); hits++; }
                    else sb.append('\u0000');
                }
                if (hits * 2 >= b.length / 2 && hits > 0) {
                    return sb.toString().replace("\u0000", "");
                }
            }
            // 再试 1 字节码
            StringBuilder sb = new StringBuilder();
            int hits = 0;
            for (byte x : b) {
                String u = cmap.get((1 << 16) | (x & 0xFF));
                if (u != null) { sb.append(u); hits++; }
                else sb.append((char) (x & 0xFF));
            }
            if (hits * 2 >= b.length && hits > 0) {
                return sb.toString();
            }
        }
        // UTF-8 严格
        String u8 = decodeStrict(b, StandardCharsets.UTF_8);
        if (u8 != null && looksText(u8)) return u8;
        // 有高位字节时试 GBK
        boolean high = false;
        for (byte x : b) if ((x & 0xFF) >= 0x80) { high = true; break; }
        if (high) {
            try {
                Charset gbk = Charset.forName("GBK");
                String g = decodeStrict(b, gbk);
                if (g != null && looksText(g)) return g;
            } catch (Exception ignore) { }
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            int v = x & 0xFF;
            if (v == '\n' || v == '\r' || v == '\t' || (v >= 0x20 && v < 0x7F) || v >= 0xA0) sb.append((char) v);
        }
        return sb.toString();
    }

    static boolean looksText(String s) {
        int bad = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '�' || (c < 0x20 && c != '\n' && c != '\r' && c != '\t')) bad++;
        }
        return bad * 10 <= s.length();
    }

    static byte[] readFile(File f, int max) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) != -1) {
                int allow = Math.min(n, max - total);
                if (allow > 0) {
                    bos.write(buf, 0, allow);
                    total += allow;
                }
                if (total >= max) break;
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    // ================= 字段启发式拆分 =================

    static final Pattern DATE_CN = Pattern.compile("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日");
    static final Pattern DATE_CN_M = Pattern.compile("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月");
    static final Pattern DATE_ISO = Pattern.compile("(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})");
    static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s，。；、<>\"'）)】\\]\\\\]+");
    static final Pattern CITE_EXTRACT = Pattern.compile(
            "《[^》〈〉\\n]{1,80}》\\s*第[0-9零一二三四五六七八九十百千两]+条"
                    + "(?:之[0-9零一二三四五六七八九十百千两]+)?"
                    + "(?:第[0-9零一二三四五六七八九十百千两]+款)?"
                    + "(?:第[0-9零一二三四五六七八九十百千两]+项|第[（(][0-9零一二三四五六七八九十百千两]+[）)][项款目])?");

    static final String[] PROVINCE_PATTERNS = {
            "(内蒙古自治区)", "(广西壮族自治区)", "(宁夏回族自治区)", "(新疆维吾尔自治区)", "(西藏自治区)",
            "(香港特别行政区)", "(澳门特别行政区)",
            "(北京市)", "(天津市)", "(上海市)", "(重庆市)",
            "([\\u4e00-\\u9fa5]{2,5}省)"
    };

    public static CaseItem parseFields(String text, String fileName) {
        CaseItem c = new CaseItem();
        c.isMine = true;
        c.id = "my_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
        c.createdAt = System.currentTimeMillis();
        c.sortKey = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
        c.sourceName = fileName == null ? "" : fileName;

        String t = text == null ? "" : text.trim();
        String[] lines = t.split("\n", -1);
        int titleLineIdx = -1;

        // --- 标题 ---
        String title = "";
        for (int i = 0; i < lines.length && i < 15; i++) {
            String line = lines[i].trim();
            if (line.length() < 4 || line.length() > 100) continue;
            if (line.startsWith("http")) continue;
            if (line.matches("^[\\d\\s年月日./-]+$")) continue;
            if (line.contains("案例") || line.contains("处罚") || line.contains("决定")
                    || line.contains("通报") || line.contains("判决") || line.contains("裁定")) {
                title = line;
                titleLineIdx = i;
                break;
            }
        }
        if (title.isEmpty()) {
            for (int i = 0; i < lines.length && i < 10; i++) {
                String line = lines[i].trim();
                if (line.length() >= 4 && line.length() <= 90 && !line.startsWith("http")
                        && !line.matches("^[\\d\\s年月日./-]+$")) {
                    title = line;
                    titleLineIdx = i;
                    break;
                }
            }
        }
        if (title.isEmpty()) {
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (!line.isEmpty()) {
                    title = line.length() > 60 ? line.substring(0, 60) : line;
                    titleLineIdx = i;
                    break;
                }
            }
        }
        if (title.isEmpty() && fileName != null && !fileName.isEmpty()) title = fileName;
        if (title.length() > 100) title = title.substring(0, 100);
        c.title = title;

        // --- 省份 / 地区 ---
        String head = t.length() > 1200 ? t.substring(0, 1200) : t;
        String provFull = null;
        int provIdx = -1;
        for (String pp : PROVINCE_PATTERNS) {
            Matcher m = Pattern.compile(pp).matcher(head);
            if (m.find()) {
                provFull = m.group(1);
                provIdx = m.start(1);
                break;
            }
        }
        if (provFull != null) {
            c.province = shortProvince(provFull);
            int end = provIdx;
            int limit = Math.min(head.length(), provIdx + 36);
            while (end < limit) {
                char ch = head.charAt(end);
                if (ch == '\n' || ch == '，' || ch == '。' || ch == '；' || ch == '、' || ch == '（' || ch == '('
                        || ch == '：' || ch == ':' || ch == ' ' || ch == '\t') break;
                end++;
            }
            String region = head.substring(provIdx, end).trim();
            // 去掉常见的“一案/某”等尾部噪声
            region = region.replaceAll("[。；，,;]+$", "");
            if (region.length() > 40) region = region.substring(0, 40);
            c.region = region;
        } else {
            Matcher m = Pattern.compile("([\\u4e00-\\u9fa5]{2,6}(?:市|自治州|地区|盟)[\\u4e00-\\u9fa5]{0,10}(?:区|县|旗|市)?)").matcher(head);
            if (m.find()) {
                c.region = m.group(1);
            } else {
                m = Pattern.compile("([\\u4e00-\\u9fa5]{2,6}(?:区|县|旗))").matcher(head);
                if (m.find()) c.region = m.group(1);
            }
        }

        // --- 时间 ---
        LinkedHashSet<String> dates = new LinkedHashSet<String>();
        String timeScope = t.length() > 3000 ? t.substring(0, 3000) : t;
        Matcher dm = DATE_CN.matcher(timeScope);
        while (dm.find() && dates.size() < 6) {
            dates.add(dm.group(1) + "年" + Integer.parseInt(dm.group(2)) + "月" + Integer.parseInt(dm.group(3)) + "日");
        }
        Matcher im = DATE_ISO.matcher(timeScope);
        while (im.find() && dates.size() < 6) {
            dates.add(im.group(1) + "年" + Integer.parseInt(im.group(2)) + "月" + Integer.parseInt(im.group(3)) + "日");
        }
        if (dates.isEmpty()) {
            Matcher cm = DATE_CN_M.matcher(timeScope);
            while (cm.find() && dates.size() < 6) {
                dates.add(cm.group(1) + "年" + Integer.parseInt(cm.group(2)) + "月");
            }
        }
        StringBuilder timeSb = new StringBuilder();
        for (String d : dates) {
            if (timeSb.length() > 0) timeSb.append("；");
            timeSb.append(d);
        }
        c.timeText = timeSb.toString();

        // --- 分类 ---
        int land = countAny(t, "违法用地", "非法占地", "占用土地", "占地", "耕地", "土地管理法");
        int build = countAny(t, "违法建设", "规划许可", "城乡规划", "建设工程规划", "规划审批", "违建");
        if (land > 0 || build > 0) {
            if (land > build) c.categories.add("违法用地");
            else if (build > land) c.categories.add("违法建设");
            else {
                // 出现次数相同：按明确关键词判断
                if (t.contains("违法用地") || t.contains("非法占地") || t.contains("占用土地") || t.contains("耕地"))
                    c.categories.add("违法用地");
                if (t.contains("违法建设") || t.contains("规划许可") || t.contains("城乡规划"))
                    c.categories.add("违法建设");
            }
        }
        if (t.contains("刑事") || t.contains("判刑") || t.contains("有期徒刑") || t.contains("刑法第")) {
            if (!c.categories.contains("刑事入罪")) c.categories.add("刑事入罪");
        }

        // --- 句子拆分 ---
        List<String> sentences = splitSentences(t);

        // --- 引用条例 ---
        LinkedHashSet<String> cits = new LinkedHashSet<String>();
        Matcher cm2 = CITE_EXTRACT.matcher(t);
        while (cm2.find()) {
            String s = cm2.group().replaceAll("\\s+", "");
            cits.add(s);
        }
        c.citations = new ArrayList<String>(cits);

        // --- 法律依据 ---
        LinkedHashSet<String> lawS = new LinkedHashSet<String>();
        for (String s : sentences) {
            if ((s.contains("违反") || s.contains("依据") || s.contains("处罚")) && s.length() >= 6) {
                lawS.add(s);
                if (lawS.size() >= 6) break;
            }
        }
        c.law = joinLimited(lawS, "；", 700);

        // --- 处理结果 ---
        LinkedHashSet<String> resS = new LinkedHashSet<String>();
        for (String s : sentences) {
            if ((s.contains("罚款") || s.contains("拆除") || s.contains("没收")
                    || s.contains("责令") || s.contains("判处")) && s.length() >= 4) {
                resS.add(s);
                if (resS.size() >= 6) break;
            }
        }
        c.result = joinLimited(resS, "；", 600);

        // --- 释法要点 ---
        String kp = "";
        for (String s : sentences) {
            if (s.contains("要点") || s.contains("启示") || s.contains("注意")) {
                kp = s;
                break;
            }
        }
        if (kp.isEmpty()) kp = title;
        if (kp.length() > 160) kp = kp.substring(0, 160);
        c.keyPoint = kp;

        // --- 来源链接 ---
        Matcher um = URL_PATTERN.matcher(t);
        if (um.find()) {
            String u = um.group();
            while (u.length() > 0 && ".,;)".indexOf(u.charAt(u.length() - 1)) >= 0) {
                u = u.substring(0, u.length() - 1);
            }
            c.sourceUrl = u;
        }

        // --- 案情：去掉标题行后的主体文字 ---
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i == titleLineIdx) continue;
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("http") && line.length() < 300) continue;
            if (body.length() > 0) body.append('\n');
            body.append(line);
        }
        String facts = body.toString().trim();
        if (facts.isEmpty()) facts = t;
        if (facts.length() > 800) {
            facts = facts.substring(0, 800);
            int cut = Math.max(facts.lastIndexOf('。'), Math.max(facts.lastIndexOf('；'), facts.lastIndexOf('\n')));
            if (cut > 200) facts = facts.substring(0, cut + 1);
            else facts = facts + "…";
        }
        c.facts = facts;

        return c;
    }

    static int countAny(String text, String... kws) {
        int n = 0;
        for (String k : kws) {
            int idx = 0;
            while ((idx = text.indexOf(k, idx)) >= 0) {
                n++;
                idx += k.length();
            }
        }
        return n;
    }

    static List<String> splitSentences(String t) {
        List<String> list = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            cur.append(c);
            if (c == '。' || c == '；' || c == ';' || c == '\n' || c == '！' || c == '？') {
                String s = cur.toString().trim();
                if (s.length() > 0) list.add(s);
                cur.setLength(0);
            }
        }
        String last = cur.toString().trim();
        if (!last.isEmpty()) list.add(last);
        return list;
    }

    static String joinLimited(Set<String> set, String sep, int maxLen) {
        StringBuilder sb = new StringBuilder();
        for (String s : set) {
            String clean = s.replaceAll("\\s+", " ").trim();
            if (clean.isEmpty()) continue;
            if (sb.length() + clean.length() + sep.length() > maxLen) break;
            if (sb.length() > 0) sb.append(sep);
            sb.append(clean);
        }
        return sb.toString();
    }

    static String shortProvince(String full) {
        if (full == null) return "";
        String s = full;
        if (s.equals("内蒙古自治区")) return "内蒙古";
        if (s.equals("广西壮族自治区")) return "广西";
        if (s.equals("宁夏回族自治区")) return "宁夏";
        if (s.equals("新疆维吾尔自治区")) return "新疆";
        if (s.equals("西藏自治区")) return "西藏";
        if (s.equals("香港特别行政区")) return "香港";
        if (s.equals("澳门特别行政区")) return "澳门";
        if (s.endsWith("省")) return s.substring(0, s.length() - 1);
        if (s.endsWith("市")) return s.substring(0, s.length() - 1);
        return s;
    }

    static String stripExt(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // ================= 同步导出（JSON / ZIP） =================

    public static class SyncResult {
        public boolean ok;
        public boolean isZip;
        public String fileName = "";
        public String mime = "";
        public byte[] data;
        public String error = "";
    }

    /** 把全部我的案例导出为 JSON；有附件时打包成 zip（cases-sync.json + attachments/附件文件）。 */
    public static SyncResult buildSyncPackage(File filesDir, List<CaseItem> cases) {
        SyncResult r = new SyncResult();
        try {
            if (cases == null || cases.isEmpty()) {
                r.error = "还没有我的案例，先添加案例后再导出同步文件";
                return r;
            }
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(new Date());
            JSONObject root = new JSONObject();
            root.put("type", "yianshifa-sync");
            root.put("version", 1);
            root.put("exportedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date()));
            JSONArray arr = new JSONArray();

            Map<String, File> files = new LinkedHashMap<String, File>();
            for (CaseItem c : cases) {
                arr.put(c.toJson());
                if (c.attachmentFile != null && !c.attachmentFile.isEmpty()) {
                    File f = new File(new File(filesDir, MyCaseStore.ATTACH_DIR), c.attachmentFile);
                    if (f.isFile()) files.put(c.attachmentFile, f);
                }
            }
            root.put("cases", arr);
            byte[] jsonBytes = root.toString().getBytes(StandardCharsets.UTF_8);

            if (files.isEmpty()) {
                r.ok = true;
                r.isZip = false;
                r.fileName = "以案释法-同步-" + stamp + ".json";
                r.mime = ExportManager.MIME_JSON;
                r.data = jsonBytes;
                return r;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ZipOutputStream zos = new ZipOutputStream(bos, StandardCharsets.UTF_8);
            try {
                ZipEntry e = new ZipEntry("cases-sync.json");
                e.setTime(System.currentTimeMillis());
                zos.putNextEntry(e);
                zos.write(jsonBytes);
                zos.closeEntry();
                for (Map.Entry<String, File> en : files.entrySet()) {
                    File f = en.getValue();
                    ZipEntry ze = new ZipEntry("attachments/" + en.getKey());
                    ze.setTime(f.lastModified());
                    zos.putNextEntry(ze);
                    FileInputStream in = new FileInputStream(f);
                    try {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) != -1) zos.write(buf, 0, n);
                    } finally {
                        in.close();
                    }
                    zos.closeEntry();
                }
            } finally {
                zos.close();
            }
            r.ok = true;
            r.isZip = true;
            r.fileName = "以案释法-同步-" + stamp + ".zip";
            r.mime = ExportManager.MIME_ZIP;
            r.data = bos.toByteArray();
            return r;
        } catch (Throwable e) {
            r.error = "生成同步文件失败：" + msg(e);
            return r;
        }
    }

    static String msg(Throwable e) {
        String m = e == null ? null : e.getMessage();
        return (m == null || m.isEmpty()) ? (e == null ? "未知错误" : e.getClass().getSimpleName()) : m;
    }
}
