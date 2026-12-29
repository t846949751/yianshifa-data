package com.theo.yianshifa;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.TextPaint;
import android.text.TextUtils;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** 用 Android 自带 PdfDocument 手工排版 A4 PDF：中文换行、标题加粗、小节标题、页脚页码。 */
public class PdfExporter {

    // A4 @ 72dpi 点: 595 x 842
    static final int PAGE_W = 595;
    static final int PAGE_H = 842;
    static final float MARGIN_L = 56f;
    static final float MARGIN_R = 56f;
    static final float MARGIN_T = 60f;
    static final float MARGIN_B = 62f;
    static final float TEXT_W = PAGE_W - MARGIN_L - MARGIN_R;

    static final int C_TITLE = 0xFF1A1A1A;
    static final int C_HEAD = 0xFF1F3A6E;
    static final int C_BODY = 0xFF222222;
    static final int C_MUTED = 0xFF666666;
    static final int C_RULE = 0xFFCCD6E4;

    /** 待排版的块：type 0=标题 1=小节标题 2=正文 3=元信息 4=引用条目 */
    static class Block {
        int type;
        String text;
        Block(int type, String text) { this.type = type; this.text = text; }
    }

    static TextPaint paint(int color, float size, boolean bold, boolean monoNum) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(size);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return p;
    }

    static List<Block> buildBlocks(CaseItem c) {
        List<Block> list = new ArrayList<Block>();
        list.add(new Block(0, c.title));
        StringBuilder meta = new StringBuilder();
        meta.append("地区：").append(emptyAs(c.region, "—"));
        list.add(new Block(3, meta.toString()));
        list.add(new Block(3, "分类：" + c.categoriesText()));
        list.add(new Block(3, "时间：" + emptyAs(c.timeText, "—")));
        list.add(new Block(3, "来源：" + emptyAs(c.sourceName, "—") + "    导出日期：" + DocxExporter.today()));

        list.add(new Block(1, "一、案情"));
        list.add(new Block(2, emptyAs(c.facts, "暂无")));
        list.add(new Block(1, "二、法律依据"));
        list.add(new Block(2, emptyAs(c.law, "暂无")));
        list.add(new Block(1, "三、引用条例"));
        List<String> cits = c.displayCitations();
        if (cits.isEmpty()) {
            list.add(new Block(2, "（无）"));
        } else {
            for (int i = 0; i < cits.size(); i++) {
                list.add(new Block(4, (i + 1) + ". " + cits.get(i)));
            }
        }
        list.add(new Block(1, "四、处理结果"));
        list.add(new Block(2, emptyAs(c.result, "暂无")));
        list.add(new Block(1, "五、释法要点"));
        list.add(new Block(2, emptyAs(c.keyPoint, "暂无")));
        list.add(new Block(1, "六、来源"));
        list.add(new Block(2, "来源名称：" + emptyAs(c.sourceName, "—")));
        if (!c.sourceUrl.isEmpty()) list.add(new Block(2, "原文链接：" + c.sourceUrl));
        if (c.attachmentName != null && !c.attachmentName.isEmpty()) {
            list.add(new Block(2, "附件原件：" + c.attachmentName));
        }
        list.add(new Block(3, "说明：本文件由「以案释法」App 导出，内容以官方发布为准。"));
        return list;
    }

    static String emptyAs(String s, String def) {
        return (s == null || s.trim().isEmpty()) ? def : s.trim();
    }

    /** 按宽度折行（支持中英文混排；优先在标点/空格处断行，避免行首标点）。 */
    static List<String> wrap(String text, TextPaint p, float maxWidth) {
        List<String> lines = new ArrayList<String>();
        if (text == null) return lines;
        String[] paras = text.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);
        for (String para : paras) {
            if (para.isEmpty()) {
                lines.add("");
                continue;
            }
            int start = 0;
            while (start < para.length()) {
                String rest = para.substring(start);
                int count = p.breakText(rest, true, maxWidth, null);
                if (count <= 0) count = 1;
                int end = start + count;
                // 避免行首出现标点：若下一字符是标点，则本行多带一个字符（若放得下）
                if (end < para.length() && isNoLineStart(para.charAt(end)) && count > 1) {
                    end++;
                }
                String line = para.substring(start, end);
                lines.add(line);
                start = end;
            }
        }
        return lines;
    }

    static boolean isNoLineStart(char c) {
        return "，。、；：？！）》」』”’,.;:?!)]}".indexOf(c) >= 0;
    }

    static void drawWrapped(List<String> lines, TextPaint p, float x, float[] yRef, float lineH,
                            float pageBottom, PageState st) {
        for (String line : lines) {
            if (yRef[0] + lineH > pageBottom) {
                st.newPage();
            }
            yRef[0] += lineH;
            if (!line.isEmpty()) st.canvas().drawText(line, x, yRef[0], p);
        }
    }

    /** 分页状态。 */
    static class PageState {
        PdfDocument doc;
        PdfDocument.Page page;
        Canvas canvas;
        int pageNo = 0;
        final Paint footerPaint = paint(C_MUTED, 9f, false, false);
        final Paint rulePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final String footerLeft;
        PageState(PdfDocument doc, String footerLeft) {
            this.doc = doc;
            this.footerLeft = footerLeft;
            rulePaint.setColor(C_RULE);
            rulePaint.setStrokeWidth(0.6f);
        }
        Canvas canvas() {
            return canvas;
        }
        void startFirst() {
            pageNo = 1;
            canvas = page.getCanvas();
            canvas.drawColor(Color.WHITE);
            drawFooter(canvas, 1);
        }
        void newPage() {
            drawFooter(canvas, pageNo);
            doc.finishPage(page);
            page = doc.startPage(new PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo + 1).create());
            canvas = page.getCanvas();
            canvas.drawColor(Color.WHITE);
            pageNo++;
        }
        void drawFooter(Canvas canvas, int no) {
            float y = PAGE_H - 34f;
            canvas.drawLine(MARGIN_L, y - 14f, PAGE_W - MARGIN_R, y - 14f, rulePaint);
            footerPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(footerLeft, MARGIN_L, y, footerPaint);
            footerPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText("第 " + no + " 页", PAGE_W - MARGIN_R, y, footerPaint);
            footerPaint.setTextAlign(Paint.Align.LEFT);
        }
    }

    public static void write(OutputStream out, CaseItem c) throws Exception {
        PdfDocument doc = new PdfDocument();
        String shortTitle = c.title.length() > 18 ? c.title.substring(0, 18) + "…" : c.title;

        TextPaint pTitle = paint(C_TITLE, 19f, true, false);
        TextPaint pMeta = paint(C_MUTED, 9.5f, false, false);
        TextPaint pHead = paint(C_HEAD, 13f, true, false);
        TextPaint pBody = paint(C_BODY, 10.5f, false, false);
        TextPaint pCite = paint(C_BODY, 10.5f, false, false);
        TextPaint pNote = paint(C_MUTED, 9f, false, false);
        Paint headRule = new Paint(Paint.ANTI_ALIAS_FLAG);
        headRule.setColor(C_RULE);
        headRule.setStrokeWidth(0.8f);

        PageState st = new PageState(doc, "以案释法 · " + shortTitle);
        st.page = doc.startPage(new PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, 1).create());
        st.startFirst();

        float pageBottom = PAGE_H - MARGIN_B;
        float[] y = new float[]{MARGIN_T};

        for (Block b : buildBlocks(c)) {
            if (b.type == 0) {
                // 大标题，居中换行
                List<String> lines = wrap(b.text, pTitle, TEXT_W - 20f);
                float lineH = 27f;
                if (y[0] + lineH * lines.size() + 14f > pageBottom) st.newPage();
                y[0] += 6f;
                for (String line : lines) {
                    float w = pTitle.measureText(line);
                    y[0] += lineH;
                    st.canvas().drawText(line, MARGIN_L + (TEXT_W - w) / 2f, y[0], pTitle);
                }
                y[0] += 10f;
            } else if (b.type == 3) {
                List<String> lines = wrap(b.text, pMeta, TEXT_W);
                float lineH = 14.5f;
                if (y[0] + lineH > pageBottom) st.newPage();
                y[0] += lineH;
                st.canvas().drawText(lines.isEmpty() ? "" : lines.get(0), MARGIN_L, y[0], pMeta);
                for (int i = 1; i < lines.size(); i++) {
                    if (y[0] + lineH > pageBottom) st.newPage();
                    y[0] += lineH;
                    st.canvas().drawText(lines.get(i), MARGIN_L, y[0], pMeta);
                }
            } else if (b.type == 1) {
                List<String> lines = wrap(b.text, pHead, TEXT_W);
                float lineH = 20f;
                // 小节标题至少与后续正文同一页：确保本页剩余空间够 2 行
                if (y[0] + lineH * lines.size() + 28f + 2.5f > pageBottom) st.newPage();
                y[0] += 16f;
                for (String line : lines) {
                    y[0] += lineH;
                    st.canvas().drawText(line, MARGIN_L, y[0], pHead);
                }
                y[0] += 5f;
                st.canvas().drawLine(MARGIN_L, y[0], PAGE_W - MARGIN_R, y[0], headRule);
                y[0] += 9f;
            } else {
                TextPaint p = b.type == 4 ? pCite : pBody;
                float indent = b.type == 4 ? 16f : 0f;
                float lineH = 17f;
                y[0] += 3f;
                List<String> lines = wrap(b.text, p, TEXT_W - indent);
                drawWrapped(lines, p, MARGIN_L + indent, y, lineH, pageBottom, st);
                y[0] += 4f;
            }
        }

        st.drawFooter(st.canvas(), st.pageNo);
        doc.finishPage(st.page);
        doc.writeTo(out);
        out.flush();
        doc.close();
    }
}
