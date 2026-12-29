package com.theo.yianshifa;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 案例数据：内置 assets、私有目录缓存、远程拉取与解析。 */
public class CaseStore {
    public static final String REMOTE_URL =
            "https://raw.githubusercontent.com/t846949751/yianshifa-data/main/cases.json";
    public static final String CACHE_FILE = "cases_cache.json";
    public static final String ASSET_FILE = "cases.json";

    public static class CaseData {
        public String updated = "";
        public List<CaseItem> cases = new ArrayList<CaseItem>();
    }

    /** 解析 cases.json；格式不合法或为空时抛异常。 */
    public static CaseData parse(String json) throws Exception {
        if (json == null) throw new Exception("数据为空");
        JSONObject root = new JSONObject(json);
        CaseData d = new CaseData();
        d.updated = root.optString("updated", "");
        JSONArray arr = root.optJSONArray("cases");
        if (arr == null) throw new Exception("缺少 cases 数组");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            CaseItem c = CaseItem.fromJson(o);
            if (c.title.isEmpty()) continue;
            d.cases.add(c);
        }
        if (d.cases.isEmpty()) throw new Exception("案例列表为空");
        return d;
    }

    public static String readAsset(Context ctx) throws Exception {
        InputStream in = ctx.getAssets().open(ASSET_FILE);
        return readAll(in);
    }

    public static CaseData loadBundled(Context ctx) {
        try {
            return parse(readAsset(ctx));
        } catch (Exception e) {
            return new CaseData();
        }
    }

    public static CaseData readCache(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), CACHE_FILE);
            if (!f.isFile() || f.length() == 0) return null;
            FileInputStream in = new FileInputStream(f);
            String body = readAll(in);
            CaseData d = parse(body);
            return d.cases.isEmpty() ? null : d;
        } catch (Exception e) {
            return null;
        }
    }

    public static void writeCache(Context ctx, String body) {
        try {
            File dir = ctx.getFilesDir();
            File tmp = new File(dir, CACHE_FILE + ".tmp");
            File dst = new File(dir, CACHE_FILE);
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(body.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } finally {
                out.close();
            }
            if (!tmp.renameTo(dst)) {
                // 某些文件系统 rename 覆盖失败，改为直接写
                FileOutputStream out2 = new FileOutputStream(dst);
                try {
                    out2.write(body.getBytes(StandardCharsets.UTF_8));
                    out2.flush();
                } finally {
                    out2.close();
                }
                tmp.delete();
            }
        } catch (Exception ignore) {
            // 缓存写失败不影响使用
        }
    }

    /** 远程拉取（带时间戳防缓存）。 */
    public static String fetchRemote() throws Exception {
        String urlStr = REMOTE_URL + (REMOTE_URL.contains("?") ? "&" : "?")
                + "t=" + System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("GET");
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache, no-store");
            conn.setRequestProperty("Pragma", "no-cache");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "YiAnShiFa/1.1 (Android)");
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new Exception("服务器返回 HTTP " + code);
            }
            return readAll(conn.getInputStream());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static String readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (Exception ignore) { }
        }
    }
}
