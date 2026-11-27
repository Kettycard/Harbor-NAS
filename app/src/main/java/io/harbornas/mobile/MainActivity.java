package io.harbornas.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.security.cert.X509Certificate;
import java.text.DateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int HOME = 0, FILES = 1, DOCKER = 2, SETTINGS = 3;
    private static final int CONTAINERS = 0, IMAGES = 1, PROJECTS = 2;
    private static final int PICK_UPLOAD = 21, PICK_DOWNLOAD = 22;
    private static final int PLAIN = InputType.TYPE_CLASS_TEXT;
    private static final int SECRET = PLAIN | InputType.TYPE_TEXT_VARIATION_PASSWORD;
    private static final int ADDRESS = PLAIN | InputType.TYPE_TEXT_VARIATION_URI;
    private static final long MIB = 1024L * 1024;
    private static final long USAGE_REFRESH_MS = 10_000;
    private static final String[] NAV = {"概览", "文件", "容器", "设置"};
    private static final String[] NAV_ICONS = {"home", "folder", "box", "settings"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler homeHandler = new Handler(Looper.getMainLooper());
    private final Runnable usageRefresh = this::refreshUsage;
    private SharedPreferences prefs;
    private Ui ui;
    private LinearLayout root, body, bottom;
    private ScrollView scroll;
    private Nas nas;
    private URI server;
    private String account = "";
    private boolean demo, loading, busy, starsOnly, more;
    private boolean started, usageRefreshing;
    private volatile boolean destroyed;
    private int tab = HOME;
    private int ticket, dockerSection = CONTAINERS;
    private String folder = "", sort = "name", search = "", error = "", dockerFilter = "全部", dockerSearch = "";
    private boolean descending;
    private List<Nas.Entry> files = new ArrayList<>();
    private final Set<String> stars = new HashSet<>();
    private CopyPlan copyPlan;
    private UploadPlan uploadPlan;
    private DownloadPlan downloadPlan;
    private HomeData home;
    private TextView cpuUsageText, memoryUsageText, memoryDetailText, receiveRateText, sendRateText, usageStatusText;
    private ProgressBar cpuUsageBar, memoryUsageBar;
    private List<Nas.Container> containers = new ArrayList<>();
    private List<String> images = new ArrayList<>();
    private List<Nas.Project> projects = new ArrayList<>();
    private AlertDialog progressDialog;
    private TextView progressText;
    private EditText loginAddress, loginAccount, loginPassword, loginOtp;
    private Switch loginCompatibility;
    private LinearLayout loginNotice;
    private View loginButton, demoButton, otpLink;

    private static final class HomeData {
        Nas.Device device;
        Nas.Page shares;
        Nas.StorageSummary storage;
        List<Nas.Container> containers;
        List<Nas.NetworkInterface> network;
        UsageReading usage;
        String fileError = "", containerError = "", networkError = "";
    }

    private static final class UsageReading {
        final Nas.Usage value;
        final String error;
        final boolean canRefresh;

        UsageReading(Nas.Usage value, String error, boolean canRefresh) {
            this.value = value;
            this.error = error;
            this.canRefresh = canRefresh;
        }
    }

    private static final class CopyPlan {
        final Nas.Entry source;
        final boolean move;
        CopyPlan(Nas.Entry source, boolean move) { this.source = source; this.move = move; }
    }

    private static final class UploadPlan {
        final Nas client;
        final String folder;
        UploadPlan(Nas client, String folder) { this.client = client; this.folder = folder; }
    }

    private static final class DownloadPlan {
        final Nas client;
        final Nas.Entry file;
        DownloadPlan(Nas client, Nas.Entry file) { this.client = client; this.file = file; }
    }

    private interface Task<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T result); }
    private interface FormAction { void submit(AlertDialog dialog); }
    private interface Mutation { void run() throws Exception; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("harbor", MODE_PRIVATE);
        worker.execute(this::expirePreviews);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        render(0);
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        scheduleUsageRefresh();
    }

    @Override protected void onStop() {
        started = false;
        homeHandler.removeCallbacks(usageRefresh);
        super.onStop();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (progressDialog != null) progressDialog.dismiss();
        Nas current = nas;
        if (current != null) worker.execute(current::logout);
        worker.shutdown();
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (nas != null && !busy) render(scroll == null ? 0 : scroll.getScrollY());
    }

    @Override public void onBackPressed() {
        if (nas == null || busy) {
            if (!busy) super.onBackPressed();
            return;
        }
        if (tab == FILES) {
            if (starsOnly || !search.isEmpty()) { search = ""; starsOnly = false; refresh(); return; }
            if (!folder.isEmpty()) { openFolder(DemoNas.parent(folder)); return; }
        }
        if (tab == HOME) super.onBackPressed();
        else navigate(HOME);
    }

    private boolean darkTheme() {
        String theme = prefs.getString("theme", "system");
        if ("dark".equals(theme)) return true;
        if ("light".equals(theme)) return false;
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private void render(int scrollY) {
        ui = new Ui(this, darkTheme());
        root = ui.vertical();
        root.setBackgroundColor(ui.bg);
        root.setFocusableInTouchMode(true);
        setContentView(root);

        FrameLayout top = new FrameLayout(this);
        root.addView(top, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        if (nas != null) centered(top, toolbar());

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        FrameLayout content = new FrameLayout(this);
        scroll.addView(content, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        body = ui.vertical();
        ui.padding(body, 20, nas == null ? 18 : 6, 20, 26);
        centered(content, body);

        bottom = ui.vertical();
        if (nas != null) {
            bottom.setBackgroundColor(ui.surface);
            ui.line(bottom);
            FrameLayout dock = new FrameLayout(this);
            centered(dock, navigation());
            ui.add(bottom, dock);
        } else {
            bottom.setBackgroundColor(ui.bg);
        }
        ui.add(root, bottom);
        setInsets(top, bottom);

        if (nas == null) renderLogin();
        else {
            switch (tab) {
                case HOME: renderHome(); break;
                case FILES: renderFiles(); break;
                case DOCKER: renderDocker(); break;
                case SETTINGS: renderSettings(); break;
                default: break;
            }
        }
        ScrollView target = scroll;
        if (scrollY > 0) target.post(() -> target.scrollTo(0, scrollY));
    }

    private void centered(FrameLayout parent, View child) {
        int screen = getResources().getConfiguration().screenWidthDp;
        int width = screen > 720 ? ui.dp(720) : Ui.MATCH;
        parent.addView(child, new FrameLayout.LayoutParams(width, Ui.WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    }

    @SuppressWarnings("deprecation")
    private void setInsets(View top, View foot) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            if (controller != null) controller.setSystemBarsAppearance(ui.dark ? 0 : flags, flags);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarContrastEnforced(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, 0, bars.right, 0);
                top.setPadding(0, bars.top, 0, 0);
                foot.setPadding(0, 0, 0, Math.max(bars.bottom, keyboard.bottom));
                return WindowInsets.CONSUMED;
            });
            root.requestApplyInsets();
        } else {
            getWindow().setStatusBarColor(ui.bg);
            getWindow().setNavigationBarColor(nas == null ? ui.bg : ui.surface);
            getWindow().getDecorView().setSystemUiVisibility(ui.dark ? 0
                    : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private View toolbar() {
        LinearLayout row = ui.row();
        ui.padding(row, 20, 9, 20, 11);
        View logo = ui.icon("nas", Ui.WHITE, .60f);
        logo.setBackground(ui.round(ui.solid, 12));
        row.addView(logo, new LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)));
        ui.space(row, 10);
        TextView app = ui.one("港湾 NAS", 18, ui.ink, true);
        ui.weighted(row, app);
        if (demo && tab != HOME) {
            row.addView(ui.badge("演示模式", ui.primary, ui.tint), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            ui.space(row, 8);
        }
        if (tab != SETTINGS) ui.iconButton(row, "refresh", "刷新当前页面", ui.surface, this::refresh);
        return row;
    }

    private View navigation() {
        LinearLayout bar = ui.row();
        ui.padding(bar, 10, 5, 10, 5);
        for (int index = 0; index < NAV.length; index++) {
            int target = index;
            boolean selected = index == tab;
            LinearLayout item = ui.vertical();
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(ui.dp(56));
            int color = selected ? ui.primary : ui.quiet;
            FrameLayout pill = new FrameLayout(this);
            pill.setBackground(ui.round(selected ? ui.tint : Color.TRANSPARENT, 15));
            pill.addView(ui.icon(NAV_ICONS[index], color, .78f), new FrameLayout.LayoutParams(
                    ui.dp(27), ui.dp(27), Gravity.CENTER));
            item.addView(pill, new LinearLayout.LayoutParams(ui.dp(55), ui.dp(30)));
            ui.gap(item, 2);
            item.addView(ui.one(NAV[index], 12, color, selected), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            item.setContentDescription(NAV[index]);
            item.setSelected(selected);
            ui.tappable(item, Color.TRANSPARENT, 0, 14, () -> navigate(target));
            ui.weighted(bar, item);
        }
        return bar;
    }

    private void title(String title, String details) {
        TextView heading = ui.text(title, 29, ui.ink, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        ui.add(body, heading);
        if (!details.isEmpty()) {
            ui.gap(body, 5);
            ui.add(body, ui.text(details, 14, ui.quiet, false));
        }
        ui.gap(body, 16);
    }

    private void renderLogin() {
        LinearLayout hero = ui.row();
        hero.setMinimumHeight(ui.dp(150));
        hero.setBackground(ui.gradient(0xFF2838AA, 0xFF586AF1, 24));
        ui.padding(hero, 18, 15, 2, 15);
        LinearLayout copy = ui.vertical();
        ui.add(copy, ui.text("港湾 NAS", 28, Ui.WHITE, true));
        ui.gap(copy, 7);
        ui.add(copy, ui.text("群晖文件与容器管理", 14, 0xFFE4EAFF, false));
        ui.weighted(hero, copy);
        hero.addView(new Graphics.NasArt(this), new LinearLayout.LayoutParams(ui.dp(compactWidth() ? 105 : 142), ui.dp(120)));
        ui.add(body, hero);
        ui.gap(body, 17);

        LinearLayout form = ui.card();
        ui.padding(form, 16, 17, 16, 16);
        ui.add(form, ui.text("连接你的 NAS", 22, ui.ink, true));
        ui.gap(form, 14);
        loginAddress = input(form, "DSM 地址", "https://nas.example.com:5001", ADDRESS,
                prefs.getString("address", ""));
        loginAddress.setAutofillHints("url");
        ui.gap(form, 11);
        loginAccount = input(form, "账号", "DSM 用户名", PLAIN, prefs.getString("account", ""));
        loginAccount.setAutofillHints(View.AUTOFILL_HINT_USERNAME);
        ui.gap(form, 11);
        ui.add(form, ui.text("密码", 13, ui.quiet, true));
        ui.gap(form, 6);
        LinearLayout passwordRow = ui.row();
        loginPassword = ui.field("DSM 密码", SECRET);
        loginPassword.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        ui.weighted(passwordRow, loginPassword);
        ui.space(passwordRow, 6);
        FrameLayout reveal = new FrameLayout(this);
        reveal.addView(ui.iconButton("eye", "显示密码", ui.tint, () -> togglePassword(reveal, true)),
                new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        passwordRow.addView(reveal, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        ui.add(form, passwordRow);
        ui.gap(form, 8);
        loginOtp = ui.field("动态验证码（可选）", InputType.TYPE_CLASS_NUMBER);
        loginOtp.setVisibility(View.GONE);
        loginOtp.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        ui.add(form, loginOtp);
        TextView showOtp = ui.text("使用两步验证码", 13, ui.primary, true);
        otpLink = showOtp;
        showOtp.setMinHeight(ui.dp(42));
        showOtp.setGravity(Gravity.CENTER_VERTICAL);
        ui.tappable(showOtp, Color.TRANSPARENT, 0, 8, () -> {
            loginOtp.setVisibility(View.VISIBLE);
            showOtp.setVisibility(View.GONE);
            loginOtp.requestFocus();
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(loginOtp, InputMethodManager.SHOW_IMPLICIT);
        });
        ui.add(form, showOtp);
        loginCompatibility = new Switch(this);
        loginCompatibility.setText("兼容连接");
        loginCompatibility.setTextColor(ui.ink);
        loginCompatibility.setTextSize(14);
        loginCompatibility.setMinHeight(ui.dp(48));
        ui.add(form, loginCompatibility);
        ui.add(form, ui.text("允许 HTTP 明文登录，或手动信任 HTTPS 证书", 12, ui.quiet, false));
        ui.gap(form, 12);
        loginNotice = ui.vertical();
        ui.add(form, loginNotice);
        loginButton = ui.button("连接 NAS", true, this::signIn);
        ui.add(form, loginButton);
        ui.gap(form, 9);
        demoButton = ui.button("进入演示", false, () -> {
            hideKeyboard();
            connected(new DemoNas(), null, "", true);
        });
        ui.add(form, demoButton);
        ui.add(body, form);
        ui.gap(body, 13);
        ui.add(body, ui.text("密码只用于本次登录", 12, ui.quiet, false));
        loginPassword.setImeOptions(EditorInfo.IME_ACTION_GO);
        loginOtp.setImeOptions(EditorInfo.IME_ACTION_GO);
        loginPassword.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO) { signIn(); return true; }
            return false;
        });
        loginOtp.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO) { signIn(); return true; }
            return false;
        });
    }

    private void togglePassword(FrameLayout reveal, boolean visible) {
        loginPassword.setTransformationMethod(visible ? null : PasswordTransformationMethod.getInstance());
        loginPassword.setSelection(loginPassword.length());
        reveal.removeAllViews();
        reveal.addView(ui.iconButton(visible ? "eye-off" : "eye", visible ? "隐藏密码" : "显示密码",
                ui.tint, () -> togglePassword(reveal, !visible)), new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
    }

    private boolean compactWidth() {
        return getResources().getConfiguration().screenWidthDp < 370
                || getResources().getConfiguration().fontScale > 1.2f;
    }

    private EditText input(LinearLayout parent, String label, String hint, int type, String value) {
        TextView fieldLabel = ui.text(label, 13, ui.quiet, true);
        ui.add(parent, fieldLabel);
        ui.gap(parent, 6);
        EditText field = ui.field(hint, type);
        field.setId(View.generateViewId());
        fieldLabel.setLabelFor(field.getId());
        field.setText(value);
        ui.add(parent, field);
        return field;
    }

    private void loginError(String message) {
        loginNotice.removeAllViews();
        if (message.isEmpty()) return;
        callout(loginNotice, message, true);
        ui.gap(loginNotice, 9);
    }

    private void signIn() {
        if (busy || nas != null) return;
        String user = value(loginAccount).trim(), password = value(loginPassword), otp = value(loginOtp).trim();
        boolean compatibility = loginCompatibility.isChecked();
        URI address;
        try {
            address = DsmNas.address(value(loginAddress), compatibility);
            if (user.isEmpty() || password.isEmpty()) throw new IOException("请填写 DSM 账号和密码");
            if (!otp.isEmpty() && !otp.matches("[0-9]{6,8}")) throw new IOException("请输入有效的两步验证码");
        } catch (Exception ex) {
            loginError(errorMessage(ex));
            return;
        }
        connect(address, user, password, otp, compatibility, null);
    }

    private void connect(URI address, String user, String password, String otp, boolean compatibility,
                         X509Certificate approvedCertificate) {
        hideKeyboard();
        busy = true;
        loginButton.setEnabled(false);
        demoButton.setEnabled(false);
        loginCompatibility.setEnabled(false);
        ((TextView) loginButton).setText("正在连接…");
        loginError("");
        worker.execute(() -> {
            try {
                DsmNas client = DsmNas.signIn(address, user, password, otp, compatibility, approvedCertificate);
                if (destroyed) { client.logout(); return; }
                runOnUiThread(() -> {
                    if (destroyed) return;
                    busy = false;
                    loginPassword.setText("");
                    prefs.edit().putString("address", address.toString()).putString("account", user).apply();
                    connected(client, address, user, false);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (destroyed) return;
                    busy = false;
                    loginButton.setEnabled(true);
                    demoButton.setEnabled(true);
                    loginCompatibility.setEnabled(true);
                    ((TextView) loginButton).setText("连接 NAS");
                    if (ex instanceof DsmNas.CertificateApproval) {
                        DsmNas.CertificateApproval approval = (DsmNas.CertificateApproval) ex;
                        confirm("信任 DSM 证书？",
                                address + "\n\nSHA-256 指纹\n" + approval.fingerprint
                                        + "\n\n请与 DSM 中的证书指纹核对。确认后仅在本次连接中信任该证书。",
                                "信任并连接", () -> connect(address, user, password, otp, compatibility, approval.certificate));
                        return;
                    }
                    if (ex instanceof DsmNas.DsmError) {
                        int code = ((DsmNas.DsmError) ex).code;
                        if (code == 403 || code == 404) {
                            loginOtp.setVisibility(View.VISIBLE);
                            otpLink.setVisibility(View.GONE);
                        }
                    }
                    loginError(errorMessage(ex));
                });
            }
        });
    }

    private void connected(Nas client, URI address, String user, boolean isDemo) {
        nas = client;
        server = address;
        account = user;
        demo = isDemo;
        tab = HOME;
        folder = "";
        search = "";
        starsOnly = false;
        sort = "name";
        descending = false;
        dockerFilter = "全部";
        dockerSearch = "";
        dockerSection = CONTAINERS;
        copyPlan = null;
        home = null;
        files = new ArrayList<>();
        containers = new ArrayList<>();
        images = new ArrayList<>();
        projects = new ArrayList<>();
        stars.clear();
        if (!demo) {
            try { stars.addAll(prefs.getStringSet(starsKey(), new HashSet<>())); }
            catch (ClassCastException ignored) { }
        }
        refresh();
    }

    private String starsKey() { return "stars/" + server + "/" + account; }

    private void navigate(int destination) {
        if (busy || destination == tab) return;
        tab = destination;
        refresh();
    }

    private void logout(String reason) {
        Nas client = nas;
        nas = null;
        ++ticket;
        busy = false;
        loading = false;
        uploadPlan = null;
        downloadPlan = null;
        if (client != null) worker.execute(client::logout);
        render(0);
        loginError(reason);
    }

    private void refresh() {
        if (nas == null || busy) return;
        if (tab == HOME) fetchHome();
        else if (tab == FILES) fetchFiles(false);
        else if (tab == DOCKER) fetchDocker();
        else { ++ticket; loading = false; error = ""; render(0); }
    }

    private <T> void load(Task<T> task, Result<T> complete, int scrollY) {
        int id = ++ticket;
        error = "";
        loading = true;
        render(scrollY);
        worker.execute(() -> {
            try {
                T result = task.run();
                runOnUiThread(() -> {
                    if (destroyed || id != ticket) return;
                    loading = false;
                    complete.accept(result);
                    render(scrollY);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (destroyed || id != ticket) return;
                    loading = false;
                    if (expired(ex)) logout(errorMessage(ex));
                    else { error = errorMessage(ex); render(scrollY); }
                });
            }
        });
    }

    private void fetchHome() {
        Nas client = nas;
        load(() -> {
            HomeData result = new HomeData();
            try { result.shares = client.files("", 0, "name", false); }
            catch (Exception ex) { if (expired(ex)) throw ex; result.fileError = errorMessage(ex); }
            try { result.device = client.device(); }
            catch (Exception ex) { if (expired(ex)) throw ex; }
            try { result.storage = client.storage(); }
            catch (Exception ex) { if (expired(ex)) throw ex; }
            if (client.dockerAvailable()) {
                try { result.containers = client.containers(); }
                catch (Exception ex) { if (expired(ex)) throw ex; result.containerError = errorMessage(ex); }
            }
            result.usage = readUsage(client);
            try { result.network = client.networkInterfaces(); }
            catch (Exception ex) { if (expired(ex)) throw ex; result.networkError = errorMessage(ex); }
            return result;
        }, result -> {
            home = result;
            scheduleUsageRefresh();
        }, 0);
    }

    private static UsageReading readUsage(Nas client) throws Exception {
        try {
            Nas.Usage usage = client.usage();
            return new UsageReading(usage, usage == null ? "此 DSM 未提供处理器与网络速率数据" : "",
                    usage != null);
        } catch (Exception ex) {
            if (expired(ex)) throw ex;
            int code = ex instanceof DsmNas.DsmError ? ((DsmNas.DsmError) ex).code : -1;
            boolean unavailable = (code >= 102 && code <= 105) || code == 407;
            return new UsageReading(null, errorMessage(ex), !unavailable);
        }
    }

    private boolean canRefreshUsage() {
        return started && nas != null && !demo && tab == HOME && !loading && !busy
                && !usageRefreshing && home != null && home.usage.canRefresh;
    }

    private void scheduleUsageRefresh() {
        homeHandler.removeCallbacks(usageRefresh);
        if (canRefreshUsage()) homeHandler.postDelayed(usageRefresh, USAGE_REFRESH_MS);
    }

    private void refreshUsage() {
        if (!canRefreshUsage()) return;
        Nas client = nas;
        int id = ticket;
        usageRefreshing = true;
        worker.execute(() -> {
            try {
                UsageReading reading = readUsage(client);
                runOnUiThread(() -> {
                    if (destroyed) return;
                    usageRefreshing = false;
                    if (id == ticket && tab == HOME) {
                        home.usage = reading;
                        updateUsageViews();
                    }
                    scheduleUsageRefresh();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (destroyed) return;
                    usageRefreshing = false;
                    if (id == ticket) logout(errorMessage(ex));
                    else scheduleUsageRefresh();
                });
            }
        });
    }

    private void openFolder(String path) {
        tab = FILES;
        folder = path;
        search = "";
        starsOnly = false;
        fetchFiles(false);
    }

    private void fetchFiles(boolean append) {
        Nas client = nas;
        String path = folder, order = folder.isEmpty() ? "name" : sort, query = search;
        boolean reverse = !folder.isEmpty() && descending;
        int offset = append ? files.size() : 0;
        int position = append && scroll != null ? scroll.getScrollY() : 0;
        if (!append) {
            files = new ArrayList<>();
            more = false;
        }
        if (starsOnly) { ++ticket; error = ""; loading = false; render(0); return; }
        load(() -> query.isEmpty() ? client.files(path, offset, order, reverse) : client.search(path, query), page -> {
            files.addAll(page.entries);
            more = page.more;
        }, position);
    }

    private void fetchDocker() {
        Nas client = nas;
        if (!client.dockerAvailable() && dockerSection == CONTAINERS) {
            ++ticket;
            loading = false;
            error = "";
            render(0);
        } else if (dockerSection == IMAGES) load(client::images, result -> images = result, 0);
        else if (dockerSection == PROJECTS) load(client::projects, result -> projects = result, 0);
        else load(client::containers, result -> containers = result, 0);
    }

    private void callout(LinearLayout parent, String message, boolean problem) {
        LinearLayout row = ui.row();
        row.setBackground(ui.round(problem ? ui.dangerBg : ui.tint, 13));
        ui.padding(row, 10, 9, 12, 9);
        row.addView(ui.icon(problem ? "warning" : "activity", problem ? ui.danger : ui.primary, .77f),
                new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));
        ui.space(row, 7);
        ui.weighted(row, ui.text(message, 13, problem ? ui.danger : ui.primary, false));
        ui.add(parent, row);
    }

    private void availability(String empty, String icon) {
        if (loading) loadingRow(body);
        else if (!error.isEmpty()) {
            callout(body, error, true);
            ui.gap(body, 10);
            ui.add(body, ui.button("重试", false, this::refresh));
        } else emptyCard(icon, empty);
    }

    private void loadingRow(LinearLayout parent) {
        LinearLayout row = ui.row();
        ui.padding(row, 8, 15, 8, 15);
        row.addView(ui.spinner(), new LinearLayout.LayoutParams(ui.dp(21), ui.dp(21)));
        ui.space(row, 10);
        ui.weighted(row, ui.text("正在读取…", 14, ui.quiet, false));
        ui.add(parent, row);
    }

    private void emptyCard(String icon, String message) {
        LinearLayout card = ui.card();
        ui.padding(card, 18, 22, 18, 22);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(ui.tile(icon, ui.primary, ui.tint), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        ui.gap(card, 11);
        TextView text = ui.text(message, 14, ui.quiet, false);
        text.setGravity(Gravity.CENTER);
        ui.add(card, text);
        ui.add(body, card);
    }

    private void section(String title, String link, Runnable action) {
        LinearLayout row = ui.row();
        TextView heading = ui.text(title, 18, ui.ink, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        ui.weighted(row, heading);
        if (action != null) {
            TextView more = ui.text(link, 13, ui.primary, true);
            more.setGravity(Gravity.CENTER);
            more.setMinHeight(ui.dp(44));
            ui.padding(more, 8, 0, 4, 0);
            ui.tappable(more, Color.TRANSPARENT, 0, 8, action);
            row.addView(more, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        }
        ui.add(body, row);
        ui.gap(body, 8);
    }

    private void renderHome() {
        title("设备概览", "");
        Nas.Device device = home == null ? null : home.device;
        LinearLayout hero = ui.row();
        hero.setMinimumHeight(ui.dp(149));
        hero.setBackground(ui.gradient(0xFF2536A6, 0xFF586AF1, 23));
        ui.padding(hero, 16, 14, 2, 14);
        LinearLayout info = ui.vertical();
        TextView online = ui.badge(demo ? "演示模式" : "● 已连接", 0xFFD6FFF3, 0x3738EAC2);
        info.addView(online, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        ui.gap(info, 10);
        ui.add(info, ui.one(device == null ? (server == null ? "Home NAS" : server.getHost()) : device.name,
                25, Ui.WHITE, true));
        ui.gap(info, 5);
        String model = device == null ? "" : device.model;
        String version = device == null ? "" : device.version;
        if (!version.isEmpty() && !version.startsWith("DSM ")) version = "DSM " + version;
        String description = join(model, version);
        if (device != null && !device.uptime.isEmpty()) description = join(description, "运行 " + device.uptime);
        if (device != null && device.temperatureC >= 0) description = join(description, device.temperatureC + "°C");
        if (!description.isEmpty()) ui.add(info, ui.text(description, 12, 0xFFE2E9FF, false));
        ui.weighted(hero, info);
        hero.addView(new Graphics.NasArt(this), new LinearLayout.LayoutParams(ui.dp(compactWidth() ? 110 : 145), ui.dp(117)));
        ui.add(body, hero);
        ui.gap(body, 13);
        renderMonitoring();
        ui.gap(body, 12);

        LinearLayout stats = ui.row();
        List<Nas.StorageVolume> volumes = resolvedVolumes();
        Nas.StorageVolume primaryVolume = null;
        for (Nas.StorageVolume volume : volumes) {
            if (volume.totalBytes > 0 && volume.freeBytes >= 0 && volume.freeBytes <= volume.totalBytes) {
                primaryVolume = volume;
                break;
            }
        }
        long used = primaryVolume == null ? 0 : primaryVolume.totalBytes - primaryVolume.freeBytes;
        int percentage = primaryVolume == null ? -1 : (int) Math.round(100.0 * used / primaryVolume.totalBytes);
        String storageSummary = primaryVolume == null ? "容量待获取"
                : (volumes.size() > 1 ? volumes.size() + " 个存储卷 · " : "") + primaryVolume.name + " " + size(used) + " / " + size(primaryVolume.totalBytes);
        LinearLayout storage = stat("存储卷", percentage < 0 ? "—" : percentage + "%",
                storageSummary, "nas", ui.primary, ui.tint, () -> openFolder(""));
        if (percentage >= 0) meter(storage, percentage, ui.tint, ui.solid);

        List<Nas.Container> items = home == null ? null : home.containers;
        int running = 0;
        if (items != null) for (Nas.Container item : items) if (item.running) running++;
        LinearLayout services = stat("容器运行", items == null ? "—" : running + " / " + items.size(),
                items == null ? (nas.dockerAvailable() ? "容器状态待获取" : "套件接口不可用") : "运行中 / 容器总数",
                "box", ui.green, ui.greenBg, () -> { dockerSection = CONTAINERS; navigate(DOCKER); });
        if (items != null && !items.isEmpty()) meter(services, (100 * running) / items.size(), ui.greenBg, ui.green);
        stats.setGravity(Gravity.TOP);
        ui.weighted(stats, storage);
        ui.space(stats, 10);
        ui.weighted(stats, services);
        ui.add(body, stats);
        ui.gap(body, 12);

        renderStorageAndDisks(volumes);

        section("共享文件夹", "打开文件", () -> openFolder(""));
        if (home == null) availability("暂无共享文件夹", "folder");
        else if (!home.fileError.isEmpty()) callout(body, home.fileError, true);
        else if (home.shares.entries.isEmpty()) emptyCard("folder", "当前账号没有可访问的共享文件夹");
        else {
            LinearLayout card = ui.card();
            for (int index = 0; index < Math.min(home.shares.entries.size(), 4); index++) {
                if (index != 0) ui.line(card);
                Nas.Entry entry = home.shares.entries.get(index);
                fileRow(card, entry, "共享文件夹", false, index, () -> openFolder(entry.path));
            }
            ui.add(body, card);
        }
        if (nas.powerControlAvailable()) {
            ui.gap(body, 12);
            section("系统运维", "", null);
            LinearLayout ops = ui.card();
            settingRow(ops, "settings", "电源控制", "远程重启或关闭 NAS（需二次确认）", this::powerControlDialog);
            ui.add(body, ops);
        }
        if (home != null && !home.containerError.isEmpty()) {
            ui.gap(body, 10);
            callout(body, "容器状态暂不可用。 " + home.containerError, true);
        }
        if (home != null && loading) loadingRow(body);
    }

    private List<Nas.StorageVolume> resolvedVolumes() {
        if (home != null && home.storage != null && !home.storage.volumes.isEmpty()) {
            return home.storage.volumes;
        }
        List<Nas.StorageVolume> volumes = new ArrayList<>();
        if (home == null || home.shares == null) return volumes;
        Map<String, Nas.StorageVolume> unique = new LinkedHashMap<>();
        for (Nas.Entry entry : home.shares.entries) {
            if (entry.total <= 0 || entry.free < 0 || entry.free > entry.total) continue;
            String key = entry.total + ":" + entry.free;
            if (!unique.containsKey(key)) {
                unique.put(key, new Nas.StorageVolume(entry.name + " 所在卷", "正常", "", entry.total, entry.free, true));
            }
        }
        volumes.addAll(unique.values());
        return volumes;
    }

    private void renderStorageAndDisks(List<Nas.StorageVolume> volumes) {
        List<Nas.DiskInfo> disks = home != null && home.storage != null ? home.storage.disks : java.util.Collections.emptyList();
        if (volumes.isEmpty() && disks.isEmpty()) return;
        section("存储与硬盘", "", null);
        LinearLayout card = ui.card();
        ui.padding(card, 14, 13, 14, 13);
        for (int index = 0; index < volumes.size(); index++) {
            if (index > 0) {
                ui.gap(card, 10);
                ui.line(card);
                ui.gap(card, 10);
            }
            Nas.StorageVolume volume = volumes.get(index);
            LinearLayout header = ui.row();
            String label = join(volume.name, volume.fileSystem);
            ui.weighted(header, ui.text(label, 14, ui.ink, true));
            header.addView(ui.badge(volume.status, volume.healthy ? ui.green : ui.danger,
                    volume.healthy ? ui.greenBg : ui.dangerBg), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            ui.add(card, header);
            if (volume.totalBytes > 0 && volume.freeBytes >= 0 && volume.freeBytes <= volume.totalBytes) {
                long used = volume.totalBytes - volume.freeBytes;
                int percent = (int) Math.round(100.0 * used / volume.totalBytes);
                ui.gap(card, 5);
                ui.add(card, ui.text("已用 " + size(used) + " / " + size(volume.totalBytes)
                        + "（可用 " + size(volume.freeBytes) + " · " + percent + "%）", 12, ui.quiet, false));
                meter(card, percent, ui.tint, volume.healthy ? ui.solid : ui.danger);
            }
        }
        if (!disks.isEmpty()) {
            if (!volumes.isEmpty()) {
                ui.gap(card, 12);
                ui.line(card);
                ui.gap(card, 12);
            }
            ui.add(card, ui.text("硬盘状态", 14, ui.ink, true));
            for (Nas.DiskInfo disk : disks) {
                ui.gap(card, 6);
                LinearLayout row = ui.row();
                String left = join(disk.name, disk.model);
                ui.weighted(row, ui.text(left, 13, ui.ink, false));
                String badgeText = disk.temperatureC >= 0 ? disk.temperatureC + "°C · " + disk.status : disk.status;
                row.addView(ui.badge(badgeText, disk.healthy ? ui.green : ui.danger,
                        disk.healthy ? ui.greenBg : ui.dangerBg), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
                ui.add(card, row);
            }
        }
        ui.add(body, card);
        ui.gap(body, 12);
    }

    private void renderMonitoring() {
        LinearLayout card = ui.card();
        ui.padding(card, 14, 13, 14, 13);
        LinearLayout cpu = ui.row();
        ui.weighted(cpu, ui.text("处理器占用", 14, ui.ink, true));
        cpuUsageText = ui.text("—", 22, ui.primary, true);
        cpu.addView(cpuUsageText, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        ui.add(card, cpu);
        ui.gap(card, 7);
        cpuUsageBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        cpuUsageBar.setMax(100);
        cpuUsageBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.solid));
        cpuUsageBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(ui.tint));
        cpuUsageBar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(cpuUsageBar, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(6)));

        ui.gap(card, 12);
        LinearLayout mem = ui.row();
        ui.weighted(mem, ui.text("内存占用", 14, ui.ink, true));
        memoryUsageText = ui.text("—", 18, ui.primary, true);
        mem.addView(memoryUsageText, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        ui.add(card, mem);
        memoryDetailText = ui.text("", 12, ui.quiet, false);
        ui.add(card, memoryDetailText);
        ui.gap(card, 6);
        memoryUsageBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        memoryUsageBar.setMax(100);
        memoryUsageBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.green));
        memoryUsageBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(ui.greenBg));
        memoryUsageBar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(memoryUsageBar, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(6)));

        ui.gap(card, 12);
        ui.line(card);
        ui.gap(card, 12);
        ui.add(card, ui.text("网络信息", 14, ui.ink, true));
        ui.gap(card, 8);
        LinearLayout rates = ui.row();
        rates.setGravity(Gravity.TOP);
        LinearLayout receive = ui.vertical();
        LinearLayout send = ui.vertical();
        ui.add(receive, ui.text("接收速率", 12, ui.quiet, false));
        ui.add(send, ui.text("发送速率", 12, ui.quiet, false));
        receiveRateText = ui.text("—", 16, ui.ink, true);
        sendRateText = ui.text("—", 16, ui.ink, true);
        ui.add(receive, receiveRateText);
        ui.add(send, sendRateText);
        ui.weighted(rates, receive);
        ui.space(rates, 8);
        ui.weighted(rates, send);
        ui.add(card, rates);

        usageStatusText = ui.text("", 12, ui.quiet, false);
        ui.padding(usageStatusText, 0, 7, 0, 0);
        ui.add(card, usageStatusText);
        ui.gap(card, 10);
        if (home == null || home.network == null || home.network.isEmpty()) {
            String note = home == null ? "正在读取网口地址"
                    : home.networkError.isEmpty() ? "未发现有 IP 地址的网口" : "网口地址暂不可用 · " + home.networkError;
            ui.add(card, ui.text(note, 12, ui.quiet, false));
        } else {
            ui.add(card, ui.text("网口 IP", 12, ui.quiet, false));
            for (Nas.NetworkInterface link : home.network) {
                ui.gap(card, 4);
                ui.add(card, ui.text(join(link.name, String.join(" · ", link.addresses)), 13, ui.ink, false));
                if (!link.details.isEmpty()) {
                    ui.add(card, ui.text(link.details, 11, ui.quiet, false));
                }
            }
        }
        ui.add(body, card);
        updateUsageViews();
    }

    private void updateUsageViews() {
        UsageReading reading = home == null ? null : home.usage;
        Nas.Usage usage = reading == null ? null : reading.value;
        int cpu = usage == null ? -1 : usage.cpuPercent;
        int mem = usage == null ? -1 : usage.memoryPercent;
        long memUsed = usage == null ? -1 : usage.memoryUsedBytes;
        long memTotal = usage != null && usage.memoryTotalBytes > 0 ? usage.memoryTotalBytes
                : (home != null && home.device != null ? home.device.memoryTotalBytes : -1);
        long receive = usage == null ? -1 : usage.receiveBytesPerSecond;
        long send = usage == null ? -1 : usage.sendBytesPerSecond;
        cpuUsageText.setText(cpu < 0 ? "—" : cpu + "%");
        cpuUsageBar.setProgress(Math.max(0, cpu));
        cpuUsageBar.setVisibility(cpu < 0 ? View.INVISIBLE : View.VISIBLE);
        memoryUsageText.setText(mem < 0 ? "—" : mem + "%");
        memoryUsageBar.setProgress(Math.max(0, mem));
        memoryUsageBar.setVisibility(mem < 0 ? View.INVISIBLE : View.VISIBLE);
        String memDetail = memUsed >= 0 && memTotal > 0 ? size(memUsed) + " / " + size(memTotal)
                : memTotal > 0 ? "总内存 " + size(memTotal) : "";
        memoryDetailText.setText(memDetail);
        memoryDetailText.setVisibility(memDetail.isEmpty() ? View.GONE : View.VISIBLE);
        receiveRateText.setText(receive < 0 ? "—" : size(receive) + "/s");
        sendRateText.setText(send < 0 ? "—" : size(send) + "/s");
        String status = reading == null ? "正在读取处理器占用与网络速率" : reading.error;
        if (status.isEmpty() && cpu < 0 && mem < 0 && receive < 0 && send < 0) status = "DSM 暂未返回监控数据";
        usageStatusText.setText(status);
        usageStatusText.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void powerControlDialog() {
        String[] options = {"重启 NAS", "关闭 NAS"};
        dialog().setTitle("电源控制").setItems(options, (ignored, index) -> {
            boolean reboot = index == 0;
            String label = reboot ? "重启" : "关机";
            confirm("确认" + label + " NAS？",
                    "将立即向 DSM 发送" + label + "指令，当前所有文件传输与容器服务都会中断。",
                    label, () -> mutate("正在发送" + label + "指令…", () -> nas.powerControl(reboot),
                            null, "DSM 已接受" + label + "指令"));
        }).setNegativeButton("取消", null).show();
    }

    private LinearLayout stat(String label, String value, String description, String icon, int color,
                              int background, Runnable action) {
        LinearLayout card = ui.card();
        ui.tappable(card, ui.surface, ui.edge, 20, action);
        ui.padding(card, 12, 12, 12, 12);
        LinearLayout row = ui.row();
        row.addView(ui.tile(icon, color, background), new LinearLayout.LayoutParams(ui.dp(31), ui.dp(31)));
        ui.space(row, 6);
        ui.weighted(row, ui.text(label, 12, ui.quiet, true));
        ui.add(card, row);
        ui.gap(card, 9);
        ui.add(card, ui.one(value, 23, ui.ink, true));
        ui.gap(card, 4);
        ui.add(card, ui.text(description, 11, ui.quiet, false));
        return card;
    }

    private void meter(LinearLayout card, int percent, int background, int foreground) {
        ui.gap(card, 10);
        View track = new View(this) {
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override protected void onDraw(android.graphics.Canvas canvas) {
                float radius = getHeight() / 2f;
                paint.setColor(background);
                canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
                paint.setColor(foreground);
                canvas.drawRoundRect(0, 0, getWidth() * percent / 100f, getHeight(), radius, radius, paint);
            }
        };
        track.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(track, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(5)));
    }

    private void renderFiles() {
        boolean inFolder = !folder.isEmpty();
        title("文件", starsOnly ? "收藏的文件与文件夹" : search.isEmpty() ? inFolder ? folder : "浏览 NAS 上的共享文件夹"
                : "搜索 “" + search + "” · " + (inFolder ? folder : "全部共享文件夹"));
        LinearLayout actions = ui.row();
        if (inFolder || starsOnly || !search.isEmpty()) {
            ui.iconButton(actions, "back", "返回上一级", ui.surface, this::onBackPressed);
            ui.space(actions, 6);
        }
        ui.weighted(actions, ui.button(search.isEmpty() ? "搜索文件" : "修改搜索", false, this::searchDialog));
        ui.space(actions, 6);
        ui.iconButton(actions, "star", starsOnly ? "关闭收藏视图" : "打开收藏", starsOnly ? ui.tint : ui.surface, () -> {
            starsOnly = !starsOnly;
            search = "";
            fetchFiles(false);
        });
        if (inFolder && !starsOnly && search.isEmpty()) {
            ui.space(actions, 6);
            ui.iconButton(actions, "sort", "文件排序", ui.surface, this::sortDialog);
            ui.space(actions, 6);
            ui.iconButton(actions, "plus", "上传或新建文件夹", ui.tint, this::newFileDialog);
        }
        ui.add(body, actions);
        ui.gap(body, 13);
        if (copyPlan != null) renderCopyPlan();
        if (starsOnly) {
            List<Nas.Entry> saved = new ArrayList<>();
            ArrayList<String> paths = new ArrayList<>(stars);
            paths.sort(String.CASE_INSENSITIVE_ORDER);
            for (String stored : paths) {
                if (stored.length() < 3) continue;
                String path = stored.substring(2);
                saved.add(new Nas.Entry(path, path.substring(path.lastIndexOf('/') + 1),
                        stored.charAt(0) == 'D', -1, 0, 0, 0));
            }
            if (saved.isEmpty()) emptyCard("star", "在文件菜单中添加收藏，方便下次打开");
            else fileList(saved, true, false);
            return;
        }
        if (files.isEmpty()) {
            availability(search.isEmpty() ? (inFolder ? "此文件夹没有文件" : "暂无可访问的共享文件夹")
                    : "没有找到匹配的文件", search.isEmpty() ? "folder" : "search");
        } else {
            fileList(files, !search.isEmpty(), !inFolder && search.isEmpty());
            if (loading) loadingRow(body);
            else if (!error.isEmpty()) {
                ui.gap(body, 8);
                callout(body, error, true);
            }
            if (more && !loading) {
                ui.gap(body, 10);
                if (search.isEmpty()) ui.add(body, ui.button("加载更多", false, () -> fetchFiles(true)));
                else callout(body, "已显示前 200 条结果。可缩小搜索范围查找其他文件。", false);
            }
        }
    }

    private void renderCopyPlan() {
        CopyPlan plan = copyPlan;
        LinearLayout card = ui.card();
        ui.padding(card, 12, 12, 12, 12);
        ui.add(card, ui.text((plan.move ? "移动 " : "复制 ") + plan.source.name, 15, ui.ink, true));
        ui.gap(card, 5);
        ui.add(card, ui.text("浏览至目标文件夹后，在此确认。遇到同名文件时保留原文件。", 13, ui.quiet, false));
        ui.gap(card, 8);
        LinearLayout row = ui.row();
        ui.weighted(row, ui.button("取消", false, () -> { copyPlan = null; render(0); }));
        String destination = folder;
        if (!destination.isEmpty() && !starsOnly && search.isEmpty()
                && !destination.equals(DemoNas.parent(plan.source.path)) && !destination.equals(plan.source.path)
                && !destination.startsWith(plan.source.path + "/")) {
            ui.space(row, 8);
            ui.weighted(row, ui.button("放到此处", true, () -> mutate(plan.move ? "正在移动…" : "正在复制…",
                    () -> nas.copyMove(plan.source, destination, plan.move), () -> {
                        if (plan.move) moveStar(plan.source.path, destination + "/" + plan.source.name);
                        copyPlan = null;
                    }, plan.move ? "移动完成" : "复制完成")));
        }
        ui.add(card, row);
        ui.add(body, card);
        ui.gap(body, 12);
    }

    private void fileList(List<Nas.Entry> entries, boolean showPath, boolean shares) {
        LinearLayout card = ui.card();
        for (int index = 0; index < entries.size(); index++) {
            if (index > 0) ui.line(card);
            Nas.Entry entry = entries.get(index);
            String details;
            if (showPath) details = entry.path;
            else if (shares) details = "共享文件夹";
            else details = join(entry.folder ? "文件夹" : size(entry.size), date(entry.modified));
            fileRow(card, entry, details, true, index, () -> {
                if (entry.folder) openFolder(entry.path);
                else preview(entry);
            });
        }
        ui.add(body, card);
    }

    private void fileRow(LinearLayout card, Nas.Entry entry, String details, boolean menu, int index, Runnable action) {
        LinearLayout row = ui.row();
        LinearLayout content = ui.row();
        content.setMinimumHeight(ui.dp(63));
        ui.padding(content, 11, 7, menu ? 1 : 11, 7);
        ui.tappable(content, Color.TRANSPARENT, 0, 12, action);
        if (menu) content.setOnLongClickListener(ignored -> { fileMenu(entry); return true; });
        String symbol = entry.folder ? "folder" : PreviewProvider.mime(entry.name).startsWith("image/") ? "image" : "file";
        int color = index % 3 == 1 ? ui.green : index % 3 == 2 ? ui.warm : ui.primary;
        int background = index % 3 == 1 ? ui.greenBg : index % 3 == 2 ? ui.warmBg : ui.tint;
        content.addView(ui.tile(symbol, color, background), new LinearLayout.LayoutParams(ui.dp(43), ui.dp(43)));
        ui.space(content, 10);
        LinearLayout info = ui.vertical();
        ui.add(info, ui.one(entry.name, 15, ui.ink, true));
        if (!details.isEmpty()) {
            ui.gap(info, 4);
            ui.add(info, ui.one(details, 12, ui.quiet, false));
        }
        ui.weighted(content, info);
        if (!menu) content.addView(ui.icon("chevron", ui.faint, .65f),
                new LinearLayout.LayoutParams(ui.dp(23), ui.dp(23)));
        ui.weighted(row, content);
        if (menu) ui.iconButton(row, "dots", entry.name + " 的更多操作", Color.TRANSPARENT, () -> fileMenu(entry));
        ui.add(card, row);
    }

    private void searchDialog() {
        LinearLayout form = form();
        EditText input = input(form, "文件名", "可用 * 和 ? 匹配", PLAIN, search);
        String scope = folder.isEmpty() ? "搜索所有可访问的共享文件夹" : "搜索 " + folder + " 及其子目录";
        ui.gap(form, 9);
        ui.add(form, ui.text(scope, 13, ui.quiet, false));
        formDialog("搜索文件", form, "搜索", dialog -> {
            String query = value(input).trim();
            if (query.isEmpty()) { input.setError("请输入文件名或匹配式"); return; }
            dialog.dismiss();
            starsOnly = false;
            search = query;
            fetchFiles(false);
        });
    }

    private void sortDialog() {
        String[] choices = {"名称 A–Z", "名称 Z–A", "最近修改优先", "文件大小从大到小"};
        int current = "size".equals(sort) ? 3 : "mtime".equals(sort) ? 2 : descending ? 1 : 0;
        dialog().setTitle("文件排序").setSingleChoiceItems(choices, current, (prompt, index) -> {
            prompt.dismiss();
            sort = index == 2 ? "mtime" : index == 3 ? "size" : "name";
            descending = index > 0;
            fetchFiles(false);
        }).setNegativeButton("取消", null).show();
    }

    private void newFileDialog() {
        if (folder.isEmpty() || busy) return;
        dialog().setTitle("添加到当前文件夹").setItems(new String[]{"上传文件", "新建文件夹"}, (window, index) -> {
            if (index == 0) chooseUpload();
            else nameDialog("新建文件夹", "", name -> {
                String target = folder;
                mutate("正在创建…", () -> nas.mkdir(target, name), null, "文件夹已创建");
            });
        }).setNegativeButton("取消", null).show();
    }

    private void fileMenu(Nas.Entry entry) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        addAction(labels, actions, entry.folder ? "打开文件夹" : "预览文件", () -> {
            if (entry.folder) openFolder(entry.path); else preview(entry);
        });
        if (!entry.folder) addAction(labels, actions, "下载到手机", () -> chooseDownload(entry));
        boolean starred = stars.contains(starId(entry));
        addAction(labels, actions, starred ? "取消收藏" : "添加收藏", () -> {
            if (starred) stars.remove(starId(entry));
            else stars.add(starId(entry));
            saveStars();
            if (starsOnly) render(scroll.getScrollY());
            toast(starred ? "已取消收藏" : "已添加收藏");
        });
        if (!demo) addAction(labels, actions, "创建分享链接", () -> shareDialog(entry));
        if (!DemoNas.parent(entry.path).isEmpty()) {
            addAction(labels, actions, "重命名", () -> nameDialog("重命名", entry.name, name -> {
                if (entry.name.equals(name)) return;
                mutate("正在重命名…", () -> nas.rename(entry, name),
                        () -> moveStar(entry.path, DemoNas.parent(entry.path) + "/" + name), "重命名完成");
            }));
            addAction(labels, actions, "复制到…", () -> planCopy(entry, false));
            addAction(labels, actions, "移动到…", () -> planCopy(entry, true));
            addAction(labels, actions, "删除", () -> confirm("删除项目",
                    (entry.folder ? "将请求 NAS 删除文件夹及其内容：" : "将请求 NAS 删除文件：") + entry.name,
                    "删除", () -> mutate("正在删除…", () -> nas.delete(entry), () -> moveStar(entry.path, null), "删除完成")));
        }
        dialog().setTitle(entry.name).setItems(labels.toArray(new String[0]),
                (window, index) -> actions.get(index).run()).setNegativeButton("取消", null).show();
    }

    private void planCopy(Nas.Entry entry, boolean move) {
        copyPlan = new CopyPlan(entry, move);
        if (starsOnly || !search.isEmpty()) openFolder("");
        else render(0);
    }

    private static void addAction(List<String> labels, List<Runnable> actions, String label, Runnable action) {
        labels.add(label);
        actions.add(action);
    }

    private String starId(Nas.Entry entry) { return (entry.folder ? "D:" : "F:") + entry.path; }

    private void saveStars() {
        if (!demo) prefs.edit().putStringSet(starsKey(), new HashSet<>(stars)).apply();
    }

    private void moveStar(String from, String to) {
        Set<String> moved = new HashSet<>();
        stars.removeIf(value -> {
            String path = value.substring(2);
            if (!path.equals(from) && !path.startsWith(from + "/")) return false;
            if (to != null) moved.add(value.substring(0, 2) + to + path.substring(from.length()));
            return true;
        });
        stars.addAll(moved);
        saveStars();
    }

    private void shareDialog(Nas.Entry entry) {
        LinearLayout form = form();
        ui.add(form, ui.text("拥有链接的人可访问 “" + entry.name + "”。", 14, ui.quiet, false));
        ui.gap(form, 13);
        EditText password = input(form, "访问密码（可选）", "最多 16 个字符", SECRET, "");
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        ui.gap(form, 11);
        EditText expiry = input(form, "有效期截止日（可选）", "YYYY-MM-DD，留空表示长期有效", PLAIN, "");
        formDialog("创建分享链接", form, "创建", dialog -> {
            String key = value(password), day = value(expiry).trim();
            if (key.codePointCount(0, key.length()) > 16) {
                password.setError("密码最多 16 个字符");
                return;
            }
            if (!day.isEmpty()) {
                try {
                    if (!day.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || LocalDate.parse(day).isBefore(LocalDate.now())) {
                        expiry.setError("请输入今天或之后的日期");
                        return;
                    }
                } catch (DateTimeParseException ex) { expiry.setError("请输入有效日期"); return; }
            }
            dialog.dismiss();
            Nas client = nas;
            operation("正在生成链接…", () -> client.share(entry, key, day), this::showLink);
        });
    }

    private void showLink(String url) {
        LinearLayout form = form();
        TextView text = ui.text(url, 14, ui.primary, false);
        text.setTextIsSelectable(true);
        ui.add(form, text);
        dialog().setTitle("分享链接已创建").setView(form)
                .setNegativeButton("关闭", null)
                .setNeutralButton("复制链接", (ignored, index) -> {
                    android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(ClipData.newPlainText("NAS 分享链接", url));
                    toast("链接已复制");
                })
                .setPositiveButton("分享", (ignored, index) -> {
                    Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
                    startActivity(Intent.createChooser(intent, "分享链接"));
                }).show();
    }

    private void nameDialog(String title, String initial, Result<String> result) {
        LinearLayout form = form();
        EditText name = input(form, "名称", "输入名称", PLAIN, initial);
        if (!initial.isEmpty()) name.setSelection(0, initial.length());
        formDialog(title, form, "确认", dialog -> {
            String input = value(name);
            try { DsmNas.validName(input); }
            catch (IOException ex) { name.setError(ex.getMessage()); return; }
            dialog.dismiss();
            result.accept(input);
        });
    }

    private void chooseUpload() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        uploadPlan = new UploadPlan(nas, folder);
        try { startActivityForResult(intent, PICK_UPLOAD); }
        catch (ActivityNotFoundException ex) { uploadPlan = null; toast("找不到系统文件选择器"); }
    }

    private void chooseDownload(Nas.Entry entry) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(PreviewProvider.mime(entry.name)).putExtra(Intent.EXTRA_TITLE, entry.name);
        downloadPlan = new DownloadPlan(nas, entry);
        try { startActivityForResult(intent, PICK_DOWNLOAD); }
        catch (ActivityNotFoundException ex) { downloadPlan = null; toast("找不到系统文件选择器"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_UPLOAD) {
            UploadPlan plan = uploadPlan;
            uploadPlan = null;
            if (result != RESULT_OK || data == null) return;
            if (plan == null || plan.client != nas) { toast("请登录后重新选择上传文件"); return; }
            List<Uri> files = new ArrayList<>();
            ClipData selection = data.getClipData();
            if (selection != null) {
                for (int i = 0; i < selection.getItemCount(); i++) {
                    Uri uri = selection.getItemAt(i).getUri();
                    if (uri != null && !files.contains(uri)) files.add(uri);
                }
            } else if (data.getData() != null) files.add(data.getData());
            if (!files.isEmpty()) uploadFiles(plan, files);
        } else if (request == PICK_DOWNLOAD) {
            DownloadPlan plan = downloadPlan;
            downloadPlan = null;
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            if (plan == null || plan.client != nas) { toast("请登录后重新下载"); return; }
            Uri uri = data.getData();
            operation("正在下载…", () -> {
                plan.client.download(plan.file, () -> getContentResolver().openOutputStream(uri, "wt"), Long.MAX_VALUE,
                        progress("正在下载"));
                return plan.file.name;
            }, name -> toast("已下载 " + name));
        }
    }

    private void uploadFiles(UploadPlan plan, List<Uri> uris) {
        operation("正在上传…", () -> {
            List<String> errors = new ArrayList<>();
            int success = 0;
            for (int index = 0; index < uris.size(); index++) {
                Uri uri = uris.get(index);
                String name = "文件 " + (index + 1);
                try {
                    long bytes = -1;
                    try (Cursor info = getContentResolver().query(uri,
                            new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                        if (info != null && info.moveToFirst()) {
                            int nameIndex = info.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                            int sizeIndex = info.getColumnIndex(OpenableColumns.SIZE);
                            if (nameIndex >= 0 && !info.isNull(nameIndex)) name = info.getString(nameIndex);
                            if (sizeIndex >= 0 && !info.isNull(sizeIndex)) bytes = info.getLong(sizeIndex);
                        }
                    }
                    sendDocument(plan, uri, name, bytes, progress("正在上传 " + (index + 1) + " / " + uris.size()));
                    success++;
                } catch (Exception ex) {
                    if (expired(ex)) throw ex;
                    errors.add(name + " · " + errorMessage(ex));
                }
            }
            return new UploadResult(success, errors);
        }, result -> {
            refresh();
            if (result.errors.isEmpty()) toast("已上传 " + result.success + " 个文件");
            else showTextDialog("已上传 " + result.success + " 个文件", String.join("\n\n", result.errors), null);
        });
    }

    private static final class UploadResult {
        final int success;
        final List<String> errors;
        UploadResult(int success, List<String> errors) { this.success = success; this.errors = errors; }
    }

    private void sendDocument(UploadPlan plan, Uri uri, String name, long length, Nas.Progress progress) throws Exception {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("无法打开本地文件");
            if (length >= 0 || plan.client instanceof DemoNas) {
                plan.client.upload(plan.folder, name, input, length, progress);
                return;
            }
            File cached = File.createTempFile("harbor-upload-", ".tmp", getCacheDir());
            try {
                try (OutputStream out = new FileOutputStream(cached)) {
                    length = DsmNas.copy(input, out, Long.MAX_VALUE, progress("正在准备 " + name));
                }
                try (InputStream staged = new FileInputStream(cached)) {
                    plan.client.upload(plan.folder, name, staged, length, progress);
                }
            } finally { cached.delete(); }
        }
    }

    private void preview(Nas.Entry entry) {
        String type = PreviewProvider.mime(entry.name);
        boolean image = type.startsWith("image/") && !type.equals("image/svg+xml");
        boolean text = type.startsWith("text/") || type.equals("image/svg+xml") || type.equals("application/json")
                || type.equals("application/xml") || type.equals("application/yaml");
        boolean pdf = type.equals("application/pdf");
        long cap = text ? 1024L * 1024 : 32 * MIB;
        if ((!image && !text && !pdf) || entry.size > cap) {
            String details = entry.size > cap ? "此文件较大，可下载到手机后打开。" : "可使用手机上的兼容应用打开此文件。";
            AlertDialog.Builder dialog = dialog().setTitle(entry.name).setMessage(details)
                    .setNegativeButton("关闭", null)
                    .setPositiveButton("下载", (ignored, which) -> chooseDownload(entry));
            if (entry.size <= cap) dialog.setNeutralButton("用其他应用打开", (ignored, which) -> {
                Nas requested = nas;
                operation("正在准备文件…", () -> prepare(requested, entry, cap, false, false, false),
                        this::openWith);
            });
            dialog.show();
            return;
        }
        Nas requested = nas;
        operation("正在准备预览…", () -> prepare(requested, entry, cap, text, image, pdf), result -> {
            if (result.text != null) showTextDialog(entry.name, result.text.isEmpty() ? "空文件" : result.text,
                    () -> chooseDownload(entry));
            else if (result.pages > 0) showPdf(entry, result);
            else showImage(entry, result.bitmap);
        });
    }

    private static final class Preview {
        File local;
        Uri uri;
        String type;
        String text;
        Bitmap bitmap;
        int pages;
    }

    private Preview prepare(Nas client, Nas.Entry entry, long max, boolean text, boolean image, boolean pdf) throws Exception {
        DsmNas.validName(entry.name);
        String id = UUID.randomUUID().toString();
        File directory = new File(PreviewProvider.root(this), id);
        if (!directory.mkdirs()) throw new IOException("无法创建本地预览缓存");
        File cached = new File(directory, entry.name);
        boolean keep = false;
        try {
            client.download(entry, () -> new FileOutputStream(cached), max, progress("正在下载预览"));
            Preview result = new Preview();
            result.local = cached;
            result.type = PreviewProvider.mime(entry.name);
            result.uri = PreviewProvider.uri(id, entry.name);
            if (text) {
                try (InputStream input = new FileInputStream(cached)) { result.text = DsmNas.readText(input, max); }
                if (result.text.startsWith("\uFEFF")) result.text = result.text.substring(1);
            } else if (image) {
                BitmapFactory.Options size = new BitmapFactory.Options();
                size.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(cached.getAbsolutePath(), size);
                if (size.outWidth <= 0 || size.outHeight <= 0) throw new IOException("Android 无法解码此图片，请下载后打开");
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (Math.max(size.outWidth, size.outHeight) / options.inSampleSize > 2500) options.inSampleSize *= 2;
                result.bitmap = BitmapFactory.decodeFile(cached.getAbsolutePath(), options);
                if (result.bitmap == null) throw new IOException("Android 无法解码此图片，请下载后打开");
            } else if (pdf) {
                PdfFrame frame = pdfPage(cached, 0);
                result.bitmap = frame.bitmap;
                result.pages = frame.count;
            }
            keep = pdf || (!text && !image);
            return result;
        } finally {
            if (!keep) {
                cached.delete();
                directory.delete();
            }
        }
    }

    private static final class PdfFrame {
        final Bitmap bitmap;
        final int count;
        PdfFrame(Bitmap bitmap, int count) { this.bitmap = bitmap; this.count = count; }
    }

    private static PdfFrame pdfPage(File local, int index) throws Exception {
        try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(descriptor)) {
            if (renderer.getPageCount() == 0) throw new IOException("PDF 没有可显示的页面");
            try (PdfRenderer.Page page = renderer.openPage(index)) {
                float scale = Math.min(2f, 1600f / Math.max(page.getWidth(), page.getHeight()));
                int width = Math.max(1, Math.round(page.getWidth() * scale));
                int height = Math.max(1, Math.round(page.getHeight() * scale));
                Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return new PdfFrame(bitmap, renderer.getPageCount());
            }
        } catch (SecurityException ex) {
            throw new IOException("此 PDF 需要密码，请下载到手机后使用支持加密文档的应用打开");
        }
    }

    private ImageView previewImage(Bitmap bitmap) {
        ImageView view = new ImageView(this);
        view.setAdjustViewBounds(true);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int heightDp = Math.max(150, Math.min(getResources().getConfiguration().screenHeightDp - 245, 540));
        view.setMaxHeight(ui.dp(heightDp));
        view.setImageBitmap(bitmap);
        return view;
    }

    private void showImage(Nas.Entry entry, Bitmap bitmap) {
        ImageView image = previewImage(bitmap);
        image.setContentDescription(entry.name);
        LinearLayout form = form();
        ui.add(form, image);
        dialog().setTitle(entry.name).setView(form).setNegativeButton("关闭", null)
                .setPositiveButton("下载", (ignored, index) -> chooseDownload(entry)).show();
    }

    private void showPdf(Nas.Entry entry, Preview prepared) {
        LinearLayout form = form();
        ImageView image = previewImage(prepared.bitmap);
        image.setContentDescription(entry.name);
        ui.add(form, image);
        ui.gap(form, 11);
        LinearLayout row = ui.row();
        TextView label = ui.one("1 / " + prepared.pages, 13, ui.quiet, true);
        label.setGravity(Gravity.CENTER);
        final int[] selected = {0};
        AlertDialog window = dialog().setTitle(entry.name).setView(form)
                .setNegativeButton("关闭", null).setNeutralButton("其他应用", (ignored, index) -> openWith(prepared))
                .setPositiveButton("下载", (ignored, index) -> chooseDownload(entry)).create();
        Result<Integer> turn = target -> {
            if (busy || target < 0 || target >= prepared.pages) return;
            operation("正在读取 PDF…", () -> pdfPage(prepared.local, target), frame -> {
                if (!window.isShowing()) return;
                selected[0] = target;
                image.setImageBitmap(frame.bitmap);
                label.setText((target + 1) + " / " + frame.count);
            });
        };
        ui.weighted(row, ui.button("上一页", false, () -> turn.accept(selected[0] - 1)));
        ui.weighted(row, label);
        ui.weighted(row, ui.button("下一页", false, () -> turn.accept(selected[0] + 1)));
        ui.add(form, row);
        window.show();
    }

    private void openWith(Preview preview) {
        Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(preview.uri, preview.type)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(getContentResolver(), "NAS 文件", preview.uri));
        try { startActivity(intent); }
        catch (ActivityNotFoundException ex) { toast("手机未安装可打开此格式的应用，可先下载文件"); }
    }

    private void expirePreviews() {
        File[] directories = PreviewProvider.root(this).listFiles();
        if (directories == null) return;
        long threshold = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
        for (File directory : directories) {
            if (!directory.isDirectory() || directory.lastModified() >= threshold) continue;
            File[] content = directory.listFiles();
            if (content != null) for (File file : content) file.delete();
            directory.delete();
        }
    }

    private void renderDocker() {
        title("容器", "管理 Container Manager / Docker 中的服务");
        LinearLayout tabs = ui.row();
        ui.chip(tabs, "容器", dockerSection == CONTAINERS, () -> openDockerSection(CONTAINERS));
        if (nas.dockerImagesAvailable()) {
            ui.space(tabs, 7);
            ui.chip(tabs, "本地镜像", dockerSection == IMAGES, () -> openDockerSection(IMAGES));
        }
        if (nas.dockerProjectsAvailable()) {
            ui.space(tabs, 7);
            ui.chip(tabs, "Compose 项目", dockerSection == PROJECTS, () -> openDockerSection(PROJECTS));
        }
        ui.add(body, tabs);
        ui.gap(body, 13);
        if (!nas.dockerAvailable() && dockerSection == CONTAINERS) {
            emptyCard("box", "没有检测到容器接口。请在 DSM 检查 Container Manager 或 Docker 套件及账号权限。");
            return;
        }
        if (dockerSection == IMAGES) {
            renderImages();
            return;
        }
        if (dockerSection == PROJECTS) {
            renderProjects();
            return;
        }
        if (loading || !error.isEmpty() || containers.isEmpty()) {
            availability("没有找到容器，可在 DSM 创建容器后刷新。", "box");
            return;
        }

        int running = 0, stopped = 0;
        for (Nas.Container item : containers) {
            if (item.running) running++;
            if (item.status.equals("已停止")) stopped++;
        }
        LinearLayout statuses = ui.card();
        LinearLayout metrics = ui.row();
        ui.padding(metrics, 13, 11, 13, 11);
        metric(metrics, containers.size(), "所有容器", ui.primary);
        metric(metrics, running, "运行中", ui.green);
        metric(metrics, stopped, "已停止", ui.warm);
        ui.add(statuses, metrics);
        ui.add(body, statuses);
        ui.gap(body, 13);

        LinearLayout filter = ui.row();
        for (String option : new String[]{"全部", "运行中", "已停止"}) {
            if (!"全部".equals(option)) ui.space(filter, 6);
            ui.chip(filter, option, dockerFilter.equals(option), () -> { dockerFilter = option; render(0); });
        }
        ui.space(filter, 6);
        ui.chip(filter, dockerSearch.isEmpty() ? "搜索" : "搜索: " + dockerSearch, !dockerSearch.isEmpty(), this::dockerSearchDialog);
        ui.add(body, filter);
        ui.gap(body, 11);

        int visible = 0;
        String query = dockerSearch.toLowerCase(Locale.ROOT);
        LinearLayout list = ui.card();
        for (Nas.Container item : containers) {
            if (!dockerFilter.equals("全部")
                    && !(dockerFilter.equals("运行中") && item.running)
                    && !(dockerFilter.equals("已停止") && item.status.equals("已停止"))) continue;
            if (!query.isEmpty() && !item.name.toLowerCase(Locale.ROOT).contains(query)
                    && !item.image.toLowerCase(Locale.ROOT).contains(query)) continue;
            if (visible++ > 0) ui.line(list);
            LinearLayout row = ui.row();
            row.setMinimumHeight(ui.dp(70));
            ui.padding(row, 10, 8, 10, 8);
            row.addView(ui.tile("box", ui.primary, ui.tint), new LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)));
            ui.space(row, 9);
            LinearLayout info = ui.vertical();
            ui.add(info, ui.one(item.name, 15, ui.ink, true));
            ui.gap(info, 4);
            ui.add(info, ui.one(item.image, 12, ui.quiet, false));
            ui.weighted(row, info);
            ui.space(row, 5);
            boolean isStopped = item.status.equals("已停止");
            row.addView(ui.badge(item.status, item.running ? ui.green : isStopped ? ui.warm : ui.quiet,
                    item.running ? ui.greenBg : isStopped ? ui.warmBg : ui.bg),
                    new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            ui.space(row, 4);
            row.addView(ui.icon("chevron", ui.faint, .67f), new LinearLayout.LayoutParams(ui.dp(19), ui.dp(21)));
            ui.tappable(row, Color.TRANSPARENT, 0, 12, () -> containerDialog(item));
            ui.add(list, row);
        }
        if (visible == 0) emptyCard("box", "当前筛选条件下没有容器");
        else ui.add(body, list);
    }

    private void metric(LinearLayout row, int value, String name, int color) {
        LinearLayout tile = ui.vertical();
        tile.setGravity(Gravity.CENTER);
        TextView count = ui.one(String.valueOf(value), 25, color, true);
        tile.addView(count, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        ui.gap(tile, 4);
        TextView label = ui.text(name, 12, ui.quiet, false);
        label.setGravity(Gravity.CENTER);
        ui.add(tile, label);
        ui.weighted(row, tile);
    }

    private void renderImages() {
        section("本地镜像", "拉取镜像", this::pullImageDialog);
        if (loading || !error.isEmpty() || images.isEmpty()) {
            availability("没有找到本地镜像", "box");
            return;
        }
        LinearLayout filter = ui.row();
        ui.chip(filter, dockerSearch.isEmpty() ? "筛选镜像" : "筛选: " + dockerSearch, !dockerSearch.isEmpty(), this::dockerSearchDialog);
        if (!dockerSearch.isEmpty()) {
            ui.space(filter, 6);
            ui.chip(filter, "清除", false, () -> { dockerSearch = ""; render(0); });
        }
        ui.add(body, filter);
        ui.gap(body, 11);

        String query = dockerSearch.toLowerCase(Locale.ROOT);
        int visible = 0;
        LinearLayout list = ui.card();
        for (int index = 0; index < images.size(); index++) {
            String image = images.get(index);
            if (!query.isEmpty() && !image.toLowerCase(Locale.ROOT).contains(query)) continue;
            if (visible++ > 0) ui.line(list);
            LinearLayout row = ui.row();
            row.setMinimumHeight(ui.dp(58));
            ui.padding(row, 10, 7, 10, 7);
            row.addView(ui.tile("box", ui.primary, ui.tint), new LinearLayout.LayoutParams(ui.dp(39), ui.dp(39)));
            ui.space(row, 10);
            ui.weighted(row, ui.text(image, 14, ui.ink, true));
            ui.space(row, 4);
            row.addView(ui.icon("chevron", ui.faint, .67f), new LinearLayout.LayoutParams(ui.dp(19), ui.dp(21)));
            ui.tappable(row, Color.TRANSPARENT, 0, 12, () -> imageDialog(image));
            ui.add(list, row);
        }
        if (visible == 0) emptyCard("box", "没有匹配的本地镜像");
        else ui.add(body, list);
    }

    private void dockerSearchDialog() {
        LinearLayout form = form();
        EditText query = input(form, "搜索名称或镜像", "留空显示全部", PLAIN, dockerSearch);
        AlertDialog window = dialog().setTitle("筛选容器与镜像").setView(form)
                .setNegativeButton("取消", null)
                .setNeutralButton("清除", (ignored, index) -> { dockerSearch = ""; render(0); })
                .setPositiveButton("确定", null).create();
        window.setOnShowListener(ignored -> window.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            dockerSearch = value(query).trim();
            window.dismiss();
            render(0);
        }));
        window.show();
    }

    private void imageDialog(String image) {
        String[] options = {"复制镜像名称", "删除镜像"};
        dialog().setTitle(image).setItems(options, (ignored, index) -> {
            if (index == 0) {
                copyText("镜像名称", image);
            } else {
                confirm("删除镜像", "确认删除镜像 “" + image + "”？正在被容器使用的镜像无法删除。", "删除",
                        () -> mutate("正在删除镜像…", () -> nas.deleteImage(image), null, "已删除镜像"));
            }
        }).setNegativeButton("取消", null).show();
    }

    private void openDockerSection(int section) {
        if (dockerSection != section) { dockerSection = section; fetchDocker(); }
    }

    private void pullImageDialog() {
        LinearLayout form = form();
        EditText repository = input(form, "镜像仓库", "例如 library/nginx", ADDRESS, "");
        ui.gap(form, 9);
        EditText tag = input(form, "标签", "例如 latest", ADDRESS, "latest");
        formDialog("拉取镜像", form, "拉取", dialog -> {
            String repo = value(repository).trim(), version = value(tag).trim();
            try { DsmNas.validImage(repo, version); }
            catch (IOException ex) { repository.setError(ex.getMessage()); return; }
            dialog.dismiss();
            mutate("正在请求拉取…", () -> nas.pullImage(repo, version), null,
                    demo ? "已添加演示镜像" : "DSM 已接受请求，可稍后刷新镜像列表");
        });
    }

    private void renderProjects() {
        if (loading || !error.isEmpty() || projects.isEmpty()) {
            availability("没有找到 Compose 项目，可在 DSM 创建项目后刷新。", "box");
            return;
        }
        LinearLayout list = ui.card();
        for (int index = 0; index < projects.size(); index++) {
            if (index > 0) ui.line(list);
            Nas.Project project = projects.get(index);
            String summary = project.services.isEmpty() ? project.status
                    : project.status + " · " + project.services.size() + " 个服务";
            settingRow(list, "box", project.name, summary, () -> projectDialog(project));
        }
        ui.add(body, list);
    }

    private void projectDialog(Nas.Project project) {
        LinearLayout form = form();
        addDetailItem(form, "状态", project.status);
        if (!project.path.isEmpty()) addDetailItem(form, "路径", project.path);
        if (!project.services.isEmpty()) addDetailItem(form, "包含服务", String.join("\n", project.services));
        AlertDialog.Builder builder = dialog().setTitle(project.name).setView(form).setNegativeButton("关闭", null);
        if (project.controllable) {
            String label = project.running ? "停止" : "启动";
            builder.setPositiveButton(label, (ignored, index) -> confirm(label + " Compose 项目",
                    "确认" + label + " “" + project.name + "”及其关联服务？",
                    label, () -> mutate("正在" + label + "项目…", () -> nas.controlProject(project, !project.running),
                            null, "DSM 已接受" + label + "请求")));
        }
        builder.show();
    }

    private void containerDialog(Nas.Container item) {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        addAction(labels, actions, "容器详情", () -> {
            Nas client = nas;
            operation("正在读取容器详情…", () -> client.containerDetail(item),
                    detail -> showContainerDetailDialog(item, detail));
        });
        addAction(labels, actions, "查看日志", () -> openLogs(item, 160));
        if (item.controllable) {
            if (item.running) {
                addAction(labels, actions, "停止", () -> containerControl(item, "stop", "停止"));
                addAction(labels, actions, "重启", () -> containerControl(item, "restart", "重启"));
            } else {
                addAction(labels, actions, "启动", () -> containerControl(item, "start", "启动"));
                addAction(labels, actions, "删除容器", () -> confirm("删除容器",
                        "确认永久删除已停止的容器 “" + item.name + "”？未持久化挂载的数据将会丢失。",
                        "删除", () -> mutate("正在删除容器…", () -> nas.deleteContainer(item), null, "已删除容器")));
            }
        }
        dialog().setTitle(item.name + " · " + item.status).setItems(labels.toArray(new String[0]),
                (ignored, index) -> actions.get(index).run()).setNegativeButton("取消", null).show();
    }

    private void showContainerDetailDialog(Nas.Container item, Nas.ContainerDetail detail) {
        LinearLayout form = form();
        addDetailItem(form, "状态", detail.status);
        addDetailItem(form, "镜像", detail.image);
        if (!detail.uptime.isEmpty()) addDetailItem(form, "运行时间", detail.uptime);
        if (!detail.cpuUsage.isEmpty()) addDetailItem(form, "处理器", detail.cpuUsage);
        if (!detail.memoryUsage.isEmpty()) addDetailItem(form, "内存", detail.memoryUsage);
        if (!detail.networkMode.isEmpty()) addDetailItem(form, "网络模式", detail.networkMode);
        if (!detail.restartPolicy.isEmpty()) addDetailItem(form, "重启策略", detail.restartPolicy);
        if (!detail.ports.isEmpty()) addDetailItem(form, "端口映射", String.join("\n", detail.ports));
        if (!detail.mounts.isEmpty()) addDetailItem(form, "挂载卷", String.join("\n", detail.mounts));
        if (!detail.env.isEmpty()) addDetailItem(form, "环境变量", String.join("\n", detail.env));
        ScrollView scroller = new ScrollView(this);
        scroller.addView(form, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        AlertDialog.Builder builder = dialog().setTitle(detail.name + " · 详情").setView(scroller)
                .setNegativeButton("关闭", null)
                .setNeutralButton("查看日志", (ignored, index) -> openLogs(item, 160));
        if (item.controllable) {
            if (item.running) builder.setPositiveButton("停止", (ignored, index) -> containerControl(item, "stop", "停止"));
            else builder.setPositiveButton("启动", (ignored, index) -> containerControl(item, "start", "启动"));
        }
        builder.show();
    }

    private void addDetailItem(LinearLayout parent, String label, String value) {
        if (value == null || value.isEmpty()) return;
        ui.add(parent, ui.text(label, 12, ui.quiet, true));
        ui.gap(parent, 2);
        TextView content = ui.text(value, 13, ui.ink, false);
        content.setTextIsSelectable(true);
        ui.add(parent, content);
        ui.gap(parent, 10);
    }

    private void openLogs(Nas.Container item, int limit) {
        Nas client = nas;
        operation("正在读取日志…", () -> client.logs(item, limit),
                logs -> showLogDialog(item, logs, limit));
    }

    private void showLogDialog(Nas.Container item, String initialLogs, int initialLimit) {
        LinearLayout form = form();
        EditText filterInput = ui.field("搜索日志关键词", PLAIN);
        ui.add(form, filterInput);
        ui.gap(form, 6);
        TextView countLabel = ui.text("", 12, ui.quiet, false);
        ui.add(form, countLabel);
        ui.gap(form, 6);

        ScrollView scroller = new ScrollView(this);
        TextView logView = ui.text("", 12, ui.ink, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        scroller.addView(logView, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        int maxHeight = Math.max(120, getResources().getConfiguration().screenHeightDp * 2 / 5);
        form.addView(scroller, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(maxHeight)));
        ui.gap(form, 10);

        final String[] rawLogs = {initialLogs == null ? "" : initialLogs};
        final int[] currentLimit = {initialLimit};
        Runnable applyFilter = () -> {
            String all = rawLogs[0];
            if (all.isEmpty()) {
                countLabel.setText("暂无日志");
                logView.setText("没有可显示的日志");
                return;
            }
            String[] lines = all.split("\n");
            String keyword = value(filterInput).trim().toLowerCase(Locale.ROOT);
            if (keyword.isEmpty()) {
                countLabel.setText("最近 " + lines.length + " 行（上限 " + currentLimit[0] + " 条）");
                logView.setText(all);
                return;
            }
            StringBuilder matched = new StringBuilder();
            int hits = 0;
            for (String line : lines) {
                if (line.toLowerCase(Locale.ROOT).contains(keyword)) {
                    matched.append(line).append('\n');
                    hits++;
                }
            }
            countLabel.setText("匹配 " + hits + " / " + lines.length + " 行");
            logView.setText(hits == 0 ? "没有匹配该关键词的日志" : matched.toString());
        };
        applyFilter.run();
        filterInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void afterTextChanged(Editable s) { applyFilter.run(); }
        });

        LinearLayout actions = ui.row();
        TextView limitButton = (TextView) ui.button(currentLimit[0] > 160 ? "160 条" : "500 条", false, null);
        Runnable reload = () -> {
            if (busy || nas == null) return;
            Nas client = nas;
            int requested = currentLimit[0];
            operation("正在刷新日志…", () -> client.logs(item, requested), fresh -> {
                rawLogs[0] = fresh == null ? "" : fresh;
                limitButton.setText(currentLimit[0] > 160 ? "160 条" : "500 条");
                applyFilter.run();
            });
        };
        limitButton.setOnClickListener(ignored -> {
            currentLimit[0] = currentLimit[0] > 160 ? 160 : 500;
            reload.run();
        });
        ui.weighted(actions, ui.button("刷新", false, reload));
        ui.space(actions, 6);
        ui.weighted(actions, limitButton);
        ui.space(actions, 6);
        ui.weighted(actions, ui.button("复制", false, () -> copyText("容器日志", value(filterInput).trim().isEmpty() ? rawLogs[0] : logView.getText().toString())));
        ui.add(form, actions);

        dialog().setTitle(item.name + " · 日志").setView(form)
                .setNegativeButton("关闭", null)
                .setPositiveButton("导出分享", (ignored, index) -> {
                    String content = value(filterInput).trim().isEmpty() ? rawLogs[0] : logView.getText().toString();
                    if (content.isEmpty()) { toast("没有可导出的日志"); return; }
                    Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, item.name + " 日志")
                            .putExtra(Intent.EXTRA_TEXT, content);
                    try { startActivity(Intent.createChooser(share, "分享容器日志")); }
                    catch (ActivityNotFoundException ex) { toast("找不到可分享文本的应用"); }
                }).show();
    }

    private void copyText(String label, String content) {
        if (content == null || content.isEmpty()) { toast("没有可复制的内容"); return; }
        ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(ClipData.newPlainText(label, content));
            toast("已复制" + label);
        }
    }

    private void containerControl(Nas.Container item, String action, String label) {
        Runnable perform = () -> mutate("正在" + label + "…", () -> nas.control(item, action), null,
                "DSM 已接受" + label + "请求");
        if (action.equals("start")) perform.run();
        else confirm(label + "容器", "确认" + label + " “" + item.name + "”？服务连接可能中断。", label, perform);
    }

    private void renderSettings() {
        title("设置", "连接信息和应用外观");
        section("连接", "", null);
        LinearLayout connection = ui.card();
        settingRow(connection, "nas", demo ? "演示服务器" : server.getHost(),
                demo ? "演示修改仅在本次会话中保留" : server.toString(), null);
        ui.line(connection);
        settingRow(connection, "lock", demo ? "演示会话" : account,
                demo ? "可以直接体验文件与容器管理" : "DSM 账号 · " + server.getScheme().toUpperCase(Locale.ROOT), null);
        if (!demo) {
            ui.line(connection);
            settingRow(connection, "chevron", "在浏览器打开 DSM", "管理其他群晖套件和系统设置", this::openDsm);
        }
        ui.add(body, connection);
        ui.gap(body, 17);
        section("应用", "", null);
        LinearLayout application = ui.card();
        String theme = prefs.getString("theme", "system");
        settingRow(application, "settings", "外观",
                "dark".equals(theme) ? "深色" : "light".equals(theme) ? "浅色" : "跟随系统", this::themeDialog);
        ui.line(application);
        settingRow(application, "lock", "连接帮助", "证书、两步验证和容器权限", this::connectionHelp);
        ui.add(body, application);
        ui.gap(body, 17);
        ui.add(body, ui.button(demo ? "退出演示" : "断开连接", false, () -> logout("")));
        ui.gap(body, 11);
        TextView version = ui.text("港湾 NAS · 1.0.2-beta.1", 12, ui.faint, false);
        version.setGravity(Gravity.CENTER);
        ui.add(body, version);
    }

    private void settingRow(LinearLayout parent, String symbol, String label, String details, Runnable action) {
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(67));
        ui.padding(row, 11, 7, 11, 7);
        row.addView(ui.tile(symbol, ui.primary, ui.tint), new LinearLayout.LayoutParams(ui.dp(39), ui.dp(39)));
        ui.space(row, 10);
        LinearLayout info = ui.vertical();
        ui.add(info, ui.text(label, 15, ui.ink, true));
        ui.gap(info, 4);
        ui.add(info, ui.text(details, 12, ui.quiet, false));
        ui.weighted(row, info);
        if (action != null) {
            ui.space(row, 5);
            row.addView(ui.icon("chevron", ui.faint, .70f), new LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)));
            ui.tappable(row, Color.TRANSPARENT, 0, 12, action);
        }
        ui.add(parent, row);
    }

    private void themeDialog() {
        String value = prefs.getString("theme", "system");
        String[] values = {"system", "light", "dark"};
        String[] labels = {"跟随系统", "浅色", "深色"};
        int checked = value.equals("dark") ? 2 : value.equals("light") ? 1 : 0;
        dialog().setTitle("外观").setSingleChoiceItems(labels, checked, (window, index) -> {
            prefs.edit().putString("theme", values[index]).apply();
            window.dismiss();
            render(0);
        }).setNegativeButton("取消", null).show();
    }

    private void openDsm() {
        if (server == null) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(server.toString()))); }
        catch (ActivityNotFoundException ex) { toast("找不到可打开 DSM 的浏览器"); }
    }

    private void connectionHelp() {
        showTextDialog("连接帮助",
                "DSM 的 HTTPS 端口通常是 5001，HTTP 端口通常是 5000。默认验证 HTTPS 证书。\n\n"
                + "在可信局域网或 VPN 中，可在登录页开启「兼容连接」。使用 HTTP 时请填写 http:// 开头的地址，账号和密码会以明文传输。使用自签名证书时，请核对指纹后确认信任。\n\n"
                + "已开启两步验证时，请在连接页输入验证器动态码。Secure SignIn 推送业务可在 DSM 浏览器界面处理。\n\n"
                + "容器需要 DSM 已安装 Container Manager 或 Docker，且当前账号具备相应权限。容器接口随 DSM 套件版本变化。",
                null);
    }

    private <T> void operation(String label, Task<T> task, Result<T> complete) {
        if (busy || nas == null) return;
        busy = true;
        LinearLayout form = form();
        LinearLayout row = ui.row();
        row.addView(ui.spinner(), new LinearLayout.LayoutParams(ui.dp(25), ui.dp(25)));
        ui.space(row, 10);
        progressText = ui.text(label, 15, ui.ink, true);
        ui.weighted(row, progressText);
        ui.add(form, row);
        progressDialog = dialog().setView(form).setCancelable(false).show();
        worker.execute(() -> {
            try {
                T result = task.run();
                runOnUiThread(() -> {
                    if (destroyed) return;
                    closeProgress();
                    complete.accept(result);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (destroyed) return;
                    closeProgress();
                    if (expired(ex)) logout(errorMessage(ex));
                    else dialog().setTitle("操作未完成").setMessage(errorMessage(ex)).setPositiveButton("确定", null).show();
                });
            }
        });
    }

    private void mutate(String label, Mutation task, Runnable update, String success) {
        operation(label, () -> { task.run(); return null; }, result -> {
            if (update != null) update.run();
            toast(success);
            if (home != null && (tab == FILES || tab == DOCKER)) home = null;
            refresh();
        });
    }

    private Nas.Progress progress(String label) {
        long[] previous = {0};
        return bytes -> {
            long time = SystemClock.elapsedRealtime();
            if (time - previous[0] < 220) return;
            previous[0] = time;
            runOnUiThread(() -> {
                if (!destroyed && progressText != null) progressText.setText(label + " · " + size(bytes));
            });
        };
    }

    private void closeProgress() {
        if (progressDialog != null) progressDialog.dismiss();
        progressDialog = null;
        progressText = null;
        busy = false;
    }

    private void showTextDialog(String title, String contents, Runnable download) {
        LinearLayout padding = form();
        ScrollView scroller = new ScrollView(this);
        TextView text = ui.text(contents, 14, ui.ink, false);
        if (download != null || title.endsWith("日志")) text.setTypeface(Typeface.MONOSPACE);
        text.setTextIsSelectable(true);
        scroller.addView(text, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        int maxHeight = Math.max(120, getResources().getConfiguration().screenHeightDp / 2);
        padding.addView(scroller, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(maxHeight)));
        AlertDialog.Builder window = dialog().setTitle(title).setView(padding).setNegativeButton("关闭", null);
        if (download != null) window.setPositiveButton("下载", (ignored, index) -> download.run());
        window.show();
    }

    private AlertDialog.Builder dialog() {
        int theme = ui.dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert;
        return new AlertDialog.Builder(new ContextThemeWrapper(this, theme));
    }

    private LinearLayout form() {
        LinearLayout form = ui.vertical();
        ui.padding(form, 22, 13, 22, 13);
        return form;
    }

    private void formDialog(String title, View contents, String action, FormAction submit) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(contents, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        AlertDialog window = dialog().setTitle(title).setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton(action, null).create();
        window.setOnShowListener(ignored -> {
            window.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            window.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> submit.submit(window));
        });
        window.show();
    }

    private void confirm(String title, String message, String action, Runnable proceed) {
        dialog().setTitle(title).setMessage(message).setNegativeButton("取消", null)
                .setPositiveButton(action, (ignored, index) -> proceed.run()).show();
    }

    private void hideKeyboard() {
        View current = getCurrentFocus();
        if (current != null) ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(current.getWindowToken(), 0);
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }
    private static String value(EditText text) { return text.getText().toString(); }

    private static boolean expired(Exception ex) {
        return ex instanceof DsmNas.DsmError && ((DsmNas.DsmError) ex).sessionExpired();
    }

    private static String errorMessage(Exception ex) {
        if (ex instanceof javax.net.ssl.SSLException) {
            return "HTTPS 连接验证失败。请检查 DSM 证书和地址。若使用自签名证书，可开启兼容连接并核对指纹。";
        }
        if (ex instanceof java.net.UnknownHostException) return "找不到 NAS 域名，请检查地址或网络";
        if (ex instanceof java.net.SocketTimeoutException) return "连接或传输超时，请检查 NAS 和网络";
        if (ex instanceof java.net.ConnectException || ex instanceof java.net.NoRouteToHostException) {
            return "无法访问 NAS，请检查局域网或 VPN、地址及端口";
        }
        if (ex instanceof SecurityException) return "没有权限读取或保存所选文件";
        if (ex instanceof org.json.JSONException) return "DSM 返回的数据不完整，无法确认操作结果";
        if (ex instanceof IOException && ex.getMessage() != null
                && ex.getMessage().codePoints().anyMatch(p -> p >= 0x4E00 && p <= 0x9FFF)) return ex.getMessage();
        return "请求失败，请检查 NAS 和网络后重试";
    }

    private static String join(String first, String second) {
        if (first.isEmpty()) return second;
        return second.isEmpty() ? first : first + " · " + second;
    }

    private static String date(long seconds) {
        if (seconds <= 0 || seconds > 253402300799L) return "";
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(seconds * 1000));
    }

    private static String size(long bytes) {
        if (bytes < 0) return "大小未知";
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KiB", "MiB", "GiB", "TiB", "PiB", "EiB"};
        double amount = bytes / 1024.0;
        int index = 0;
        while (amount >= 1024 && index < units.length - 1) { amount /= 1024; index++; }
        return String.format(Locale.ROOT, amount >= 100 || amount == Math.floor(amount) ? "%.0f %s" : "%.1f %s",
                amount, units[index]);
    }
}
