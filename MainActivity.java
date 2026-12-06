package tech.jerron.rshell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    static final int BG = 0xFF05070F, PANEL = 0xFF121826, ACC = 0xFF2680FF, DIM = 0xFFAAB0C5, WHITE = 0xFFFFFFFF;
    static final String[] TABS = {"Shell", "Presets", "Recent", "Saved", "Apps", "Session"};

    // name, command, flags (r = needs root, b = needs reboot)
    static final String[][] PRESETS = {
        {"Unlock App Animation", "settings put system deviceLevelList v:1,c:3,g:3", "b"},
        {"Animations OFF", "settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0", ""},
        {"Animations 0.5x", "settings put global window_animation_scale 0.5; settings put global transition_animation_scale 0.5; settings put global animator_duration_scale 0.5", ""},
        {"Animations 1x (reset)", "settings put global window_animation_scale 1; settings put global transition_animation_scale 1; settings put global animator_duration_scale 1", ""},
        {"Show touches ON", "settings put system show_touches 1", ""},
        {"Show touches OFF", "settings put system show_touches 0", ""},
        {"Stay awake while charging", "svc power stayon true", ""},
        {"Battery info", "dumpsys battery", ""},
        {"Device info", "getprop ro.product.model; getprop ro.build.version.release; getprop ro.build.version.sdk; uname -a", ""},
        {"Memory info", "head -15 /proc/meminfo", ""},
        {"Top processes", "ps -A | head -40", ""},
        {"Screen size and density", "wm size; wm density", ""},
        {"Who am I", "id", ""},
        {"Root check (id as root)", "id", "r"},
        {"Reboot", "reboot", ""},
        {"Reboot to recovery", "reboot recovery", ""},
        {"Reboot to bootloader", "reboot bootloader", ""},
    };

    interface Pick { void on(int i); }

    SharedPreferences sp;
    FrameLayout body;
    LinearLayout shellView;
    TextView status, outView;
    ScrollView outScroll;
    EditText input;
    CheckBox cRoot, cBoot;
    Button[] tabBtns = new Button[TABS.length];
    ArrayList<String> recent, saved;
    StringBuilder session = new StringBuilder();
    StringBuilder outBuf = new StringBuilder();
    Handler ui = new Handler(Looper.getMainLooper());
    String curTab = "";
    boolean showSystem = false;
    volatile Process cur;

    final Shizuku.OnBinderReceivedListener recvL = () -> runOnUiThread(this::refresh);
    final Shizuku.OnBinderDeadListener deadL = () -> runOnUiThread(this::refresh);
    final Shizuku.OnRequestPermissionResultListener permL = (code, res) -> runOnUiThread(this::refresh);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("rshell", 0);
        recent = load("recent");
        saved = load("saved");
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.setFitsSystemWindows(true);

        TextView title = new TextView(this);
        SpannableString ss = new SpannableString("rSHELL");
        ss.setSpan(new ForegroundColorSpan(ACC), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(ss);
        title.setTextColor(WHITE);
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = tv("Command App  v1.0  by JerronTech", 11, DIM);
        root.addView(sub);

        status = tv("", 13, DIM);
        status.setPadding(0, dp(6), 0, dp(6));
        status.setOnClickListener(v -> statusTap());
        root.addView(status);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout bar = new LinearLayout(this);
        for (int i = 0; i < TABS.length; i++) {
            final String name = TABS[i];
            Button t = btn(name, false, v -> showTab(name));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            p.setMargins(0, 0, dp(6), 0);
            t.setLayoutParams(p);
            tabBtns[i] = t;
            bar.addView(t);
        }
        hs.addView(bar);
        root.addView(hs);

        body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        Shizuku.addBinderReceivedListenerSticky(recvL);
        Shizuku.addBinderDeadListener(deadL);
        Shizuku.addRequestPermissionResultListener(permL);

        buildShell();
        showTab("Shell");
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Shizuku.removeBinderReceivedListener(recvL);
        Shizuku.removeBinderDeadListener(deadL);
        Shizuku.removeRequestPermissionResultListener(permL);
    }

    // ---------- helpers ----------
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    GradientDrawable rr(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    TextView tv(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    Button btn(String text, boolean accent, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(WHITE);
        b.setBackground(rr(accent ? ACC : PANEL, 20));
        b.setOnClickListener(l);
        return b;
    }

    LinearLayout row(Button... bs) {
        LinearLayout r = new LinearLayout(this);
        for (Button b : bs) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 1);
            p.setMargins(dp(2), dp(6), dp(2), dp(6));
            b.setLayoutParams(p);
            r.addView(b);
        }
        return r;
    }

    EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF667085);
        e.setTextColor(WHITE);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextSize(14);
        e.setBackground(rr(PANEL, 12));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        return e;
    }

    ArrayList<String> load(String k) {
        ArrayList<String> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString(k, "[]"));
            for (int i = 0; i < a.length(); i++) l.add(a.getString(i));
        } catch (Exception e) { }
        return l;
    }

    void save(String k, List<String> l) {
        sp.edit().putString(k, new JSONArray(l).toString()).apply();
    }

    void copy(String s) {
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("rSHELL", s));
        toast("Copied");
    }

    // ---------- Shizuku ----------
    boolean ready() {
        try {
            return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    void refresh() {
        String s;
        int c;
        try {
            if (!Shizuku.pingBinder()) {
                s = "● Shizuku not running - tap to open Shizuku";
                c = 0xFFFF6B6B;
            } else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                s = "● Permission needed - tap to grant";
                c = 0xFFFFC857;
            } else {
                int u = Shizuku.getUid();
                s = "● Shizuku ready - " + (u == 0 ? "root (uid 0)" : "adb shell (uid " + u + ")");
                c = 0xFF4ADE80;
            }
        } catch (Throwable t) {
            s = "● Shizuku unavailable";
            c = 0xFFFF6B6B;
        }
        status.setText(s);
        status.setTextColor(c);
    }

    void statusTap() {
        try {
            if (Shizuku.pingBinder()) {
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(100);
                else refresh();
                return;
            }
        } catch (Throwable t) { }
        Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (i != null) startActivity(i);
        else toast("Install Shizuku first");
    }

    Process newProc(String cmd) throws Exception {
        Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        return (Process) m.invoke(null, new Object[]{new String[]{"sh", "-c", cmd}, null, null});
    }

    String runSync(String cmd) {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = newProc("(" + cmd + ") 2>&1");
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
            p.waitFor();
        } catch (Throwable t) {
            sb.append("Error: ").append(t.getCause() != null ? t.getCause() : t);
        }
        return sb.toString();
    }

    boolean guessRoot(String c) {
        return c.matches("(?s).*(^|[;&|]\\s*)(resetprop|magisk|mount|umount|setenforce|insmod)\\b.*");
    }

    boolean guessBoot(String c) {
        if (c.contains("reboot")) return false;
        return c.contains("deviceLevelList") || c.contains("resetprop") || c.matches("(?s).*setprop\\s+persist\\..*");
    }

    // ---------- run ----------
    void exec(String raw, boolean root, boolean boot) {
        final String cmd = raw.trim();
        if (cmd.isEmpty()) return;
        if (!ready()) {
            toast("Shizuku not ready");
            refresh();
            return;
        }
        if (!curTab.equals("Shell")) showTab("Shell");
        addRecent(cmd);
        final boolean needRoot = root || guessRoot(cmd);
        final boolean needBoot = boot || guessBoot(cmd);
        boolean wrap = needRoot && !cmd.matches("(?s)^su\\b.*");
        int uid = 2000;
        try { uid = Shizuku.getUid(); } catch (Throwable t) { }
        final String real = (wrap && uid != 0) ? "su -c '" + cmd.replace("'", "'\\''") + "'" : cmd;
        append("\n$ " + cmd + (needRoot ? "   [root]" : "") + (needBoot ? "   [reboot]" : "") + "\n");
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            int code = -1;
            try {
                Process p = newProc("(" + real + ") 2>&1");
                cur = p;
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String l;
                while ((l = r.readLine()) != null) {
                    final String line = l + "\n";
                    sb.append(line);
                    ui.post(() -> append(line));
                }
                code = p.waitFor();
            } catch (Throwable t) {
                final String m = "Error: " + (t.getCause() != null ? t.getCause() : t) + "\n";
                sb.append(m);
                ui.post(() -> append(m));
            }
            cur = null;
            final int rc = code;
            ui.post(() -> {
                append("[exit " + rc + "]\n");
                session.append("$ ").append(cmd).append("\n").append(sb).append("[exit ").append(rc).append("]\n\n");
                if (needBoot && rc == 0) askReboot();
            });
        }).start();
    }

    void askReboot() {
        new AlertDialog.Builder(this).setTitle("Reboot needed")
            .setMessage("This command needs a reboot to take effect. Reboot now?")
            .setPositiveButton("Reboot", (d, w) -> exec("reboot", false, false))
            .setNegativeButton("Later", null).show();
    }

    void append(String s) {
        outBuf.append(s);
        if (outBuf.length() > 60000) outBuf.delete(0, outBuf.length() - 50000);
        outView.setText(outBuf);
        outScroll.post(() -> outScroll.fullScroll(View.FOCUS_DOWN));
    }

    void addRecent(String c) {
        recent.remove(c);
        recent.add(0, c);
        while (recent.size() > 50) recent.remove(recent.size() - 1);
        save("recent", recent);
    }

    void openCmd(final String cmd, final boolean r, final boolean b) {
        new AlertDialog.Builder(this).setTitle("Run command?")
            .setMessage(cmd + (r ? "\n\nNeeds root" : "") + (b ? "\nNeeds reboot after" : ""))
            .setPositiveButton("Run", (d, w) -> exec(cmd, r, b))
            .setNeutralButton("Edit", (d, w) -> {
                input.setText(cmd);
                cRoot.setChecked(r);
                cBoot.setChecked(b);
                showTab("Shell");
            })
            .setNegativeButton("Cancel", null).show();
    }

    // ---------- tabs ----------
    void showTab(String t) {
        curTab = t;
        for (int i = 0; i < TABS.length; i++) tabBtns[i].setBackground(rr(TABS[i].equals(t) ? ACC : PANEL, 20));
        body.removeAllViews();
        switch (t) {
            case "Shell": body.addView(shellView); break;
            case "Presets": buildPresets(); break;
            case "Recent": buildRecent(); break;
            case "Saved": buildSaved(); break;
            case "Apps": buildApps(); break;
            default: buildSession();
        }
    }

    void buildShell() {
        shellView = new LinearLayout(this);
        shellView.setOrientation(LinearLayout.VERTICAL);
        shellView.setPadding(0, dp(8), 0, 0);

        input = edit("Enter shell command...");
        input.setMinLines(2);
        input.setMaxLines(5);
        input.setGravity(Gravity.TOP);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        shellView.addView(input);

        shellView.addView(row(
            btn("Run", true, v -> exec(input.getText().toString(), cRoot.isChecked(), cBoot.isChecked())),
            btn("Stop", false, v -> { Process p = cur; if (p != null) p.destroy(); }),
            btn("Save", false, v -> {
                String c = input.getText().toString().trim();
                if (c.isEmpty()) return;
                if (!saved.contains(c)) saved.add(0, c);
                save("saved", saved);
                toast("Saved");
            }),
            btn("Clear", false, v -> { outBuf.setLength(0); outView.setText(""); })));

        LinearLayout opts = new LinearLayout(this);
        cRoot = new CheckBox(this);
        cRoot.setText("Root");
        cRoot.setTextColor(WHITE);
        cBoot = new CheckBox(this);
        cBoot.setText("Needs reboot");
        cBoot.setTextColor(WHITE);
        opts.addView(cRoot);
        opts.addView(cBoot);
        shellView.addView(opts);

        outView = tv("", 12, 0xFFD6E4FF);
        outView.setTypeface(Typeface.MONOSPACE);
        outView.setTextIsSelectable(true);
        outView.setPadding(dp(10), dp(10), dp(10), dp(10));
        outScroll = new ScrollView(this);
        outScroll.setBackground(rr(PANEL, 12));
        outScroll.addView(outView);
        shellView.addView(outScroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    ListView list(final List<String> items, final Pick click, final Pick lng) {
        ListView lv = new ListView(this);
        lv.setDivider(new ColorDrawable(0xFF1E2535));
        lv.setDividerHeight(1);
        lv.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, items) {
            @Override
            public View getView(int p, View c, ViewGroup g) {
                TextView t = (TextView) super.getView(p, c, g);
                t.setTextColor(WHITE);
                t.setTextSize(14);
                t.setPadding(dp(8), dp(12), dp(8), dp(12));
                return t;
            }
        });
        lv.setOnItemClickListener((a, v, p, id) -> click.on(p));
        if (lng != null) lv.setOnItemLongClickListener((a, v, p, id) -> { lng.on(p); return true; });
        return lv;
    }

    void buildPresets() {
        final ArrayList<String> names = new ArrayList<>();
        for (String[] p : PRESETS) names.add(p[0] + "\n" + p[1]);
        body.addView(list(names, i -> openCmd(PRESETS[i][1], PRESETS[i][2].contains("r"), PRESETS[i][2].contains("b")), null));
    }

    void buildRecent() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.addView(row(btn("Clear recent", false, x -> { recent.clear(); save("recent", recent); showTab("Recent"); })));
        v.addView(list(recent, i -> openCmd(recent.get(i), false, false), null), new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(v);
    }

    void buildSaved() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.addView(row(btn("+ Save current command", true, x -> {
            String c = input.getText().toString().trim();
            if (c.isEmpty()) { toast("Shell input is empty"); return; }
            if (!saved.contains(c)) saved.add(0, c);
            save("saved", saved);
            showTab("Saved");
        })));
        v.addView(list(saved, i -> openCmd(saved.get(i), false, false), i -> {
            final String c = saved.get(i);
            new AlertDialog.Builder(this).setTitle("Delete saved command?").setMessage(c)
                .setPositiveButton("Delete", (d, w) -> { saved.remove(c); save("saved", saved); showTab("Saved"); })
                .setNegativeButton("Cancel", null).show();
        }), new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(v);
    }

    void buildApps() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, dp(8), 0, dp(8));
        final EditText f = edit("Filter apps");
        final CheckBox sys = new CheckBox(this);
        sys.setText("System");
        sys.setTextColor(WHITE);
        sys.setChecked(showSystem);
        top.addView(f, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(sys);
        v.addView(top);
        final FrameLayout holder = new FrameLayout(this);
        v.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1));
        final ArrayList<String> all = new ArrayList<>();

        final Runnable render = () -> {
            holder.removeAllViews();
            String q = f.getText().toString().toLowerCase();
            final ArrayList<String> sh = new ArrayList<>();
            for (String s : all) if (s.toLowerCase().contains(q)) sh.add(s);
            holder.addView(list(sh, i -> appActions(sh.get(i)), null));
        };
        f.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { render.run(); }
        });
        final Runnable loadApps = () -> {
            if (!ready()) { toast("Shizuku not ready"); return; }
            toast("Loading apps...");
            final boolean s = sys.isChecked();
            new Thread(() -> {
                String o = runSync("pm list packages " + (s ? "-s" : "-3"));
                final ArrayList<String> l = new ArrayList<>();
                for (String line : o.split("\n")) if (line.startsWith("package:")) l.add(line.substring(8).trim());
                Collections.sort(l);
                ui.post(() -> { all.clear(); all.addAll(l); render.run(); });
            }).start();
        };
        sys.setOnCheckedChangeListener((bv, c) -> { showSystem = c; loadApps.run(); });
        body.addView(v);
        loadApps.run();
    }

    void appActions(final String pkg) {
        final String[] names = {"Launch", "Force stop", "Clear data", "Disable", "Enable", "Uninstall (user 0)", "App info", "APK path"};
        final String[] cmds = {
            "monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1",
            "am force-stop " + pkg,
            "pm clear " + pkg,
            "pm disable-user --user 0 " + pkg,
            "pm enable " + pkg,
            "pm uninstall --user 0 " + pkg,
            "dumpsys package " + pkg + " | head -80",
            "pm path " + pkg};
        new AlertDialog.Builder(this).setTitle(pkg)
            .setItems(names, (d, i) -> openCmd(cmds[i], false, false)).show();
    }

    void buildSession() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.addView(row(
            btn("Copy all", true, x -> copy(session.toString())),
            btn("Clear session", false, x -> { session.setLength(0); showTab("Session"); })));
        TextView t = tv(session.length() == 0 ? "No commands run in this session yet." : session.toString(), 12, 0xFFD6E4FF);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(dp(10), dp(10), dp(10), dp(10));
        ScrollView sv = new ScrollView(this);
        sv.setBackground(rr(PANEL, 12));
        sv.addView(t);
        v.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(v);
    }
}
