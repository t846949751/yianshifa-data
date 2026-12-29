package com.theo.yianshifa;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 以案释法主界面：筛选、搜索、卡片列表、详情展开、Word/PDF 导出、我的案例、同步导出。 */
public class MainActivity extends Activity {

    static final int REQ_IMPORT = 2001;
    static final int REQ_EDIT = 2002;

    static final int BG = 0xFFF3F5F9;
    static final int CARD = 0xFFFFFFFF;
    static final int PRIMARY = 0xFF1F3A6E;
    static final int PRIMARY_LIGHT = 0xFFE8EEF8;
    static final int ACCENT = 0xFFB3261E;
    static final int TEXT = 0xFF1B2330;
    static final int MUTED = 0xFF6E7A8C;
    static final int LINE = 0xFFE2E7EF;
    static final int GOLD_BG = 0xFFFFF4D6;
    static final int GOLD_TX = 0xFF8A5A00;
    static final int GREY_BG = 0xFFECEFF3;
    static final int MINE_BG = 0xFFE0F2EF;
    static final int MINE_TX = 0xFF00796B;

    static final String[] CATEGORIES = {"全部", "违法建设", "违法用地", "刑事入罪", "通报督办", "公益诉讼"};
    static final String ALL_PROVINCES = "全部省份";

    final Handler ui = new Handler(Looper.getMainLooper());

    // 数据
    List<CaseItem> allCases = new ArrayList<CaseItem>();      // 官方案例（内置/缓存/远程）
    List<CaseItem> myCases = new ArrayList<CaseItem>();       // 我的案例
    List<CaseItem> shownCases = new ArrayList<CaseItem>();
    String updated = "";
    int bundledCount = 0;
    boolean loading = false;
    final Set<String> expanded = new HashSet<String>();

    // 筛选状态
    String curCategory = "全部";
    String curProvince = ALL_PROVINCES;
    String curQuery = "";

