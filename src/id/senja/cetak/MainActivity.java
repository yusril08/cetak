package id.senja.cetak;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    private static final String PREFS = "cetak";
    private static final int BLUE = 0xFF5B5BD6;
    private static final int INK = 0xFF171A2E;
    private static final int BG = 0xFFF4F5FA;
    private static final int MUTED = 0xFF6B7280;

    private TextView statusView;
    private Button printButton;
    private ProgressBar progress;
    private WebView webView;
    private EditText urlInput;
    private EditText hostInput;
    private EditText queueInput;
    private EditText portInput;
    private EditText onlineHostInput;
    private EditText onlineQueueInput;
    private EditText onlinePortInput;
    private LinearLayout discoveryBox;
    private android.net.nsd.NsdManager nsdManager;
    private android.net.nsd.NsdManager.DiscoveryListener discoveryListener;
    private TextView copiesView;
    private int copies = 1;

    private enum Mode { HOME, WEB, IMAGE, PDF, TEXT }
    private enum Dest { LOCAL, ONLINE, SAVE, SHARE }
    private Mode mode = Mode.HOME;
    private String jobName = "Cetak";
    private List<Uri> imageUris = new ArrayList<>();
    private Uri pdfUri;
    private String plainText;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { WebView.enableSlowWholeDocumentDraw(); } catch (Exception ignored) {}
        buildUi();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    // ---------- UI ----------

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private android.graphics.drawable.GradientDrawable rounded(int color, float radiusDp) {
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp((int) radiusDp));
        return d;
    }

    private android.graphics.drawable.GradientDrawable gradient(float radiusDp) {
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{0xFF5B5BD6, 0xFF8B5CF6});
        d.setCornerRadius(dp((int) radiusDp));
        return d;
    }

    private TextView label(String text, float size, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color == Color.BLACK ? INK : color);
        t.setLineSpacing(0, 1.2f);
        t.setTypeface(font(size >= 16 ? 700 : 500));
        return t;
    }

    private Button button(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTypeface(font(700));
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setBackground(gradient(16));
            b.setElevation(dp(4));
        } else {
            b.setTextColor(INK);
            android.graphics.drawable.GradientDrawable d = rounded(Color.WHITE, 16);
            d.setStroke(dp(1), 0xFFE3E5F0);
            b.setBackground(d);
        }
        return b;
    }

    private void styleInputs(View v) {
        if (v instanceof EditText) {
            EditText e = (EditText) v;
            e.setBackground(rounded(0xFFF0F1F8, 14));
            e.setPadding(dp(14), dp(12), dp(14), dp(12));
            e.setTextColor(INK);
            e.setHintTextColor(0xFF9AA0B4);
            e.setTypeface(font(500));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
            e.setLayoutParams(lp);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) styleInputs(g.getChildAt(i));
        }
    }

    private android.graphics.Typeface fontBase;
    private android.graphics.Typeface font(int weight) {
        if (fontBase == null) {
            try { fontBase = android.graphics.Typeface.createFromAsset(
                    getAssets(), "fonts/PlusJakartaSans.ttf"); }
            catch (Exception e) { fontBase = android.graphics.Typeface.DEFAULT; }
        }
        if (android.os.Build.VERSION.SDK_INT >= 28)
            return android.graphics.Typeface.create(fontBase, weight, false);
        return android.graphics.Typeface.create(fontBase,
                weight >= 600 ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    }

    private LinearLayout contentBox;

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(gradient(0));
        header.setPadding(dp(20), dp(14), dp(20), dp(14));
        TextView title = label("🖨  Cetak", 21, Color.WHITE);
        title.setTypeface(font(800));
        title.setLetterSpacing(0.01f);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        copiesView = label("1×", 16, Color.WHITE);
        copiesView.setPadding(dp(12), 0, dp(12), 0);
        copiesView.setTypeface(font(700));
        Button minus = smallButton("−");
        Button plus = smallButton("+");
        minus.setOnClickListener(v -> { if (copies > 1) copies--; copiesView.setText(copies + "×"); });
        plus.setOnClickListener(v -> { if (copies < 20) copies++; copiesView.setText(copies + "×"); });
        TextView copiesLabel = label("Salinan", 13, 0xFFE0E2FF);
        copiesLabel.setPadding(0, 0, dp(12), 0);
        header.addView(copiesLabel);
        header.addView(minus);
        header.addView(copiesView);
        header.addView(plus);
        root.addView(header);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));

        statusView = label("", 14, 0xFF37474F);
        statusView.setBackground(rounded(Color.WHITE, 14));
        statusView.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.setMargins(dp(16), dp(12), dp(16), dp(4));
        statusView.setLayoutParams(statusLp);
        root.addView(statusView);

        contentBox = new LinearLayout(this);
        contentBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(contentBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(16), dp(4), dp(16), dp(16));
        printButton = button("🖨  Cetak", true);
        printButton.setTextSize(17);
        printButton.setOnClickListener(v -> showDestinationMenu());
        bottom.addView(printButton);
        root.addView(bottom);

        setContentView(root);
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTypeface(font(700));
        b.setTextSize(18);
        b.setTextColor(Color.WHITE);
        b.setBackground(rounded(0x33FFFFFF, 12));
        b.setMinWidth(dp(44));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(42)));
        b.setPadding(0, 0, 0, 0);
        return b;
    }

    private void setStatus(String s) { statusView.setText(s); }

    private void setActionsVisibility(int v) {
        if (printButton != null) printButton.setVisibility(v);
    }

    private void setActionsEnabled(boolean e) {
        if (printButton != null) printButton.setEnabled(e);
    }

    private void showHome() {
        mode = Mode.HOME;
        contentBox.removeAllViews();
        webView = null;
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(16));

        box.addView(label("Cara pakai", 17, Color.BLACK));
        TextView how = label("Dari aplikasi apa pun: Bagikan → Cetak.\n"
                + "Bisa untuk situs web (link dari browser), foto, PDF, dan teks.\n\n"
                + "Atau tempel alamat situs di bawah ini:", 15, 0xFF37474F);
        how.setPadding(0, dp(6), 0, dp(10));
        box.addView(how);

        urlInput = new EditText(this);
        urlInput.setHint("https://contoh.com/artikel");
        urlInput.setSingleLine(true);
        box.addView(urlInput);

        Button open = button("Buka situs", false);
        open.setOnClickListener(v -> {
            String u = urlInput.getText().toString().trim();
            if (u.isEmpty()) { toast("Isi alamat situs dulu"); return; }
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
            showWeb(u);
        });
        box.addView(open);

        TextView printerLabel = label("Printer lokal (IPP/CUPS)", 17, Color.BLACK);
        printerLabel.setPadding(0, dp(20), 0, dp(4));
        box.addView(printerLabel);
        TextView printerHint = label("Isi alamat printer jaringanmu, atau cari otomatis. "
                + "Contoh antrean CUPS: Nama-Printer. Printer Wi-Fi umumnya antrean ipp/print. "
                + "Bisa juga tempel alamat lengkap ipp://192.168.1.50:631/printers/Nama-Printer "
                + "di kolom alamat.", 13, 0xFF607D8B);
        box.addView(printerHint);

        box.addView(fieldLabel("Alamat IP / hostname printer"));
        hostInput = new EditText(this);
        hostInput.setText(printerHost());
        hostInput.setHint("192.168.1.50");
        hostInput.setSingleLine(true);
        box.addView(hostInput);

        box.addView(fieldLabel("Nama antrean / path IPP"));
        queueInput = new EditText(this);
        queueInput.setText(printerQueue());
        queueInput.setHint("ipp/print");
        queueInput.setSingleLine(true);
        box.addView(queueInput);

        box.addView(fieldLabel("Port"));
        portInput = new EditText(this);
        portInput.setText(String.valueOf(printerPort()));
        portInput.setSingleLine(true);
        portInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(portInput);

        Button saveHost = button("Simpan & cek printer", false);
        saveHost.setOnClickListener(v -> { savePrinterSettings(); checkPrinter(); });
        box.addView(saveHost);

        Button discover = button("Cari printer di jaringan Wi-Fi", false);
        discover.setOnClickListener(v -> discoverPrinters());
        box.addView(discover);

        discoveryBox = new LinearLayout(this);
        discoveryBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(discoveryBox);

        TextView onlineLabel = label("Printer online", 17, Color.BLACK);
        onlineLabel.setPadding(0, dp(24), 0, dp(4));
        box.addView(onlineLabel);
        box.addView(label("Printer IPP yang bisa diakses lewat internet (misalnya printer "
                + "kantor/sekolah atau CUPS yang diekspos online). Muncul sebagai pilihan "
                + "saat menekan tombol Cetak. Kosongkan kalau tidak dipakai.", 13, 0xFF607D8B));
        box.addView(fieldLabel("Alamat printer online (boleh ipp:// atau ipps://)"));
        onlineHostInput = new EditText(this);
        onlineHostInput.setText(onlineHost());
        onlineHostInput.setHint("printer.contoh.com");
        onlineHostInput.setSingleLine(true);
        box.addView(onlineHostInput);
        box.addView(fieldLabel("Nama antrean / path IPP online"));
        onlineQueueInput = new EditText(this);
        onlineQueueInput.setText(onlineQueue());
        onlineQueueInput.setHint("ipp/print");
        onlineQueueInput.setSingleLine(true);
        box.addView(onlineQueueInput);
        box.addView(fieldLabel("Port online"));
        onlinePortInput = new EditText(this);
        onlinePortInput.setText(String.valueOf(onlinePort()));
        onlinePortInput.setSingleLine(true);
        onlinePortInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(onlinePortInput);
        Button saveOnline = button("Simpan printer online", false);
        saveOnline.setOnClickListener(v -> { savePrinterSettings(); toast("Printer online tersimpan"); });
        box.addView(saveOnline);

        styleInputs(box);
        scroll.addView(box);
        contentBox.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setActionsVisibility(View.GONE);
        setStatus("");
        checkPrinter();
    }

    private void showWeb(String url) {
        mode = Mode.WEB;
        jobName = url;
        contentBox.removeAllViews();
        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int p) {
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
                progress.setProgress(p);
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String u) {
                progress.setVisibility(View.GONE);
                String t = view.getTitle();
                if (t != null && !t.trim().isEmpty()) jobName = t.trim();
                setStatus("Halaman siap. Gulir/login bila perlu, lalu tekan Cetak.\n" + u);
                setActionsEnabled(true);
            }
        });
        contentBox.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setActionsVisibility(View.VISIBLE);
        setActionsEnabled(false);
        setStatus("Memuat halaman…");
        webView.loadUrl(url);
    }

    private void showImages(List<Uri> uris) {
        mode = Mode.IMAGE;
        imageUris = uris;
        jobName = "Foto";
        contentBox.removeAllViews();
        webView = null;
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(16));
        for (Uri u : uris) {
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            iv.setImageURI(u);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(12);
            box.addView(iv, lp);
        }
        styleInputs(box);
        scroll.addView(box);
        contentBox.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setActionsVisibility(View.VISIBLE);
        setActionsEnabled(true);
        setStatus(uris.size() + " gambar, satu halaman A4 per gambar.");
    }

    private void showPdf(Uri uri, String name) {
        mode = Mode.PDF;
        pdfUri = uri;
        jobName = name != null ? name : "Dokumen PDF";
        contentBox.removeAllViews();
        webView = null;
        TextView t = label("📄 " + jobName + "\n\nPDF akan dikirim apa adanya ke printer.", 16, 0xFF37474F);
        t.setPadding(dp(16), dp(16), dp(16), dp(16));
        contentBox.addView(t);
        setActionsVisibility(View.VISIBLE);
        setActionsEnabled(true);
        setStatus("Siap dicetak.");
    }

    private void showText(String text) {
        mode = Mode.TEXT;
        plainText = text;
        jobName = "Teks";
        contentBox.removeAllViews();
        webView = null;
        ScrollView scroll = new ScrollView(this);
        TextView t = label(text, 15, Color.BLACK);
        t.setPadding(dp(16), dp(12), dp(16), dp(16));
        t.setTextIsSelectable(true);
        scroll.addView(t);
        contentBox.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setActionsVisibility(View.VISIBLE);
        setActionsEnabled(true);
        setStatus("Teks siap dicetak di A4.");
    }

    // ---------- Intent handling ----------

    private void handleIntent(Intent intent) {
        String action = intent.getAction();
        String type = intent.getType();
        if (Intent.ACTION_SEND.equals(action) && type != null) {
            if ("text/plain".equals(type)) {
                String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                String subject = intent.getStringExtra(Intent.EXTRA_SUBJECT);
                if (text == null) { showHome(); return; }
                String url = extractUrl(text);
                if (url != null) {
                    if (subject != null && !subject.trim().isEmpty()) jobName = subject.trim();
                    showWeb(url);
                } else {
                    showText(text);
                }
                return;
            }
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream != null && type.startsWith("image/")) {
                List<Uri> list = new ArrayList<>();
                list.add(stream);
                showImages(list);
                return;
            }
            if (stream != null && "application/pdf".equals(type)) {
                showPdf(stream, intent.getStringExtra(Intent.EXTRA_SUBJECT));
                return;
            }
        }
        if (Intent.ACTION_SEND_MULTIPLE.equals(action) && type != null && type.startsWith("image/")) {
            ArrayList<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null && !list.isEmpty()) { showImages(list); return; }
        }
        showHome();
    }

    private String extractUrl(String text) {
        Matcher m = Pattern.compile("https?://[^\\s]+").matcher(text);
        if (m.find()) {
            String u = m.group();
            // trim trailing punctuation from shared text
            while (u.length() > 0 && ").,]}'\"".indexOf(u.charAt(u.length() - 1)) >= 0)
                u = u.substring(0, u.length() - 1);
            return u;
        }
        return null;
    }

    // ---------- Printing ----------

    private TextView fieldLabel(String text) {
        TextView t = label(text, 13, 0xFF607D8B);
        t.setPadding(0, dp(12), 0, 0);
        return t;
    }

    private String printerHost() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString("host", "");
    }

    private String printerQueue() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString("queue", "ipp/print");
    }

    private int printerPort() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("port", 631);
    }

    private void savePrinterSettings() {
        String host = hostInput.getText().toString().trim();
        String queue = queueInput.getText().toString().trim();
        int port = 631;
        try { port = Integer.parseInt(portInput.getText().toString().trim()); }
        catch (Exception ignored) {}
        // Allow pasting a full ipp://host:port/path address into the host field.
        if (host.contains("://")) {
            try {
                Uri u = Uri.parse(host);
                if (u.getHost() != null) host = u.getHost();
                if (u.getPort() > 0) port = u.getPort();
                String path = u.getPath();
                if (path != null && path.length() > 1) queue = path.substring(1);
            } catch (Exception ignored) {}
            hostInput.setText(host);
            queueInput.setText(queue);
            portInput.setText(String.valueOf(port));
        }
        if (queue.isEmpty()) queue = "ipp/print";
        SharedPreferences.Editor ed = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("host", host).putString("queue", queue).putInt("port", port);
        if (onlineHostInput != null) {
            String oh = onlineHostInput.getText().toString().trim();
            String oq = onlineQueueInput.getText().toString().trim();
            int op = 631;
            try { op = Integer.parseInt(onlinePortInput.getText().toString().trim()); }
            catch (Exception ignored) {}
            boolean tls = false;
            if (oh.contains("://")) {
                tls = oh.startsWith("ipps://") || oh.startsWith("https://");
                try {
                    Uri u = Uri.parse(oh);
                    if (u.getHost() != null) oh = u.getHost();
                    if (u.getPort() > 0) op = u.getPort();
                    else if (tls) op = 443;
                    String path = u.getPath();
                    if (path != null && path.length() > 1) oq = path.substring(1);
                } catch (Exception ignored) {}
                onlineHostInput.setText(oh);
                onlineQueueInput.setText(oq);
                onlinePortInput.setText(String.valueOf(op));
            }
            if (oq.isEmpty()) oq = "ipp/print";
            ed.putString("online_host", oh).putString("online_queue", oq)
              .putInt("online_port", op).putBoolean("online_tls", tls);
        }
        ed.apply();
    }

    private String onlineHost() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString("online_host", "");
    }
    private String onlineQueue() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString("online_queue", "ipp/print");
    }
    private int onlinePort() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("online_port", 631);
    }
    private boolean onlineTls() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("online_tls", false);
    }

    private IppClient ipp() { return new IppClient(printerHost(), printerQueue(), printerPort(), false); }
    private IppClient ippOnline() {
        return new IppClient(onlineHost(), onlineQueue(), onlinePort(), onlineTls());
    }

    private void discoverPrinters() {
        stopDiscovery();
        discoveryBox.removeAllViews();
        LinearLayout searching = new LinearLayout(this);
        searching.setOrientation(LinearLayout.HORIZONTAL);
        searching.setGravity(Gravity.CENTER_VERTICAL);
        searching.setPadding(dp(4), dp(12), dp(4), dp(4));
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        searching.addView(spinner, new LinearLayout.LayoutParams(dp(28), dp(28)));
        final TextView searchingText = label("Mencari printer di jaringan Wi-Fi… 10", 14, 0xFF37474F);
        searchingText.setPadding(dp(12), 0, 0, 0);
        searching.addView(searchingText);
        discoveryBox.addView(searching);
        final long searchStart = System.currentTimeMillis();
        final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            long elapsed = System.currentTimeMillis() - searchStart;
            int left = (int) Math.max(0, 10 - elapsed / 1000);
            String dots = new String(new char[(int) ((elapsed / 350) % 4)]).replace("\0", ".");
            searchingText.setText("Mencari printer di jaringan Wi-Fi" + dots + "  " + left);
            if (elapsed < 10000 && searching.getParent() != null)
                ticker.postDelayed(tick[0], 250);
        };
        ticker.post(tick[0]);
        nsdManager = (android.net.nsd.NsdManager) getSystemService(NSD_SERVICE);
        final java.util.Set<String> seen = new java.util.HashSet<>();
        discoveryListener = new android.net.nsd.NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) {}
            @Override public void onDiscoveryStopped(String type) {}
            @Override public void onStartDiscoveryFailed(String type, int code) {
                runOnUiThread(() -> discoveryBox.addView(
                        label("Pencarian gagal dimulai (" + code + ")", 14, 0xFFB71C1C)));
            }
            @Override public void onStopDiscoveryFailed(String type, int code) {}
            @Override public void onServiceLost(android.net.nsd.NsdServiceInfo info) {}
            @Override public void onServiceFound(android.net.nsd.NsdServiceInfo info) {
                nsdManager.resolveService(info, new android.net.nsd.NsdManager.ResolveListener() {
                    @Override public void onResolveFailed(android.net.nsd.NsdServiceInfo i, int code) {}
                    @Override public void onServiceResolved(android.net.nsd.NsdServiceInfo i) {
                        String host = i.getHost() != null ? i.getHost().getHostAddress() : "";
                        int port = i.getPort();
                        String rp = "ipp/print";
                        java.util.Map<String, byte[]> attrs = i.getAttributes();
                        if (attrs != null && attrs.containsKey("rp") && attrs.get("rp") != null)
                            rp = new String(attrs.get("rp"), java.nio.charset.StandardCharsets.UTF_8);
                        String key = host + ":" + port + "/" + rp;
                        if (host.isEmpty() || !seen.add(key)) return;
                        final String fHost = host, fRp = rp;
                        final int fPort = port;
                        runOnUiThread(() -> {
                            Button b = button("🖨 " + i.getServiceName() + "\n" + key, false);
                            b.setOnClickListener(v -> {
                                hostInput.setText(fHost);
                                queueInput.setText(fRp);
                                portInput.setText(String.valueOf(fPort));
                                savePrinterSettings();
                                checkPrinter();
                                toast("Printer dipilih");
                            });
                            discoveryBox.addView(b);
                        });
                    }
                });
            }
        };
        try {
            nsdManager.discoverServices("_ipp._tcp",
                    android.net.nsd.NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Exception e) {
            discoveryBox.addView(label("Pencarian gagal: " + e.getMessage(), 14, 0xFFB71C1C));
            return;
        }
        discoveryBox.postDelayed(() -> {
            stopDiscovery();
            discoveryBox.removeView(searching);
            if (seen.isEmpty())
                discoveryBox.addView(label("Tidak ada printer IPP ditemukan. "
                        + "Pastikan printer menyala dan satu Wi-Fi, atau isi alamatnya manual.",
                        14, 0xFF37474F));
        }, 10000);
    }

    private void stopDiscovery() {
        if (nsdManager != null && discoveryListener != null) {
            try { nsdManager.stopServiceDiscovery(discoveryListener); } catch (Exception ignored) {}
        }
        discoveryListener = null;
    }

    private void checkPrinter() {
        if (printerHost().isEmpty()) {
            setStatus("🖨 Printer lokal belum diatur — isi alamatnya di bawah "
                    + "atau cari printer di jaringan Wi-Fi.");
            return;
        }
        setStatus("Mengecek printer…");
        new Thread(() -> {
            IppClient.Result r = ipp().checkPrinter();
            runOnUiThread(() -> setStatus(r.ok
                    ? "🟢 Printer siap: " + printerQueue() + " di " + printerHost() + ":" + printerPort()
                    : "🔴 " + r.message));
        }).start();
    }

    private void showDestinationMenu() {
        if (busy) return;
        String[][] rows = {
                {"🖨", "Printer lokal", printerHost().isEmpty()
                        ? "Belum diatur — ketuk untuk isi alamat"
                        : printerQueue() + " @ " + printerHost()},
                {"🌐", "Printer online", onlineHost().isEmpty()
                        ? "Belum diatur — ketuk untuk isi alamat"
                        : onlineQueue() + " @ " + onlineHost()},
                {"📄", "Simpan PDF", "Ke folder Download/Cetak"},
                {"📤", "Bagikan PDF", "Kirim ke aplikasi lain"},
        };
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(20), dp(20), dp(20), dp(12));
        sheet.setBackground(rounded(Color.WHITE, 24));
        TextView title = label("Cetak ke mana?", 19, INK);
        title.setPadding(dp(4), 0, 0, dp(12));
        sheet.addView(title);
        final android.app.AlertDialog[] holder = new android.app.AlertDialog[1];
        for (int i = 0; i < rows.length; i++) {
            final int which = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setBackground(rounded(0xFFF4F5FA, 16));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(10);
            row.setLayoutParams(rowLp);
            TextView icon = label(rows[i][0], 22, INK);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(rounded(Color.WHITE, 14));
            row.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(14), 0, 0, 0);
            texts.addView(label(rows[i][1], 16, INK));
            texts.addView(label(rows[i][2], 13, MUTED));
            row.addView(texts);
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                switch (which) {
                    case 0:
                        if (printerHost().isEmpty()) promptAddress(Dest.LOCAL);
                        else startJob(Dest.LOCAL);
                        break;
                    case 1:
                        if (onlineHost().isEmpty()) promptAddress(Dest.ONLINE);
                        else startJob(Dest.ONLINE);
                        break;
                    case 2: startJob(Dest.SAVE); break;
                    case 3: startJob(Dest.SHARE); break;
                }
            });
            sheet.addView(row);
        }
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setView(sheet).create();
        holder[0] = dialog;
        if (dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        dialog.show();
    }

    private void promptAddress(final Dest dest) {
        EditText input = new EditText(this);
        input.setHint(dest == Dest.ONLINE ? "ipps://printer.contoh.com/ipp/print"
                : "ipp://192.168.1.50:631/ipp/print");
        input.setSingleLine(true);
        int pad = dp(20);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(pad, dp(8), pad, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new android.app.AlertDialog.Builder(this)
                .setTitle(dest == Dest.ONLINE ? "Alamat printer online" : "Alamat printer lokal")
                .setMessage("Tempel alamat IPP printernya. Pengaturan lengkap ada di halaman utama.")
                .setView(wrap)
                .setPositiveButton("Simpan & cetak", (d, w) -> {
                    String addr = input.getText().toString().trim();
                    if (addr.isEmpty()) return;
                    if (!addr.contains("://")) addr = "ipp://" + addr;
                    boolean tls = addr.startsWith("ipps://") || addr.startsWith("https://");
                    Uri u = Uri.parse(addr);
                    String host = u.getHost() != null ? u.getHost() : addr;
                    int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 631);
                    String queue = u.getPath() != null && u.getPath().length() > 1
                            ? u.getPath().substring(1) : "ipp/print";
                    SharedPreferences.Editor ed = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
                    if (dest == Dest.ONLINE) {
                        ed.putString("online_host", host).putString("online_queue", queue)
                          .putInt("online_port", port).putBoolean("online_tls", tls);
                    } else {
                        ed.putString("host", host).putString("queue", queue)
                          .putInt("port", port);
                    }
                    ed.apply();
                    startJob(dest);
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void startJob(Dest dest) {
        if (busy) return;
        switch (mode) {
            case WEB: printWeb(dest); break;
            case IMAGE: runJob(this::imagesToPdf, dest); break;
            case PDF: runJob(this::copyPdf, dest); break;
            case TEXT: runJob(this::textToPdf, dest); break;
            default: break;
        }
    }

    private interface PdfMaker { File make() throws Exception; }

    private void runJob(PdfMaker maker, Dest dest) {
        busy = true;
        setActionsEnabled(false);
        progress.setIndeterminate(true);
        progress.setVisibility(View.VISIBLE);
        setStatus("Menyiapkan dokumen…");
        new Thread(() -> {
            try {
                File pdf = maker.make();
                deliver(pdf, dest);
            } catch (Exception e) {
                fail("Gagal menyiapkan dokumen: " + e.getMessage());
            }
        }).start();
    }

    private void deliver(File pdf, Dest dest) {
        switch (dest) {
            case LOCAL: sendToPrinter(pdf, ipp()); break;
            case ONLINE: sendToPrinter(pdf, ippOnline()); break;
            case SAVE: savePdfFile(pdf, false); break;
            case SHARE: savePdfFile(pdf, true); break;
        }
    }

    private void sendToPrinter(File pdf, IppClient client) {
        runOnUiThread(() -> setStatus("Mengirim ke printer…"));
        IppClient.Result r = client.printPdf(pdf, jobName, copies);
        runOnUiThread(() -> {
            busy = false;
            progress.setVisibility(View.GONE);
            progress.setIndeterminate(false);
            setActionsEnabled(true);
            if (r.ok) {
                setStatus("✅ Terkirim ke printer (" + copies + " salinan).");
                toast("Mencetak…");
            } else {
                setStatus("🔴 " + r.message);
                toast("Gagal mencetak");
            }
        });
    }

    private void fail(String msg) {
        runOnUiThread(() -> {
            busy = false;
            progress.setVisibility(View.GONE);
            progress.setIndeterminate(false);
            setActionsEnabled(true);
            setStatus("🔴 " + msg);
        });
    }

    private void printWeb(Dest dest) {
        if (webView == null) return;
        // Render the whole page by drawing the WebView onto A4 PDF pages.
        runJob(() -> {
            final int pageW = 595, pageH = 842; // A4 points
            final File out = new File(getCacheDir(), "web-" + System.currentTimeMillis() + ".pdf");
            // Every WebView method must run on the UI thread; render there, then write.
            final PdfDocument[] holder = new PdfDocument[1];
            final Exception[] error = new Exception[1];
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> {
                try {
                    final int viewW = Math.max(1, webView.getWidth());
                    final int viewH = Math.max(1, webView.getHeight());
                    final int scrollY = webView.getScrollY();
                    float scale = webView.getScale();
                    int contentPx = (int) (webView.getContentHeight() * scale);
                    if (contentPx <= 0) contentPx = viewH;
                    final int renderH = Math.min(contentPx, 30000);
                    // Grow the WebView to the full document height so draw()
                    // captures the whole page, not just the visible viewport.
                    webView.scrollTo(0, 0);
                    webView.measure(
                            View.MeasureSpec.makeMeasureSpec(viewW, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(renderH, View.MeasureSpec.EXACTLY));
                    webView.layout(0, 0, viewW, renderH);
                    // Give Chromium a moment to repaint at the new size.
                    webView.postDelayed(() -> {
                        try {
                            float factor = (float) pageW / viewW;
                            int totalPoints = Math.max(pageH, (int) (renderH * factor));
                            int pages = Math.min(50, (totalPoints + pageH - 1) / pageH);
                            PdfDocument doc = new PdfDocument();
                            for (int i = 0; i < pages; i++) {
                                PdfDocument.Page page = doc.startPage(
                                        new PdfDocument.PageInfo.Builder(pageW, pageH, i + 1).create());
                                Canvas c = page.getCanvas();
                                c.drawColor(Color.WHITE);
                                c.save();
                                c.scale(factor, factor);
                                c.translate(0, -i * pageH / factor);
                                webView.draw(c);
                                c.restore();
                                doc.finishPage(page);
                            }
                            holder[0] = doc;
                        } catch (Exception e) {
                            error[0] = e;
                        } finally {
                            // Restore the on-screen size and scroll position.
                            webView.measure(
                                    View.MeasureSpec.makeMeasureSpec(viewW, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(viewH, View.MeasureSpec.EXACTLY));
                            webView.layout(0, 0, viewW, viewH);
                            webView.scrollTo(0, scrollY);
                            webView.requestLayout();
                            latch.countDown();
                        }
                    }, 400);
                } catch (Exception e) {
                    error[0] = e;
                    latch.countDown();
                }
            });
            latch.await();
            if (error[0] != null) throw error[0];
            FileOutputStream os = new FileOutputStream(out);
            holder[0].writeTo(os);
            os.close();
            holder[0].close();
            return out;
        }, dest);
    }

    private void savePdfFile(File pdf, boolean shareAfter) {
        runOnUiThread(() -> setStatus("Menyimpan PDF…"));
        try {
            String base = jobName == null ? "Cetak" : jobName;
            base = base.replaceAll("[^A-Za-z0-9 _-]", " ").replaceAll("\\s+", " ").trim();
            if (base.length() > 60) base = base.substring(0, 60).trim();
            if (base.isEmpty()) base = "Cetak";
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",
                    java.util.Locale.US).format(new java.util.Date());
            String name = base + " " + stamp + ".pdf";
            android.content.ContentValues values = new android.content.ContentValues();
            values.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/pdf");
            values.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Cetak");
            values.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new Exception("MediaStore menolak");
            OutputStream os = getContentResolver().openOutputStream(uri);
            InputStream in = new java.io.FileInputStream(pdf);
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            in.close();
            os.close();
            values.clear();
            values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            runOnUiThread(() -> {
                busy = false;
                progress.setVisibility(View.GONE);
                progress.setIndeterminate(false);
                setActionsEnabled(true);
                setStatus("✅ PDF tersimpan di Download/Cetak/" + name);
                toast("PDF tersimpan");
                if (shareAfter) {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("application/pdf");
                    share.putExtra(Intent.EXTRA_STREAM, uri);
                    share.putExtra(Intent.EXTRA_SUBJECT, jobName);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(share, "Bagikan PDF"));
                }
            });
        } catch (Exception e) {
            fail("Gagal menyimpan PDF: " + e.getMessage());
        }
    }

    private File copyPdf() throws Exception {
        File out = new File(getCacheDir(), "doc-" + System.currentTimeMillis() + ".pdf");
        InputStream in = getContentResolver().openInputStream(pdfUri);
        if (in == null) throw new Exception("PDF tidak bisa dibuka");
        OutputStream os = new FileOutputStream(out);
        byte[] buf = new byte[65536];
        int r;
        while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
        in.close(); os.close();
        return out;
    }

    private File imagesToPdf() throws Exception {
        PdfDocument doc = new PdfDocument();
        int pageNum = 1;
        for (Uri uri : imageUris) {
            Bitmap bmp = decodeSampled(uri, 2480);
            if (bmp == null) continue;
            boolean landscape = bmp.getWidth() > bmp.getHeight();
            int pageW = landscape ? 842 : 595;   // A4 in points
            int pageH = landscape ? 595 : 842;
            PdfDocument.Page page = doc.startPage(
                    new PdfDocument.PageInfo.Builder(pageW, pageH, pageNum++).create());
            Canvas c = page.getCanvas();
            c.drawColor(Color.WHITE);
            float margin = 28f;
            float scale = Math.min((pageW - 2 * margin) / bmp.getWidth(),
                    (pageH - 2 * margin) / bmp.getHeight());
            float w = bmp.getWidth() * scale;
            float h = bmp.getHeight() * scale;
            float x = (pageW - w) / 2f;
            float y = (pageH - h) / 2f;
            c.drawBitmap(bmp, null, new android.graphics.RectF(x, y, x + w, y + h),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            doc.finishPage(page);
            bmp.recycle();
        }
        if (pageNum == 1) { doc.close(); throw new Exception("Gambar tidak bisa dibuka"); }
        File out = new File(getCacheDir(), "img-" + System.currentTimeMillis() + ".pdf");
        FileOutputStream os = new FileOutputStream(out);
        doc.writeTo(os);
        os.close();
        doc.close();
        return out;
    }

    private Bitmap decodeSampled(Uri uri, int maxDim) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in1 = getContentResolver().openInputStream(uri);
        BitmapFactory.decodeStream(in1, null, bounds);
        if (in1 != null) in1.close();
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        InputStream in2 = getContentResolver().openInputStream(uri);
        Bitmap bmp = BitmapFactory.decodeStream(in2, null, opts);
        if (in2 != null) in2.close();
        return bmp;
    }

    private File textToPdf() throws Exception {
        int pageW = 595, pageH = 842, margin = 42;
        TextPaint paint = new TextPaint();
        paint.setColor(Color.BLACK);
        paint.setTextSize(12);
        StaticLayout layout = StaticLayout.Builder
                .obtain(plainText, 0, plainText.length(), paint, pageW - 2 * margin)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0, 1.25f)
                .build();
        PdfDocument doc = new PdfDocument();
        int usableH = pageH - 2 * margin;
        int totalH = layout.getHeight();
        int pages = Math.max(1, (totalH + usableH - 1) / usableH);
        for (int i = 0; i < pages; i++) {
            PdfDocument.Page page = doc.startPage(
                    new PdfDocument.PageInfo.Builder(pageW, pageH, i + 1).create());
            Canvas c = page.getCanvas();
            c.drawColor(Color.WHITE);
            c.save();
            c.clipRect(margin, margin, pageW - margin, pageH - margin);
            c.translate(margin, margin - i * usableH);
            layout.draw(c);
            c.restore();
            doc.finishPage(page);
        }
        File out = new File(getCacheDir(), "txt-" + System.currentTimeMillis() + ".pdf");
        FileOutputStream os = new FileOutputStream(out);
        doc.writeTo(os);
        os.close();
        doc.close();
        return out;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    public void onBackPressed() {
        if (mode == Mode.WEB && webView != null && webView.canGoBack()) {
            webView.goBack();
        } else if (mode != Mode.HOME && getIntent() != null
                && Intent.ACTION_MAIN.equals(getIntent().getAction())) {
            showHome();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        stopDiscovery();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
