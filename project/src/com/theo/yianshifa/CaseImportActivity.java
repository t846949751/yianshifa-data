package com.theo.yianshifa;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;

/**
 * 添加我的案例：只有一个上传入口（系统文件选择器 ACTION_OPEN_DOCUMENT），不先填表。
 * 选好后后台复制原件到 attachments/ 并自动抽文字、拆字段；成功则进识别结果页，
 * 图片/扫描版等识别不了则中文提示并提供「分享这个文件」。
 */
public class CaseImportActivity extends Activity {

    static final int REQ_PICK = 1001;

    static final int BG = 0xFFF3F5F9;
    static final int PRIMARY = 0xFF1F3A6E;
    static final int TEXT = 0xFF1B2330;
    static final int MUTED = 0xFF6E7A8C;
    static final int LINE = 0xFFE2E7EF;
    static final int ACCENT = 0xFFB3261E;
    static final int GOLD_BG = 0xFFFFF4D6;
    static final int GOLD_TX = 0xFF8A5A00;
    static final int CARD = 0xFFFFFFFF;

    final Handler ui = new Handler(Looper.getMainLooper());

    TextView statusView;
    ProgressBar progressBar;
    Button pickBtn;
    Button shareBtn;
    Button closeBtn;
    Button manualBtn;
    LinearLayout resultBox;
    TextView msgView;

