package io.github.minhcell.nenanhzip;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_PICK = 11;
    private static final int REQ_PERM = 12;

    private WebView web;
    private ValueCallback<Uri[]> pickCb;
    private final Handler h = new Handler(Looper.getMainLooper());

    // file ZIP đang ghi từ JS
    private File zipFile;
    private OutputStream zipOut;
    private String zipName;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF0B6BCB);
        if (!Activation.isActivated(this)) { setContentView(buildLockUi()); return; }
        openMain();
    }

    private final Runnable expiryCheck = new Runnable() {
        @Override public void run() {
            if (web == null) return;
            if (!Activation.isActivated(MainActivity.this)) { lock(); return; }
            h.postDelayed(this, 30000);
        }
    };

    private void lock() {
        h.removeCallbacks(expiryCheck);
        if (web != null) { web.destroy(); web = null; }
        setContentView(buildLockUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null && !Activation.isActivated(this)) lock();
    }

    private void openMain() {
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "AndroidZip");
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pickCb != null) pickCb.onReceiveValue(null);
                pickCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                String[] acc = p.getAcceptTypes();
                String type = (acc != null && acc.length > 0 && acc[0] != null && !acc[0].isEmpty()) ? acc[0] : "*/*";
                i.setType(type);
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(Intent.createChooser(i, "Chọn ảnh"), REQ_PICK);
                } catch (Exception e) {
                    pickCb = null;
                    toast("Không mở được trình chọn ảnh");
                    return false;
                }
                return true;
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/www/index.html");
        h.postDelayed(expiryCheck, 30000);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || pickCb == null) return;
        Uri[] out = null;
        if (res == RESULT_OK && data != null) {
            ClipData cd = data.getClipData();
            if (cd != null && cd.getItemCount() > 0) {
                out = new Uri[cd.getItemCount()];
                for (int i = 0; i < out.length; i++) out[i] = cd.getItemAt(i).getUri();
            } else if (data.getData() != null) {
                out = new Uri[]{data.getData()};
            }
        }
        pickCb.onReceiveValue(out);
        pickCb = null;
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(expiryCheck);
        closeZip();
        super.onDestroy();
    }

    private void toast(String m) { h.post(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show()); }

    private void closeZip() {
        try { if (zipOut != null) zipOut.close(); } catch (Exception ignored) { }
        zipOut = null;
    }

    // ---------------- cầu nối JS ----------------
    private class Bridge {
        @JavascriptInterface
        public boolean begin(String name) {
            try {
                closeZip();
                File dir = new File(getCacheDir(), "zip");
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                dir.mkdirs();
                zipName = name.replaceAll("[\\\\/:*?\"<>|]", "_");
                zipFile = new File(dir, zipName);
                zipOut = new FileOutputStream(zipFile);
                return true;
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface
        public boolean chunk(String b64) {
            try {
                zipOut.write(Base64.decode(b64, Base64.DEFAULT));
                return true;
            } catch (Exception e) { return false; }
        }

        /** mode: "share" = chia sẻ (Zalo, Gmail…), "save" = lưu vào thư mục Download. Trả về "" nếu ổn, ngược lại là thông báo lỗi. */
        @JavascriptInterface
        public String finish(String mode) {
            closeZip();
            if (zipFile == null || !zipFile.exists()) return "Chưa có file ZIP";
            try {
                if ("save".equals(mode)) return saveToDownloads();
                Uri u = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", zipFile);
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("application/zip");
                i.putExtra(Intent.EXTRA_STREAM, u);
                i.putExtra(Intent.EXTRA_SUBJECT, zipName);
                i.setClipData(ClipData.newRawUri(zipName, u));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent c = Intent.createChooser(i, "Gửi / lưu " + zipName);
                h.post(() -> startActivity(c));
                return "";
            } catch (Exception e) { return "Lỗi: " + e.getMessage(); }
        }

        @JavascriptInterface
        public String license() {
            long r = Activation.remainingMs(MainActivity.this);
            if (r < 0) return Activation.gateOn() ? "Mã mở khóa vĩnh viễn, không hết hạn." : "App không yêu cầu mã mở khóa.";
            return "Còn " + Activation.durationText(r) + "\nHết hạn lúc: "
                    + new SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.US).format(new Date(Activation.expiresAt(MainActivity.this)))
                    + "\n\nKhi hết hạn app sẽ khóa và hiện mã máy mới để xin gia hạn.";
        }
    }

    private String saveToDownloads() throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, zipName);
            v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) return "Không tạo được file trong Download";
            try (InputStream in = new FileInputStream(zipFile); OutputStream out = getContentResolver().openOutputStream(u)) {
                copy(in, out);
            }
            toast("Đã lưu vào Download/" + zipName);
            return "";
        }
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            h.post(() -> requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERM));
            return "Hãy cho phép quyền lưu file rồi bấm “Tải về” lần nữa";
        }
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        dir.mkdirs();
        File dst = new File(dir, zipName);
        int k = 1;
        while (dst.exists()) dst = new File(dir, zipName.replaceAll("(?i)\\.zip$", "") + " (" + (k++) + ").zip");
        try (InputStream in = new FileInputStream(zipFile); OutputStream out = new FileOutputStream(dst)) {
            copy(in, out);
        }
        toast("Đã lưu vào Download/" + dst.getName());
        return "";
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    // ---------------- màn hình kích hoạt (giống Đo Sóng CGI / Gọi Mã Hóa) ----------------
    private int px(int dp) { return Math.round(dp * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(px(10));
        if (stroke != 0) g.setStroke(px(1), stroke);
        return g;
    }

    private View buildLockUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0F3D5E);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(px(24), px(48), px(24), px(24));

        boolean expired = Activation.wasExpired(this);
        TextView t = new TextView(this);
        t.setText(expired ? "⏰ Hết hạn sử dụng" : "🔒 Kích hoạt ứng dụng");
        t.setTextColor(Color.WHITE);
        t.setTextSize(22);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        root.addView(t);

        TextView n = new TextView(this);
        n.setText(expired
                ? "Thời hạn dùng app đã hết. Gửi MÃ MÁY MỚI bên dưới cho người quản lý để nhận mã gia hạn."
                : "Ứng dụng cần được kích hoạt trước khi dùng. Gửi mã máy bên dưới cho người quản lý để nhận mã mở khóa.");
        n.setTextColor(0xFFCBD5E1);
        n.setTextSize(14);
        n.setGravity(Gravity.CENTER);
        n.setPadding(0, px(12), 0, px(16));
        root.addView(n);

        TextView lb = new TextView(this);
        lb.setText("Mã máy của bạn");
        lb.setTextColor(0xFF94A3B8);
        lb.setTextSize(13);
        root.addView(lb);

        final String code = Activation.deviceCodeShow(this);
        TextView tvCode = new TextView(this);
        tvCode.setText(code);
        tvCode.setTextColor(Color.WHITE);
        tvCode.setTextSize(20);
        tvCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvCode.setGravity(Gravity.CENTER);
        tvCode.setPadding(px(8), px(12), px(8), px(12));
        tvCode.setBackground(round(0xFF16324A, 0xFF22C55E));
        tvCode.setTextIsSelectable(true);
        root.addView(tvCode, new LinearLayout.LayoutParams(-1, -2));

        Button cp = new Button(this);
        cp.setText("📋 Sao chép mã máy");
        cp.setAllCaps(false);
        cp.setTextColor(Color.WHITE);
        cp.setBackground(round(0xFF1E4E73, 0));
        cp.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Ma may", code.replace("-", "")));
            Toast.makeText(this, "Đã sao chép mã máy", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams lpCp = new LinearLayout.LayoutParams(-1, px(42));
        lpCp.topMargin = px(8);
        root.addView(cp, lpCp);

        final EditText in = new EditText(this);
        in.setHint("Dán mã chạy app (hex)");
        in.setTextSize(14);
        in.setTypeface(Typeface.MONOSPACE);
        in.setBackground(round(Color.WHITE, 0xFFCDD4DA));
        in.setPadding(px(10), px(10), px(10), px(10));
        in.setMinLines(3);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams lpIn = new LinearLayout.LayoutParams(-1, -2);
        lpIn.topMargin = px(24);
        root.addView(in, lpIn);

        Button ok = new Button(this);
        ok.setText("Mở khóa");
        ok.setAllCaps(false);
        ok.setTextColor(Color.WHITE);
        ok.setTypeface(Typeface.DEFAULT_BOLD);
        ok.setBackground(round(0xFF22C55E, 0));
        ok.setOnClickListener(v -> {
            String val = in.getText().toString();
            if (val.trim().isEmpty()) { Toast.makeText(this, "Nhập mã mở khóa", Toast.LENGTH_SHORT).show(); return; }
            if (Activation.tryActivate(this, val)) {
                long mins = Activation.currentMinutes(this);
                Toast.makeText(this, mins == 0 ? "Mở khóa thành công • Vĩnh viễn"
                        : "Mở khóa thành công • Thời hạn " + Activation.durationText(mins * 60000L) + ", tính từ bây giờ", Toast.LENGTH_LONG).show();
                openMain();
            } else {
                Toast.makeText(this, "Mã mở khóa không đúng hoặc không phải của máy này", Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams lpOk = new LinearLayout.LayoutParams(-1, px(48));
        lpOk.topMargin = px(12);
        root.addView(ok, lpOk);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(0xFF0F3D5E);
        sv.addView(root);
        return sv;
    }
}
