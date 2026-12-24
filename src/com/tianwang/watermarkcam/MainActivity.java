package com.tianwang.watermarkcam;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.ExifInterface;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private static final int REQ_PERM = 1001;
    private TextureView textureView;
    private TextView watermarkPreview;
    private TextView statusText;
    private Button captureBtn;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private Size previewSize;
    private Size jpegSize;
    private String cameraId;
    private boolean frontCamera = false;
    private boolean flashOn = false;
    private int sensorOrientation = 90;
    private HandlerThread bgThread;
    private Handler bgHandler;
    private final Semaphore cameraLock = new Semaphore(1);
    private LocationManager locationManager;
    private volatile Location lastLocation;
    private volatile String lastAddress = "";
    private SharedPreferences prefs;
    private float zoomLevel = 1f;
    private float maxZoom = 4f;
    private android.graphics.Rect activeArray;
    private CaptureRequest.Builder previewBuilder;
    private TextView zoomLabel;
    private LinearLayout zoomPresets;
    private FrameLayout bottomBar;
    private android.widget.ImageButton albumBtn;
    private android.widget.ImageButton settingsBtn;
    private LinearLayout topIcons;
    private FrameLayout rootView;
    private final Handler uiHandler = new Handler(android.os.Looper.getMainLooper());
    private final Runnable hideZoomLabel = () -> { if (zoomLabel != null) zoomLabel.setVisibility(android.view.View.GONE); };

    private final LocationListener locationListener = new LocationListener() {
        @Override public void onLocationChanged(Location loc) {
            lastLocation = loc;
            updatePreview();
            resolveAddress(loc);
        }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        makeFullscreen();
        prefs = getSharedPreferences("watermark", MODE_PRIVATE);
        buildUi();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_PERM);
        }
    }

    private void makeFullscreen() {
        android.view.Window w = getWindow();
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        w.getDecorView().setSystemUiVisibility(
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) makeFullscreen();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private android.graphics.drawable.GradientDrawable rounded(int color, float radiusDp) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp((int) radiusDp));
        return d;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootView = root;
        root.setBackgroundColor(Color.BLACK);

        textureView = new TextureView(this);
        root.addView(textureView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        statusText = new TextView(this);
        statusText.setTextColor(Color.WHITE);
        statusText.setTextSize(13);
        statusText.setBackground(rounded(0xB30A1420, 20));
        statusText.setTextColor(0xFFFFC107);
        statusText.setPadding(dp(10), dp(6), dp(10), dp(6));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.gravity = Gravity.TOP | Gravity.START;
        slp.setMargins(dp(10), dp(10), dp(10), 0);
        statusText.setVisibility(android.view.View.GONE);
        root.addView(statusText, slp);

        watermarkPreview = new TextView(this);
        watermarkPreview.setTextColor(Color.WHITE);
        watermarkPreview.setTextSize(14);
        watermarkPreview.setBackground(rounded(0xB30A1420, 14));
        watermarkPreview.setLineSpacing(0, 1.25f);
        watermarkPreview.setPadding(dp(12), dp(10), dp(12), dp(10));
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.gravity = Gravity.BOTTOM | Gravity.START;
        wlp.setMargins(dp(12), 0, dp(12), dp(124));
        root.addView(watermarkPreview, wlp);

        // Top-right icon row: flash + switch camera, transparent, unified line style.
        topIcons = new LinearLayout(this);
        topIcons.setOrientation(LinearLayout.HORIZONTAL);

        android.widget.ImageButton flashBtn = new android.widget.ImageButton(this);
        flashBtn.setImageResource(R.drawable.ic_flash_off);
        flashBtn.setBackgroundColor(0x00000000);
        flashBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        flashBtn.setColorFilter(0xFFFFFFFF);
        flashBtn.setOnClickListener(v -> {
            flashOn = !flashOn;
            flashBtn.setImageResource(flashOn ? R.drawable.ic_flash : R.drawable.ic_flash_off);
            flashBtn.setColorFilter(flashOn ? 0xFFFFC107 : 0xFFFFFFFF);
            Toast.makeText(this, flashOn ? "闪光灯开" : "闪光灯关", Toast.LENGTH_SHORT).show();
        });
        topIcons.addView(flashBtn, new LinearLayout.LayoutParams(dp(52), dp(52)));

        android.widget.ImageButton switchBtn = new android.widget.ImageButton(this);
        switchBtn.setImageResource(R.drawable.ic_flip);
        switchBtn.setBackgroundColor(0x00000000);
        switchBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        switchBtn.setColorFilter(0xFFFFFFFF);
        switchBtn.setOnClickListener(v -> {
            frontCamera = !frontCamera;
            closeCamera();
            openCamera();
        });
        topIcons.addView(switchBtn, new LinearLayout.LayoutParams(dp(52), dp(52)));

        FrameLayout.LayoutParams tilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tilp.gravity = Gravity.TOP | Gravity.END;
        tilp.setMargins(0, dp(6), dp(6), 0);
        root.addView(topIcons, tilp);


        // Center zoom ratio label, shown while zooming.
        zoomLabel = new TextView(this);
        zoomLabel.setTextColor(Color.WHITE);
        zoomLabel.setTextSize(34);
        zoomLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        zoomLabel.setShadowLayer(6f, 0, 2f, 0xCC000000);
        zoomLabel.setVisibility(android.view.View.GONE);
        FrameLayout.LayoutParams zllp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        zllp.gravity = Gravity.CENTER;
        root.addView(zoomLabel, zllp);

        // Fixed zoom presets, right-center vertical.
        zoomPresets = new LinearLayout(this);
        zoomPresets.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams zplp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        zplp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        zplp.setMargins(0, 0, dp(10), 0);
        zoomPresets.setVisibility(android.view.View.GONE);
        root.addView(zoomPresets, zplp);
        buildZoomPresets();

        // Pinch to zoom on the preview.
        android.view.ScaleGestureDetector pinch = new android.view.ScaleGestureDetector(this,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(android.view.ScaleGestureDetector d) {
                        setZoom(zoomLevel * d.getScaleFactor(), true);
                        return true;
                    }
                });
        textureView.setOnTouchListener((v, e) -> { pinch.onTouchEvent(e); return true; });

        // Bottom bar: shutter centered.
        FrameLayout bar = new FrameLayout(this);
        bottomBar = bar;
        bar.setPadding(dp(16), dp(10), dp(16), dp(18));

        captureBtn = new Button(this);
        captureBtn.setText("");
        captureBtn.setAllCaps(false);
        captureBtn.setPadding(0, 0, 0, 0);
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setColor(0x00000000);
        ring.setStroke(dp(4), 0xFFFFFFFF);
        android.graphics.drawable.GradientDrawable inner = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFFFFD54F, 0xFFFF9800});
        inner.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        android.graphics.drawable.LayerDrawable capBg =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{ring, inner});
        capBg.setLayerInset(1, dp(9), dp(9), dp(9), dp(9));
        captureBtn.setBackground(capBg);
        captureBtn.setElevation(dp(6));
        captureBtn.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                shutterFlash();
                try {
                    Bitmap frame = textureView.getBitmap();
                    if (frame != null) {
                        // Burn the watermark onto the frozen frame so the
                        // animation shows the finished photo, not the raw preview.
                        Bitmap finished = frame.copy(Bitmap.Config.ARGB_8888, true);
                        drawWatermark(finished, watermarkLines(new java.util.Date()));
                        flyToAlbum(finished);
                    }
                } catch (Exception ignored) {}
                takePicture();
            }
            return true;
        });
        albumBtn = new android.widget.ImageButton(this);
        albumBtn.setBackground(rounded(0x8C0A1420, 12));
        albumBtn.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        albumBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        albumBtn.setColorFilter(0xFFFFFFFF);
        albumBtn.setImageResource(R.drawable.ic_photo);
        albumBtn.setOnClickListener(v -> startActivity(
                new Intent(this, AlbumActivity.class)));
        FrameLayout.LayoutParams alblp = new FrameLayout.LayoutParams(dp(56), dp(56));
        alblp.gravity = Gravity.BOTTOM | Gravity.START;
        alblp.setMargins(dp(8), 0, 0, dp(12));
        bar.addView(albumBtn, alblp);

        // Settings gear: portrait right of shutter, landscape above shutter.
        settingsBtn = new android.widget.ImageButton(this);
        settingsBtn.setImageResource(R.drawable.ic_settings);
        settingsBtn.setBackground(rounded(0x8C0A1420, 12));
        settingsBtn.setPadding(dp(11), dp(11), dp(11), dp(11));
        settingsBtn.setColorFilter(0xFFFFFFFF);
        settingsBtn.setOnClickListener(v -> showSettings());
        FrameLayout.LayoutParams setlp = new FrameLayout.LayoutParams(dp(56), dp(56));
        setlp.gravity = Gravity.BOTTOM | Gravity.END;
        setlp.setMargins(0, 0, dp(8), dp(12));
        bar.addView(settingsBtn, setlp);

        FrameLayout.LayoutParams caplp = new FrameLayout.LayoutParams(dp(80), dp(80));
        caplp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        bar.addView(captureBtn, caplp);

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        root.addView(bar, blp);

        setContentView(root);
        applyRotationLock();
        applyOrientationLayout();
        updatePreview();
    }

    private Button makeBtn(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(0x8C0A1420, 20));
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        b.setLayoutParams(lp);
        return b;
    }

    // ---------- watermark content ----------
    private List<String> watermarkLines(Date when) {
        List<String> lines = new ArrayList<>();
        String project = prefs.getString("project", "");
        String person = prefs.getString("person", "");
        String note = prefs.getString("note", "");
        if (!project.isEmpty()) lines.add("项目：" + project);
        if (!person.isEmpty()) lines.add("拍摄：" + person);
        if (prefs.getBoolean("showTime", true)) {
            lines.add("时间：" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(when));
        }
        if (prefs.getBoolean("showAddress", true)) {
            String manual = prefs.getString("manualPlace", "");
            lines.add("地点：" + (!manual.isEmpty() ? manual
                    : (lastAddress.isEmpty() ? "定位中…" : lastAddress)));
        }
        if (prefs.getBoolean("showGps", true)) {
            if (lastLocation != null) {
                lines.add(String.format(Locale.US, "GPS：%.6f, %.6f",
                        lastLocation.getLatitude(), lastLocation.getLongitude()));
                if (prefs.getBoolean("showAltitude", false) && lastLocation.hasAltitude()) {
                    lines.add(String.format(Locale.US, "海拔：%.0f m", lastLocation.getAltitude()));
                }
            } else {
                lines.add("GPS：定位中…");
            }
        }
        if (!note.isEmpty()) lines.add("备注：" + note);
        if (lines.isEmpty()) lines.add("水印相机");
        return lines;
    }

    private void updatePreview() {
        runOnUiThread(() -> {
            StringBuilder sb = new StringBuilder();
            for (String l : watermarkLines(new Date())) sb.append(l).append('\n');
            watermarkPreview.setText(sb.toString().trim());
            statusText.setText(lastLocation == null ? "GPS 定位中…"
                    : String.format(Locale.US, "GPS 已定位 ±%.0fm", lastLocation.getAccuracy()));
        });
    }

    private org.json.JSONArray loadTemplates() {
        try {
            return new org.json.JSONArray(prefs.getString("templates", "[]"));
        } catch (Exception e) {
            return new org.json.JSONArray();
        }
    }

    private void showSettings() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(rounded(0xFF0E2A4A, 20));
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(20), dp(24), dp(16));
        scroll.addView(form);

        TextView title = new TextView(this);
        title.setText("水印设置");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        form.addView(title);

        // Template chips: tap to apply, long-press to delete.
        TextView tplLabel = new TextView(this);
        tplLabel.setText("水印模板（点选切换，长按删除）");
        tplLabel.setTextColor(0xFFFFC107);
        tplLabel.setTextSize(14);
        tplLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tplLabel.setPadding(0, dp(14), 0, dp(6));
        form.addView(tplLabel);
        android.widget.HorizontalScrollView tplScroll = new android.widget.HorizontalScrollView(this);
        LinearLayout tplRow = new LinearLayout(this);
        tplRow.setOrientation(LinearLayout.HORIZONTAL);
        tplScroll.addView(tplRow);
        form.addView(tplScroll);

        EditText project = addField(form, "项目名称", prefs.getString("project", ""));
        EditText person = addField(form, "单位 / 拍摄人", prefs.getString("person", ""));
        EditText note = addField(form, "备注", prefs.getString("note", ""));
        EditText place = addField(form, "地点（留空=自动定位）", prefs.getString("manualPlace", ""));
        TextView placeLabel = new TextView(this);
        placeLabel.setText("常用地点（点选填入，长按删除）");
        placeLabel.setTextColor(0xFFFFC107);
        placeLabel.setTextSize(14);
        placeLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        placeLabel.setPadding(0, dp(14), 0, dp(6));
        form.addView(placeLabel);
        android.widget.HorizontalScrollView placeScroll = new android.widget.HorizontalScrollView(this);
        LinearLayout placeRow = new LinearLayout(this);
        placeRow.setOrientation(LinearLayout.HORIZONTAL);
        placeScroll.addView(placeRow);
        form.addView(placeScroll);
        Button savePlace = new Button(this);
        savePlace.setText("＋ 把上面地点存为常用地点");
        savePlace.setTextColor(0xFFFFC107);
        savePlace.setAllCaps(false);
        savePlace.setBackground(rounded(0x26FFC107, 14));
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        splp.setMargins(0, dp(10), 0, 0);
        form.addView(savePlace, splp);
        Runnable[] rebuildPlaces = new Runnable[1];
        rebuildPlaces[0] = () -> {
            placeRow.removeAllViews();
            org.json.JSONArray arr;
            try { arr = new org.json.JSONArray(prefs.getString("places", "[]")); }
            catch (Exception e) { arr = new org.json.JSONArray(); }
            // Auto chip clears manual place.
            Button auto = new Button(this);
            auto.setText("自动定位");
            auto.setTextColor(Color.WHITE);
            auto.setTextSize(13);
            auto.setAllCaps(false);
            auto.setBackground(rounded(0xFF2E7D32, 18));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            alp.setMargins(0, 0, dp(8), 0);
            auto.setOnClickListener(v -> place.setText(""));
            placeRow.addView(auto, alp);
            for (int i = 0; i < arr.length(); i++) {
                final int idx = i;
                String name = arr.optString(i);
                Button chip = new Button(this);
                chip.setText(name);
                chip.setTextColor(Color.WHITE);
                chip.setTextSize(13);
                chip.setAllCaps(false);
                chip.setSingleLine(true);
                chip.setBackground(rounded(0xFF1B4F82, 18));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
                clp.setMargins(0, 0, dp(8), 0);
                chip.setOnClickListener(v -> place.setText(name));
                chip.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(this)
                            .setTitle("删除常用地点「" + name + "」？")
                            .setPositiveButton("删除", (d, w) -> {
                                try {
                                    org.json.JSONArray a2 = new org.json.JSONArray(
                                            prefs.getString("places", "[]"));
                                    a2.remove(idx);
                                    prefs.edit().putString("places", a2.toString()).apply();
                                } catch (Exception ignored) {}
                                rebuildPlaces[0].run();
                            })
                            .setNegativeButton("取消", null).show();
                    return true;
                });
                placeRow.addView(chip, clp);
            }
        };
        rebuildPlaces[0].run();
        savePlace.setOnClickListener(v -> {
            String name = place.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(this, "先在上面填地点", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                org.json.JSONArray arr = new org.json.JSONArray(prefs.getString("places", "[]"));
                for (int i = 0; i < arr.length(); i++) {
                    if (name.equals(arr.optString(i))) {
                        Toast.makeText(this, "这个地点已经存过了", Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
                arr.put(name);
                prefs.edit().putString("places", arr.toString()).apply();
                rebuildPlaces[0].run();
                Toast.makeText(this, "常用地点已保存", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "保存失败", Toast.LENGTH_SHORT).show();
            }
        });
        TextView section = new TextView(this);
        section.setText("水印显示内容");
        section.setTextColor(0xFFFFC107);
        section.setTextSize(14);
        section.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        section.setPadding(0, dp(18), 0, dp(4));
        form.addView(section);
        android.widget.Switch cbTime = addSwitch(form, "时间", prefs.getBoolean("showTime", true));
        android.widget.Switch cbAddr = addSwitch(form, "地点（地址）", prefs.getBoolean("showAddress", true));
        android.widget.Switch cbGps = addSwitch(form, "GPS 经纬度", prefs.getBoolean("showGps", true));
        android.widget.Switch cbAlt = addSwitch(form, "海拔", prefs.getBoolean("showAltitude", false));
        android.widget.Switch cbLock = addSwitch(form, "旋转锁定（锁定当前方向）", prefs.getBoolean("lockRotation", false));

        Button saveTpl = new Button(this);
        saveTpl.setText("＋ 把当前设置存为模板");
        saveTpl.setTextColor(0xFFFFC107);
        saveTpl.setAllCaps(false);
        saveTpl.setBackground(rounded(0x26FFC107, 14));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        stlp.setMargins(0, dp(14), 0, 0);
        form.addView(saveTpl, stlp);

        Runnable[] rebuildChips = new Runnable[1];
        rebuildChips[0] = () -> {
            tplRow.removeAllViews();
            org.json.JSONArray arr = loadTemplates();
            if (arr.length() == 0) {
                TextView none = new TextView(this);
                none.setText("还没有模板，填好下面内容后点「存为模板」");
                none.setTextColor(0xFF9FB3C8);
                none.setTextSize(13);
                tplRow.addView(none);
            }
            for (int i = 0; i < arr.length(); i++) {
                final int idx = i;
                org.json.JSONObject t = arr.optJSONObject(i);
                if (t == null) continue;
                Button chip = new Button(this);
                chip.setText(t.optString("name", "模板" + (i + 1)));
                chip.setTextColor(Color.WHITE);
                chip.setTextSize(13);
                chip.setAllCaps(false);
                chip.setSingleLine(true);
                chip.setBackground(rounded(0xFF1B4F82, 18));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
                clp.setMargins(0, 0, dp(8), 0);
                chip.setOnClickListener(v -> {
                    project.setText(t.optString("project", ""));
                    person.setText(t.optString("person", ""));
                    note.setText(t.optString("note", ""));
                    place.setText(t.optString("place", ""));
                    cbTime.setChecked(t.optBoolean("showTime", true));
                    cbAddr.setChecked(t.optBoolean("showAddress", true));
                    cbGps.setChecked(t.optBoolean("showGps", true));
                    cbAlt.setChecked(t.optBoolean("showAltitude", false));
                    Toast.makeText(this, "已切换到模板「" + t.optString("name") + "」，点保存生效",
                            Toast.LENGTH_SHORT).show();
                });
                chip.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(this)
                            .setTitle("删除模板「" + t.optString("name") + "」？")
                            .setPositiveButton("删除", (d, w) -> {
                                org.json.JSONArray a2 = loadTemplates();
                                a2.remove(idx);
                                prefs.edit().putString("templates", a2.toString()).apply();
                                rebuildChips[0].run();
                            })
                            .setNegativeButton("取消", null).show();
                    return true;
                });
                tplRow.addView(chip, clp);
            }
        };
        rebuildChips[0].run();
        saveTpl.setOnClickListener(v -> {
            String name = project.getText().toString().trim();
            if (name.isEmpty()) name = "模板" + (loadTemplates().length() + 1);
            try {
                org.json.JSONObject t = new org.json.JSONObject();
                t.put("name", name);
                t.put("project", project.getText().toString().trim());
                t.put("person", person.getText().toString().trim());
                t.put("note", note.getText().toString().trim());
                t.put("place", place.getText().toString().trim());
                t.put("showTime", cbTime.isChecked());
                t.put("showAddress", cbAddr.isChecked());
                t.put("showGps", cbGps.isChecked());
                t.put("showAltitude", cbAlt.isChecked());
                org.json.JSONArray arr = loadTemplates();
                // Replace same-name template instead of duplicating.
                for (int i = 0; i < arr.length(); i++) {
                    if (name.equals(arr.optJSONObject(i).optString("name"))) { arr.remove(i); break; }
                }
                arr.put(t);
                prefs.edit().putString("templates", arr.toString()).apply();
                rebuildChips[0].run();
                Toast.makeText(this, "模板「" + name + "」已保存", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "保存模板失败", Toast.LENGTH_SHORT).show();
            }
        });

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END);
        btnRow.setPadding(0, dp(16), 0, 0);
        Button cancel = new Button(this);
        cancel.setText("取消");
        cancel.setTextColor(0xFF9FB3C8);
        cancel.setAllCaps(false);
        cancel.setBackground(rounded(0x26FFFFFF, 14));
        Button save = new Button(this);
        save.setText("保存");
        save.setTextColor(0xFF1A1A1A);
        save.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        save.setAllCaps(false);
        save.setBackground(rounded(0xFFFFC107, 14));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(96), dp(48));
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
            prefs.edit()
                    .putString("project", project.getText().toString().trim())
                    .putString("person", person.getText().toString().trim())
                    .putString("note", note.getText().toString().trim())
                    .putString("manualPlace", place.getText().toString().trim())
                    .putBoolean("showTime", cbTime.isChecked())
                    .putBoolean("showAddress", cbAddr.isChecked())
                    .putBoolean("showGps", cbGps.isChecked())
                    .putBoolean("showAltitude", cbAlt.isChecked())
                    .putBoolean("lockRotation", cbLock.isChecked())
                    .apply();
            applyRotationLock();
            updatePreview();
            Toast.makeText(this, "已保存，下次打开自动沿用", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
        dialog.show();
    }

    private android.widget.Switch addSwitch(LinearLayout parent, String label, boolean checked) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setText(label);
        sw.setTextColor(Color.WHITE);
        sw.setTextSize(16);
        sw.setChecked(checked);
        sw.setPadding(0, dp(8), 0, dp(8));
        parent.addView(sw);
        return sw;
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

    private CheckBox addCheck(LinearLayout parent, String label, boolean checked) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setChecked(checked);
        parent.addView(cb);
        return cb;
    }

    // ---------- location ----------
    private void refreshAlbumThumb() {
        // Album button uses a fixed icon, not the latest photo thumbnail.
        if (albumBtn != null) albumBtn.setImageResource(R.drawable.ic_photo);
    }

    private void startLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        try {
            Location best = null;
            for (String p : Arrays.asList(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                Location l = locationManager.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                locationManager.requestLocationUpdates(p, 2000, 1f, locationListener);
            }
            if (best != null) {
                lastLocation = best;
                resolveAddress(best);
            }
        } catch (Exception ignored) {}
        updatePreview();
    }

    private void resolveAddress(Location loc) {
        new Thread(() -> {
            try {
                Geocoder g = new Geocoder(this, Locale.CHINA);
                List<Address> list = g.getFromLocation(loc.getLatitude(), loc.getLongitude(), 1);
                if (list != null && !list.isEmpty()) {
                    Address a = list.get(0);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i <= a.getMaxAddressLineIndex(); i++) sb.append(a.getAddressLine(i));
                    if (sb.length() == 0) {
                        sb.append(a.getAdminArea() == null ? "" : a.getAdminArea())
                          .append(a.getLocality() == null ? "" : a.getLocality())
                          .append(a.getSubLocality() == null ? "" : a.getSubLocality())
                          .append(a.getThoroughfare() == null ? "" : a.getThoroughfare());
                    }
                    if (sb.length() > 0) lastAddress = sb.toString();
                }
            } catch (Exception ignored) {
                // Geocoder often unavailable on mainland ROMs; coordinates still shown.
            }
            updatePreview();
        }).start();
    }

    // ---------- camera ----------
    @Override protected void onResume() {
        super.onResume();
        refreshAlbumThumb();
        bgThread = new HandlerThread("camera");
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
        startLocation();
        if (textureView.isAvailable()) openCamera();
        else textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
                configureTransform(w, h);
            }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });
    }

    @Override protected void onPause() {
        closeCamera();
        if (locationManager != null) {
            try { locationManager.removeUpdates(locationListener); } catch (Exception ignored) {}
        }
        if (bgThread != null) {
            bgThread.quitSafely();
            try { bgThread.join(); } catch (InterruptedException ignored) {}
            bgThread = null; bgHandler = null;
        }
        super.onPause();
    }

    private void openCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        try {
            String chosen = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                int want = frontCamera ? CameraCharacteristics.LENS_FACING_FRONT
                                       : CameraCharacteristics.LENS_FACING_BACK;
                if (facing != null && facing == want) { chosen = id; break; }
            }
            if (chosen == null) chosen = cm.getCameraIdList()[0];
            cameraId = chosen;
            CameraCharacteristics cc = cm.getCameraCharacteristics(cameraId);
            Integer so = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            Float mz = cc.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            maxZoom = mz == null ? 4f : Math.max(1f, mz);
            activeArray = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            runOnUiThread(this::buildZoomPresets);
            StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            jpegSize = chooseJpeg(map.getOutputSizes(ImageFormat.JPEG));
            previewSize = choosePreview(map.getOutputSizes(SurfaceTexture.class));
            imageReader = ImageReader.newInstance(jpegSize.getWidth(), jpegSize.getHeight(),
                    ImageFormat.JPEG, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                Image image = reader.acquireNextImage();
                if (image == null) return;
                ByteBuffer buf = image.getPlanes()[0].getBuffer();
                byte[] bytes = new byte[buf.remaining()];
                buf.get(bytes);
                image.close();
                processPhoto(bytes);
            }, bgHandler);
            if (!cameraLock.tryAcquire(2500, TimeUnit.MILLISECONDS)) return;
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    cameraLock.release();
                    cameraDevice = cam;
                    createPreviewSession();
                }
                @Override public void onDisconnected(CameraDevice cam) {
                    cameraLock.release(); cam.close(); cameraDevice = null;
                }
                @Override public void onError(CameraDevice cam, int err) {
                    cameraLock.release(); cam.close(); cameraDevice = null;
                }
            }, bgHandler);
        } catch (Exception e) {
            Toast.makeText(this, "打开相机失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private Size chooseJpeg(Size[] sizes) {
        // Cap at ~12.5MP: full-sensor (e.g. 50MP) decode+re-encode is the main shutter lag.
        Size best = null;
        for (Size s : sizes) {
            long px = (long) s.getWidth() * s.getHeight();
            if (px <= 12500000L && (best == null || px > (long) best.getWidth() * best.getHeight())) best = s;
        }
        if (best != null) return best;
        best = sizes[0];
        for (Size s : sizes) {
            if ((long) s.getWidth() * s.getHeight() < (long) best.getWidth() * best.getHeight()) best = s;
        }
        return best;
    }

    private Size choosePreview(Size[] sizes) {
        Size best = null;
        for (Size s : sizes) {
            if (s.getWidth() <= 1920 && s.getHeight() <= 1920) {
                if (best == null || s.getWidth() * s.getHeight() > best.getWidth() * best.getHeight()) best = s;
            }
        }
        return best == null ? sizes[0] : best;
    }

    private void configureTransform(int viewWidth, int viewHeight) {
        if (previewSize == null || viewWidth == 0 || viewHeight == 0) return;
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        Matrix matrix = new Matrix();
        android.graphics.RectF viewRect = new android.graphics.RectF(0, 0, viewWidth, viewHeight);
        float cx = viewRect.centerX(), cy = viewRect.centerY();
        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            android.graphics.RectF bufferRect = new android.graphics.RectF(
                    0, 0, previewSize.getHeight(), previewSize.getWidth());
            bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY());
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
            float scale = Math.max((float) viewHeight / previewSize.getHeight(),
                    (float) viewWidth / previewSize.getWidth());
            matrix.postScale(scale, scale, cx, cy);
            matrix.postRotate(90 * (rotation - 2), cx, cy);
        } else {
            android.graphics.RectF bufferRect = new android.graphics.RectF(
                    0, 0, previewSize.getHeight(), previewSize.getWidth());
            bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY());
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
            float scale = Math.max((float) viewHeight / previewSize.getHeight(),
                    (float) viewWidth / previewSize.getWidth());
            matrix.postScale(scale, scale, cx, cy);
        }
        textureView.setTransform(matrix);
    }

    private android.graphics.Rect cropRegion() {
        if (activeArray == null || zoomLevel <= 1.01f) return null;
        int w = (int) (activeArray.width() / zoomLevel);
        int h = (int) (activeArray.height() / zoomLevel);
        int left = activeArray.left + (activeArray.width() - w) / 2;
        int top = activeArray.top + (activeArray.height() - h) / 2;
        return new android.graphics.Rect(left, top, left + w, top + h);
    }

    private void setZoom(float z, boolean showLabel) {
        zoomLevel = Math.max(1f, Math.min(maxZoom, z));
        if (captureSession != null && previewBuilder != null) {
            try {
                android.graphics.Rect crop = cropRegion();
                previewBuilder.set(CaptureRequest.SCALER_CROP_REGION,
                        crop == null ? activeArray : crop);
                captureSession.setRepeatingRequest(previewBuilder.build(), null, bgHandler);
            } catch (Exception ignored) {}
        }
        if (showLabel && zoomLabel != null) {
            zoomLabel.setText(String.format(Locale.US, "%.1f×", zoomLevel));
            zoomLabel.setVisibility(android.view.View.VISIBLE);
            uiHandler.removeCallbacks(hideZoomLabel);
            uiHandler.postDelayed(hideZoomLabel, 900);
        }
        refreshPresetHighlight();
    }

    private void buildZoomPresets() {
        if (zoomPresets == null) return;
        zoomPresets.removeAllViews();
        float[] steps = {1f, 2f};
        for (float step : steps) {
            if (step > maxZoom + 0.01f) continue;
            Button b = new Button(this);
            b.setText(((int) step) + "×");
            b.setTag(step);
            b.setTextSize(14);
            b.setAllCaps(false);
            b.setPadding(dp(10), dp(4), dp(10), dp(4));
            b.setOnClickListener(v -> setZoom(step, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), dp(44));
            lp.setMargins(0, dp(4), 0, dp(4));
            zoomPresets.addView(b, lp);
        }
        refreshPresetHighlight();
    }

    private void refreshPresetHighlight() {
        if (zoomPresets == null) return;
        for (int i = 0; i < zoomPresets.getChildCount(); i++) {
            Button b = (Button) zoomPresets.getChildAt(i);
            float step = (Float) b.getTag();
            boolean active = Math.abs(step - zoomLevel) < 0.05f;
            b.setTextColor(active ? 0xFF1A1A1A : Color.WHITE);
            b.setBackground(rounded(active ? 0xFFFFC107 : 0x8C0A1420, 22));
        }
    }

    private void createPreviewSession() {
        try {
            SurfaceTexture st = textureView.getSurfaceTexture();
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            configureTransform(textureView.getWidth(), textureView.getHeight());
            Surface surface = new Surface(st);
            CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            builder.addTarget(surface);
            cameraDevice.createCaptureSession(Arrays.asList(surface, imageReader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession session) {
                            captureSession = session;
                            try {
                                builder.set(CaptureRequest.CONTROL_AF_MODE,
                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                previewBuilder = builder;
                                android.graphics.Rect crop = cropRegion();
                                if (crop != null) builder.set(CaptureRequest.SCALER_CROP_REGION, crop);
                                session.setRepeatingRequest(builder.build(), null, bgHandler);
                            } catch (CameraAccessException ignored) {}
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession session) {
                            runOnUiThread(() -> Toast.makeText(MainActivity.this,
                                    "相机配置失败", Toast.LENGTH_SHORT).show());
                        }
                    }, bgHandler);
        } catch (Exception ignored) {}
    }

    private void closeCamera() {
        try {
            cameraLock.acquire();
            if (captureSession != null) { captureSession.close(); captureSession = null; }
            if (cameraDevice != null) { cameraDevice.close(); cameraDevice = null; }
            if (imageReader != null) { imageReader.close(); imageReader = null; }
        } catch (InterruptedException ignored) {
        } finally { cameraLock.release(); }
    }

    private int displayRotationDegrees() {
        int r = getWindowManager().getDefaultDisplay().getRotation();
        if (r == Surface.ROTATION_90) return 90;
        if (r == Surface.ROTATION_180) return 180;
        if (r == Surface.ROTATION_270) return 270;
        return 0;
    }

    private int jpegOrientation() {
        int d = displayRotationDegrees();
        return frontCamera ? (sensorOrientation + d) % 360
                           : (sensorOrientation - d + 360) % 360;
    }

    private void applyRotationLock() {
        if (prefs != null && prefs.getBoolean("lockRotation", false)) {
            int rot = getWindowManager().getDefaultDisplay().getRotation();
            int o = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
            if (rot == android.view.Surface.ROTATION_90)
                o = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            else if (rot == android.view.Surface.ROTATION_270)
                o = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
            else if (rot == android.view.Surface.ROTATION_180)
                o = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
            setRequestedOrientation(o);
        } else {
            setRequestedOrientation(
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
        }
    }

    private void applyOrientationLayout() {
        if (bottomBar == null || captureBtn == null) return;
        boolean landscape = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int rot = getWindowManager().getDefaultDisplay().getRotation();
        boolean reverseLandscape = landscape && rot == android.view.Surface.ROTATION_270;
        if (topIcons != null) {
            FrameLayout.LayoutParams tilp = (FrameLayout.LayoutParams) topIcons.getLayoutParams();
            if (landscape && !reverseLandscape) {
                tilp.gravity = Gravity.TOP | Gravity.START;
                tilp.setMargins(dp(6), dp(6), 0, 0);
            } else {
                tilp.gravity = Gravity.TOP | Gravity.END;
                tilp.setMargins(0, dp(6), dp(6), 0);
            }
            topIcons.setLayoutParams(tilp);
        }
        FrameLayout.LayoutParams blp = (FrameLayout.LayoutParams) bottomBar.getLayoutParams();
        FrameLayout.LayoutParams caplp = (FrameLayout.LayoutParams) captureBtn.getLayoutParams();
        if (landscape) {
            blp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            blp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            blp.gravity = (reverseLandscape ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
            caplp.gravity = Gravity.CENTER;
            caplp.setMargins(0, 0, 0, 0);
            bottomBar.setPadding(reverseLandscape ? dp(18) : dp(10), dp(16),
                    reverseLandscape ? dp(10) : dp(18), dp(16));
            if (albumBtn != null) {
                FrameLayout.LayoutParams al = (FrameLayout.LayoutParams) albumBtn.getLayoutParams();
                al.gravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
                al.setMargins(0, 0, 0, dp(18));
                albumBtn.setLayoutParams(al);
            }
            if (settingsBtn != null) {
                FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) settingsBtn.getLayoutParams();
                sl.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
                sl.setMargins(0, dp(18), 0, 0);
                settingsBtn.setLayoutParams(sl);
            }
            if (zoomPresets != null) {
                // Landscape: zoom presets on the left-center, watermark bottom-left.
                zoomPresets.setOrientation(LinearLayout.VERTICAL);
                FrameLayout.LayoutParams zplp = (FrameLayout.LayoutParams) zoomPresets.getLayoutParams();
                zplp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
                zplp.setMargins(dp(10), 0, 0, dp(150));
                zoomPresets.setLayoutParams(zplp);
            }
        } else {
            blp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            blp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            blp.gravity = Gravity.BOTTOM;
            caplp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            caplp.setMargins(0, 0, 0, 0);
            bottomBar.setPadding(dp(16), dp(10), dp(16), dp(18));
            if (albumBtn != null) {
                FrameLayout.LayoutParams al = (FrameLayout.LayoutParams) albumBtn.getLayoutParams();
                al.gravity = Gravity.BOTTOM | Gravity.START;
                al.setMargins(dp(8), 0, 0, dp(12));
                albumBtn.setLayoutParams(al);
            }
            if (settingsBtn != null) {
                FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) settingsBtn.getLayoutParams();
                sl.gravity = Gravity.BOTTOM | Gravity.END;
                sl.setMargins(0, 0, dp(8), dp(12));
                settingsBtn.setLayoutParams(sl);
            }
            if (zoomPresets != null) {
                zoomPresets.setOrientation(LinearLayout.VERTICAL);
                FrameLayout.LayoutParams zplp = (FrameLayout.LayoutParams) zoomPresets.getLayoutParams();
                zplp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
                zplp.setMargins(0, 0, dp(10), 0);
                zoomPresets.setLayoutParams(zplp);
            }
        }
        bottomBar.setLayoutParams(blp);
        captureBtn.setLayoutParams(caplp);
        if (watermarkPreview != null) {
            FrameLayout.LayoutParams wlp =
                    (FrameLayout.LayoutParams) watermarkPreview.getLayoutParams();
            wlp.gravity = Gravity.BOTTOM | (reverseLandscape ? Gravity.END : Gravity.START);
            // Landscape: flush to bottom corner opposite shutter; portrait: above shutter bar.
            wlp.setMargins(dp(12), 0, dp(12), landscape ? dp(12) : dp(124));
            watermarkPreview.setLayoutParams(wlp);
        }
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        // Landscape/portrait: preview re-fits, watermark card stays bottom-left
        // via gravity, shutter stays bottom-center, presets right-center.
        if (textureView != null) {
            textureView.post(() -> configureTransform(
                    textureView.getWidth(), textureView.getHeight()));
        }
        applyOrientationLayout();
        updatePreview();
    }

    private void shutterFlash() {
        final android.view.View flash = new android.view.View(this);
        flash.setBackgroundColor(Color.WHITE);
        flash.setAlpha(0.85f);
        rootView.addView(flash, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        flash.animate().alpha(0f).setDuration(180)
                .withEndAction(() -> rootView.removeView(flash)).start();
        captureBtn.animate().scaleX(0.88f).scaleY(0.88f).setDuration(70)
                .withEndAction(() -> captureBtn.animate().scaleX(1f).scaleY(1f).setDuration(110).start())
                .start();
    }

    private void takePicture() {
        if (cameraDevice == null || captureSession == null) {
            Toast.makeText(this, "相机还没就绪", Toast.LENGTH_SHORT).show();
            return;
        }
        captureBtn.setEnabled(false);
        try {
            CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            builder.addTarget(imageReader.getSurface());
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            builder.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation());
            android.graphics.Rect crop = cropRegion();
            if (crop != null) builder.set(CaptureRequest.SCALER_CROP_REGION, crop);
            builder.set(CaptureRequest.JPEG_QUALITY, (byte) 92);
            if (flashOn) {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH);
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_SINGLE);
            } else {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
            }
            captureSession.capture(builder.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) {
                    runOnUiThread(() -> captureBtn.setEnabled(true));
                }
            }, bgHandler);
        } catch (Exception e) {
            captureBtn.setEnabled(true);
            Toast.makeText(this, "拍照失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- watermark burn-in + save ----------
    private void processPhoto(byte[] jpeg) {
        Date when = new Date();
        List<String> lines = watermarkLines(when);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inMutable = true;
        Bitmap bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, opts);
        if (bmp == null) return;
        int rotation = 0;
        try {
            ExifInterface exif = new ExifInterface(new java.io.ByteArrayInputStream(jpeg));
            int orient = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
            if (orient == ExifInterface.ORIENTATION_ROTATE_90) rotation = 90;
            else if (orient == ExifInterface.ORIENTATION_ROTATE_180) rotation = 180;
            else if (orient == ExifInterface.ORIENTATION_ROTATE_270) rotation = 270;
        } catch (Exception ignored) {}
        if (rotation != 0) {
            Matrix m = new Matrix();
            m.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (rotated != bmp) { bmp.recycle(); bmp = rotated; }
        }
        // Keep a clean copy in app-private storage so watermark can be re-edited later.
        try {
            File cleanDir = new File(getFilesDir(), "clean");
            cleanDir.mkdirs();
            String cleanName = "WM_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(when) + ".jpg";
            try (FileOutputStream fos = new FileOutputStream(new File(cleanDir, cleanName))) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos);
            }
        } catch (Exception ignored) {}
        Bitmap out = bmp.isMutable() ? bmp : bmp.copy(Bitmap.Config.ARGB_8888, true);
        if (out != bmp) bmp.recycle();
        drawWatermark(out, lines);
        String name = "WM_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(when) + ".jpg";
        Uri uri = saveToGallery(out, name, when);
        runOnUiThread(() -> showResult(out, uri));
    }

    private void drawWatermark(Bitmap bmp, List<String> lines) {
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
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0x99000000);
        canvas.drawRoundRect(new RectF(left, top, left + boxW, top + boxH),
                textSize * 0.4f, textSize * 0.4f, bg);
        // Accent bar on the left edge, like mainstream watermark cameras.
        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setColor(0xFFFFC107);
        canvas.drawRect(left, top + textSize * 0.3f, left + textSize * 0.18f, top + boxH - textSize * 0.3f, accent);
        float y = top + pad * 0.7f + textSize;
        for (String l : lines) {
            canvas.drawText(l, left + pad, y, text);
            y += lineH;
        }
    }

    private Uri saveToGallery(Bitmap bmp, String name, Date when) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= 29) {
                cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/水印相机");
                cv.put(MediaStore.Images.Media.IS_PENDING, 1);
            }
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return null;
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, os);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                cv.clear();
                cv.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(uri, cv, null, null);
            }
            writeExif(uri, when);
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    private void writeExif(Uri uri, Date when) {
        // Best effort: stamp GPS + time into EXIF so the photo is verifiable later.
        try {
            File tmp = new File(getCacheDir(), "exif_tmp.jpg");
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            ExifInterface exif = new ExifInterface(tmp.getAbsolutePath());
            exif.setAttribute(ExifInterface.TAG_DATETIME,
                    new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(when));
            if (lastLocation != null) {
                double lat = lastLocation.getLatitude(), lon = lastLocation.getLongitude();
                exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, toDms(Math.abs(lat)));
                exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, lat >= 0 ? "N" : "S");
                exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, toDms(Math.abs(lon)));
                exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, lon >= 0 ? "E" : "W");
            }
            String project = prefs.getString("project", "");
            if (!project.isEmpty()) exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, project);
            exif.saveAttributes();
            try (java.io.InputStream in = new java.io.FileInputStream(tmp);
                 OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            tmp.delete();
        } catch (Exception ignored) {}
    }

    private String toDms(double v) {
        int d = (int) v;
        double mFull = (v - d) * 60;
        int m = (int) mFull;
        double sec = (mFull - m) * 60;
        return String.format(Locale.US, "%d/1,%d/1,%d/1000", d, m, (int) (sec * 1000));
    }

    private void showResult(Bitmap bmp, Uri uri) {
        if (uri == null) {
            Toast.makeText(this, "保存失败", Toast.LENGTH_LONG).show();
            return;
        }
        refreshAlbumThumb();
    }

    // Fly-to-album animation, started the instant the shutter is pressed
    // using the current preview frame, so there is no wait for processing.
    private void flyToAlbum(Bitmap frame) {
        final ImageView fly = new ImageView(this);
        fly.setImageBitmap(frame);
        fly.setScaleType(ImageView.ScaleType.CENTER_CROP);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rootView.addView(fly, flp);
        fly.post(() -> {
            int[] rootLoc = new int[2];
            rootView.getLocationOnScreen(rootLoc);
            int[] albLoc = new int[2];
            albumBtn.getLocationOnScreen(albLoc);
            float targetCx = albLoc[0] - rootLoc[0] + albumBtn.getWidth() / 2f;
            float targetCy = albLoc[1] - rootLoc[1] + albumBtn.getHeight() / 2f;
            float startCx = rootView.getWidth() / 2f;
            float startCy = rootView.getHeight() / 2f;
            float scale = Math.max(0.02f, (float) albumBtn.getWidth() / rootView.getWidth());
            // Hold the frozen shot briefly in the middle, then shrink into album.
            fly.animate()
                    .scaleX(0.8f).scaleY(0.8f)
                    .setDuration(160)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .withEndAction(() -> fly.animate()
                            .translationX(targetCx - startCx)
                            .translationY(targetCy - startCy)
                            .scaleX(scale)
                            .scaleY(scale)
                            .alpha(0.9f)
                            .setStartDelay(380)
                            .setDuration(620)
                            .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                            .withEndAction(() -> {
                                rootView.removeView(fly);
                                albumBtn.animate().scaleX(1.18f).scaleY(1.18f).setDuration(110)
                                        .withEndAction(() -> albumBtn.animate()
                                                .scaleX(1f).scaleY(1f).setDuration(130).start())
                                        .start();
                            })
                            .start())
                    .start();
        });
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_PERM) {
            boolean cam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
            if (!cam) Toast.makeText(this, "需要相机权限才能拍照", Toast.LENGTH_LONG).show();
            startLocation();
            if (textureView.isAvailable()) openCamera();
        }
    }
}
