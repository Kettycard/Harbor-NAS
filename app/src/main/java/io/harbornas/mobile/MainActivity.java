package io.harbornas.mobile;

import android.app.Activity;
import android.app.Dialog;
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
import android.graphics.drawable.ColorDrawable;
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
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
    private FrameLayout root;
    private LinearLayout body;
    private View dock;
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
    private final List<Long> networkSamples = new ArrayList<>();
    private CopyPlan copyPlan;
    private UploadPlan uploadPlan;
    private DownloadPlan downloadPlan;
    private HomeData home;
    private Graphics.RingGauge cpuGauge, memoryGauge;
    private Graphics.WaveChart networkWave;
    private TextView memoryDetailText, receiveRateText, sendRateText, usageStatusText;
    private List<Nas.Container> containers = new ArrayList<>();
    private List<String> images = new ArrayList<>();
    private List<Nas.Project> projects = new ArrayList<>();
    private Dialog progressDialog;
    private TextView progressText;
    private EditText loginAddress, loginAccount, loginPassword, loginOtp;
    private Switch loginCompatibility, loginRemember;
    private TextView loginPrivacyNote;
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

    private static final class SheetItem {
        final String icon;
        final String label;
        final boolean danger;
        final boolean selected;
        final Runnable action;

        SheetItem(String icon, String label, boolean danger, boolean selected, Runnable action) {
            this.icon = icon;
            this.label = label;
            this.danger = danger;
            this.selected = selected;
            this.action = action;
        }
    }

    private interface Task<T> { T run() throws Exception; }
    private interface Result<T> { void accept(T result); }
    private interface FormAction { void submit(Dialog dialog); }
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
        root = new FrameLayout(this);
        root.setBackground(ui.backdrop());
        root.setFocusableInTouchMode(true);
        setContentView(root);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        root.addView(scroll, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        FrameLayout content = new FrameLayout(this);
        scroll.addView(content, new FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        body = ui.vertical();
        ui.padding(body, 16, nas == null ? 24 : 12, 16, nas == null ? 28 : 104);
        centered(content, body);

        if (nas != null) {
            dock = floatingDock();
            int screen = getResources().getConfiguration().screenWidthDp;
            int dockWidth = screen > 440 ? ui.dp(404) : Ui.MATCH;
            FrameLayout.LayoutParams dockParams = new FrameLayout.LayoutParams(
                    dockWidth, Ui.WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            dockParams.setMargins(ui.dp(18), 0, ui.dp(18), ui.dp(12));
            root.addView(dock, dockParams);
        } else {
            dock = null;
        }
        setInsets();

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
    private void setInsets() {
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
                int topPad = bars.top + ui.dp(nas == null ? 24 : 10);
                int bottomBar = Math.max(bars.bottom, keyboard.bottom);
                int bottomPad = bottomBar + ui.dp(nas == null ? 28 : 104);
                body.setPadding(ui.dp(16), topPad, ui.dp(16), bottomPad);
                if (dock != null) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) dock.getLayoutParams();
                    lp.bottomMargin = bars.bottom + ui.dp(12);
                    dock.setLayoutParams(lp);
                    dock.setVisibility(keyboard.bottom > bars.bottom ? View.GONE : View.VISIBLE);
                }
                return WindowInsets.CONSUMED;
            });
            root.requestApplyInsets();
        } else {
            getWindow().setStatusBarColor(ui.bg);
            getWindow().setNavigationBarColor(ui.bg);
            getWindow().getDecorView().setSystemUiVisibility(ui.dark ? 0
                    : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private View floatingDock() {
        LinearLayout bar = ui.row();
        bar.setBackground(ui.dockDrawable(30));
        ui.elevate(bar, 12);
        ui.padding(bar, 6, 6, 6, 6);
        for (int index = 0; index < NAV.length; index++) {
            final int target = index;
            boolean selected = index == tab;
            LinearLayout item = ui.vertical();
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(ui.dp(52));
            int color = selected ? ui.primary : ui.quiet;
            item.addView(ui.icon(NAV_ICONS[index], color, .82f), new LinearLayout.LayoutParams(
                    ui.dp(23), ui.dp(23)));
            ui.gap(item, 2);
            item.addView(ui.one(NAV[index], 11, color, selected), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            item.setContentDescription(NAV[index]);
            item.setSelected(selected);
            ui.tappable(item, selected ? ui.tint : Color.TRANSPARENT, 0, 24, () -> navigate(target));
            ui.weighted(bar, item);
        }
        return bar;
    }

    private void pageHeader(String titleText, String subtitle, View... rightViews) {
        LinearLayout row = ui.row();
        LinearLayout left = ui.vertical();
        TextView heading = ui.text(titleText, 32, ui.ink, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        ui.add(left, heading);
        if (subtitle != null && !subtitle.isEmpty()) {
            ui.gap(left, 3);
            ui.add(left, ui.one(subtitle, 13, ui.quiet, false));
        }
        ui.weighted(row, left);
        if (rightViews != null) {
            for (View view : rightViews) {
                if (view == null) continue;
                ui.space(row, 8);
                row.addView(view);
            }
        }
        ui.add(body, row);
        ui.gap(body, 14);
    }

    private View circleButton(String symbol, String label, Runnable action) {
        View btn = ui.glassCircleButton(symbol, label, action);
        btn.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)));
        return btn;
    }

    private void renderLogin() {
        LinearLayout hero = ui.vertical();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout iconTray = new FrameLayout(this);
        iconTray.setBackground(ui.glassDrawable(24));
        ui.elevate(iconTray, 8);
        iconTray.addView(new Graphics.NasArt(this, ui.dark), new FrameLayout.LayoutParams(ui.dp(66), ui.dp(56), Gravity.CENTER));
        hero.addView(iconTray, new LinearLayout.LayoutParams(ui.dp(88), ui.dp(88)));
        ui.gap(hero, 14);
        TextView titleView = ui.text("港湾 NAS", 28, ui.ink, true);
        titleView.setGravity(Gravity.CENTER);
        ui.add(hero, titleView);
        ui.gap(hero, 4);
        TextView subView = ui.text("群晖文件与容器管理", 14, ui.quiet, false);
        subView.setGravity(Gravity.CENTER);
        ui.add(hero, subView);
        ui.add(body, hero);
        ui.gap(body, 22);

        LinearLayout form = ui.card();
        ui.padding(form, 18, 18, 18, 18);
        ui.add(form, ui.text("连接你的 NAS", 20, ui.ink, true));
        ui.gap(form, 14);
        loginAddress = input(form, "DSM 地址", "https://nas.example.com:5001", ADDRESS,
                prefs.getString("address", ""));
        loginAddress.setAutofillHints("url");
        ui.gap(form, 12);
        loginAccount = input(form, "账号", "DSM 用户名", PLAIN, prefs.getString("account", ""));
        loginAccount.setAutofillHints(View.AUTOFILL_HINT_USERNAME);
        ui.gap(form, 12);
        ui.add(form, ui.text("密码", 13, ui.quiet, true));
        ui.gap(form, 6);
        LinearLayout passwordRow = ui.row();
        loginPassword = ui.field("DSM 密码", SECRET);
        loginPassword.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        boolean remember = CredentialStore.isRememberEnabled(prefs);
        if (remember) loginPassword.setText(CredentialStore.load(prefs));
        ui.weighted(passwordRow, loginPassword);
        ui.space(passwordRow, 8);
        FrameLayout reveal = new FrameLayout(this);
        reveal.addView(circleButton("eye", "显示密码", () -> togglePassword(reveal, true)),
                new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        passwordRow.addView(reveal, new LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)));
        ui.add(form, passwordRow);
        ui.gap(form, 8);
        loginOtp = ui.field("动态验证码（可选）", InputType.TYPE_CLASS_NUMBER);
        loginOtp.setVisibility(View.GONE);
        loginOtp.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        ui.add(form, loginOtp);
        TextView showOtp = ui.text("使用两步验证码", 13, ui.primary, true);
        otpLink = showOtp;
        showOtp.setMinHeight(ui.dp(38));
        showOtp.setGravity(Gravity.CENTER_VERTICAL);
        ui.tappable(showOtp, Color.TRANSPARENT, 0, 8, () -> {
            loginOtp.setVisibility(View.VISIBLE);
            showOtp.setVisibility(View.GONE);
            loginOtp.requestFocus();
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(loginOtp, InputMethodManager.SHOW_IMPLICIT);
        });
        ui.add(form, showOtp);
        loginRemember = new Switch(this);
        loginRemember.setText("记住密码");
        loginRemember.setTextColor(ui.ink);
        loginRemember.setTextSize(14);
        loginRemember.setMinHeight(ui.dp(44));
        loginRemember.setChecked(remember);
        ui.add(form, loginRemember);
        loginCompatibility = new Switch(this);
        loginCompatibility.setText("兼容连接");
        loginCompatibility.setTextColor(ui.ink);
        loginCompatibility.setTextSize(14);
        loginCompatibility.setMinHeight(ui.dp(44));
        ui.add(form, loginCompatibility);
        ui.add(form, ui.text("允许 HTTP 明文登录，或手动信任 HTTPS 证书", 12, ui.quiet, false));
        ui.gap(form, 14);
        loginNotice = ui.vertical();
        ui.add(form, loginNotice);
        loginButton = ui.button("连接 NAS", true, this::signIn);
        ui.add(form, loginButton);
        ui.gap(form, 10);
        demoButton = ui.button("进入演示", false, () -> {
            hideKeyboard();
            connected(new DemoNas(), null, "", true);
        });
        ui.add(form, demoButton);
        ui.add(body, form);
        ui.gap(body, 14);
        loginPrivacyNote = ui.text(remember ? "密码将使用设备密钥库加密保存在本机" : "密码只用于本次登录",
                12, ui.faint, false);
        loginPrivacyNote.setGravity(Gravity.CENTER);
        ui.add(body, loginPrivacyNote);
        loginRemember.setOnCheckedChangeListener((ignored, checked) -> {
            if (loginPrivacyNote != null) {
                loginPrivacyNote.setText(checked ? "密码将使用设备密钥库加密保存在本机" : "密码只用于本次登录");
            }
            if (!checked) CredentialStore.clear(prefs);
        });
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
        reveal.addView(circleButton(visible ? "eye-off" : "eye", visible ? "隐藏密码" : "显示密码",
                () -> togglePassword(reveal, !visible)), new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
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
        ui.gap(loginNotice, 10);
    }

    private void signIn() {
        if (busy || nas != null) return;
        String user = value(loginAccount).trim(), password = value(loginPassword), otp = value(loginOtp).trim();
        boolean compatibility = loginCompatibility.isChecked();
        boolean remember = loginRemember.isChecked();
        URI address;
        try {
            address = DsmNas.address(value(loginAddress), compatibility);
            if (user.isEmpty() || password.isEmpty()) throw new IOException("请填写 DSM 账号和密码");
            if (!otp.isEmpty() && !otp.matches("[0-9]{6,8}")) throw new IOException("请输入有效的两步验证码");
        } catch (Exception ex) {
            loginError(errorMessage(ex));
            return;
        }
        connect(address, user, password, otp, compatibility, remember, null);
    }

    private void connect(URI address, String user, String password, String otp, boolean compatibility,
                         boolean remember, X509Certificate approvedCertificate) {
        hideKeyboard();
        busy = true;
        loginButton.setEnabled(false);
        demoButton.setEnabled(false);
        loginCompatibility.setEnabled(false);
        loginRemember.setEnabled(false);
        ((TextView) loginButton).setText("正在连接…");
        loginError("");
        worker.execute(() -> {
            try {
                DsmNas client = DsmNas.signIn(address, user, password, otp, compatibility, approvedCertificate);
                if (destroyed) { client.logout(); return; }
                runOnUiThread(() -> {
                    if (destroyed) return;
                    busy = false;
                    prefs.edit().putString("address", address.toString()).putString("account", user).apply();
                    if (remember) {
                        if (!CredentialStore.save(prefs, password)) {
                            CredentialStore.clear(prefs);
                            toast("设备密钥库不可用，未能保存密码");
                        }
                    } else {
                        CredentialStore.clear(prefs);
                    }
                    loginPassword.setText("");
                    connected(client, address, user, false);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    if (destroyed) return;
                    busy = false;
                    loginButton.setEnabled(true);
                    demoButton.setEnabled(true);
                    loginCompatibility.setEnabled(true);
                    loginRemember.setEnabled(true);
                    ((TextView) loginButton).setText("连接 NAS");
                    if (ex instanceof DsmNas.CertificateApproval) {
                        DsmNas.CertificateApproval approval = (DsmNas.CertificateApproval) ex;
                        confirm("信任 DSM 证书？",
                                address + "\n\nSHA-256 指纹\n" + approval.fingerprint
                                        + "\n\n请与 DSM 中的证书指纹核对。确认后仅在本次连接中信任该证书。",
                                "信任并连接", false,
                                () -> connect(address, user, password, otp, compatibility, remember, approval.certificate));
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
        networkSamples.clear();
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
        networkSamples.clear();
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
            recordNetworkSample(result.usage);
            scheduleUsageRefresh();
        }, 0);
    }

    private void recordNetworkSample(UsageReading reading) {
        if (reading == null || reading.value == null) return;
        long total = Math.max(0L, reading.value.receiveBytesPerSecond) + Math.max(0L, reading.value.sendBytesPerSecond);
        if (reading.value.receiveBytesPerSecond < 0 && reading.value.sendBytesPerSecond < 0) return;
        networkSamples.add(total);
        while (networkSamples.size() > 16) networkSamples.remove(0);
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
                && !usageRefreshing && home != null && home.usage != null && home.usage.canRefresh;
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
                    if (id == ticket && tab == HOME && home != null) {
                        home.usage = reading;
                        recordNetworkSample(reading);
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
        row.setBackground(ui.round(problem ? ui.dangerBg : ui.tint, 15));
        ui.padding(row, 12, 10, 14, 10);
        row.addView(ui.icon(problem ? "warning" : "activity", problem ? ui.danger : ui.primary, .80f),
                new LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)));
        ui.space(row, 8);
        ui.weighted(row, ui.text(message, 13, problem ? ui.danger : ui.primary, false));
        ui.add(parent, row);
    }

    private void availability(String empty, String icon) {
        if (loading) loadingRow(body);
        else if (!error.isEmpty()) {
            callout(body, error, true);
            ui.gap(body, 12);
            ui.add(body, ui.button("重试", false, this::refresh));
        } else emptyCard(icon, empty);
    }

    private void loadingRow(LinearLayout parent) {
        LinearLayout row = ui.row();
        ui.padding(row, 8, 14, 8, 14);
        row.addView(ui.spinner(), new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));
        ui.space(row, 10);
        ui.weighted(row, ui.text("正在读取…", 14, ui.quiet, false));
        ui.add(parent, row);
    }

    private void emptyCard(String icon, String message) {
        LinearLayout card = ui.card();
        ui.padding(card, 20, 26, 20, 26);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(ui.tile(icon, ui.primary, ui.tint), new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        ui.gap(card, 12);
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
            TextView more = ui.text(link, 14, ui.primary, true);
            more.setGravity(Gravity.CENTER);
            more.setMinHeight(ui.dp(36));
            ui.padding(more, 8, 0, 4, 0);
            ui.tappable(more, Color.TRANSPARENT, 0, 10, action);
            row.addView(more, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        }
        ui.add(body, row);
        ui.gap(body, 8);
    }

    private void renderHome() {
        View demoBadge = demo ? ui.pillBadge("演示模式", ui.primary, ui.tint) : null;
        pageHeader("概览", "", demoBadge, circleButton("refresh", "刷新概览", this::refresh));

        Nas.Device device = home == null ? null : home.device;
        LinearLayout hero = ui.card();
        ui.padding(hero, 14, 14, 16, 14);
        LinearLayout heroRow = ui.row();
        heroRow.addView(new Graphics.NasArt(this, ui.dark), new LinearLayout.LayoutParams(ui.dp(72), ui.dp(60)));
        ui.space(heroRow, 12);
        LinearLayout info = ui.vertical();
        String hostName = device == null ? (server == null ? "Home NAS" : server.getHost()) : device.name;
        ui.add(info, ui.one(hostName, 20, ui.ink, true));
        ui.gap(info, 5);
        LinearLayout statusLine = ui.row();
        View dot = new View(this);
        dot.setBackground(ui.round(ui.green, 4));
        statusLine.addView(dot, new LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)));
        ui.space(statusLine, 6);
        String statusText = demo ? "演示模式" : "在线";
        if (device != null && device.temperatureC >= 0) statusText += " · " + device.temperatureC + "°C";
        statusLine.addView(ui.one(statusText, 13, ui.green, true), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        ui.add(info, statusLine);

        String model = device == null ? "" : device.model;
        String version = device == null ? "" : device.version;
        if (!version.isEmpty() && !version.startsWith("DSM ")) version = "DSM " + version;
        String meta = join(model, version);
        if (device != null && !device.uptime.isEmpty()) meta = join(meta, "已运行 " + device.uptime);
        if (!meta.isEmpty()) {
            ui.gap(info, 4);
            ui.add(info, ui.one(meta, 12, ui.quiet, false));
        }
        ui.weighted(heroRow, info);
        ui.add(hero, heroRow);
        ui.add(body, hero);
        ui.gap(body, 12);

        renderMonitoring();
        ui.gap(body, 12);

        List<Nas.StorageVolume> volumes = resolvedVolumes();
        renderStorageAndDisks(volumes);

        List<Nas.Container> items = home == null ? null : home.containers;
        if (nas.dockerAvailable() || (items != null && !items.isEmpty())) {
            LinearLayout dockerCard = ui.card();
            LinearLayout row = ui.row();
            ui.padding(row, 14, 12, 14, 12);
            row.addView(ui.squircle("box", 0xFF3A9BFF, 0xFF0066EE), new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));
            ui.space(row, 12);
            LinearLayout labelCol = ui.vertical();
            ui.add(labelCol, ui.text("容器服务", 15, ui.ink, true));
            ui.gap(labelCol, 2);
            int running = 0;
            if (items != null) for (Nas.Container item : items) if (item.running) running++;
            String sub = items == null ? (nas.dockerAvailable() ? "状态待获取" : "套件接口不可用")
                    : running + " 个运行中 · 共 " + items.size() + " 个";
            ui.add(labelCol, ui.one(sub, 12, ui.quiet, false));
            ui.weighted(row, labelCol);
            if (items != null) {
                row.addView(ui.pillBadge(running + " / " + items.size(), ui.green, ui.greenBg),
                        new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
                ui.space(row, 6);
            }
            row.addView(ui.icon("chevron", ui.faint, .65f), new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
            ui.tappable(row, Color.TRANSPARENT, 0, 22, () -> { dockerSection = CONTAINERS; navigate(DOCKER); });
            ui.add(dockerCard, row);
            ui.add(body, dockerCard);
            ui.gap(body, 14);
        }

        section("共享文件夹", "全部", () -> openFolder(""));
        if (home == null) availability("暂无共享文件夹", "folder");
        else if (!home.fileError.isEmpty()) callout(body, home.fileError, true);
        else if (home.shares.entries.isEmpty()) emptyCard("folder", "当前账号没有可访问的共享文件夹");
        else {
            LinearLayout card = ui.card();
            for (int index = 0; index < Math.min(home.shares.entries.size(), 4); index++) {
                if (index != 0) ui.insetLine(card, 64);
                Nas.Entry entry = home.shares.entries.get(index);
                fileRow(card, entry, "共享文件夹", false, () -> openFolder(entry.path));
            }
            ui.add(body, card);
        }

        if (nas.powerControlAvailable()) {
            ui.gap(body, 14);
            section("系统运维", "", null);
            LinearLayout ops = ui.card();
            squircleRow(ops, "power", 0xFFFF6B4A, 0xFFFF3B30, "电源控制", "远程重启或关闭 NAS（需二次确认）", "", this::powerControlDialog);
            ui.add(body, ops);
        }
        if (home != null && !home.containerError.isEmpty()) {
            ui.gap(body, 10);
            callout(body, "容器状态暂不可用 · " + home.containerError, true);
        }
        if (home != null && loading) loadingRow(body);
    }

    private void renderMonitoring() {
        LinearLayout gauges = ui.row();
        gauges.setGravity(Gravity.TOP);

        LinearLayout cpuCard = ui.card();
        ui.padding(cpuCard, 14, 14, 14, 14);
        cpuCard.setGravity(Gravity.CENTER_HORIZONTAL);
        ui.add(cpuCard, ui.one("处理器", 14, ui.ink, true));
        ui.gap(cpuCard, 10);
        cpuGauge = new Graphics.RingGauge(this, ui.cyan, ui.primary, ui.tint, ui.ink, ui.quiet);
        cpuCard.addView(cpuGauge, new LinearLayout.LayoutParams(ui.dp(96), ui.dp(96)));
        ui.gap(cpuCard, 8);
        cpuCard.addView(ui.one("实时负载", 12, ui.quiet, false), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));

        LinearLayout memCard = ui.card();
        ui.padding(memCard, 14, 14, 14, 14);
        memCard.setGravity(Gravity.CENTER_HORIZONTAL);
        ui.add(memCard, ui.one("内存", 14, ui.ink, true));
        ui.gap(memCard, 10);
        memoryGauge = new Graphics.RingGauge(this, 0xFF5EEAD4, ui.green, ui.greenBg, ui.ink, ui.quiet);
        memCard.addView(memoryGauge, new LinearLayout.LayoutParams(ui.dp(96), ui.dp(96)));
        ui.gap(memCard, 8);
        memoryDetailText = ui.one("—", 12, ui.quiet, false);
        memCard.addView(memoryDetailText, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));

        ui.weighted(gauges, cpuCard);
        ui.space(gauges, 10);
        ui.weighted(gauges, memCard);
        ui.add(body, gauges);
        ui.gap(body, 12);

        LinearLayout netCard = ui.card();
        ui.padding(netCard, 16, 14, 16, 14);
        LinearLayout netHead = ui.row();
        ui.weighted(netHead, ui.text("网络", 15, ui.ink, true));
        receiveRateText = ui.numeric("↓ —", 13, ui.primary, true);
        sendRateText = ui.numeric("↑ —", 13, ui.green, true);
        netHead.addView(receiveRateText, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        ui.space(netHead, 10);
        netHead.addView(sendRateText, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        ui.add(netCard, netHead);
        ui.gap(netCard, 6);
        networkWave = new Graphics.WaveChart(this, ui.cyan, ui.dark ? 0x4564D2FF : 0x3D32ADE6);
        netCard.addView(networkWave, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(66)));

        usageStatusText = ui.text("", 12, ui.quiet, false);
        ui.padding(usageStatusText, 0, 6, 0, 0);
        ui.add(netCard, usageStatusText);

        if (home == null || home.network == null || home.network.isEmpty()) {
            ui.gap(netCard, 8);
            ui.line(netCard);
            ui.gap(netCard, 8);
            String note = home == null ? "正在读取网口地址"
                    : home.networkError.isEmpty() ? "未发现有 IP 地址的网口" : "网口地址暂不可用 · " + home.networkError;
            ui.add(netCard, ui.text(note, 12, ui.quiet, false));
        } else {
            ui.gap(netCard, 8);
            ui.line(netCard);
            for (Nas.NetworkInterface link : home.network) {
                ui.gap(netCard, 8);
                LinearLayout row = ui.row();
                ui.weighted(row, ui.one(link.name, 13, ui.quiet, true));
                row.addView(ui.numeric(String.join(" · ", link.addresses), 13, ui.ink, true),
                        new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
                ui.add(netCard, row);
                if (!link.details.isEmpty()) {
                    ui.gap(netCard, 2);
                    ui.add(netCard, ui.one(link.details, 11, ui.faint, false));
                }
            }
        }
        ui.add(body, netCard);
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

        if (cpuGauge != null) cpuGauge.setProgress(cpu, cpu < 0 ? "—" : cpu + "%", "");
        if (memoryGauge != null) memoryGauge.setProgress(mem, mem < 0 ? "—" : mem + "%", "");
        if (memoryDetailText != null) {
            String memDetail = memUsed >= 0 && memTotal > 0 ? size(memUsed) + " / " + size(memTotal)
                    : memTotal > 0 ? "总内存 " + size(memTotal) : "内存明细待获取";
            memoryDetailText.setText(memDetail);
        }
        if (receiveRateText != null) receiveRateText.setText("↓ " + (receive < 0 ? "—" : size(receive) + "/s"));
        if (sendRateText != null) sendRateText.setText("↑ " + (send < 0 ? "—" : size(send) + "/s"));
        if (networkWave != null) networkWave.setSamples(networkSamples);
        if (usageStatusText != null) {
            String status = reading == null ? "正在读取处理器占用与网络速率" : reading.error;
            if (status.isEmpty() && cpu < 0 && mem < 0 && receive < 0 && send < 0) status = "DSM 暂未返回监控数据";
            usageStatusText.setText(status);
            usageStatusText.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
        }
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

        LinearLayout card = ui.card();
        ui.padding(card, 16, 14, 16, 14);
        long totalAll = 0, usedAll = 0;
        for (Nas.StorageVolume v : volumes) {
            if (v.totalBytes > 0 && v.freeBytes >= 0 && v.freeBytes <= v.totalBytes) {
                totalAll += v.totalBytes;
                usedAll += (v.totalBytes - v.freeBytes);
            }
        }
        LinearLayout header = ui.row();
        ui.weighted(header, ui.text("储存空间", 15, ui.ink, true));
        if (totalAll > 0) {
            header.addView(ui.numeric(size(usedAll) + " / " + size(totalAll), 13, ui.quiet, true),
                    new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        }
        ui.add(card, header);

        if (totalAll > 0) {
            ui.gap(card, 10);
            int[] palette = {ui.primary, ui.purple, ui.warm, ui.cyan};
            float[] ratios = new float[volumes.size()];
            int[] colors = new int[volumes.size()];
            for (int i = 0; i < volumes.size(); i++) {
                Nas.StorageVolume v = volumes.get(i);
                long used = (v.totalBytes > 0 && v.freeBytes >= 0 && v.freeBytes <= v.totalBytes)
                        ? (v.totalBytes - v.freeBytes) : 0;
                ratios[i] = (float) used / totalAll;
                colors[i] = v.healthy ? palette[i % palette.length] : ui.danger;
            }
            Graphics.StorageBar bar = new Graphics.StorageBar(this);
            bar.setSegments(ratios, colors, ui.fieldBg, ui.surfaceSolid);
            card.addView(bar, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(10)));
        }

        for (int index = 0; index < volumes.size(); index++) {
            ui.gap(card, index == 0 ? 12 : 8);
            Nas.StorageVolume volume = volumes.get(index);
            LinearLayout volRow = ui.row();
            View dot = new View(this);
            int[] palette = {ui.primary, ui.purple, ui.warm, ui.cyan};
            dot.setBackground(ui.round(volume.healthy ? palette[index % palette.length] : ui.danger, 4));
            volRow.addView(dot, new LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)));
            ui.space(volRow, 8);
            ui.weighted(volRow, ui.one(join(volume.name, volume.fileSystem), 13, ui.ink, true));
            if (volume.totalBytes > 0 && volume.freeBytes >= 0 && volume.freeBytes <= volume.totalBytes) {
                long used = volume.totalBytes - volume.freeBytes;
                int percent = (int) Math.round(100.0 * used / volume.totalBytes);
                volRow.addView(ui.numeric(percent + "% · 余 " + size(volume.freeBytes), 12, ui.quiet, false),
                        new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
                ui.space(volRow, 6);
            }
            volRow.addView(ui.pillBadge(volume.status, volume.healthy ? ui.green : ui.danger,
                    volume.healthy ? ui.greenBg : ui.dangerBg), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            ui.add(card, volRow);
        }

        if (!disks.isEmpty()) {
            ui.gap(card, 12);
            ui.line(card);
            ui.gap(card, 10);
            ui.add(card, ui.text("硬盘健康", 13, ui.quiet, true));
            ui.gap(card, 8);
            for (int i = 0; i < disks.size(); i += 2) {
                if (i > 0) ui.gap(card, 8);
                LinearLayout pair = ui.row();
                ui.weighted(pair, diskPill(disks.get(i)));
                ui.space(pair, 8);
                if (i + 1 < disks.size()) ui.weighted(pair, diskPill(disks.get(i + 1)));
                else pair.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
                ui.add(card, pair);
            }
        }
        ui.add(body, card);
        ui.gap(body, 12);
    }

    private View diskPill(Nas.DiskInfo disk) {
        LinearLayout pill = ui.row();
        pill.setBackground(ui.round(ui.fieldBg, 12));
        ui.padding(pill, 10, 8, 10, 8);
        pill.addView(ui.icon("disk", disk.healthy ? ui.green : ui.danger, .85f),
                new LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)));
        ui.space(pill, 6);
        ui.weighted(pill, ui.one(disk.name, 12, ui.ink, true));
        String badgeText = disk.temperatureC >= 0 ? disk.temperatureC + "°C" : disk.status;
        pill.addView(ui.numeric(badgeText, 12, disk.healthy ? ui.green : ui.danger, true),
                new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        return pill;
    }

    private void powerControlDialog() {
        List<SheetItem> items = new ArrayList<>();
        items.add(new SheetItem("refresh", "重启 NAS", false, false, () -> confirm("确认重启 NAS？",
                "将立即向 DSM 发送重启指令，当前所有文件传输与容器服务都会中断。", "重启", true,
                () -> mutate("正在发送重启指令…", () -> nas.powerControl(true), null, "DSM 已接受重启指令"))));
        items.add(new SheetItem("power", "关闭 NAS", true, false, () -> confirm("确认关机 NAS？",
                "将立即向 DSM 发送关机指令，当前所有文件传输与容器服务都会中断。", "关机", true,
                () -> mutate("正在发送关机指令…", () -> nas.powerControl(false), null, "DSM 已接受关机指令"))));
        showActionSheet("电源控制", "远程管理 NAS 电源状态", items);
    }

    private void renderFiles() {
        boolean inFolder = !folder.isEmpty();
        String title = starsOnly ? "收藏" : !search.isEmpty() ? "搜索" : inFolder ? lastSegment(folder) : "文件";
        ArrayList<View> tools = new ArrayList<>();
        tools.add(circleButton(starsOnly ? "star-fill" : "star", starsOnly ? "关闭收藏" : "打开收藏", () -> {
            starsOnly = !starsOnly;
            search = "";
            fetchFiles(false);
        }));
        if (inFolder && !starsOnly && search.isEmpty()) {
            tools.add(circleButton("sort", "文件排序", this::sortDialog));
            tools.add(circleButton("plus", "上传或新建", this::newFileDialog));
        }
        tools.add(circleButton("refresh", "刷新文件", this::refresh));
        pageHeader(title, "", tools.toArray(new View[0]));

        LinearLayout searchBar = ui.row();
        searchBar.setMinimumHeight(ui.dp(44));
        ui.padding(searchBar, 14, 8, 12, 8);
        searchBar.setBackground(ui.glassDrawable(22));
        ui.elevate(searchBar, 3);
        searchBar.addView(ui.icon("search", ui.quiet, .80f), new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
        ui.space(searchBar, 8);
        ui.weighted(searchBar, ui.one(search.isEmpty() ? "搜索共享文件夹或文件" : "搜索：" + search, 14,
                search.isEmpty() ? ui.faint : ui.ink, !search.isEmpty()));
        if (!search.isEmpty()) {
            View clear = ui.icon("close", ui.quiet, .75f);
            clear.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
            ui.tappable(clear, Color.TRANSPARENT, 0, 12, () -> { search = ""; fetchFiles(false); });
            searchBar.addView(clear, new LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)));
        }
        ui.tappable(searchBar, ui.glassDrawable(22), 22, this::searchDialog);
        ui.add(body, searchBar);
        ui.gap(body, 12);

        if (inFolder || starsOnly || !search.isEmpty()) {
            renderBreadcrumbs();
            ui.gap(body, 12);
        }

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
            if (saved.isEmpty()) emptyCard("star", "在文件菜单中添加收藏，方便下次快速打开");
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
                ui.gap(body, 12);
                if (search.isEmpty()) ui.add(body, ui.button("加载更多", false, () -> fetchFiles(true)));
                else callout(body, "已显示前 200 条结果，可缩小搜索范围查找其他文件。", false);
            }
        }
    }

    private void renderBreadcrumbs() {
        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        hScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = ui.row();
        addCrumb(row, "共享目录", folder.isEmpty() && !starsOnly && search.isEmpty(), () -> {
            starsOnly = false;
            search = "";
            openFolder("");
        });
        if (!folder.isEmpty()) {
            String[] parts = folder.split("/");
            StringBuilder acc = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].isEmpty()) continue;
                acc.append('/').append(parts[i]);
                String target = acc.toString();
                boolean current = i == parts.length - 1 && !starsOnly && search.isEmpty();
                row.addView(ui.text(" › ", 13, ui.faint, false));
                addCrumb(row, parts[i], current, () -> {
                    starsOnly = false;
                    search = "";
                    openFolder(target);
                });
            }
        }
        if (starsOnly) {
            row.addView(ui.text(" › ", 13, ui.faint, false));
            addCrumb(row, "收藏", true, () -> { });
        } else if (!search.isEmpty()) {
            row.addView(ui.text(" › ", 13, ui.faint, false));
            addCrumb(row, "搜索结果", true, () -> { });
        }
        hScroll.addView(row);
        ui.add(body, hScroll);
    }

    private void addCrumb(LinearLayout row, String label, boolean current, Runnable action) {
        TextView tv = ui.one(label, 13, current ? ui.ink : ui.primary, current);
        ui.padding(tv, 8, 5, 8, 5);
        if (!current) ui.tappable(tv, Color.TRANSPARENT, 0, 10, action);
        else tv.setBackground(ui.round(ui.fieldBg, 10));
        row.addView(tv, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
    }

    private static String lastSegment(String path) {
        int idx = path.lastIndexOf('/');
        return idx >= 0 && idx < path.length() - 1 ? path.substring(idx + 1) : path;
    }

    private void renderCopyPlan() {
        CopyPlan plan = copyPlan;
        LinearLayout card = ui.card();
        ui.padding(card, 14, 14, 14, 14);
        ui.add(card, ui.text((plan.move ? "移动 " : "复制 ") + plan.source.name, 15, ui.ink, true));
        ui.gap(card, 4);
        ui.add(card, ui.text("浏览至目标文件夹后在此确认，遇到同名项目保留原文件。", 13, ui.quiet, false));
        ui.gap(card, 10);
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
            if (index > 0) ui.insetLine(card, 64);
            Nas.Entry entry = entries.get(index);
            String details;
            if (showPath) details = entry.path;
            else if (shares) details = "共享文件夹";
            else details = join(entry.folder ? "文件夹" : size(entry.size), date(entry.modified));
            fileRow(card, entry, details, true, () -> {
                if (entry.folder) openFolder(entry.path);
                else preview(entry);
            });
        }
        ui.add(body, card);
    }

    private void fileRow(LinearLayout card, Nas.Entry entry, String details, boolean menu, Runnable action) {
        LinearLayout row = ui.row();
        LinearLayout content = ui.row();
        content.setMinimumHeight(ui.dp(62));
        ui.padding(content, 14, 8, menu ? 2 : 14, 8);
        ui.tappable(content, Color.TRANSPARENT, 0, 14, action);
        if (menu) content.setOnLongClickListener(ignored -> { fileMenu(entry); return true; });
        content.addView(new Graphics.AppleFileIcon(this, entry.folder, entry.name, ui.dark),
                new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        ui.space(content, 10);
        LinearLayout info = ui.vertical();
        ui.add(info, ui.one(entry.name, 15, ui.ink, true));
        if (!details.isEmpty()) {
            ui.gap(info, 3);
            ui.add(info, ui.one(details, 12, ui.quiet, false));
        }
        ui.weighted(content, info);
        if (!menu) content.addView(ui.icon("chevron", ui.faint, .65f),
                new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
        ui.weighted(row, content);
        if (menu) ui.iconButton(row, "dots", entry.name + " 的更多操作", Color.TRANSPARENT, () -> fileMenu(entry));
        ui.add(card, row);
    }

    private void searchDialog() {
        LinearLayout form = form();
        EditText input = input(form, "文件名", "可用 * 和 ? 匹配", PLAIN, search);
        String scope = folder.isEmpty() ? "搜索所有可访问的共享文件夹" : "搜索 " + folder + " 及其子目录";
        ui.gap(form, 8);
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
        List<SheetItem> items = new ArrayList<>();
        for (int i = 0; i < choices.length; i++) {
            final int index = i;
            items.add(new SheetItem("sort", choices[i], false, i == current, () -> {
                sort = index == 2 ? "mtime" : index == 3 ? "size" : "name";
                descending = index > 0;
                fetchFiles(false);
            }));
        }
        showActionSheet("文件排序", "", items);
    }

    private void newFileDialog() {
        if (folder.isEmpty() || busy) return;
        List<SheetItem> items = new ArrayList<>();
        items.add(new SheetItem("upload", "上传文件", false, false, this::chooseUpload));
        items.add(new SheetItem("folder", "新建文件夹", false, false, () -> nameDialog("新建文件夹", "", name -> {
            String target = folder;
            mutate("正在创建…", () -> nas.mkdir(target, name), null, "文件夹已创建");
        })));
        showActionSheet("添加到当前文件夹", folder, items);
    }

    private void fileMenu(Nas.Entry entry) {
        List<SheetItem> items = new ArrayList<>();
        items.add(new SheetItem(entry.folder ? "folder" : "eye", entry.folder ? "打开文件夹" : "预览文件", false, false, () -> {
            if (entry.folder) openFolder(entry.path); else preview(entry);
        }));
        if (!entry.folder) items.add(new SheetItem("download", "下载到手机", false, false, () -> chooseDownload(entry)));
        boolean starred = stars.contains(starId(entry));
        items.add(new SheetItem(starred ? "star-fill" : "star", starred ? "取消收藏" : "添加收藏", false, false, () -> {
            if (starred) stars.remove(starId(entry));
            else stars.add(starId(entry));
            saveStars();
            if (starsOnly) render(scroll.getScrollY());
            toast(starred ? "已取消收藏" : "已添加收藏");
        }));
        if (!demo) items.add(new SheetItem("share", "创建分享链接", false, false, () -> shareDialog(entry)));
        if (!DemoNas.parent(entry.path).isEmpty()) {
            items.add(new SheetItem("edit", "重命名", false, false, () -> nameDialog("重命名", entry.name, name -> {
                if (entry.name.equals(name)) return;
                mutate("正在重命名…", () -> nas.rename(entry, name),
                        () -> moveStar(entry.path, DemoNas.parent(entry.path) + "/" + name), "重命名完成");
            })));
            items.add(new SheetItem("copy", "复制到…", false, false, () -> planCopy(entry, false)));
            items.add(new SheetItem("move", "移动到…", false, false, () -> planCopy(entry, true)));
            items.add(new SheetItem("trash", "删除", true, false, () -> confirm("删除项目",
                    (entry.folder ? "将请求 NAS 删除文件夹及其内容：" : "将请求 NAS 删除文件：") + entry.name,
                    "删除", true, () -> mutate("正在删除…", () -> nas.delete(entry),
                            () -> moveStar(entry.path, null), "删除完成"))));
        }
        showActionSheet(entry.name, entry.folder ? "文件夹" : size(entry.size), items);
    }

    private void planCopy(Nas.Entry entry, boolean move) {
        copyPlan = new CopyPlan(entry, move);
        if (starsOnly || !search.isEmpty()) openFolder("");
        else render(0);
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
        ui.gap(form, 12);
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
        LinearLayout content = ui.vertical();
        TextView text = ui.text(url, 14, ui.primary, false);
        text.setTextIsSelectable(true);
        ui.add(content, text);
        ui.gap(content, 16);
        LinearLayout actions = ui.row();
        final Dialog[] holder = new Dialog[1];
        ui.weighted(actions, ui.button("复制链接", false, () -> {
            copyText("分享链接", url);
            if (holder[0] != null) holder[0].dismiss();
        }));
        ui.space(actions, 8);
        ui.weighted(actions, ui.button("分享", true, () -> {
            if (holder[0] != null) holder[0].dismiss();
            Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
            startActivity(Intent.createChooser(intent, "分享链接"));
        }));
        ui.add(content, actions);
        holder[0] = showModalCard("分享链接已创建", content, true);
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
            LinearLayout content = ui.vertical();
            ui.add(content, ui.text(details, 14, ui.quiet, false));
            ui.gap(content, 16);
            LinearLayout actions = ui.row();
            final Dialog[] holder = new Dialog[1];
            if (entry.size <= cap) {
                ui.weighted(actions, ui.button("其他应用", false, () -> {
                    if (holder[0] != null) holder[0].dismiss();
                    Nas requested = nas;
                    operation("正在准备文件…", () -> prepare(requested, entry, cap, false, false, false),
                            this::openWith);
                }));
                ui.space(actions, 8);
            }
            ui.weighted(actions, ui.button("下载", true, () -> {
                if (holder[0] != null) holder[0].dismiss();
                chooseDownload(entry);
            }));
            ui.add(content, actions);
            holder[0] = showModalCard(entry.name, content, true);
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
        int heightDp = Math.max(150, Math.min(getResources().getConfiguration().screenHeightDp - 260, 520));
        view.setMaxHeight(ui.dp(heightDp));
        view.setImageBitmap(bitmap);
        return view;
    }

    private void showImage(Nas.Entry entry, Bitmap bitmap) {
        LinearLayout content = ui.vertical();
        ImageView image = previewImage(bitmap);
        image.setContentDescription(entry.name);
        ui.add(content, image);
        ui.gap(content, 16);
        final Dialog[] holder = new Dialog[1];
        ui.add(content, ui.button("下载到手机", true, () -> {
            if (holder[0] != null) holder[0].dismiss();
            chooseDownload(entry);
        }));
        holder[0] = showModalCard(entry.name, content, true);
    }

    private void showPdf(Nas.Entry entry, Preview prepared) {
        LinearLayout content = ui.vertical();
        ImageView image = previewImage(prepared.bitmap);
        image.setContentDescription(entry.name);
        ui.add(content, image);
        ui.gap(content, 12);
        LinearLayout pager = ui.row();
        TextView label = ui.numeric("1 / " + prepared.pages, 13, ui.quiet, true);
        label.setGravity(Gravity.CENTER);
        final int[] selected = {0};
        final Dialog[] holder = new Dialog[1];
        Result<Integer> turn = target -> {
            if (busy || target < 0 || target >= prepared.pages) return;
            operation("正在读取 PDF…", () -> pdfPage(prepared.local, target), frame -> {
                if (holder[0] == null || !holder[0].isShowing()) return;
                selected[0] = target;
                image.setImageBitmap(frame.bitmap);
                label.setText((target + 1) + " / " + frame.count);
            });
        };
        ui.weighted(pager, ui.button("上一页", false, () -> turn.accept(selected[0] - 1)));
        ui.weighted(pager, label);
        ui.weighted(pager, ui.button("下一页", false, () -> turn.accept(selected[0] + 1)));
        ui.add(content, pager);
        ui.gap(content, 10);
        LinearLayout actions = ui.row();
        ui.weighted(actions, ui.button("其他应用", false, () -> {
            if (holder[0] != null) holder[0].dismiss();
            openWith(prepared);
        }));
        ui.space(actions, 8);
        ui.weighted(actions, ui.button("下载", true, () -> {
            if (holder[0] != null) holder[0].dismiss();
            chooseDownload(entry);
        }));
        ui.add(content, actions);
        holder[0] = showModalCard(entry.name, content, true);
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
        ArrayList<View> tools = new ArrayList<>();
        if (dockerSection == IMAGES && nas.dockerImagesAvailable()) {
            tools.add(circleButton("plus", "拉取镜像", this::pullImageDialog));
        }
        tools.add(circleButton("refresh", "刷新容器", this::refresh));
        pageHeader("容器", "Container Manager / Docker", tools.toArray(new View[0]));

        ArrayList<String> segLabels = new ArrayList<>();
        ArrayList<Integer> segSections = new ArrayList<>();
        segLabels.add("容器");
        segSections.add(CONTAINERS);
        if (nas.dockerImagesAvailable()) {
            segLabels.add("本地镜像");
            segSections.add(IMAGES);
        }
        if (nas.dockerProjectsAvailable()) {
            segLabels.add("Compose");
            segSections.add(PROJECTS);
        }
        if (segLabels.size() > 1) {
            int activeSeg = Math.max(0, segSections.indexOf(dockerSection));
            ui.add(body, ui.segmented(segLabels.toArray(new String[0]), activeSeg,
                    idx -> openDockerSection(segSections.get(idx))));
            ui.gap(body, 14);
        }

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
        LinearLayout filter = ui.row();
        String[] filterLabels = {"全部", "运行中", "已停止"};
        int[] filterCounts = {containers.size(), running, stopped};
        for (int i = 0; i < filterLabels.length; i++) {
            String opt = filterLabels[i];
            if (i > 0) ui.space(filter, 6);
            ui.chip(filter, opt + " (" + filterCounts[i] + ")", dockerFilter.equals(opt),
                    () -> { dockerFilter = opt; render(0); });
        }
        ui.weighted(filter, new View(this));
        filter.addView(circleButton("search", "搜索容器", this::dockerSearchDialog));
        ui.add(body, filter);
        if (!dockerSearch.isEmpty()) {
            ui.gap(body, 8);
            LinearLayout activeSearch = ui.row();
            ui.chip(activeSearch, "筛选: " + dockerSearch + " ×", true, () -> { dockerSearch = ""; render(0); });
            ui.add(body, activeSearch);
        }
        ui.gap(body, 12);

        int visible = 0;
        String query = dockerSearch.toLowerCase(Locale.ROOT);
        LinearLayout list = ui.card();
        for (Nas.Container item : containers) {
            if (!dockerFilter.equals("全部")
                    && !(dockerFilter.equals("运行中") && item.running)
                    && !(dockerFilter.equals("已停止") && item.status.equals("已停止"))) continue;
            if (!query.isEmpty() && !item.name.toLowerCase(Locale.ROOT).contains(query)
                    && !item.image.toLowerCase(Locale.ROOT).contains(query)) continue;
            if (visible++ > 0) ui.insetLine(list, 64);
            LinearLayout row = ui.row();
            row.setMinimumHeight(ui.dp(66));
            ui.padding(row, 14, 10, 14, 10);
            row.addView(ui.squircle("box", item.running ? 0xFF3A9BFF : 0xFF8E8E93, item.running ? 0xFF0066EE : 0xFF636366),
                    new LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)));
            ui.space(row, 12);
            LinearLayout info = ui.vertical();
            ui.add(info, ui.one(item.name, 15, ui.ink, true));
            ui.gap(info, 3);
            ui.add(info, ui.one(item.image, 12, ui.quiet, false));
            ui.weighted(row, info);
            ui.space(row, 6);
            boolean isStopped = item.status.equals("已停止");
            row.addView(ui.pillBadge(item.status, item.running ? ui.green : isStopped ? ui.warm : ui.quiet,
                    item.running ? ui.greenBg : isStopped ? ui.warmBg : ui.fieldBg),
                    new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            ui.space(row, 4);
            row.addView(ui.icon("chevron", ui.faint, .65f), new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
            ui.tappable(row, Color.TRANSPARENT, 0, 14, () -> containerDialog(item));
            ui.add(list, row);
        }
        if (visible == 0) emptyCard("box", "当前筛选条件下没有容器");
        else ui.add(body, list);
    }

    private void renderImages() {
        if (loading || !error.isEmpty() || images.isEmpty()) {
            availability("没有找到本地镜像，点击右上角 + 可拉取镜像。", "layers");
            return;
        }
        LinearLayout filter = ui.row();
        ui.chip(filter, dockerSearch.isEmpty() ? "筛选镜像" : "筛选: " + dockerSearch, !dockerSearch.isEmpty(), this::dockerSearchDialog);
        if (!dockerSearch.isEmpty()) {
            ui.space(filter, 6);
            ui.chip(filter, "清除", false, () -> { dockerSearch = ""; render(0); });
        }
        ui.add(body, filter);
        ui.gap(body, 12);

        String query = dockerSearch.toLowerCase(Locale.ROOT);
        int visible = 0;
        LinearLayout list = ui.card();
        for (int index = 0; index < images.size(); index++) {
            String image = images.get(index);
            if (!query.isEmpty() && !image.toLowerCase(Locale.ROOT).contains(query)) continue;
            if (visible++ > 0) ui.insetLine(list, 64);
            LinearLayout row = ui.row();
            row.setMinimumHeight(ui.dp(58));
            ui.padding(row, 14, 8, 14, 8);
            row.addView(ui.squircle("layers", 0xFF7B61FF, 0xFF5856D6), new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));
            ui.space(row, 12);
            ui.weighted(row, ui.one(image, 14, ui.ink, true));
            ui.space(row, 6);
            row.addView(ui.icon("chevron", ui.faint, .65f), new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
            ui.tappable(row, Color.TRANSPARENT, 0, 14, () -> imageDialog(image));
            ui.add(list, row);
        }
        if (visible == 0) emptyCard("layers", "没有匹配的本地镜像");
        else ui.add(body, list);
    }

    private void dockerSearchDialog() {
        LinearLayout form = form();
        EditText query = input(form, "搜索名称或镜像", "留空显示全部", PLAIN, dockerSearch);
        ui.gap(form, 16);
        LinearLayout actions = ui.row();
        final Dialog[] holder = new Dialog[1];
        ui.weighted(actions, ui.button("清除", false, () -> {
            dockerSearch = "";
            if (holder[0] != null) holder[0].dismiss();
            render(0);
        }));
        ui.space(actions, 8);
        ui.weighted(actions, ui.button("确定", true, () -> {
            dockerSearch = value(query).trim();
            if (holder[0] != null) holder[0].dismiss();
            render(0);
        }));
        ui.add(form, actions);
        holder[0] = showModalCard("筛选容器与镜像", form, true);
    }

    private void imageDialog(String image) {
        List<SheetItem> items = new ArrayList<>();
        items.add(new SheetItem("copy", "复制镜像名称", false, false, () -> copyText("镜像名称", image)));
        items.add(new SheetItem("trash", "删除镜像", true, false, () -> confirm("删除镜像",
                "确认删除镜像 “" + image + "”？正在被容器使用的镜像无法删除。", "删除", true,
                () -> mutate("正在删除镜像…", () -> nas.deleteImage(image), null, "已删除镜像"))));
        showActionSheet(image, "本地镜像", items);
    }

    private void openDockerSection(int section) {
        if (dockerSection != section) { dockerSection = section; fetchDocker(); }
    }

    private void pullImageDialog() {
        LinearLayout form = form();
        EditText repository = input(form, "镜像仓库", "例如 library/nginx", ADDRESS, "");
        ui.gap(form, 10);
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
            if (index > 0) ui.insetLine(list, 64);
            Nas.Project project = projects.get(index);
            String summary = project.services.isEmpty() ? project.status
                    : project.status + " · " + project.services.size() + " 个服务";
            squircleRow(list, "layers", project.running ? 0xFF34C759 : 0xFF8E8E93,
                    project.running ? 0xFF1F9D42 : 0xFF636366, project.name, summary, "",
                    () -> projectDialog(project));
        }
        ui.add(body, list);
    }

    private void projectDialog(Nas.Project project) {
        LinearLayout form = ui.vertical();
        addDetailItem(form, "状态", project.status);
        if (!project.path.isEmpty()) addDetailItem(form, "路径", project.path);
        if (!project.services.isEmpty()) addDetailItem(form, "包含服务", String.join("\n", project.services));
        if (project.controllable) {
            ui.gap(form, 8);
            String label = project.running ? "停止项目" : "启动项目";
            final Dialog[] holder = new Dialog[1];
            ui.add(form, ui.button(label, !project.running, () -> {
                if (holder[0] != null) holder[0].dismiss();
                String action = project.running ? "停止" : "启动";
                confirm(action + " Compose 项目",
                        "确认" + action + " “" + project.name + "”及其关联服务？",
                        action, project.running,
                        () -> mutate("正在" + action + "项目…", () -> nas.controlProject(project, !project.running),
                                null, "DSM 已接受" + action + "请求"));
            }));
            holder[0] = showModalCard(project.name, form, true);
        } else {
            showModalCard(project.name, form, true);
        }
    }

    private void containerDialog(Nas.Container item) {
        List<SheetItem> items = new ArrayList<>();
        items.add(new SheetItem("info", "容器详情", false, false, () -> {
            Nas client = nas;
            operation("正在读取容器详情…", () -> client.containerDetail(item),
                    detail -> showContainerDetailDialog(item, detail));
        }));
        items.add(new SheetItem("terminal", "查看日志", false, false, () -> openLogs(item, 160)));
        if (item.controllable) {
            if (item.running) {
                items.add(new SheetItem("refresh", "重启容器", false, false, () -> containerControl(item, "restart", "重启")));
                items.add(new SheetItem("stop", "停止容器", true, false, () -> containerControl(item, "stop", "停止")));
            } else {
                items.add(new SheetItem("play", "启动容器", false, false, () -> containerControl(item, "start", "启动")));
                items.add(new SheetItem("trash", "删除容器", true, false, () -> confirm("删除容器",
                        "确认永久删除已停止的容器 “" + item.name + "”？未持久化挂载的数据将会丢失。",
                        "删除", true, () -> mutate("正在删除容器…", () -> nas.deleteContainer(item), null, "已删除容器"))));
            }
        }
        showActionSheet(item.name + " · " + item.status, item.image, items);
    }

    private void showContainerDetailDialog(Nas.Container item, Nas.ContainerDetail detail) {
        LinearLayout form = ui.vertical();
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
        int maxHeight = Math.max(160, getResources().getConfiguration().screenHeightDp / 2);

        LinearLayout container = ui.vertical();
        container.addView(scroller, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(maxHeight)));
        ui.gap(container, 14);
        LinearLayout actions = ui.row();
        final Dialog[] holder = new Dialog[1];
        ui.weighted(actions, ui.button("查看日志", false, () -> {
            if (holder[0] != null) holder[0].dismiss();
            openLogs(item, 160);
        }));
        if (item.controllable) {
            ui.space(actions, 8);
            String actLabel = item.running ? "停止" : "启动";
            String actKey = item.running ? "stop" : "start";
            ui.weighted(actions, ui.button(actLabel, !item.running, () -> {
                if (holder[0] != null) holder[0].dismiss();
                containerControl(item, actKey, actLabel);
            }));
        }
        ui.add(container, actions);
        holder[0] = showModalCard(detail.name + " · 详情", container, true);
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
        LinearLayout form = ui.vertical();
        EditText filterInput = ui.field("搜索日志关键词", PLAIN);
        ui.add(form, filterInput);
        ui.gap(form, 6);
        TextView countLabel = ui.text("", 12, ui.quiet, false);
        ui.add(form, countLabel);
        ui.gap(form, 8);

        ScrollView scroller = new ScrollView(this);
        scroller.setBackground(ui.round(ui.fieldBg, 14));
        ui.padding(scroller, 10, 8, 10, 8);
        TextView logView = ui.text("", 12, ui.ink, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        scroller.addView(logView, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        int maxHeight = Math.max(140, getResources().getConfiguration().screenHeightDp * 2 / 5);
        form.addView(scroller, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(maxHeight)));
        ui.gap(form, 12);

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
        ui.gap(form, 8);
        ui.add(form, ui.button("导出分享", true, () -> {
            String content = value(filterInput).trim().isEmpty() ? rawLogs[0] : logView.getText().toString();
            if (content.isEmpty()) { toast("没有可导出的日志"); return; }
            Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, item.name + " 日志")
                    .putExtra(Intent.EXTRA_TEXT, content);
            try { startActivity(Intent.createChooser(share, "分享容器日志")); }
            catch (ActivityNotFoundException ex) { toast("找不到可分享文本的应用"); }
        }));
        showModalCard(item.name + " · 日志", form, true);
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
        else confirm(label + "容器", "确认" + label + " “" + item.name + "”？服务连接可能中断。", label,
                action.equals("stop"), perform);
    }

    private void renderSettings() {
        pageHeader("设置", "连接信息和应用外观");
        section("连接", "", null);
        LinearLayout connection = ui.card();
        squircleRow(connection, "nas", 0xFF3A9BFF, 0xFF0066EE,
                demo ? "演示服务器" : server.getHost(),
                demo ? "演示修改仅在本次会话中保留" : server.toString(), "", null);
        ui.insetLine(connection, 64);
        squircleRow(connection, "lock", 0xFF34C759, 0xFF1F9D42,
                demo ? "演示会话" : account,
                demo ? "可以直接体验文件与容器管理" : "DSM 账号 · " + server.getScheme().toUpperCase(Locale.ROOT), "", null);
        if (!demo) {
            ui.insetLine(connection, 64);
            squircleRow(connection, "external", 0xFF7B61FF, 0xFF5856D6,
                    "在浏览器打开 DSM", "管理其他群晖套件和系统设置", "", this::openDsm);
        }
        ui.add(body, connection);
        ui.gap(body, 16);

        section("应用", "", null);
        LinearLayout application = ui.card();
        String theme = prefs.getString("theme", "system");
        String themeLabel = "dark".equals(theme) ? "深色" : "light".equals(theme) ? "浅色" : "跟随系统";
        squircleRow(application, "settings", 0xFF6366F1, 0xFF4F46E5,
                "外观", "切换浅色或深色液态玻璃主题", themeLabel, this::themeDialog);
        ui.insetLine(application, 64);
        squircleRow(application, "info", 0xFF32ADE6, 0xFF007AFF,
                "连接帮助", "证书、两步验证和容器权限", "", this::connectionHelp);
        ui.add(body, application);
        ui.gap(body, 18);

        LinearLayout logoutCard = ui.card();
        TextView logoutText = ui.text(demo ? "退出演示" : "断开连接", 15, ui.danger, true);
        logoutText.setGravity(Gravity.CENTER);
        logoutText.setMinimumHeight(ui.dp(50));
        ui.tappable(logoutText, Color.TRANSPARENT, 0, 22, () -> logout(""));
        ui.add(logoutCard, logoutText);
        ui.add(body, logoutCard);

        ui.gap(body, 12);
        TextView version = ui.text("港湾 NAS · 1.0.2-beta.3", 12, ui.faint, false);
        version.setGravity(Gravity.CENTER);
        ui.add(body, version);
    }

    private void squircleRow(LinearLayout parent, String symbol, int bgStart, int bgEnd,
                             String label, String details, String trailing, Runnable action) {
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(64));
        ui.padding(row, 14, 9, 14, 9);
        row.addView(ui.squircle(symbol, bgStart, bgEnd), new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)));
        ui.space(row, 12);
        LinearLayout info = ui.vertical();
        ui.add(info, ui.one(label, 15, ui.ink, true));
        if (!details.isEmpty()) {
            ui.gap(info, 3);
            ui.add(info, ui.one(details, 12, ui.quiet, false));
        }
        ui.weighted(row, info);
        if (trailing != null && !trailing.isEmpty()) {
            ui.space(row, 6);
            row.addView(ui.one(trailing, 13, ui.quiet, false), new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        }
        if (action != null) {
            ui.space(row, 5);
            row.addView(ui.icon("chevron", ui.faint, .65f), new LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)));
            ui.tappable(row, Color.TRANSPARENT, 0, 14, action);
        }
        ui.add(parent, row);
    }

    private void themeDialog() {
        String value = prefs.getString("theme", "system");
        String[] values = {"system", "light", "dark"};
        String[] labels = {"跟随系统", "浅色", "深色"};
        int checked = value.equals("dark") ? 2 : value.equals("light") ? 1 : 0;
        List<SheetItem> items = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            items.add(new SheetItem("settings", labels[i], false, i == checked, () -> {
                prefs.edit().putString("theme", values[index]).apply();
                render(0);
            }));
        }
        showActionSheet("外观主题", "选择应用显示的主题风格", items);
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
        LinearLayout card = ui.solidCard();
        ui.padding(card, 20, 18, 20, 18);
        LinearLayout row = ui.row();
        row.addView(ui.spinner(), new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));
        ui.space(row, 12);
        progressText = ui.text(label, 15, ui.ink, true);
        ui.weighted(row, progressText);
        ui.add(card, row);

        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(card);
        dlg.setCancelable(false);
        Window window = dlg.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(dialogWidthPx(), WindowManager.LayoutParams.WRAP_CONTENT);
        }
        progressDialog = dlg;
        dlg.show();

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
                    else {
                        LinearLayout errBox = ui.vertical();
                        ui.add(errBox, ui.text(errorMessage(ex), 14, ui.quiet, false));
                        showModalCard("操作未完成", errBox, true);
                    }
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
        LinearLayout container = ui.vertical();
        ScrollView scroller = new ScrollView(this);
        scroller.setBackground(ui.round(ui.fieldBg, 14));
        ui.padding(scroller, 12, 10, 12, 10);
        TextView text = ui.text(contents, 13, ui.ink, false);
        if (download != null || title.endsWith("日志")) text.setTypeface(Typeface.MONOSPACE);
        text.setTextIsSelectable(true);
        scroller.addView(text, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        int maxHeight = Math.max(140, getResources().getConfiguration().screenHeightDp / 2);
        container.addView(scroller, new LinearLayout.LayoutParams(Ui.MATCH, ui.dp(maxHeight)));
        if (download != null) {
            ui.gap(container, 14);
            final Dialog[] holder = new Dialog[1];
            ui.add(container, ui.button("下载到手机", true, () -> {
                if (holder[0] != null) holder[0].dismiss();
                download.run();
            }));
            holder[0] = showModalCard(title, container, true);
        } else {
            showModalCard(title, container, true);
        }
    }

    private void showActionSheet(String title, String subtitle, List<SheetItem> items) {
        Dialog sheet = new Dialog(this);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout outer = ui.vertical();
        ui.padding(outer, 12, 0, 12, 14);

        LinearLayout card = ui.solidCard();
        LinearLayout handleWrap = ui.vertical();
        handleWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        ui.padding(handleWrap, 0, 10, 0, 4);
        View handle = new View(this);
        handle.setBackground(ui.round(ui.faint, 3));
        handleWrap.addView(handle, new LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)));
        ui.add(card, handleWrap);

        LinearLayout header = ui.vertical();
        ui.padding(header, 18, 6, 18, 12);
        ui.add(header, ui.one(title, 16, ui.ink, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            ui.gap(header, 2);
            ui.add(header, ui.one(subtitle, 12, ui.quiet, false));
        }
        ui.add(card, header);
        ui.line(card);

        for (int i = 0; i < items.size(); i++) {
            if (i > 0) ui.insetLine(card, 50);
            SheetItem item = items.get(i);
            LinearLayout row = ui.row();
            row.setMinimumHeight(ui.dp(52));
            ui.padding(row, 18, 10, 18, 10);
            int color = item.danger ? ui.danger : item.selected ? ui.primary : ui.ink;
            row.addView(ui.icon(item.icon, item.danger ? ui.danger : ui.primary, .82f),
                    new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));
            ui.space(row, 12);
            ui.weighted(row, ui.one(item.label, 15, color, item.selected));
            if (item.selected) {
                View dot = new View(this);
                dot.setBackground(ui.round(ui.primary, 4));
                row.addView(dot, new LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)));
            }
            ui.tappable(row, Color.TRANSPARENT, 0, 12, () -> {
                sheet.dismiss();
                item.action.run();
            });
            ui.add(card, row);
        }
        ui.add(outer, card);
        ui.gap(outer, 8);

        LinearLayout cancelCard = ui.solidCard();
        TextView cancel = ui.text("取消", 15, ui.primary, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinimumHeight(ui.dp(50));
        ui.tappable(cancel, Color.TRANSPARENT, 0, 22, sheet::dismiss);
        ui.add(cancelCard, cancel);
        ui.add(outer, cancelCard);

        sheet.setContentView(outer);
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(dialogWidthPx(), WindowManager.LayoutParams.WRAP_CONTENT);
            window.setDimAmount(ui.dark ? 0.62f : 0.35f);
        }
        sheet.show();
    }

    private Dialog showModalCard(String title, View content, boolean closeButton) {
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = ui.solidCard();
        ui.padding(card, 18, 16, 18, 18);
        LinearLayout header = ui.row();
        ui.weighted(header, ui.one(title, 17, ui.ink, true));
        if (closeButton) {
            ui.space(header, 8);
            View close = circleButton("close", "关闭", dlg::dismiss);
            header.addView(close);
        }
        ui.add(card, header);
        ui.gap(card, 12);
        ui.add(card, content);

        dlg.setContentView(card);
        Window window = dlg.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(dialogWidthPx(), WindowManager.LayoutParams.WRAP_CONTENT);
            window.setDimAmount(ui.dark ? 0.62f : 0.35f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dlg.show();
        return dlg;
    }

    private int dialogWidthPx() {
        int screenDp = getResources().getConfiguration().screenWidthDp;
        return ui.dp(Math.min(Math.max(280, screenDp - 24), 460));
    }

    private LinearLayout form() {
        return ui.vertical();
    }

    private void formDialog(String title, LinearLayout contents, String action, FormAction submit) {
        ScrollView scroller = new ScrollView(this);
        scroller.addView(contents, new ScrollView.LayoutParams(Ui.MATCH, Ui.WRAP));
        LinearLayout wrapper = ui.vertical();
        ui.add(wrapper, scroller);
        ui.gap(wrapper, 16);
        final Dialog[] holder = new Dialog[1];
        LinearLayout row = ui.row();
        ui.weighted(row, ui.button("取消", false, () -> { if (holder[0] != null) holder[0].dismiss(); }));
        ui.space(row, 8);
        ui.weighted(row, ui.button(action, true, () -> { if (holder[0] != null) submit.submit(holder[0]); }));
        ui.add(wrapper, row);
        holder[0] = showModalCard(title, wrapper, false);
    }

    private void confirm(String title, String message, String action, boolean danger, Runnable proceed) {
        LinearLayout content = ui.vertical();
        ui.add(content, ui.text(message, 14, ui.quiet, false));
        ui.gap(content, 16);
        final Dialog[] holder = new Dialog[1];
        LinearLayout row = ui.row();
        ui.weighted(row, ui.button("取消", false, () -> { if (holder[0] != null) holder[0].dismiss(); }));
        ui.space(row, 8);
        TextView confirmBtn = ui.text(action, 15, Ui.WHITE, true);
        confirmBtn.setGravity(Gravity.CENTER);
        confirmBtn.setMinimumHeight(ui.dp(48));
        ui.padding(confirmBtn, 16, 10, 16, 10);
        int bgColor = danger ? ui.danger : ui.primary;
        ui.tappable(confirmBtn, bgColor, 0, 16, () -> {
            if (holder[0] != null) holder[0].dismiss();
            proceed.run();
        });
        ui.weighted(row, confirmBtn);
        ui.add(content, row);
        holder[0] = showModalCard(title, content, false);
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
