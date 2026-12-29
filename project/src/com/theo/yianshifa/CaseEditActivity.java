package com.theo.yianshifa;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 识别结果 / 编辑我的案例 页面：
 *   - 新增：上传文件识别后进入，字段已自动拆好（可修改）；原件已复制到 attachments/；点「保存案例」入库。
 *   - 编辑：载入已有案例，「保存修改」写回；可删除（附件一并删除）。
 */
public class CaseEditActivity extends Activity {

    public static final String EXTRA_IS_NEW = "isNew";
    public static final String EXTRA_ITEM_JSON = "itemJson";

    static final int BG = 0xFFF3F5F9;
    static final int PRIMARY = 0xFF1F3A6E;
    static final int TEXT = 0xFF1B2330;
    static final int MUTED = 0xFF6E7A8C;
    static final int LINE = 0xFFE2E7EF;
    static final int ACCENT = 0xFFB3261E;
    static final int PRIMARY_LIGHT = 0xFFE8EEF8;

    static final String[] ALL_CATS = {"违法建设", "违法用地", "刑事入罪", "通报督办", "公益诉讼"};

    CaseItem item;
    boolean isNew;

    EditText etTitle, etRegion, etProvince, etTime, etFacts, etLaw, etCitations, etResult, etKeyPoint, etSourceUrl, etSourceName;
    TextView attachStatus;
    TextView[] catViews = new TextView[ALL_CATS.length];
    boolean[] catSel = new boolean[ALL_CATS.length];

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
        return t;
    }

    Button btn(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(fg);
        b.setBackground(round(bg, 8));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        isNew = getIntent().getBooleanExtra(EXTRA_IS_NEW, true);
        String json = getIntent().getStringExtra(EXTRA_ITEM_JSON);
        if (json != null && !json.isEmpty()) {
            try {
                item = CaseItem.fromJson(new JSONObject(json));
            } catch (Exception e) {
                item = null;
            }
        }
        if (item == null) item = new CaseItem();
        if (isNew && (item.id == null || item.id.isEmpty())) {
            item.id = "my_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
            item.createdAt = System.currentTimeMillis();
        }
        item.isMine = true;
        for (int i = 0; i < ALL_CATS.length; i++) catSel[i] = item.categories.contains(ALL_CATS[i]);

        setContentView(buildUi());
        fillFields();
    }

    View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // 顶部栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PRIMARY);
        bar.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView title = tv(isNew ? "识别结果（可修改）" : "编辑我的案例", 19, 0xFFFFFFFF, true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView back = tv("返回", 14, 0xFFC9D6EE, false);
        back.setPadding(dp(10), dp(6), dp(4), dp(6));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        bar.addView(back);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(28));

        if (isNew) {
            TextView tip = tv("已根据文件内容自动拆分字段，请核对修改后点「保存案例」。", 13, MUTED, false);
            tip.setPadding(0, 0, 0, dp(10));
            content.addView(tip);
        }

        // 附件信息
        attachStatus = tv("", 13, PRIMARY, false);
        attachStatus.setPadding(dp(10), dp(8), dp(10), dp(8));
        attachStatus.setBackground(round(PRIMARY_LIGHT, 8));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.bottomMargin = dp(10);
        content.addView(attachStatus, alp);
        attachStatus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAttachmentIfAny(); }
        });

        etTitle = addField(content, "标题", false);
        etRegion = addField(content, "地区", false);
        etProvince = addField(content, "省份", false);
        etTime = addField(content, "时间", false);

        // 分类可点选
        TextView catHead = tv("分类（可多选，点击切换）", 13, PRIMARY, true);
        catHead.setPadding(0, dp(6), 0, dp(4));
        content.addView(catHead);
        LinearLayout catRow = new LinearLayout(this);
        catRow.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout catRow2 = new LinearLayout(this);
        catRow2.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < ALL_CATS.length; i++) {
            final int idx = i;
            final TextView chip = tv(ALL_CATS[i], 12, TEXT, false);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            chip.setGravity(Gravity.CENTER);
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    catSel[idx] = !catSel[idx];
                    updateCatChips();
                }
            });
            catViews[i] = chip;
            ViewGroup parent = i < 2 ? catRow : catRow2;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            parent.addView(chip, lp);
        }
        content.addView(catRow);
        content.addView(catRow2);
        updateCatChips();

        etFacts = addField(content, "案情", true);
        etLaw = addField(content, "法律依据", true);
        etCitations = addField(content, "引用条例（每行一条）", true);
        etResult = addField(content, "处理结果", true);
        etKeyPoint = addField(content, "释法要点", true);
        etSourceUrl = addField(content, "来源链接", false);
        etSourceName = addField(content, "来源名称", false);

        TextView syncTip = tv("保存后可回主界面点「导出同步文件」，把同步文件发给 Somi，核实后会加进空间以案释法。", 12, MUTED, false);
        syncTip.setPadding(0, dp(6), 0, dp(12));
        content.addView(syncTip);

        // 底部按钮
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        Button saveBtn = btn(isNew ? "保存案例" : "保存修改", PRIMARY, 0xFFFFFFFF);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doSave(); }
        });
        Button cancelBtn = btn("取消", 0xFFFFFFFF, PRIMARY);
        cancelBtn.setBackground(roundStroke(0xFFFFFFFF, 8, PRIMARY, 1));
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { discardAndFinish(); }
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        b1.rightMargin = dp(8);
        btns.addView(cancelBtn, b1);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        btns.addView(saveBtn, b2);
        content.addView(btns);

        if (!isNew) {
            Button delBtn = btn("删除这个案例", 0xFFFFE1DF, ACCENT);
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmDelete(false); }
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = dp(10);
            content.addView(delBtn, dlp);
        }

        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    EditText addField(LinearLayout parent, String label, boolean multi) {
        TextView l = tv(label, 13, PRIMARY, true);
        l.setPadding(0, dp(6), 0, dp(3));
        parent.addView(l);
        EditText e = new EditText(this);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setTextColor(TEXT);
        e.setHint("（可留空）");
        e.setHintTextColor(0xFF9AA5B5);
        e.setBackground(roundStroke(0xFFFFFFFF, 8, LINE, 1));
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT);
            e.setSingleLine(false);
            e.setMaxLines(3);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        parent.addView(e, lp);
        return e;
    }

    void updateCatChips() {
        for (int i = 0; i < catViews.length; i++) {
            TextView chip = catViews[i];
            boolean on = catSel[i];
            chip.setTextColor(on ? 0xFFFFFFFF : TEXT);
            chip.setBackground(round(on ? PRIMARY : PRIMARY_LIGHT, 14));
            chip.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    void fillFields() {
        etTitle.setText(item.title);
        etRegion.setText(item.region);
        etProvince.setText(item.province);
        etTime.setText(item.timeText);
        etFacts.setText(item.facts);
        etLaw.setText(item.law);
        StringBuilder cits = new StringBuilder();
        for (String s : item.displayCitations()) {
            if (cits.length() > 0) cits.append('\n');
            cits.append(s);
        }
        etCitations.setText(cits.toString());
        etResult.setText(item.result);
        etKeyPoint.setText(item.keyPoint);
        etSourceUrl.setText(item.sourceUrl);
        etSourceName.setText(item.sourceName);
        updateAttachStatus();
    }

    void updateAttachStatus() {
        if (!item.attachmentName.isEmpty()) {
            File f = MyCaseStore.attachmentFile(this, item);
            attachStatus.setText("附件原件：" + item.attachmentName + (f != null ? "（点击打开）" : "（本机未找到附件文件）"));
        } else {
            attachStatus.setText("无附件原件");
        }
        attachStatus.setVisibility(View.VISIBLE);
    }

    void openAttachmentIfAny() {
        File f = MyCaseStore.attachmentFile(this, item);
        if (f == null) {
            Toast.makeText(this, item.attachmentName.isEmpty() ? "没有附件" : "附件文件不存在（可能已被删除）", Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri = FileProviderLite.getUriForPrivateFile(this, f);
        String mime = FileProviderLite.mimeForName(item.attachmentName.isEmpty() ? f.getName() : item.attachmentName);
        ShareHelper.openFile(this, uri, mime, "文件位置：" + f.getAbsolutePath());
    }

    void collect() {
        item.title = etTitle.getText().toString().trim();
        item.region = etRegion.getText().toString().trim();
        item.province = etProvince.getText().toString().trim();
        item.timeText = etTime.getText().toString().trim();
        item.facts = etFacts.getText().toString().trim();
        item.law = etLaw.getText().toString().trim();
        String rawCits = etCitations.getText().toString().trim();
        List<String> cits = new ArrayList<String>();
        for (String line : rawCits.split("\n")) {
            String s = line.trim();
            s = s.replaceFirst("^\\s*\\d+\\s*[.、．]\\s*", "").trim();
            if (!s.isEmpty() && !cits.contains(s)) cits.add(s);
        }
        item.citations = cits;
        item.result = etResult.getText().toString().trim();
        item.keyPoint = etKeyPoint.getText().toString().trim();
        item.sourceUrl = etSourceUrl.getText().toString().trim();
        item.sourceName = etSourceName.getText().toString().trim();
        List<String> cats = new ArrayList<String>();
        for (int i = 0; i < ALL_CATS.length; i++) if (catSel[i]) cats.add(ALL_CATS[i]);
        item.categories = cats;
        item.isMine = true;
        if (isNew && (item.sortKey == null || item.sortKey.isEmpty())) {
            item.sortKey = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
        }
    }

    void doSave() {
        collect();
        if (item.title.isEmpty()) {
            if (item.facts.isEmpty() && item.law.isEmpty() && item.keyPoint.isEmpty() && item.result.isEmpty()) {
                Toast.makeText(this, "内容为空，至少填写标题或案情后再保存", Toast.LENGTH_SHORT).show();
                return;
            }
            item.title = "未命名案例";
            etTitle.setText(item.title);
        }
        if (item.keyPoint.isEmpty()) item.keyPoint = item.title;
        final boolean ok = MyCaseStore.upsert(this, item);
        if (!ok) {
            Toast.makeText(this, "保存失败：无法写入本地存储，请检查存储空间", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, isNew ? "已保存到「我的案例」" : "已保存修改", Toast.LENGTH_SHORT).show();
        Intent res = new Intent();
        res.putExtra("savedId", item.id);
        setResult(RESULT_OK, res);
        finish();
    }

    /** 放弃新增时删除已复制的附件原件，不留垃圾。 */
    void discardAndFinish() {
        if (isNew && item.attachmentFile != null && !item.attachmentFile.isEmpty()) {
            File f = MyCaseStore.attachmentFile(this, item);
            if (f != null) f.delete();
        }
        setResult(RESULT_CANCELED);
        finish();
    }

    void confirmDelete(final boolean thenFinishDiscard) {
        new AlertDialog.Builder(this)
                .setTitle("删除案例")
                .setMessage("确定删除「" + (item.title.isEmpty() ? "未命名案例" : item.title) + "」吗？\n附件原件也会一并删除，删除后无法恢复。")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (thenFinishDiscard) { discardAndFinish(); return; }
                        boolean ok = MyCaseStore.delete(CaseEditActivity.this, item.id);
                        if (ok) {
                            Toast.makeText(CaseEditActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                            setResult(RESULT_OK);
                            finish();
                        } else {
                            Toast.makeText(CaseEditActivity.this, "删除失败，请重试", Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        if (isNew) {
            new AlertDialog.Builder(this)
                    .setTitle("放弃保存？")
                    .setMessage("还没有保存这个案例，离开后已识别的内容会丢弃。")
                    .setPositiveButton("放弃", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { discardAndFinish(); }
                    })
                    .setNegativeButton("继续编辑", null)
                    .show();
        } else {
            super.onBackPressed();
        }
    }
}
