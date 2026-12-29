package com.theo.yianshifa;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** 导出 Word / PDF / 同步文件 到 Download/YiAnShiFa，安卓10 起走 MediaStore，失败回退应用专属外部目录。 */
public class ExportManager {

    public static final String SUB_DIR = "YiAnShiFa";
    public static final String MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    public static final String MIME_PDF = "application/pdf";
    public static final String MIME_JSON = "application/json";
    public static final String MIME_ZIP = "application/zip";
    public static final String MIME_TXT = "text/plain";

    public static class ExportResult {
        public boolean ok;
        public Uri uri;
        /** 分享用 Uri（私有目录副本，保证任何接收方都能读）。 */
        public Uri shareUri;
        public String displayPath = "";
        public String fileName = "";
        public String error = "";
    }

    /** 清理非法字符，截断 60 字，加扩展名。 */
    public static String makeFileName(String title, String ext) {
        String t = title == null ? "" : title.trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == '*' || c == '?' || c == '"'
                    || c == '<' || c == '>' || c == '|' || c < 0x20 || c == 0x7F) {
                sb.append('_');
            } else if (Character.isWhitespace(c)) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String clean = sb.toString().trim().replaceAll("\\s+", " ");
        while (clean.endsWith(".")) clean = clean.substring(0, clean.length() - 1).trim();
        if (clean.isEmpty()) clean = "案例";
        if (clean.length() > 60) clean = clean.substring(0, 60).trim();
        return clean + ext;
    }

    public static ExportResult exportWord(Context ctx, CaseItem c) {
        ExportResult r = new ExportResult();
        r.fileName = makeFileName(c.title, ".docx");
        try {
            byte[] data = DocxExporter.build(c);
            return writeToDownloads(ctx, r.fileName, MIME_DOCX, data, r);
        } catch (Throwable e) {
            r.ok = false;
            r.error = msg(e);
            return r;
        }
    }

    public static ExportResult exportPdf(Context ctx, CaseItem c) {
        ExportResult r = new ExportResult();
        r.fileName = makeFileName(c.title, ".pdf");
        try {
            byte[] data;
            try {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                PdfExporter.write(bos, c);
                data = bos.toByteArray();
            } catch (Exception e) {
                throw new Exception("PDF 排版失败：" + msg(e));
            }
            return writeToDownloads(ctx, r.fileName, MIME_PDF, data, r);
        } catch (Throwable e) {
            r.ok = false;
            r.error = msg(e);
            return r;
        }
    }

    /** 通用：把字节写到 Download/YiAnShiFa/<fileName>（API29+ MediaStore，失败回退应用专属外部目录）。 */
    public static ExportResult writeToDownloads(Context ctx, String fileName, String mime, byte[] data, ExportResult r) {
        if (r == null) r = new ExportResult();
        r.fileName = fileName;
        try {
            try {
                OutputStream os = openMediaStore(ctx, fileName, mime, r);
                try {
                    os.write(data);
                    os.flush();
                } finally {
                    os.close();
                }
                r.ok = true;
                r.displayPath = "Download/" + SUB_DIR + "/" + fileName;
                return r;
            } catch (Exception e1) {
                File fallbackDir = ctx.getExternalFilesDir(null);
                if (fallbackDir == null) throw e1;
                File dir = new File(fallbackDir, SUB_DIR);
                if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("无法创建目录");
                File f = new File(dir, fileName);
                FileOutputStream fos = new FileOutputStream(f);
                try {
                    fos.write(data);
                    fos.flush();
                } finally {
                    fos.close();
                }
                r.ok = true;
                r.uri = FileProviderLite.getUriForFile(ctx, f);
                r.displayPath = f.getAbsolutePath();
                return r;
            }
        } catch (Throwable e) {
            r.ok = false;
            r.error = msg(e);
            return r;
        }
    }

    /** 把字节文件写到私有缓存目录（getFilesDir/exports），返回可读的 content:// Uri，用于分享/打开。 */
    public static ExportResult ensureReadableCopy(Context ctx, String fileName, byte[] data) {
        ExportResult r = new ExportResult();
        r.fileName = fileName;
        try {
            File dir = new File(ctx.getFilesDir(), "exports");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("无法创建缓存目录");
            File f = new File(dir, sanitize(fileName));
            FileOutputStream fos = new FileOutputStream(f);
            try {
                fos.write(data);
                fos.flush();
            } finally {
                fos.close();
            }
            r.ok = true;
            r.uri = FileProviderLite.getUriForPrivateFile(ctx, f);
            r.displayPath = f.getAbsolutePath();
            return r;
        } catch (Throwable e) {
            r.ok = false;
            r.error = msg(e);
            return r;
        }
    }

    static String sanitize(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c < 0x20) sb.append('_'); else sb.append(c);
        }
        return sb.toString();
    }

    /**
     * 为分享/打开准备一个稳定的私有副本（getFilesDir/exports + FileProviderLite）。
     * 无论原文件是否走 MediaStore，都返回 content:// 可读 Uri；失败回退 r.uri。
     */
    public static Uri prepareShareCopy(Context ctx, ExportResult r) {
        if (r == null) return null;
        try {
            if (r.uri != null) {
                java.io.InputStream in = ctx.getContentResolver().openInputStream(r.uri);
                if (in != null) {
                    try {
                        File dir = new File(ctx.getFilesDir(), "exports");
                        if (!dir.isDirectory()) dir.mkdirs();
                        File f = new File(dir, sanitize(r.fileName == null || r.fileName.isEmpty() ? "file" : r.fileName));
                        FileOutputStream fos = new FileOutputStream(f);
                        try {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) != -1) fos.write(buf, 0, n);
                            fos.flush();
                        } finally {
                            fos.close();
                        }
                        r.shareUri = FileProviderLite.getUriForPrivateFile(ctx, f);
                    } finally {
                        try { in.close(); } catch (Exception ignore) { }
                    }
                }
            }
        } catch (Throwable ignore) { }
        if (r.shareUri == null) r.shareUri = r.uri;
        return r.shareUri;
    }

    /** 通过 MediaStore 在 Download/YiAnShiFa 创建文件（API 29+）。 */
    static OutputStream openMediaStore(Context ctx, String fileName, String mime, ExportResult r) throws Exception {
        if (Build.VERSION.SDK_INT < 29) throw new Exception("系统版本低于 Android 10");
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUB_DIR + "/");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("MediaStore 创建文件失败");
        if (r != null) r.uri = uri;
        try {
            OutputStream os = cr.openOutputStream(uri);
            if (os == null) throw new Exception("无法打开输出流");
            final Uri furi = uri;
            final ContentResolver fcr = cr;
            // 包一层：close 时清除 pending 标记
            return new OutputStream() {
                boolean closed = false;
                @Override public void write(int b) throws java.io.IOException { os.write(b); }
                @Override public void write(byte[] b, int off, int len) throws java.io.IOException { os.write(b, off, len); }
                @Override public void flush() throws java.io.IOException { os.flush(); }
                @Override public void close() throws java.io.IOException {
                    if (closed) return;
                    closed = true;
                    try { os.flush(); } catch (Exception ignore) { }
                    try { os.close(); } catch (Exception ignore) { }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    try { fcr.update(furi, done, null, null); } catch (Exception ignore) { }
                }
            };
        } catch (Exception e) {
            try { cr.delete(uri, null, null); } catch (Exception ignore) { }
            throw e;
        }
    }

    static String msg(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        return m;
    }
}