    // 视图
    TextView subtitleView;
    TextView statusView;
    LinearLayout chipRow;
    Spinner provinceSpinner;
    EditText searchBox;
    LinearLayout listBox;
    TextView emptyView;
    Button refreshBtn;
    Button syncBtn;
    final List<TextView> chipViews = new ArrayList<TextView>();
    boolean spinnerReady = false;

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp((int) radiusDp));
        return g;
    }

    GradientDrawable roundStroke(int color, float radiusDp, int strokeColor, int strokeW) {
        GradientDrawable g = round(color, radiusDp);
        g.setStroke(dp(strokeW), strokeColor);
        return g;
    }

    TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    LinearLayout vert() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout horiz() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    Button smallButton(String text, int bg, int fg, int stroke) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTextColor(fg);
        if (stroke != 0) b.setBackground(roundStroke(bg, 8, stroke, 1));
        else b.setBackground(round(bg, 8));
        b.setPadding(dp(12), dp(5), dp(12), dp(5));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());

        // 先用缓存（若有），否则内置
        CaseStore.CaseData bundled = CaseStore.loadBundled(this);
        bundledCount = bundled.cases.size();
        CaseStore.CaseData cache = CaseStore.readCache(this);
        if (cache != null && cache.cases.size() >= bundledCount) {
            applyData(cache, null);
        } else {
            applyData(bundled, null);
        }
        loadMyCases();
        // 每次打开后台拉取
        fetchRemote(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从识别结果/编辑页返回后刷新我的案例
        List<CaseItem> fresh = MyCaseStore.load(this);
        if (fresh.size() != myCases.size() || !sameIds(fresh, myCases)) {
            myCases = fresh;
            rebuildProvinceSpinner();
            applyFilter();
        }
    }

    boolean sameIds(List<CaseItem> a, List<CaseItem> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).id.equals(b.get(i).id)) return false;
            if (!a.get(i).title.equals(b.get(i).title)) return false;
        }
        return true;
    }

    void loadMyCases() {
        myCases = MyCaseStore.load(this);
    }

    View buildUi() {
        LinearLayout root = vert();
        root.setBackgroundColor(BG);

        // ===== 顶部标题栏 =====
        LinearLayout bar = vert();
        bar.setBackgroundColor(PRIMARY);
        bar.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout topRow = horiz();
        TextView title = tv("以案释法", 22, 0xFFFFFFFF, true);
        topRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        refreshBtn = smallButton("刷新案例", 0xFFFFFFFF, PRIMARY, 0);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { fetchRemote(true); }
        });
        topRow.addView(refreshBtn);
        bar.addView(topRow);

        // 操作行：添加案例 + 导出同步文件
        LinearLayout actionRow = horiz();
        actionRow.setPadding(0, dp(10), 0, 0);
        Button addBtn = smallButton("＋ 添加案例", 0xFFFFC857, PRIMARY, 0);
        addBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        addBtn.setTypeface(Typeface.DEFAULT_BOLD);
        addBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openImport(); }
        });
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.rightMargin = dp(8);
        actionRow.addView(addBtn, addLp);

        syncBtn = smallButton("导出同步文件", 0xFFDCE8FF, PRIMARY, 0);
        syncBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        syncBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doSyncExport(); }
        });
        actionRow.addView(syncBtn);
        bar.addView(actionRow);

        subtitleView = tv("数据更新：—，共 0 案", 12, 0xFFC9D6EE, false);
        subtitleView.setPadding(0, dp(6), 0, 0);
        bar.addView(subtitleView);

        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ===== 顶部提示条 =====
        statusView = tv("", 13, GOLD_TX, false);
        statusView.setPadding(dp(16), dp(8), dp(16), dp(8));
        statusView.setBackgroundColor(GOLD_BG);
        statusView.setVisibility(View.GONE);
        root.addView(statusView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ===== 筛选区 =====
        LinearLayout filterWrap = vert();
        filterWrap.setBackgroundColor(CARD);
        filterWrap.setPadding(0, dp(8), 0, dp(8));

        // 分类标签行（可横向滚动）
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        chipRow = horiz();
        chipRow.setPadding(dp(12), 0, dp(12), 0);
        for (final String cat : CATEGORIES) {
            final TextView chip = tv(cat, 13, TEXT, false);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setGravity(Gravity.CENTER);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    curCategory = cat;
                    updateChips();
                    applyFilter();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chipRow.addView(chip, lp);
            chipViews.add(chip);
        }
        hsv.addView(chipRow);
        filterWrap.addView(hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 省份 + 搜索行
        LinearLayout row2 = horiz();
        row2.setPadding(dp(12), dp(8), dp(12), 0);

        provinceSpinner = new Spinner(this);
        provinceSpinner.setBackground(roundStroke(0xFFF7F9FC, 8, LINE, 1));
        provinceSpinner.setPadding(dp(4), 0, dp(4), 0);
        provinceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!spinnerReady) return;
                Object o = parent.getItemAtPosition(position);
                curProvince = o == null ? ALL_PROVINCES : o.toString();
                applyFilter();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, dp(40), 0.42f);
        spLp.rightMargin = dp(8);
        row2.addView(provinceSpinner, spLp);

        searchBox = new EditText(this);
        searchBox.setHint("搜索标题/地区/案情/法条");
        searchBox.setHintTextColor(0xFF9AA5B5);
        searchBox.setTextColor(TEXT);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        searchBox.setSingleLine(true);
        searchBox.setPadding(dp(10), 0, dp(10), 0);
        searchBox.setBackground(roundStroke(0xFFF7F9FC, 8, LINE, 1));
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                curQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.CHINA);
                applyFilter();
            }
        });
        row2.addView(searchBox, new LinearLayout.LayoutParams(0, dp(40), 0.58f));

        filterWrap.addView(row2, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(filterWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ===== 列表 =====
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout inner = vert();
        inner.setPadding(dp(12), dp(10), dp(12), dp(24));

        // 我的案例区说明条
        TextView mineHint = tv("我的案例：点顶部「＋ 添加案例」上传文件自动识别；「导出同步文件」把同步文件发给 Somi，核实后会加进空间以案释法。", 11, MUTED, false);
        mineHint.setPadding(dp(4), 0, dp(4), dp(10));
        inner.addView(mineHint);

        listBox = vert();
        inner.addView(listBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        emptyView = tv("没有符合条件的案例", 14, MUTED, false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(0, dp(40), 0, dp(40));
        emptyView.setVisibility(View.GONE);
        inner.addView(emptyView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView foot = tv("内容来自公开通报与官方发布，仅供学习参考。", 11, 0xFF9AA5B5, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(12), 0, 0);
        inner.addView(foot);
        sv.addView(inner, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        updateChips();
        return root;
    }

    void updateChips() {
        for (int i = 0; i < chipViews.size(); i++) {
            TextView chip = chipViews.get(i);
            boolean active = CATEGORIES[i].equals(curCategory);
            chip.setTextColor(active ? 0xFFFFFFFF : TEXT);
            chip.setBackground(round(active ? PRIMARY : PRIMARY_LIGHT, 16));
            chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    void showStatus(String msg, boolean gold) {
        if (TextUtils.isEmpty(msg)) {
            statusView.setVisibility(View.GONE);
            return;
        }
        statusView.setText(msg);
        statusView.setTextColor(gold ? GOLD_TX : MUTED);
        statusView.setBackgroundColor(gold ? GOLD_BG : GREY_BG);
        statusView.setVisibility(View.VISIBLE);
    }

    // ============ 数据加载 ============

    void applyData(CaseStore.CaseData d, String statusMsg) {
        List<CaseItem> sorted = new ArrayList<CaseItem>(d.cases);
        Collections.sort(sorted, new Comparator<CaseItem>() {
            @Override public int compare(CaseItem a, CaseItem b) {
                String x = a.sortKey == null ? "" : a.sortKey;
                String y = b.sortKey == null ? "" : b.sortKey;
                return y.compareTo(x);
            }
        });
        allCases = sorted;
        updated = d.updated == null ? "" : d.updated;
        rebuildProvinceSpinner();
        if (statusMsg != null) showStatus(statusMsg, false);
        applyFilter();
    }

    void updateSubtitle() {
        String u = updated.isEmpty() ? "—" : updated;
        String s = "数据更新：" + u + "，官方" + allCases.size() + "案";
        if (!myCases.isEmpty()) s += "，我的" + myCases.size() + "案";
        subtitleView.setText(s);
    }

    void rebuildProvinceSpinner() {
        LinkedHashSet<String> set = new LinkedHashSet<String>();
        set.add(ALL_PROVINCES);
        for (CaseItem c : allCases) {
            String p = c.province == null ? "" : c.province.trim();
            if (!p.isEmpty()) set.add(p);
        }
        for (CaseItem c : myCases) {
            String p = c.province == null ? "" : c.province.trim();
            if (!p.isEmpty()) set.add(p);
        }
        List<String> items = new ArrayList<String>(set);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerReady = false;
        provinceSpinner.setAdapter(ad);
        int idx = items.indexOf(curProvince);
        if (idx >= 0) provinceSpinner.setSelection(idx); else curProvince = ALL_PROVINCES;
        spinnerReady = true;
        updateSubtitle();
    }

    void fetchRemote(final boolean manual) {
        if (loading) {
            if (manual) Toast.makeText(this, "正在刷新，请稍候…", Toast.LENGTH_SHORT).show();
            return;
        }
        loading = true;
        refreshBtn.setEnabled(false);
        refreshBtn.setText("刷新中…");
        if (manual) showStatus("正在获取最新案例…", true);

        final Set<String> oldTitles = new HashSet<String>();
        for (CaseItem c : allCases) oldTitles.add(c.title);

        new Thread(new Runnable() {
            @Override public void run() {
                CaseStore.CaseData fresh = null;
                String err = null;
                try {
                    String body = CaseStore.fetchRemote();
                    CaseStore.CaseData d = CaseStore.parse(body);
                    if (d.cases.size() >= bundledCount && !d.cases.isEmpty()) {
                        fresh = d;
                        CaseStore.writeCache(MainActivity.this, body);
                    } else {
                        err = "线上案例数少于内置";
                    }
                } catch (Exception e) {
                    err = e.getMessage();
                    if (err == null || err.isEmpty()) err = e.getClass().getSimpleName();
                }
                final CaseStore.CaseData f = fresh;
                final String fe = err == null ? "" : err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        loading = false;
                        refreshBtn.setEnabled(true);
                        refreshBtn.setText("刷新案例");
                        if (f != null) {
                            int added = 0;
                            for (CaseItem c : f.cases) if (!oldTitles.contains(c.title)) added++;
                            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
                            String msg;
                            boolean gold = false;
                            if (today.equals(f.updated) && added > 0) {
                                msg = "今日有新案例";
                                gold = true;
                            } else {
                                msg = "";
                            }
                            applyData(f, null);
                            if (!msg.isEmpty()) showStatus(msg, true);
                            else showStatus("", false);
                            if (manual) {
                                String t = "已更新为最新数据";
                                if (added > 0) t += "，新增 " + added + " 案";
                                Toast.makeText(MainActivity.this, t, Toast.LENGTH_SHORT).show();
                            }
                        } else {
                            CaseStore.CaseData cache = CaseStore.readCache(MainActivity.this);
                            if (cache != null && cache.cases.size() >= bundledCount && allCases.size() < cache.cases.size()) {
                                applyData(cache, "暂无新数据，显示缓存案例");
                            } else {
                                // 保持当前显示（内置/缓存），顶部中文提示
                                boolean usingCache = cache != null && cache.cases.size() >= bundledCount && allCases.size() == cache.cases.size();
                                showStatus(usingCache ? "暂无新数据，显示缓存案例" : "暂无新数据，显示内置案例", false);
                            }
                            if (manual) {
                                String t = "刷新失败，已显示本地案例";
                                if (!fe.isEmpty()) t += "（" + fe + "）";
                                Toast.makeText(MainActivity.this, t, Toast.LENGTH_SHORT).show();
                            }
                        }
                    }
                });
            }
        }).start();
    }

    // ============ 筛选与列表 ============

    void applyFilter() {
        List<CaseItem> shown = new ArrayList<CaseItem>();
        // 我的案例置顶，然后官方案例
        for (CaseItem c : myCases) {
            if (matches(c)) shown.add(c);
        }
        for (CaseItem c : allCases) {
            if (matches(c)) shown.add(c);
        }
        shownCases = shown;
        listBox.removeAllViews();
        for (CaseItem c : shown) {
            listBox.addView(buildCard(c));
        }
        emptyView.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        updateSubtitle();
    }

    boolean matches(CaseItem c) {
        if (!"全部".equals(curCategory) && !c.categories.contains(curCategory)) return false;
        if (!ALL_PROVINCES.equals(curProvince)) {
            String p = c.province == null ? "" : c.province.trim();
            if (!curProvince.equals(p)) return false;
        }
        if (!curQuery.isEmpty() && !c.haystack().contains(curQuery)) return false;
        return true;
    }

    View buildCard(final CaseItem c) {
        final LinearLayout card = vert();
        card.setBackground(roundStroke(CARD, 12, LINE, 1));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);

        // 标题（我的案例前加徽标）
        LinearLayout titleRow = horiz();
        if (c.isMine) {
            TextView badge = tv("我的案例", 11, 0xFFFFFFFF, true);
            badge.setPadding(dp(8), dp(2), dp(8), dp(2));
            badge.setBackground(round(MINE_TX, 10));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.rightMargin = dp(6);
            titleRow.addView(badge, blp);
        }
        TextView title = tv(c.title, 16, TEXT, true);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (c.isMine) {
            TextView editLink = tv("编辑", 13, PRIMARY, true);
            editLink.setPadding(dp(8), dp(4), dp(2), dp(4));
            editLink.setPaintFlags(editLink.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            editLink.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openEdit(c); }
            });
            titleRow.addView(editLink);
        }
        card.addView(titleRow);

        // 分类标签
        LinearLayout tagRow = horiz();
        tagRow.setPadding(0, dp(6), 0, 0);
        for (String cat : c.categories) {
            TextView tag = tv(cat, 11, tagColor(cat), false);
            tag.setPadding(dp(8), dp(2), dp(8), dp(2));
            tag.setBackground(round(tagBg(cat), 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            tagRow.addView(tag, lp);
        }
        if (!c.categories.isEmpty()) card.addView(tagRow);

        // 地区 + 时间
        TextView meta = tv("地区：" + (c.region.isEmpty() ? "—" : c.region), 12, MUTED, false);
        meta.setPadding(0, dp(6), 0, 0);
        card.addView(meta);
        TextView timeTv = tv("时间：" + (c.timeText.isEmpty() ? "—" : c.timeText), 12, MUTED, false);
        timeTv.setPadding(0, dp(2), 0, 0);
        card.addView(timeTv);

        // 释法要点
        TextView kp = tv("释法要点：" + (c.keyPoint.isEmpty() ? "—" : c.keyPoint), 13, ACCENT, false);
        kp.setPadding(dp(10), dp(8), dp(10), dp(8));
        kp.setBackground(round(0xFFFFF6F5, 8));
        LinearLayout.LayoutParams kpLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kpLp.topMargin = dp(8);
        card.addView(kp, kpLp);

        // 引用条例区（每个案例下方单独列出，逐条编号）
        List<String> cits = c.displayCitations();
        TextView citeHead = tv("引用条例", 13, PRIMARY, true);
        citeHead.setPadding(0, dp(10), 0, dp(2));
        card.addView(citeHead);
        if (cits.isEmpty()) {
            TextView none = tv("（数据未提供引用条例）", 12, MUTED, false);
            card.addView(none);
        } else {
            for (int i = 0; i < cits.size(); i++) {
                TextView item = tv((i + 1) + ". " + cits.get(i), 13, TEXT, false);
                item.setPadding(dp(4), dp(2), 0, dp(2));
                card.addView(item);
            }
        }

        // 展开区（详情）
        final LinearLayout detail = vert();
        final boolean isOpen = expanded.contains(c.key());
        detail.setVisibility(isOpen ? View.VISIBLE : View.GONE);
        detail.setPadding(0, dp(6), 0, 0);

        addSection(detail, "案情", c.facts);
        addSection(detail, "法律依据", c.law);
        addSection(detail, "处理结果", c.result);
        addSection(detail, "释法要点", c.keyPoint);

        if (c.isMine) {
            TextView attHead = tv("附件原件", 13, PRIMARY, true);
            attHead.setPadding(0, dp(6), 0, dp(2));
            detail.addView(attHead);
            if (c.attachmentName.isEmpty()) {
                detail.addView(tv("（无附件）", 13, MUTED, false));
            } else {
                TextView att = tv("📎 " + c.attachmentName + "（点击用系统应用打开）", 13, 0xFF1A66CC, false);
                att.setPadding(0, dp(4), 0, dp(2));
                att.setPaintFlags(att.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
                att.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { openAttachment(c); }
                });
                detail.addView(att);
                boolean exists = MyCaseStore.attachmentFile(this, c) != null;
                if (!exists) {
                    detail.addView(tv("（附件文件本机未找到，可能已被删除）", 12, MUTED, false));
                }
            }
        }

        TextView srcHead = tv("来源名称", 13, PRIMARY, true);
        srcHead.setPadding(0, dp(6), 0, dp(2));
        detail.addView(srcHead);
        TextView srcName = tv(c.sourceName.isEmpty() ? "—" : c.sourceName, 13, TEXT, false);
        detail.addView(srcName);
        if (!c.sourceUrl.isEmpty()) {
            TextView link = tv("查看原文：" + c.sourceUrl, 13, 0xFF1A66CC, false);
            link.setPadding(0, dp(4), 0, dp(2));
            link.setPaintFlags(link.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            link.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openUrl(c.sourceUrl); }
            });
            detail.addView(link);
        }
        card.addView(detail);

        // 点击卡片展开/收起
        final View.OnClickListener toggle = new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean open = detail.getVisibility() != View.VISIBLE;
                detail.setVisibility(open ? View.VISIBLE : View.GONE);
                if (open) expanded.add(c.key()); else expanded.remove(c.key());
            }
        };
        card.setOnClickListener(toggle);
        title.setOnClickListener(toggle);
        titleRow.setClickable(false);
        TextView expandHint = tv(isOpen ? "▲ 收起详情" : "▼ 点击展开全部详情", 12, PRIMARY, false);
        expandHint.setPadding(0, dp(8), 0, 0);
        expandHint.setGravity(Gravity.CENTER);
        expandHint.setOnClickListener(toggle);
        card.addView(expandHint);

        // 底部按钮：下载 Word / 下载 PDF
        LinearLayout btnRow = horiz();
        btnRow.setPadding(0, dp(8), 0, 0);
        Button wordBtn = smallButton("下载Word", PRIMARY, 0xFFFFFFFF, 0);
        Button pdfBtn = smallButton("下载PDF", ACCENT, 0xFFFFFFFF, 0);
        wordBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doExport(c, true); }
        });
        pdfBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doExport(c, false); }
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        b1.rightMargin = dp(8);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        if (c.isMine) {
            b2.rightMargin = dp(8);
        }
        btnRow.addView(wordBtn, b1);
        btnRow.addView(pdfBtn, b2);
        if (c.isMine) {
            Button delBtn = smallButton("删除", 0xFFFFE1DF, ACCENT, 0);
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmDelete(c); }
            });
            btnRow.addView(delBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(btnRow);

        tagRow.setClickable(false);
        return card;
    }

    void addSection(LinearLayout parent, String head, String body) {
        TextView h = tv(head, 13, PRIMARY, true);
        h.setPadding(0, dp(6), 0, dp(2));
        parent.addView(h);
        TextView b = tv(body == null || body.trim().isEmpty() ? "—" : body, 13, TEXT, false);
        parent.addView(b);
    }

    int tagColor(String cat) {
        if ("违法建设".equals(cat)) return 0xFFB3261E;
        if ("违法用地".equals(cat)) return 0xFF8A5A00;
        if ("刑事入罪".equals(cat)) return 0xFF6A1B9A;
        if ("通报督办".equals(cat)) return 0xFF1565C0;
        if ("公益诉讼".equals(cat)) return 0xFF00796B;
        return PRIMARY;
    }

    int tagBg(String cat) {
        if ("违法建设".equals(cat)) return 0xFFFDE8E7;
        if ("违法用地".equals(cat)) return 0xFFFFF1D6;
        if ("刑事入罪".equals(cat)) return 0xFFF3E5F9;
        if ("通报督办".equals(cat)) return 0xFFE3F0FD;
        if ("公益诉讼".equals(cat)) return 0xFFE0F2EF;
        return PRIMARY_LIGHT;
    }

    void openUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开链接：" + url, Toast.LENGTH_SHORT).show();
        }
    }

    // ============ 我的案例：添加 / 编辑 / 删除 / 附件 ============

    void openImport() {
        try {
            startActivityForResult(new Intent(this, CaseImportActivity.class), REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开添加页面：" + ShareHelper.msg(e), Toast.LENGTH_LONG).show();
        }
    }

    void openEdit(CaseItem c) {
        try {
            Intent i = new Intent(this, CaseEditActivity.class);
            i.putExtra(CaseEditActivity.EXTRA_IS_NEW, false);
            i.putExtra(CaseEditActivity.EXTRA_ITEM_JSON, c.toJson().toString());
            startActivityForResult(i, REQ_EDIT);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开编辑页面：" + ShareHelper.msg(e), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT || requestCode == REQ_EDIT) {
            List<CaseItem> fresh = MyCaseStore.load(this);
            myCases = fresh;
            rebuildProvinceSpinner();
            applyFilter();
            if (resultCode == RESULT_OK) {
                showStatus("我的案例已更新（共 " + myCases.size() + " 条）", false);
            }
        }
    }

    void openAttachment(CaseItem c) {
        File f = MyCaseStore.attachmentFile(this, c);
        if (f == null) {
            Toast.makeText(this, "附件文件不存在（可能已被删除）", Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = FileProviderLite.getUriForPrivateFile(this, f);
        String mime = FileProviderLite.mimeForName(c.attachmentName.isEmpty() ? f.getName() : c.attachmentName);
        ShareHelper.openFile(this, uri, mime, "文件位置：" + f.getAbsolutePath());
    }

    void confirmDelete(final CaseItem c) {
        new AlertDialog.Builder(this)
                .setTitle("删除我的案例")
                .setMessage("确定删除「" + c.title + "」吗？\n附件原件也会一并删除，删除后无法恢复。")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        boolean ok = MyCaseStore.delete(MainActivity.this, c.id);
                        if (ok) {
                            expanded.remove(c.key());
                            myCases = MyCaseStore.load(MainActivity.this);
                            rebuildProvinceSpinner();
                            applyFilter();
                            Toast.makeText(MainActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, "删除失败，请重试", Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ============ 导出 Word / PDF ============

    void doExport(final CaseItem c, final boolean word) {
        Toast.makeText(this, word ? "正在生成 Word…" : "正在生成 PDF…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                final ExportManager.ExportResult r;
                try {
                    r = word ? ExportManager.exportWord(MainActivity.this, c) : ExportManager.exportPdf(MainActivity.this, c);
                    if (r.ok) ExportManager.prepareShareCopy(MainActivity.this, r);
                } catch (Throwable e) {
                    final String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(MainActivity.this, (word ? "生成 Word 失败：" : "生成 PDF 失败：") + m, Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (r.ok) {
                            Toast.makeText(MainActivity.this, "已保存：" + r.displayPath, Toast.LENGTH_LONG).show();
                            showSaveDialog(r, word);
                        } else {
                            Toast.makeText(MainActivity.this,
                                    (word ? "生成 Word 失败：" : "生成 PDF 失败：") + (r.error == null ? "未知错误" : r.error),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    void showSaveDialog(final ExportManager.ExportResult r, final boolean word) {
        final String type = word ? "Word" : "PDF";
        final String mime = word ? ExportManager.MIME_DOCX : ExportManager.MIME_PDF;
        new AlertDialog.Builder(this)
                .setTitle(type + " 已生成")
                .setMessage("保存位置：\n" + r.displayPath + "\n\n是否打开或分享该文件？")
                .setPositiveButton("打开", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { openExported(r, word); }
                })
                .setNegativeButton("分享", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { shareExported(r, word); }
                })
                .setNeutralButton("知道了", null)
                .show();
    }

    void openExported(ExportManager.ExportResult r, boolean word) {
        Uri uri = r.shareUri != null ? r.shareUri : r.uri;
        if (uri == null) {
            Toast.makeText(this, "文件已保存，但无法打开：未获取到文件地址\n" + r.displayPath, Toast.LENGTH_LONG).show();
            return;
        }
        ShareHelper.openFile(this, uri, word ? ExportManager.MIME_DOCX : ExportManager.MIME_PDF, "文件已保存在：" + r.displayPath);
    }

    void shareExported(ExportManager.ExportResult r, boolean word) {
        Uri uri = r.shareUri != null ? r.shareUri : r.uri;
        if (uri == null) {
            Toast.makeText(this, "文件已保存，但无法分享：未获取到文件地址\n" + r.displayPath, Toast.LENGTH_LONG).show();
            return;
        }
        ShareHelper.shareFile(this, uri, word ? ExportManager.MIME_DOCX : ExportManager.MIME_PDF,
                r.fileName, "以案释法：" + r.fileName);
    }

    // ============ 导出同步文件 ============

    void doSyncExport() {
        if (myCases.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("导出同步文件")
                    .setMessage("还没有我的案例。\n请先点顶部「＋ 添加案例」上传文件添加案例，再导出同步文件。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        Toast.makeText(this, "正在打包同步文件…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                final CaseImporter.SyncResult sr = CaseImporter.buildSyncPackage(getFilesDir(), myCases);
                final ExportManager.ExportResult er;
                if (!sr.ok) {
                    er = null;
                } else {
                    ExportManager.ExportResult tmp = new ExportManager.ExportResult();
                    ExportManager.writeToDownloads(MainActivity.this, sr.fileName, sr.mime, sr.data, tmp);
                    if (tmp.ok) ExportManager.prepareShareCopy(MainActivity.this, tmp);
                    else tmp.error = sr.error;
                    er = tmp;
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (!sr.ok || er == null || !er.ok) {
                            String msg = (er != null && er.error != null && !er.error.isEmpty()) ? er.error : sr.error;
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("导出失败")
                                    .setMessage("同步文件导出失败：" + (msg == null ? "未知错误" : msg))
                                    .setPositiveButton("知道了", null)
                                    .show();
                            return;
                        }
                        final boolean isZip = sr.isZip;
                        final String mime = sr.mime;
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("同步文件已生成")
                                .setMessage("已保存到：\n" + er.displayPath
                                        + (isZip ? "\n（zip 内含 cases-sync.json 和附件原件）" : "\n（包含全部我的案例数据）")
                                        + "\n\n把同步文件发给 Somi，核实后会加进空间以案释法。")
                                .setPositiveButton("打开", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { openSync(er, mime); }
                                })
                                .setNegativeButton("分享", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { shareSync(er, mime); }
                                })
                                .setNeutralButton("知道了", null)
                                .show();
                    }
                });
            }
        }).start();
    }

    void openSync(ExportManager.ExportResult er, String mime) {
        Uri uri = er.shareUri != null ? er.shareUri : er.uri;
        if (uri == null) {
            Toast.makeText(this, "文件已保存，但无法打开\n" + er.displayPath, Toast.LENGTH_LONG).show();
            return;
        }
        ShareHelper.openFile(this, uri, mime, "文件已保存在：" + er.displayPath);
    }

    void shareSync(ExportManager.ExportResult er, String mime) {
        Uri uri = er.shareUri != null ? er.shareUri : er.uri;
        if (uri == null) {
            Toast.makeText(this, "文件已保存，但无法分享\n" + er.displayPath, Toast.LENGTH_LONG).show();
            return;
        }
        ShareHelper.shareFile(this, uri, mime, er.fileName, "以案释法同步文件：" + er.fileName + "，核实后会加进空间以案释法");
    }
}
