package com.theo.yianshifa;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * 轻量级本地文件 ContentProvider（等价于 androidx FileProvider，但零依赖）。
 * 两个根：
 *   export/... -> getExternalFilesDir(null) 下（导出回退目录）
 *   files/...  -> getFilesDir() 下（附件原件、同步 zip 等）
 */
public class FileProviderLite extends ContentProvider {
    public static final String AUTHORITY = "com.theo.yianshifa.fileprovider";
    static final String ROOT_EXPORT = "export";
    static final String ROOT_FILES = "files";

    /** 给应用私有目录（getFilesDir 下）的文件生成 content:// Uri。 */
    public static Uri getUriForPrivateFile(Context ctx, File file) {
        String base = ctx.getFilesDir().getAbsolutePath();
        String path = file.getAbsolutePath();
        String rel = path.startsWith(base) ? path.substring(base.length()) : "/" + file.getName();
        if (!rel.startsWith("/")) rel = "/" + rel;
        return Uri.parse("content://" + AUTHORITY + "/" + ROOT_FILES + rel);
    }

    /** 给应用专属外部目录下的文件生成 content:// Uri；不在该目录时回退到私有目录形式。 */
    public static Uri getUriForFile(Context ctx, File file) {
        File base = ctx.getExternalFilesDir(null);
        String basePath = base == null ? "" : base.getAbsolutePath();
        String path = file.getAbsolutePath();
        if (!basePath.isEmpty() && path.startsWith(basePath)) {
            String rel = path.substring(basePath.length());
            if (!rel.startsWith("/")) rel = "/" + rel;
            return Uri.parse("content://" + AUTHORITY + "/" + ROOT_EXPORT + rel);
        }
        return getUriForPrivateFile(ctx, file);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null) return "application/octet-stream";
        return mimeForName(name);
    }

    public static String mimeForName(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".pdf")) return ExportManager.MIME_PDF;
        if (lower.endsWith(".docx")) return ExportManager.MIME_DOCX;
        if (lower.endsWith(".doc")) return "application/msword";
        if (lower.endsWith(".txt")) return "text/plain";
        if (lower.endsWith(".json")) return ExportManager.MIME_JSON;
        if (lower.endsWith(".zip")) return ExportManager.MIME_ZIP;
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".bmp")) return "image/bmp";
        if (lower.endsWith(".heic")) return "image/heic";
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("不支持写入");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("不支持删除");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("不支持修改");
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = resolve(uri);
        if (file == null || !file.isFile()) throw new FileNotFoundException("文件不存在");
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    File resolve(Uri uri) {
        Context ctx = getContext();
        if (ctx == null) return null;
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() < 2) return null;
        String root = segs.get(0);
        File base;
        if (ROOT_FILES.equals(root)) base = ctx.getFilesDir();
        else if (ROOT_EXPORT.equals(root)) base = ctx.getExternalFilesDir(null);
        else return null;
        if (base == null) return null;
        StringBuilder rel = new StringBuilder();
        for (int i = 1; i < segs.size(); i++) {
            if (i > 1) rel.append('/');
            rel.append(segs.get(i));
        }
        File f = new File(base, rel.toString());
        try {
            String baseCanon = base.getCanonicalPath();
            String fCanon = f.getCanonicalPath();
            if (!fCanon.startsWith(baseCanon + File.separator)) return null;
            return f;
        } catch (Exception e) {
            return null;
        }
    }
}
