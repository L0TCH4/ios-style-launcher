package com.example.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.inputmethod.EditorInfo;
import android.view.*;
import android.widget.*;
import java.text.Collator;
import java.text.Normalizer;
import java.util.*;

public class MainActivity extends Activity {
    private static final int COLS = 4, DOCK_MAX = 4;

    private static class App {
        String label, pkg, id;
        ComponentName component;
        Bitmap icon;
    }

    private final List<App> apps = new ArrayList<>();
    private Pager pager;
    private LinearLayout pages, dots, dock;
    private SharedPreferences prefs;

    private Dialog search;
    private GestureDetector swipe;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        pager = new Pager(this);
        pages = new LinearLayout(this);
        pager.addView(pages);
        root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));

        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        root.addView(dots, -1, dp(28));

        dock = new LinearLayout(this);
        GradientDrawable glass = new GradientDrawable();
        dock.setBackground(glass(32));
        TextView pill = new TextView(this);
        pill.setText("🔍 検索");
        pill.setTextColor(Color.WHITE);
        pill.setTextSize(13);
        pill.setPadding(dp(18), dp(6), dp(18), dp(6));
        pill.setBackground(glass(18));
        pill.setOnClickListener(v -> openSearch());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
        pp.gravity = Gravity.CENTER_HORIZONTAL;
        pp.bottomMargin = dp(10);
        root.addView(pill, pp);

        // 下スワイプでも検索を開く
        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null) return false;
                float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
                if (dy < dp(80) || dy < Math.abs(dx) * 2) return false;
                openSearch();
                return true;
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(92));
        lp.setMargins(dp(12), 0, dp(12), dp(12));
        root.addView(dock, lp);
        setContentView(root);

        pager.setOnScrollChangeListener((v, x, y, ox, oy) -> updateDots());
        pager.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) pager.post(this::render);
        });
    }

    @Override protected void onResume() {
        super.onResume();
        loadApps(); // インストールや削除を反映
        render();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (search != null) search.dismiss();
        pager.smoothScrollTo(0, 0); // ホームボタンで1ページ目へ
    }

    @Override public void onBackPressed() { }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (swipe.onTouchEvent(e)) e.setAction(MotionEvent.ACTION_CANCEL);
        return super.dispatchTouchEvent(e);
    }

    /** ガラス風の背景:上が明るいグラデーションと細い縁 */
    private GradientDrawable glass(int radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x40FFFFFF, 0x14FFFFFF});
        g.setCornerRadius(dp(radius));
        g.setStroke(Math.max(1, dp(1)), 0x66FFFFFF);
        return g;
    }

    private static String normalize(String t) {
        char[] c = Normalizer.normalize(t, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).toCharArray();
        for (int i = 0; i < c.length; i++)
            if (c[i] >= 'ぁ' && c[i] <= 'ゖ') c[i] += 0x60; // ひらがな→カタカナ
        return new String(c);
    }

    private void openSearch() {
        if (search != null && search.isShowing()) return;
        search = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(dp(16), dp(16), dp(16), 0);

        EditText input = new EditText(this);
        input.setHint("アプリを検索");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xAAFFFFFF);
        input.setSingleLine();
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackground(glass(22));
        input.setPadding(dp(18), dp(12), dp(18), dp(12));
        root.addView(input, -1, -2);

        List<App> found = new ArrayList<>(apps);
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return found.size(); }
            @Override public Object getItem(int i) { return found.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup parent) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(8), dp(8), dp(8), dp(8));
                ImageView icon = new ImageView(MainActivity.this);
                icon.setImageBitmap(found.get(i).icon);
                row.addView(icon, dp(48), dp(48));
                TextView t = new TextView(MainActivity.this);
                t.setText(found.get(i).label);
                t.setTextColor(Color.WHITE);
                t.setTextSize(16);
                t.setPadding(dp(14), 0, 0, 0);
                row.addView(t);
                return row;
            }
        };
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((l, v, i, id) -> launch(found.get(i)));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence t, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable t) {
                String q = normalize(t.toString().trim());
                found.clear();
                for (App app : apps)
                    if (normalize(app.label).contains(q)) found.add(app);
                adapter.notifyDataSetChanged();
            }
        });
        input.setOnEditorActionListener((v, action, event) -> {
            if (!found.isEmpty()) launch(found.get(0));
            return true;
        });

        search.setContentView(root);
        Window w = search.getWindow();
        w.setLayout(-1, -1);
        int tint = 0xB0101018; // ぼかしが使えない端末は暗めにして読みやすく
        if (Build.VERSION.SDK_INT >= 31 && getWindowManager().isCrossWindowBlurEnabled()) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams a = w.getAttributes();
            a.setBlurBehindRadius(dp(30));
            w.setAttributes(a);
            tint = 0x40101018;
        }
        w.setBackgroundDrawable(new ColorDrawable(tint));
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        input.requestFocus();
        search.show();
    }

    private void launch(App a) {
        if (search != null) search.dismiss();
        open(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(a.component)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
    }

    private void loadApps() {
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        apps.clear();
        for (ResolveInfo r : getPackageManager().queryIntentActivities(main, 0)) {
            if (r.activityInfo.packageName.equals(getPackageName())) continue;
            App a = new App();
            a.pkg = r.activityInfo.packageName;
            a.component = new ComponentName(a.pkg, r.activityInfo.name);
            a.id = a.component.flattenToString();
            a.label = r.loadLabel(getPackageManager()).toString();
            a.icon = squircle(r.loadIcon(getPackageManager()));
            apps.add(a);
        }
        Collator c = Collator.getInstance();
        apps.sort((x, y) -> c.compare(x.label, y.label));
    }

    private List<String> dockIds() {
        String saved = prefs.getString("dock", null);
        if (saved != null)
            return new ArrayList<>(Arrays.asList(saved.split(",")));
        // 初回は電話・メッセージ・ブラウザ・カメラ
        Intent[] wanted = {
            new Intent(Intent.ACTION_DIAL),
            new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        };
        List<String> ids = new ArrayList<>();
        for (Intent i : wanted) {
            ResolveInfo r = getPackageManager().resolveActivity(i, 0);
            if (r == null) continue;
            for (App a : apps)
                if (a.pkg.equals(r.activityInfo.packageName)) { ids.add(a.id); break; }
        }
        return ids;
    }

    private void render() {
        if (pager.getWidth() == 0) return;
        int current = pager.page();
        List<String> ids = dockIds();
        List<App> rest = new ArrayList<>(apps);
        dock.removeAllViews();
        for (String id : ids)
            for (App a : apps)
                if (a.id.equals(id) && rest.remove(a)) dock.addView(cell(a, false), new LinearLayout.LayoutParams(0, -1, 1));

        int rows = Math.max(1, pager.getHeight() / dp(100));
        int perPage = rows * COLS;
        pages.removeAllViews();
        for (int start = 0; start < rest.size(); start += perPage) {
            LinearLayout page = new LinearLayout(this);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setPadding(dp(8), 0, dp(8), 0);
            for (int r = 0; r < rows; r++) {
                LinearLayout row = new LinearLayout(this);
                for (int c = 0; c < COLS; c++) {
                    int n = start + r * COLS + c;
                    View v = n < rest.size() ? cell(rest.get(n), true) : new View(this);
                    row.addView(v, new LinearLayout.LayoutParams(0, -1, 1));
                }
                page.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
            }
            pages.addView(page, pager.getWidth(), pager.getHeight());
        }
        int target = Math.min(current, Math.max(0, pages.getChildCount() - 1));
        pager.post(() -> { pager.scrollTo(target * pager.getWidth(), 0); updateDots(); });
    }

    private void updateDots() {
        dots.removeAllViews();
        for (int i = 0; i < pages.getChildCount(); i++) {
            View d = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(i == pager.page() ? Color.WHITE : 0x66FFFFFF);
            d.setBackground(g);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(7), dp(7));
            p.setMargins(dp(4), 0, dp(4), 0);
            dots.addView(d, p);
        }
    }

    private View cell(App a, boolean showLabel) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        ImageView icon = new ImageView(this);
        icon.setImageBitmap(a.icon);
        box.addView(icon, dp(60), dp(60));
        if (showLabel) {
            TextView t = new TextView(this);
            t.setText(a.label);
            t.setTextColor(Color.WHITE);
            t.setTextSize(12);
            t.setShadowLayer(4, 0, 1, 0x99000000);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(2), dp(5), dp(2), 0);
            box.addView(t, -1, -2);
        }
        box.setContentDescription(a.label);
        box.setOnClickListener(v -> launch(a));
        box.setOnLongClickListener(v -> { menu(a); return true; });
        return box;
    }

    private void menu(App a) {
        List<String> ids = dockIds();
        ids.removeIf(id -> apps.stream().noneMatch(x -> x.id.equals(id)));
        boolean docked = ids.contains(a.id);
        String[] items = { docked ? "Dockから外す" : "Dockに追加", "アプリ情報", "アンインストール", "ホームアプリの設定" };
        new AlertDialog.Builder(this).setTitle(a.label).setItems(items, (d, which) -> {
            Uri uri = Uri.parse("package:" + a.pkg);
            if (which == 0) {
                if (docked) ids.remove(a.id);
                else if (ids.size() < DOCK_MAX) ids.add(a.id);
                else Toast.makeText(this, "Dockは4個までです", Toast.LENGTH_SHORT).show();
                prefs.edit().putString("dock", String.join(",", ids)).apply();
                render();
            } else if (which == 1) open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri));
            else if (which == 2) open(new Intent(Intent.ACTION_DELETE, uri));
            else open(new Intent(Settings.ACTION_HOME_SETTINGS));
        }).show();
    }

    private void open(Intent i) {
        try { startActivity(i); }
        catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "開けませんでした", Toast.LENGTH_SHORT).show();
        }
    }

    /** アイコンを角丸の連続曲線(スクワークル)で切り抜く */
    private Bitmap squircle(Drawable d) {
        int s = dp(60);
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Path p = new Path();
        float h = s / 2f;
        for (int i = 0; i < 360; i += 3) {
            double cos = Math.cos(Math.toRadians(i)), sin = Math.sin(Math.toRadians(i));
            float x = h + h * (float) (Math.signum(cos) * Math.pow(Math.abs(cos), 0.4));
            float y = h + h * (float) (Math.signum(sin) * Math.pow(Math.abs(sin), 0.4));
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.close();
        c.clipPath(p);
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            int m = s / 4;
            for (Drawable layer : new Drawable[]{a.getBackground(), a.getForeground()}) {
                if (layer == null) continue;
                layer.setBounds(-m, -m, s + m, s + m);
                layer.draw(c);
            }
        } else {
            c.drawColor(Color.WHITE);
            int m = s / 10;
            d.setBounds(m, m, s - m, s - m);
            d.draw(c);
        }
        return out;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
