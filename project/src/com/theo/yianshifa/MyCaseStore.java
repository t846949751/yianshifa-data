package com.theo.yianshifa;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 我的案例本地持久化：getFilesDir()/my_cases.json；附件原件存在 getFilesDir()/attachments/。 */
public class MyCaseStore {
    public static final String FILE_NAME = "my_cases.json";
    public static final String ATTACH_DIR = "attachments";

    public static File storeFile(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    public static File attachDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), ATTACH_DIR);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** 读取我的案例；文件不存在或损坏时返回空列表（不抛异常）。 */
    public static List<CaseItem> load(Context ctx) {
        List<CaseItem> list = new ArrayList<CaseItem>();
        try {
            File f = storeFile(ctx);
            if (!f.isFile() || f.length() == 0) return list;
            String body = CaseStore.readAll(new FileInputStream(f));
            JSONObject root = new JSONObject(body);
            JSONArray arr = root.optJSONArray("cases");
            if (arr == null && body.trim().startsWith("[")) arr = new JSONArray(body);
            if (arr == null) return list;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                CaseItem c = CaseItem.fromJson(o);
                c.isMine = true;
                if (c.id.isEmpty()) c.id = "my_" + System.currentTimeMillis() + "_" + i;
                if (c.title.isEmpty() && c.facts.isEmpty()) continue;
                list.add(c);
            }
        } catch (Exception ignore) {
            // 损坏时返回已解析部分/空列表，避免崩溃
        }
        return list;
    }

    /** 原子写回（临时文件 + 重命名，失败回退直接写）。 */
    public static synchronized boolean saveAll(Context ctx, List<CaseItem> cases) {
        try {
            JSONObject root = new JSONObject();
            root.put("updated", new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .format(new java.util.Date()));
            JSONArray arr = new JSONArray();
            for (CaseItem c : cases) {
                c.isMine = true;
                if (c.id == null || c.id.isEmpty()) {
                    c.id = "my_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
                }
                arr.put(c.toJson());
            }
            root.put("cases", arr);
            byte[] data = root.toString().getBytes(StandardCharsets.UTF_8);
            File dir = ctx.getFilesDir();
            File tmp = new File(dir, FILE_NAME + ".tmp");
            File dst = storeFile(ctx);
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(data);
                out.flush();
                out.getFD().sync();
            } finally {
                out.close();
            }
            if (!tmp.renameTo(dst)) {
                FileOutputStream out2 = new FileOutputStream(dst);
                try {
                    out2.write(data);
                    out2.flush();
                } finally {
                    out2.close();
                }
                tmp.delete();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 新增或按 id 更新。 */
    public static synchronized boolean upsert(Context ctx, CaseItem c) {
        if (c.id == null || c.id.isEmpty()) {
            c.id = "my_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
        }
        c.isMine = true;
        List<CaseItem> list = load(ctx);
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            CaseItem e = list.get(i);
            if (e.id.equals(c.id)) {
                list.set(i, c);
                replaced = true;
                break;
            }
        }
        if (!replaced) list.add(0, c);
        return saveAll(ctx, list);
    }

    /** 删除指定案例，同时删除其附件文件。 */
    public static synchronized boolean delete(Context ctx, String id) {
        List<CaseItem> list = load(ctx);
        CaseItem target = null;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                target = list.remove(i);
                break;
            }
        }
        boolean ok = saveAll(ctx, list);
        if (target != null && target.attachmentFile != null && !target.attachmentFile.isEmpty()) {
            // 仅当没有其他案例仍引用同一附件文件时才删除
            boolean stillUsed = false;
            for (CaseItem c : list) {
                if (target.attachmentFile.equals(c.attachmentFile)) { stillUsed = true; break; }
            }
            if (!stillUsed) {
                try {
                    File f = new File(attachDir(ctx), target.attachmentFile);
                    if (f.isFile() && f.getCanonicalPath().startsWith(attachDir(ctx).getCanonicalPath() + File.separator)) {
                        f.delete();
                    }
                } catch (Exception ignore) { }
            }
        }
        return ok;
    }

    public static CaseItem findById(Context ctx, String id) {
        if (id == null) return null;
        for (CaseItem c : load(ctx)) {
            if (id.equals(c.id)) return c;
        }
        return null;
    }

    /** 把上传的原文件复制到 attachments/，返回存储文件名；失败返回 null。 */
    public static String saveAttachment(Context ctx, InputStream in, String originName) {
        try {
            String safe = sanitizeName(originName);
            String stored = "att_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 100000) + "_" + safe;
            File dir = attachDir(ctx);
            File dst = new File(dir, stored);
            FileOutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                out.flush();
            } finally {
                out.close();
            }
            return stored;
        } catch (Exception e) {
            return null;
        }
    }

    public static File attachmentFile(Context ctx, CaseItem c) {
        if (c == null || c.attachmentFile == null || c.attachmentFile.isEmpty()) return null;
        try {
            File dir = attachDir(ctx);
            File f = new File(dir, c.attachmentFile);
            if (!f.getCanonicalPath().startsWith(dir.getCanonicalPath() + File.separator)) return null;
            return f.isFile() ? f : null;
        } catch (Exception e) {
            return null;
        }
    }

    static String sanitizeName(String name) {
        if (name == null) name = "file";
        name = name.replace('\\', '/');
        int idx = name.lastIndexOf('/');
        if (idx >= 0) name = name.substring(idx + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == '*' || c == '?' || c == '"'
                    || c == '<' || c == '>' || c == '|' || c < 0x20 || c == 0x7F) sb.append('_');
            else sb.append(c);
        }
        String s = sb.toString().trim();
        if (s.isEmpty()) s = "file";
        if (s.length() > 80) {
            int dot = s.lastIndexOf('.');
            String ext = (dot > 0 && s.length() - dot <= 10) ? s.substring(dot) : "";
            s = s.substring(0, 80 - ext.length()) + ext;
        }
        return s;
    }

    static byte[] readBytes(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }
}
