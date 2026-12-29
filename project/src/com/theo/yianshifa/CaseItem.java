package com.theo.yianshifa;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 单个案例的数据模型。 */
public class CaseItem {
    public String id = "";
    public boolean isMine = false;
    public String title = "";
    public String region = "";
    public String province = "";
    public String timeText = "";
    public String facts = "";
    public String law = "";
    public String result = "";
    public String keyPoint = "";
    public String sourceName = "";
    public String sourceUrl = "";
    public String sortKey = "";
    /** 附件原始文件名（展示用）。 */
    public String attachmentName = "";
    /** 附件在 getFilesDir()/attachments/ 下的存储文件名。 */
    public String attachmentFile = "";
    public long createdAt = 0;
    public List<String> categories = new ArrayList<String>();
    public List<String> citations = new ArrayList<String>();

    /** 从 law 字段提取《…》第X条（当 citations 缺失时使用）。 */
    static final Pattern CITE_PATTERN = Pattern.compile(
            "《[^》]+》(?:第[0-9零一二三四五六七八九十百千两]+条(?:之[一二三四五六七八九十]+)?"
            + "(?:第[0-9零一二三四五六七八九十百千两]+款)?(?:第[0-9零一二三四五六七八九十百千两]+项)?)?");

    public static CaseItem fromJson(JSONObject o) {
        CaseItem c = new CaseItem();
        c.id = safe(o, "id");
        c.isMine = o.optBoolean("mine", false);
        c.title = safe(o, "title");
        c.region = safe(o, "region");
        c.province = safe(o, "province");
        c.timeText = safe(o, "timeText");
        c.facts = safe(o, "facts");
        c.law = safe(o, "law");
        c.result = safe(o, "result");
        c.keyPoint = safe(o, "keyPoint");
        c.sourceName = safe(o, "sourceName");
        c.sourceUrl = safe(o, "sourceUrl");
        c.sortKey = safe(o, "sortKey");
        c.attachmentName = safe(o, "attachmentName");
        c.attachmentFile = safe(o, "attachmentFile");
        c.createdAt = o.optLong("createdAt", 0);
        JSONArray cats = o.optJSONArray("categories");
        if (cats != null) {
            for (int i = 0; i < cats.length(); i++) {
                String s = cats.optString(i, "").trim();
                if (!s.isEmpty()) c.categories.add(s);
            }
        }
        JSONArray cits = o.optJSONArray("citations");
        if (cits != null) {
            for (int i = 0; i < cits.length(); i++) {
                String s = cits.optString(i, "").trim();
                if (!s.isEmpty()) c.citations.add(s);
            }
        }
        return c;
    }

    /** 序列化为 JSON（我的案例持久化、同步导出、编辑页传递共用）。 */
    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("mine", isMine);
            o.put("title", title);
            o.put("region", region);
            o.put("province", province);
            o.put("timeText", timeText);
            o.put("facts", facts);
            o.put("law", law);
            o.put("result", result);
            o.put("keyPoint", keyPoint);
            o.put("sourceName", sourceName);
            o.put("sourceUrl", sourceUrl);
            o.put("sortKey", sortKey);
            o.put("attachmentName", attachmentName);
            o.put("attachmentFile", attachmentFile);
            o.put("createdAt", createdAt);
            JSONArray cats = new JSONArray();
            for (String s : categories) if (s != null && !s.trim().isEmpty()) cats.put(s.trim());
            o.put("categories", cats);
            JSONArray cits = new JSONArray();
            for (String s : citations) if (s != null && !s.trim().isEmpty()) cits.put(s.trim());
            o.put("citations", cits);
        } catch (Exception ignore) { }
        return o;
    }

    static String safe(JSONObject o, String key) {
        String v = o.optString(key, "");
        return v == null ? "" : v.trim();
    }

    /** 列表展开状态用的唯一键（避免我的案例与官方案例同名冲突）。 */
    public String key() {
        if (isMine) return "my:" + (id == null || id.isEmpty() ? title : id);
        return "off:" + title;
    }

    /** 展示用引用条例列表：优先 citations，缺失时从 law 提取《…》第X条。 */
    public List<String> displayCitations() {
        LinkedHashSet<String> set = new LinkedHashSet<String>();
        for (String s : citations) {
            if (s != null && !s.trim().isEmpty()) set.add(s.trim());
        }
        if (set.isEmpty() && law != null && !law.trim().isEmpty()) {
            Matcher m = CITE_PATTERN.matcher(law);
            while (m.find()) set.add(m.group().trim());
            if (set.isEmpty()) set.add(law.trim());
        }
        return new ArrayList<String>(set);
    }

    public String categoriesText() {
        StringBuilder sb = new StringBuilder();
        for (String s : categories) {
            if (sb.length() > 0) sb.append("、");
            sb.append(s);
        }
        return sb.length() > 0 ? sb.toString() : "未分类";
    }

    /** 搜索用文本：标题/地区/案情/法条（law + citations）。 */
    public String haystack() {
        StringBuilder sb = new StringBuilder();
        sb.append(title).append('\n').append(region).append('\n').append(province).append('\n');
        sb.append(facts).append('\n').append(law).append('\n');
        sb.append(result).append('\n').append(keyPoint).append('\n');
        for (String s : citations) sb.append(s).append('\n');
        return sb.toString().toLowerCase(Locale.CHINA);
    }
}
