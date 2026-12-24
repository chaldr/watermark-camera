package com.tianwang.watermarkcam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AlbumActivity extends Activity {
    private final List<Uri> photos = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private final List<String> folders = new ArrayList<>();
    private String folderFilter = null; // null = all
    private final java.util.Set<Integer> selected = new java.util.HashSet<>();
    private boolean selecting = false;
    private GridView grid;
    private FrameLayout root;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("watermark", MODE_PRIVATE);
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B1E3A);
        setContentView(root);
        showGrid();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private android.graphics.drawable.GradientDrawable rounded(int color, float r) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp((int) r));
        return d;
    }

    private void loadPhotos() {
        photos.clear(); names.clear(); folders.clear();
        try (Cursor c = getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                        MediaStore.Images.Media.RELATIVE_PATH},
                MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?",
                new String[]{"%水印相机%"},
                MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    String rel = c.getString(2) == null ? "" : c.getString(2);
                    String folder = "未命名项目";
                    int k = rel.indexOf("水印相机/");
                    if (k >= 0) {
                        String rest = rel.substring(k + "水印相机/".length()).replaceAll("/+$", "");
                        if (!rest.isEmpty()) folder = rest;
                    }
                    photos.add(ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)));
                    names.add(c.getString(1));
                    folders.add(folder);
                }
            }
        } catch (Exception ignored) {}
    }

    private List<String> allFolders() {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        try (Cursor c = getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Images.Media.RELATIVE_PATH},
                MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?",
                new String[]{"%水印相机%"}, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    String rel = c.getString(0) == null ? "" : c.getString(0);
                    int k = rel.indexOf("水印相机/");
                    String folder = "未命名项目";
                    if (k >= 0) {
                        String rest = rel.substring(k + "水印相机/".length()).replaceAll("/+$", "");
                        if (!rest.isEmpty()) folder = rest;
                    }
                    set.add(folder);
                }
            }
        } catch (Exception ignored) {}
        return new ArrayList<>(set);
    }

    private void showGrid() {
        loadPhotos();
        root.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(20), dp(16), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(this);
        back.setText("← 返回");
        back.setTextColor(Color.WHITE);
        back.setAllCaps(false);
        back.setBackground(rounded(0x26FFFFFF, 14));
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = new TextView(this);
        title.setText("  水印相册（" + photos.size() + " 张）");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        header.addView(title);
        col.addView(header);

        // Selection action bar
        if (selecting) {
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setPadding(0, dp(10), 0, 0);
            TextView cnt = new TextView(this);
            cnt.setText("已选 " + selected.size() + " 张");
            cnt.setTextColor(0xFFFFC107);
            cnt.setGravity(Gravity.CENTER_VERTICAL);
            bar.addView(cnt, new LinearLayout.LayoutParams(0, dp(44), 1.2f));
            Button share = makeBtn("分享", 0xFFFFC107, 0xFF1A1A1A);
            share.setOnClickListener(v -> shareSelected());
            Button zip = makeBtn("导出ZIP", 0x26FFFFFF, Color.WHITE);
            zip.setOnClickListener(v -> exportZip());
            Button del = makeBtn("删除", 0x26FFFFFF, 0xFFFF8A80);
            del.setOnClickListener(v -> confirmDeleteSelected());
            Button cancel = makeBtn("取消", 0x26FFFFFF, Color.WHITE);
            cancel.setOnClickListener(v -> { selecting = false; selected.clear(); showGrid(); });
            bar.addView(share, weightLp());
            bar.addView(zip, weightLp());
            bar.addView(del, weightLp());
            bar.addView(cancel, weightLp());
            col.addView(bar);
        } else if (!photos.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText("长按照片可多选批量分享 / 导出");
            hint.setTextColor(0xFF9FB3C8);
            hint.setTextSize(12);
            hint.setPadding(0, dp(8), 0, 0);
            col.addView(hint);
        }

        if (photos.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有水印照片，先去拍一张吧");
            empty.setTextColor(0xFF9FB3C8);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(60), 0, 0);
            col.addView(empty);
        } else {
            grid = new GridView(this);
            grid.setNumColumns(3);
            grid.setHorizontalSpacing(dp(6));
            grid.setVerticalSpacing(dp(6));
            grid.setPadding(0, dp(14), 0, 0);
            grid.setAdapter(new BaseAdapter() {
                @Override public int getCount() { return photos.size(); }
                @Override public Object getItem(int i) { return photos.get(i); }
                @Override public long getItemId(int i) { return i; }
                @Override public View getView(int i, View convert, ViewGroup parent) {
                    ImageView iv = convert instanceof ImageView ? (ImageView) convert : new ImageView(AlbumActivity.this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    int size = (getResources().getDisplayMetrics().widthPixels - dp(44)) / 3;
                    iv.setLayoutParams(new GridView.LayoutParams(size, size));
                    iv.setImageBitmap(null);
                    boolean sel = selecting && selected.contains(i);
                    iv.setBackgroundColor(sel ? 0xFFFFC107 : 0xFF16324F);
                    iv.setPadding(sel ? dp(5) : 0, sel ? dp(5) : 0, sel ? dp(5) : 0, sel ? dp(5) : 0);
                    iv.setAlpha(selecting && !sel ? 0.55f : 1f);
                    new Thread(() -> {
                        try {
                            Bitmap t = getContentResolver().loadThumbnail(
                                    photos.get(i), new Size(300, 300), null);
                            runOnUiThread(() -> iv.setImageBitmap(t));
                        } catch (Exception ignored) {}
                    }).start();
                    return iv;
                }
            });
            grid.setOnItemClickListener((p, v, i, id) -> {
                if (selecting) {
                    if (selected.contains(i)) selected.remove(i); else selected.add(i);
                    showGrid();
                } else showDetail(i);
            });
            grid.setOnItemLongClickListener((p, v, i, id) -> {
                selecting = true;
                selected.add(i);
                showGrid();
                return true;
            });
            col.addView(grid);
        }
        root.addView(col);
    }

    private void shareSelected() {
        if (selected.isEmpty()) { toast("先选照片"); return; }
        ArrayList<Uri> uris = new ArrayList<>();
        for (int i : selected) uris.add(photos.get(i));
        android.content.Intent intent = new android.content.Intent(
                android.content.Intent.ACTION_SEND_MULTIPLE);
        intent.setType("image/jpeg");
        intent.putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, uris);
        intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(android.content.Intent.createChooser(intent, "分享水印照片"));
    }

    private void exportZip() {
        if (selected.isEmpty()) { toast("先选照片"); return; }
        final List<Integer> idx = new ArrayList<>(selected);
        toast("正在打包…");
        new Thread(() -> {
            String zipName = "水印照片_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",
                    Locale.US).format(new java.util.Date()) + ".zip";
            try {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, zipName);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
                cv.put(MediaStore.Downloads.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS + "/水印相机导出");
                Uri uri = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new Exception("create failed");
                try (OutputStream os = getContentResolver().openOutputStream(uri);
                     java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(os)) {
                    byte[] buf = new byte[8192];
                    for (int i : idx) {
                        zos.putNextEntry(new java.util.zip.ZipEntry(names.get(i)));
                        try (InputStream in = getContentResolver().openInputStream(photos.get(i))) {
                            int n;
                            while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                        }
                        zos.closeEntry();
                    }
                }
                runOnUiThread(() -> toast("已导出到 下载/水印相机导出/" + zipName));
            } catch (Exception e) {
                runOnUiThread(() -> toast("导出失败：" + e.getMessage()));
            }
        }).start();
    }

    private void confirmDeleteSelected() {
        if (selected.isEmpty()) { toast("先选照片"); return; }
        new AlertDialog.Builder(this)
                .setTitle("删除选中的 " + selected.size() + " 张照片？")
                .setPositiveButton("删除", (d, w) -> {
                    for (int i : selected) {
                        try { getContentResolver().delete(photos.get(i), null, null); }
                        catch (Exception ignored) {}
                    }
                    selecting = false; selected.clear();
                    showGrid();
                })
                .setNegativeButton("取消", null).show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void showDetail(int index) {
        Uri uri = photos.get(index);
        String name = names.get(index);
        root.removeAllViews();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(20), dp(16), dp(16));

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        col.addView(iv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Bitmap bmp = BitmapFactory.decodeStream(in);
                runOnUiThread(() -> iv.setImageBitmap(bmp));
            } catch (Exception ignored) {}
        }).start();

        // Swipe left/right on the photo to switch.
        android.view.GestureDetector gd = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(android.view.MotionEvent e) { return true; }
                    @Override public boolean onFling(android.view.MotionEvent e1,
                            android.view.MotionEvent e2, float vx, float vy) {
                        if (e1 == null || e2 == null) return false;
                        float dx = e2.getX() - e1.getX();
                        if (Math.abs(dx) > dp(60) && Math.abs(vx) > 200) {
                            if (dx < 0 && index < photos.size() - 1) showDetail(index + 1);
                            else if (dx > 0 && index > 0) showDetail(index - 1);
                            return true;
                        }
                        return false;
                    }
                });
        iv.setOnTouchListener((v, e) -> gd.onTouchEvent(e));

        TextView nameTv = new TextView(this);
        nameTv.setText(name + "   " + (index + 1) + " / " + photos.size());
        nameTv.setTextColor(0xFF9FB3C8);
        nameTv.setGravity(Gravity.CENTER);
        nameTv.setPadding(0, dp(10), 0, dp(10));
        col.addView(nameTv);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button back = makeBtn("← 相册", 0x26FFFFFF, Color.WHITE);
        back.setOnClickListener(v -> showGrid());
        Button edit = makeBtn("✎ 修改水印", 0xFFFFC107, 0xFF1A1A1A);
        edit.setOnClickListener(v -> editWatermark(uri, name));
        Button del = makeBtn("删除", 0x26FFFFFF, 0xFFFF8A80);
        del.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("删除这张照片？")
                .setPositiveButton("删除", (d, w) -> {
                    try { getContentResolver().delete(uri, null, null); } catch (Exception ignored) {}
                    showGrid();
                })
                .setNegativeButton("取消", null).show());
        row.addView(back, weightLp());
        row.addView(edit, weightLp());
        row.addView(del, weightLp());
        col.addView(row);
        root.addView(col);
    }

    private LinearLayout.LayoutParams weightLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    private Button makeBtn(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setPadding(dp(2), 0, dp(2), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setBackground(rounded(bg, 14));
        return b;
    }

    // ---------- edit watermark ----------
    private void editWatermark(Uri uri, String name) {
        // Prefill time/gps from EXIF when available.
        String exifTime = "", exifGps = "";
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            ExifInterface exif = new ExifInterface(in);
            String dt = exif.getAttribute(ExifInterface.TAG_DATETIME);
            if (dt != null) exifTime = dt.replaceFirst("^(\\d{4}):(\\d{2}):(\\d{2})", "$1-$2-$3");
            float[] ll = new float[2];
            if (exif.getLatLong(ll)) exifGps = String.format(Locale.US, "%.6f, %.6f", ll[0], ll[1]);
        } catch (Exception ignored) {}

        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(rounded(0xFF0E2A4A, 20));
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(20), dp(24), dp(16));
        scroll.addView(form);
        TextView title = new TextView(this);
        title.setText("修改水印信息");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        form.addView(title);

        EditText project = addField(form, "项目名称", prefs.getString("project", ""));
        EditText person = addField(form, "拍摄者", prefs.getString("person", ""));
        EditText time = addField(form, "时间", exifTime);
        EditText address = addField(form, "地点", "");
        EditText gps = addField(form, "GPS 经纬度", exifGps);
        EditText note = addField(form, "备注", prefs.getString("note", ""));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        btnRow.setPadding(0, dp(16), 0, 0);
        Button cancel = makeBtn("取消", 0x26FFFFFF, 0xFF9FB3C8);
        Button save = makeBtn("保存水印", 0xFFFFC107, 0xFF1A1A1A);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(110), dp(48));
        blp.setMargins(dp(10), 0, 0, 0);
        btnRow.addView(cancel, blp);
        btnRow.addView(save, blp);
        form.addView(btnRow);

        AlertDialog dialog = new AlertDialog.Builder(this).setView(scroll).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(0x00000000));
        }
        cancel.setOnClickListener(v -> dialog.dismiss());
        save.setOnClickListener(v -> {
            List<String> lines = new ArrayList<>();
            addLine(lines, "项目", project);
            addLine(lines, "拍摄", person);
            addLine(lines, "时间", time);
            addLine(lines, "地点", address);
            addLine(lines, "GPS", gps);
            addLine(lines, "备注", note);
            dialog.dismiss();
            Toast.makeText(this, "正在重新生成水印…", Toast.LENGTH_SHORT).show();
            new Thread(() -> applyWatermark(uri, name, lines)).start();
        });
        dialog.show();
    }

    private void addLine(List<String> lines, String label, EditText et) {
        String v = et.getText().toString().trim();
        if (!v.isEmpty()) lines.add(label + "：" + v);
    }

    private EditText addField(LinearLayout parent, String label, String value) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFFFFC107);
        tv.setTextSize(14);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(14), 0, dp(6));
        parent.addView(tv);
        EditText et = new EditText(this);
        et.setText(value);
        et.setSingleLine(true);
        et.setTextSize(16);
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(0xFF7E93AC);
        et.setBackground(rounded(0x33FFFFFF, 12));
        et.setPadding(dp(14), dp(12), dp(14), dp(12));
        parent.addView(et);
        return et;
    }

    private void applyWatermark(Uri uri, String name, List<String> lines) {
        try {
            Bitmap bmp = null;
            // Prefer the clean original saved at capture time.
            File clean = new File(new File(getFilesDir(), "clean"), name);
            if (clean.exists()) bmp = BitmapFactory.decodeFile(clean.getAbsolutePath());
            boolean fromClean = bmp != null;
            if (bmp == null) {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    bmp = BitmapFactory.decodeStream(in);
                }
            }
            if (bmp == null) throw new Exception("读不到照片");
            Bitmap out = bmp.copy(Bitmap.Config.ARGB_8888, true);
            bmp.recycle();
            drawWatermark(out, lines, !fromClean);
            try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
                out.compress(Bitmap.CompressFormat.JPEG, 92, os);
            }
            runOnUiThread(() -> {
                Toast.makeText(this, "水印已更新", Toast.LENGTH_SHORT).show();
                loadPhotos();
                int idx = names.indexOf(name);
                if (idx >= 0) showDetail(idx); else showGrid();
            });
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this, "修改失败：" + e.getMessage(),
                    Toast.LENGTH_LONG).show());
        }
    }

    private void drawWatermark(Bitmap bmp, List<String> lines, boolean coverOld) {
        if (lines.isEmpty()) lines.add("水印相机");
        Canvas canvas = new Canvas(bmp);
        float w = bmp.getWidth(), h = bmp.getHeight();
        float textSize = Math.max(28f, w * 0.032f);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.WHITE);
        text.setTextSize(textSize);
        text.setShadowLayer(4f, 2f, 2f, 0xAA000000);
        float pad = textSize * 0.7f;
        float lineH = textSize * 1.35f;
        float maxTextW = 0;
        for (String l : lines) maxTextW = Math.max(maxTextW, text.measureText(l));
        float boxW = Math.min(w - pad * 2, maxTextW + pad * 2);
        float boxH = lineH * lines.size() + pad * 1.4f;
        float left = pad, top = h - boxH - pad;
        if (coverOld) {
            // No clean original (older photo): fully cover the old card area first.
            Paint cover = new Paint();
            cover.setColor(0xFF101418);
            float coverH = Math.max(boxH, h * 0.28f);
            canvas.drawRect(0, h - coverH - pad, Math.min(w, boxW + pad * 2), h, cover);
            top = h - boxH - pad;
        }
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0x99000000);
        canvas.drawRoundRect(new RectF(left, top, left + boxW, top + boxH),
                textSize * 0.4f, textSize * 0.4f, bg);
        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setColor(0xFFFFC107);
        canvas.drawRect(left, top + textSize * 0.3f, left + textSize * 0.18f,
                top + boxH - textSize * 0.3f, accent);
        float y = top + pad * 0.7f + textSize;
        for (String l : lines) {
            canvas.drawText(l, left + pad, y, text);
            y += lineH;
        }
    }
}