    String originName = "";
    String storedFile = "";
    boolean busy = false;
    boolean autoOpened = false;

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp((int) radiusDp));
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

    Button btn(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(fg);
        b.setBackground(round(bg, 10));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!autoOpened && !busy) {
            autoOpened = true;
            if (savedInstanceState == null) pickFile();
        }
    }

    View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PRIMARY);
        bar.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView title = tv("添加我的案例", 19, 0xFFFFFFFF, true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView back = tv("返回", 14, 0xFFC9D6EE, false);
        back.setPadding(dp(10), dp(6), dp(4), dp(6));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        bar.addView(back);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView hint = tv("上传一份文件即可，自动识别案例内容，不用先填表。\n支持 Word（.docx）、PDF、TXT、图片。", 14, TEXT, false);
        hint.setLineSpacing(dp(3), 1.15f);
        content.addView(hint);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, 12));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(14);
        content.addView(card, clp);

        pickBtn = btn("选择文件上传", PRIMARY, 0xFFFFFFFF);
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(); }
        });
        card.addView(pickBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(12);
        card.addView(progressBar, plp);

        statusView = tv("", 13, MUTED, false);
        statusView.setPadding(0, dp(10), 0, 0);
        statusView.setVisibility(View.GONE);
        card.addView(statusView);

        // 识别不了时的结果区
        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(12);
        card.addView(resultBox, rlp);

        msgView = tv("", 14, GOLD_TX, false);
        msgView.setPadding(dp(12), dp(10), dp(12), dp(10));
        msgView.setBackground(round(GOLD_BG, 8));
        resultBox.addView(msgView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        shareBtn = btn("分享这个文件", 0xFFFFE1DF, ACCENT);
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareOriginal(); }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        resultBox.addView(shareBtn, slp);

        manualBtn = btn("仍然手动填写案例", 0xFFE8EEF8, PRIMARY);
        manualBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CaseItem empty = new CaseItem();
                empty.isMine = true;
                tempForShare = null; // 交给编辑页/案例保存，不再由本页清理
                empty.id = "my_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
                empty.createdAt = System.currentTimeMillis();
                if (!originName.isEmpty()) {
                    empty.attachmentName = originName;
                    empty.attachmentFile = storedFile;
                    empty.sourceName = originName;
                }
                Intent i = new Intent(CaseImportActivity.this, CaseEditActivity.class);
                i.putExtra(CaseEditActivity.EXTRA_IS_NEW, true);
                i.putExtra(CaseEditActivity.EXTRA_ITEM_JSON, empty.toJson().toString());
                startActivity(i);
                finish();
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(8);
        resultBox.addView(manualBtn, mlp);

        closeBtn = btn("关闭", 0xFFECEFF3, TEXT);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp2.topMargin = dp(8);
        resultBox.addView(closeBtn, clp2);

        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    void pickFile() {
        if (busy) return;
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/msword",
                    "application/pdf",
                    "text/plain",
                    "text/*",
                    "image/*"
            });
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开系统文件选择器：" + ShareHelper.msg(e), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            statusView.setVisibility(View.VISIBLE);
            statusView.setText("还没有选择文件，点上方「选择文件上传」重新选择。");
            return;
        }
        final Uri uri = data.getData();
        startImport(uri);
    }

    void startImport(final Uri uri) {
        if (busy) return;
        // 清理上一次未识别文件留下的附件
        if (tempForShare != null && storedFile != null && !storedFile.isEmpty()) {
            File old = new File(MyCaseStore.attachDir(this), storedFile);
            if (old.isFile()) old.delete();
            tempForShare = null;
        }
        busy = true;
        autoOpened = true;
        resultBox.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setProgress(5);
        statusView.setVisibility(View.VISIBLE);
        statusView.setText("正在读取文件…");
        pickBtn.setEnabled(false);
        pickBtn.setText("正在处理…");

        new Thread(new Runnable() {
            @Override public void run() {
                String name = queryDisplayName(uri);
                if (name == null || name.trim().isEmpty()) name = "上传文件";
                long size = querySize(uri);
                final String displayName = name;

                String stored = null;
                File storedFileObj = null;
                String copyErr = null;
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new Exception("无法读取所选文件");
                    stored = MyCaseStore.saveAttachment(CaseImportActivity.this, in, displayName);
                    try { in.close(); } catch (Exception ignore) { }
                    if (stored == null) throw new Exception("保存附件原件失败（请检查存储空间）");
                    storedFileObj = new File(MyCaseStore.attachDir(CaseImportActivity.this), stored);
                } catch (Exception e) {
                    copyErr = ShareHelper.msg(e);
                }

                if (copyErr != null || storedFileObj == null) {
                    final String err = copyErr == null ? "保存附件失败" : copyErr;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            busy = false;
                            progressBar.setVisibility(View.GONE);
                            pickBtn.setEnabled(true);
                            pickBtn.setText("选择文件上传");
                            statusView.setVisibility(View.VISIBLE);
                            statusView.setText("读取失败：" + err);
                        }
                    });
                    return;
                }

                final String fStored = stored;
                ui.post(new Runnable() {
                    @Override public void run() {
                        progressBar.setProgress(30);
                        statusView.setText("正在识别：" + displayName + (size > 0 ? "（" + formatSize(size) + "）" : ""));
                    }
                });

                final String mime = getContentResolver().getType(uri);
                CaseImporter.ImportResult r;
                try {
                    r = CaseImporter.importFile(storedFileObj, displayName, mime);
                } catch (Throwable e) {
                    r = new CaseImporter.ImportResult();
                    r.error = "识别失败：" + ShareHelper.msg(e);
                }

                final CaseImporter.ImportResult fr = r;
                ui.post(new Runnable() {
                    @Override public void run() {
                        busy = false;
                        progressBar.setProgress(100);
                        progressBar.setVisibility(View.GONE);
                        pickBtn.setEnabled(true);
                        pickBtn.setText("选择文件上传");
                        originName = displayName;
                        storedFile = fStored;

                        if (fr.ok && fr.item != null) {
                            fr.item.isMine = true;
                            fr.item.id = "my_" + System.currentTimeMillis() + "_" + (int) (Math.random() * 10000);
                            fr.item.createdAt = System.currentTimeMillis();
                            fr.item.attachmentName = displayName;
                            fr.item.attachmentFile = fStored;
                            if (fr.item.sourceName.isEmpty() || fr.item.sourceName.equals(stripExt(displayName))) {
                                fr.item.sourceName = displayName;
                            }
                            statusView.setText("识别完成，正在打开结果…");
                            Intent i = new Intent(CaseImportActivity.this, CaseEditActivity.class);
                            i.putExtra(CaseEditActivity.EXTRA_IS_NEW, true);
                            i.putExtra(CaseEditActivity.EXTRA_ITEM_JSON, fr.item.toJson().toString());
                            startActivity(i);
                            finish();
                            return;
                        }

                        // 识别不了 / 出错：中文提示 + 分享这个文件
                        String msg = fr.error;
                        if (TextUtils.isEmpty(msg)) {
                            msg = fr.unrecognized
                                    ? "这个文件识别不了（扫描件/图片），可以一键分享发给 Somi 处理"
                                    : "识别失败，可以一键分享发给 Somi 处理";
                        }
                        // 同一文件保留在附件目录里，供分享
                        CaseItem tmp = new CaseItem();
                        tmp.attachmentName = displayName;
                        tmp.attachmentFile = fStored;
                        statusView.setText("未能自动识别");
                        msgView.setText(msg);
                        resultBox.setVisibility(View.VISIBLE);
                        tempForShare = tmp;
                    }
                });
            }
        }).start();
    }

    CaseItem tempForShare;

    void shareOriginal() {
        File f = null;
        if (storedFile != null && !storedFile.isEmpty()) {
            f = new File(MyCaseStore.attachDir(this), storedFile);
        }
        if (f == null || !f.isFile()) {
            Toast.makeText(this, "找不到原文件，请重新选择", Toast.LENGTH_LONG).show();
            return;
        }
        Uri uri = FileProviderLite.getUriForPrivateFile(this, f);
        String mime = FileProviderLite.mimeForName(originName.isEmpty() ? f.getName() : originName);
        ShareHelper.shareFile(this, uri, mime, originName, "以案释法：请帮我处理这个文件（" + originName + "）");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 若用户直接离开（没进入下一步、也没保存案例），清理已复制的附件原件，避免留下无主文件
        if (isFinishing() && storedFile != null && !storedFile.isEmpty() && tempForShare != null) {
            File f = new File(MyCaseStore.attachDir(this), storedFile);
            if (f.isFile()) f.delete();
        }
    }

    String queryDisplayName(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String s = c.getString(idx);
                    if (s != null && !s.trim().isEmpty()) return s.trim();
                }
            }
        } catch (Exception ignore) { } finally {
            if (c != null) try { c.close(); } catch (Exception ignore) { }
        }
        String last = uri.getLastPathSegment();
        if (last != null) {
            int slash = last.lastIndexOf('/');
            if (slash >= 0) last = last.substring(slash + 1);
            if (last.contains(":")) last = last.substring(last.lastIndexOf(':') + 1);
            return last;
        }
        return null;
    }

    long querySize(Uri uri) {
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx);
            }
        } catch (Exception ignore) { } finally {
            if (c != null) try { c.close(); } catch (Exception ignore) { }
        }
        return -1;
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.CHINA, "%.1f KB", bytes / 1024.0);
        return String.format(java.util.Locale.CHINA, "%.1f MB", bytes / 1024.0 / 1024.0);
    }

    static String stripExt(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }
}
