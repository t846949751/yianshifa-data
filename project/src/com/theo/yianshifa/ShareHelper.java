package com.theo.yianshifa;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** 系统分享/打开 辅助：统一走 Intent.createChooser + FLAG_GRANT_READ_URI_PERMISSION。 */
public class ShareHelper {

    public static void shareFile(Activity act, Uri uri, String mime, String title, String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
            i.putExtra(Intent.EXTRA_STREAM, uri);
            if (title != null && !title.isEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, title);
            if (text != null && !text.isEmpty()) i.putExtra(Intent.EXTRA_TEXT, text);
            // ClipData 确保部分接收方（如微信）能拿到读权限
            i.setClipData(ClipData.newUri(act.getContentResolver(), title == null ? "file" : title, uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(i, "分享到");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivity(chooser);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(act, "没有可以分享的应用", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(act, "分享失败：" + msg(e), Toast.LENGTH_LONG).show();
        }
    }

    public static void openFile(Activity act, Uri uri, String mime, String failHint) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(act, "未找到可打开该文件的应用" + (failHint == null || failHint.isEmpty() ? "" : "，" + failHint), Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(act, "打开失败：" + msg(e), Toast.LENGTH_LONG).show();
        }
    }

    public static String msg(Throwable e) {
        String m = e == null ? null : e.getMessage();
        return (m == null || m.isEmpty()) ? (e == null ? "未知错误" : e.getClass().getSimpleName()) : m;
    }
}
