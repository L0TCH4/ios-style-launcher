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
import android.util.TypedValue;
import android.view.inputmethod.EditorInfo;
import android.view.*;
import android.widget.*;
import java.text.Collator;
import java.text.Normalizer;
import java.util.*;

public class MainActivity extends Activity {
    private static final int ICON_BITMAP = 76;

    private static class App {
        String label, pkg, id;
        ComponentName component;
        Bitmap icon;
        List<App> members; // フォルダの中身(アプリならnull)
    }

    private final List<App> apps = new ArrayList<>();
    private Pager pager;
    private LinearLayout pages, dots, dock;
    private SharedPreferences prefs;

    private final List<App> items = new ArrayList<>(); // ホームに並ぶアプリとフォルダ
    private Dialog search, folder;
    private LinearLayout root;
    private View pill;
    private LinearLayout clockScreen;
    private TextClock date, time;
    private TextView clockButton;
    private String moving; // 移動中のアプリ
    private GestureDetector swipe;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        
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
        this.pill = pill;
        pill.setText("🔍 検索");
        pill.setTextColor(Color.WHITE);
        pill.setTextSize(13);
        pill.setPadding(dp(18), dp(6), dp(18), dp(6));
        pill.setBackground(glass(18));
        pill.setOnClickListener(v -> openSearch());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        buttons.addView(pill, pp);
        clockButton = new TextView(this);
        clockButton.setText("🕒");
        clockButton.setContentDescription("時計モード");
        clockButton.setPadding(dp(14), dp(6), dp(14), dp(6));
        clockButton.setOnClickListener(v -> setClockMode(true));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.leftMargin = dp(8);
        buttons.addView(clockButton, bp);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.bottomMargin = dp(10);
        root.addView(buttons, row);

        // 下スワイプでも検索を開く
        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null) return false;
                float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
                if (prefs.getBoolean("clock", false)) {
                    if (dy > -dp(80) || -dy < Math.abs(dx)) return false;
                    setClockMode(false);
                    return true;
                }
                if (!prefs.getBoolean("swipe", true)) return false;
                if (dy < dp(80) || dy < Math.abs(dx) * 2) return false;
                openSearch();
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                if (!prefs.getBoolean("clock", false)) return false;
                setClockMode(false);
                return true;
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(92));
        lp.setMargins(dp(12), 0, dp(12), dp(12));
        root.addView(dock, lp);
        clockScreen = new LinearLayout(this);
        clockScreen.setOrientation(LinearLayout.VERTICAL);
        clockScreen.setPadding(0, dp(64), 0, dp(24));
        date = new TextClock(this);
        date.setFormat12Hour("M月d日 EEEE");
        date.setFormat24Hour("M月d日 EEEE");
        date.setTextSize(20);
        date.setGravity(Gravity.CENTER);
        clockScreen.addView(date, -1, -2);
        time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("H:mm");
        time.setGravity(Gravity.CENTER);
        time.setIncludeFontPadding(false);
        time.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> paintClock());
        clockScreen.addView(time, -1, -2);
        clockScreen.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));
        TextView hint = new TextView(this);
        hint.setText("上にスワイプ / ダブルタップで戻る");
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(12);
        hint.setGravity(Gravity.CENTER);
        clockScreen.addView(hint, -1, -2);

        FrameLayout frame = new FrameLayout(this);
        frame.setFitsSystemWindows(true);
        frame.addView(root, -1, -1);
        frame.addView(clockScreen, -1, -1);
        setContentView(frame);

        pager.setOnScrollChangeListener((v, x, y, ox, oy) -> updateDots());
        pager.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) pager.post(this::render);
        });
    }

    @Override protected void onResume() {
        super.onResume();
        loadApps(); // インストールや削除を反映
        render();
        applyClock();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (search != null) search.dismiss();
        if (folder != null) folder.dismiss();
        pager.smoothScrollTo(0, 0); // ホームボタンで1ページ目へ
    }

    @Override public void onBackPressed() { }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (swipe.onTouchEvent(e)) e.setAction(MotionEvent.ACTION_CANCEL);
        return super.dispatchTouchEvent(e);
    }

    /** ガラス風の背景:上が明るいグラデーションと細い縁 */
    private GradientDrawable glass(int radius) {
        int rgb = new int[]{0xFFFFFF, 0x000000, 0x3D8BFF, 0xFF6FA8, 0x3DCC85}[prefs.getInt("tint", 0)];
        int alpha = prefs.getInt("glass", 25) * 255 / 100;
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{alpha << 24 | rgb, (alpha / 3) << 24 | rgb});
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
        frost(w);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        input.requestFocus();
        search.show();
    }

    private void frost(Window w) {
        int tint = 0xB0101018; // ぼかしが使えない端末は暗めにして読みやすく
        if (Build.VERSION.SDK_INT >= 31 && getWindowManager().isCrossWindowBlurEnabled()) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams p = w.getAttributes();
            p.setBlurBehindRadius(dp(prefs.getInt("blur", 30)));
            w.setAttributes(p);
            tint = 0x40101018;
        }
        w.setBackgroundDrawable(new ColorDrawable(tint));
    }

    private void launch(App a) {
        if (folder != null) folder.dismiss();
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
            a.label = prefs.getString("name_" + a.id,
                    r.loadLabel(getPackageManager()).toString());
            a.icon = squircle(r.loadIcon(getPackageManager()));
            apps.add(a);
        }
        Collator c = Collator.getInstance();
        apps.sort((x, y) -> c.compare(x.label, y.label));
        buildItems();
    }

    private void buildItems() {
        items.clear();
        List<App> loose = new ArrayList<>(apps);
        List<String> hidden = saved("hidden");
        for (String fid : saved("folders")) {
            if (fid.isEmpty()) continue;
            App f = new App();
            f.id = fid;
            f.label = prefs.getString("name_" + fid, "フォルダ");
            f.members = new ArrayList<>();
            for (String id : saved(fid))
                for (App x : apps)
                    if (x.id.equals(id) && loose.remove(x) && !hidden.contains(id)) f.members.add(x);
            if (f.members.isEmpty()) continue;
            f.icon = folderIcon(f.members);
            items.add(f);
        }
        items.addAll(loose);
        List<String> order = saved("order");
        Collator c = Collator.getInstance();
        items.sort((x, y) -> {
            int i = order.indexOf(x.id), j = order.indexOf(y.id);
            if (i < 0) i = Integer.MAX_VALUE;
            if (j < 0) j = Integer.MAX_VALUE;
            return i != j ? Integer.compare(i, j) : c.compare(x.label, y.label);
        });
    }

    private Bitmap folderIcon(List<App> members) {
        int s = dp(ICON_BITMAP), gap = s / 14, cell = (s - gap * 4) / 3;
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColor(0x66FFFFFF);
        c.drawRoundRect(0, 0, s, s, s / 4f, s / 4f, paint);
        paint.setColor(Color.BLACK); // アイコンは不透明で描く
        for (int i = 0; i < Math.min(9, members.size()); i++) {
            int x = gap + (i % 3) * (cell + gap), y = gap + (i / 3) * (cell + gap);
            c.drawBitmap(members.get(i).icon, null, new Rect(x, y, x + cell, y + cell), paint);
        }
        return out;
    }

    private void openFolder(App f) {
        folder = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        LinearLayout back = new LinearLayout(this);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(24), dp(24), dp(24), dp(24));
        back.setOnClickListener(v -> folder.dismiss()); // 外側タップで閉じる

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(glass(32));
        panel.setPadding(dp(12), dp(16), dp(12), dp(16));
        panel.setClickable(true);
        TextView title = new TextView(this);
        title.setText(f.label);
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER);
        panel.addView(title, -1, -2);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        int width = (getResources().getDisplayMetrics().widthPixels - dp(72)) / 3;
        for (App a : f.members) {
            View v = cell(a, true);
            v.setOnClickListener(x -> launch(a));
            v.setOnLongClickListener(x -> {
                new AlertDialog.Builder(this).setTitle(a.label)
                        .setItems(new String[]{"フォルダから出す"}, (d, w) -> {
                            List<String> ids = saved(f.id);
                            ids.remove(a.id);
                            save(f.id, ids);
                            folder.dismiss();
                            refresh();
                        }).show();
                return true;
            });
            grid.addView(v, width, dp(prefs.getInt("icon", 60) + 40));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(grid);
        panel.addView(scroll, -1, -2);
        back.addView(panel, -1, -2);
        folder.setContentView(back);
        folder.getWindow().setLayout(-1, -1);
        frost(folder.getWindow());
        folder.show();
    }

    private void refresh() {
        loadApps();
        render();
    }

    private void chooseFolder(App a) {
        List<App> folders = new ArrayList<>();
        for (App f : items) if (f.members != null) folders.add(f);
        String[] names = new String[folders.size() + 1];
        names[0] = "+ 新しいフォルダ";
        for (int i = 0; i < folders.size(); i++) names[i + 1] = folders.get(i).label;
        new AlertDialog.Builder(this).setTitle("フォルダに入れる").setItems(names, (d, which) -> {
            String fid = which == 0 ? "folder" + System.currentTimeMillis() : folders.get(which - 1).id;
            if (which == 0) {
                List<String> all = saved("folders");
                all.add(fid);
                save("folders", all);
            }
            List<String> members = saved(fid), docked = dockIds();
            members.add(a.id);
            save(fid, members);
            docked.remove(a.id);
            save("dock", docked);
            refresh();
            if (which == 0) for (App f : items) if (f.id.equals(fid)) rename(f);
        }).show();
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
        int cols = prefs.getInt("cols", 4), max = prefs.getInt("dockMax", 4);
        ((View) root.getParent()).setBackgroundColor(Color.argb(prefs.getInt("dim", 0) * 255 / 100, 0, 0, 0));
        pill.setVisibility(prefs.getBoolean("pill", true) ? View.VISIBLE : View.GONE);
        pill.setBackground(glass(18));
        dots.setVisibility(prefs.getBoolean("dots", true) ? View.VISIBLE : View.GONE);
        dock.setVisibility(max > 0 ? View.VISIBLE : View.GONE);
        dock.setBackground(glass(prefs.getInt("radius", 32)));
        dock.getLayoutParams().height = dp(prefs.getInt("icon", 60) + 32);
        List<String> hidden = saved("hidden");
        List<String> ids = dockIds();
        List<App> rest = new ArrayList<>(items);
        rest.removeIf(a -> hidden.contains(a.id));
        dock.removeAllViews();
        for (String id : ids)
            for (App a : items)
                if (a.id.equals(id) && dock.getChildCount() < max && rest.remove(a)) dock.addView(cell(a, false), new LinearLayout.LayoutParams(0, -1, 1));

        int rows = Math.max(1, pager.getHeight() / dp(prefs.getInt("icon", 60) + 40));
        int perPage = rows * cols;
        pages.removeAllViews();
        for (int start = 0; start < rest.size(); start += perPage) {
            LinearLayout page = new LinearLayout(this);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setPadding(dp(8), 0, dp(8), 0);
            for (int r = 0; r < rows; r++) {
                LinearLayout row = new LinearLayout(this);
                for (int c = 0; c < cols; c++) {
                    int n = start + r * cols + c;
                    View v = n < rest.size() ? cell(rest.get(n), prefs.getBoolean("labels", true)) : new View(this);
                    if (n >= rest.size()) v.setOnLongClickListener(x -> { openSettings(); return true; });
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
        int size = Math.min(dp(prefs.getInt("icon", 60)),
                getResources().getDisplayMetrics().widthPixels / prefs.getInt("cols", 4) - dp(8));
        box.addView(icon, size, size);
        if (showLabel) {
            TextView t = new TextView(this);
            t.setText(a.label);
            boolean black = prefs.getInt("labelColor", 0) == 1;
            t.setTextColor(black ? Color.BLACK : Color.WHITE);
            t.setTextSize(prefs.getInt("labelSize", 12));
            t.setShadowLayer(4, 0, 1, black ? 0x99FFFFFF : 0x99000000);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(2), dp(5), dp(2), 0);
            box.addView(t, -1, -2);
        }
        box.setContentDescription(a.label);
        box.setOnClickListener(v -> {
            if (moving != null) moveBefore(a);
            else if (a.members != null) openFolder(a);
            else launch(a);
        });
        box.setOnLongClickListener(v -> { menu(a); return true; });
        return box;
    }

    private List<String> saved(String key) {
        return new ArrayList<>(Arrays.asList(prefs.getString(key, "").split(",")));
    }

    private void save(String key, List<String> ids) {
        prefs.edit().putString(key, String.join(",", ids)).apply();
    }

    private void setClockMode(boolean on) {
        prefs.edit().putBoolean("clock", on).apply();
        applyClock();
    }

    private void applyClock() {
        boolean on = prefs.getBoolean("clock", false);
        // INVISIBLEならレイアウトの大きさは変わらない
        root.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        clockScreen.setVisibility(on ? View.VISIBLE : View.GONE);
        int font = prefs.getInt("clockFont", 0);
        Typeface face = Typeface.create(
                new String[]{"sans-serif-thin", "sans-serif", "serif"}[font],
                font == 1 ? Typeface.BOLD : Typeface.NORMAL);
        time.setTypeface(face);
        time.setTextSize(TypedValue.COMPLEX_UNIT_DIP, prefs.getInt("clockSize", 104));
        date.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        date.setTextColor(clockColor());
        time.setTextColor(clockColor());
        date.setShadowLayer(8, 0, 2, 0x66000000);
        paintClock();
    }

    private int clockColor() {
        return new int[]{0xFFFFFFFF, 0xFFFFC1D9, 0xFFBBDDFF, 0xFFFFE3A3, 0xFF111111}
                [prefs.getInt("clockColor", 0)];
    }

    /** 下に向かって透けるガラス風の文字 */
    private void paintClock() {
        int color = clockColor();
        time.getPaint().setShader(new LinearGradient(0, 0, 0, Math.max(1, time.getHeight()),
                color, color & 0x99FFFFFF, Shader.TileMode.CLAMP));
        time.invalidate();
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) applyClock();
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private void moveBefore(App target) {
        List<String> order = new ArrayList<>(), docked = dockIds();
        for (App a : items) order.add(a.id);
        // Dock内どうしならDockの順番を入れ替える
        List<String> list = docked.contains(moving) && docked.contains(target.id) ? docked : order;
        if (!moving.equals(target.id) && list.remove(moving)) {
            list.add(list.indexOf(target.id), moving);
            save(list == docked ? "dock" : "order", list);
        }
        moving = null;
        loadApps();
        render();
    }

    private void menu(App a) {
        List<String> ids = dockIds();
        ids.removeIf(id -> items.stream().noneMatch(x -> x.id.equals(id)));
        boolean docked = ids.contains(a.id);
        String[] choices = { docked ? "Dockから外す" : "Dockに追加", "移動する", "名前を変更",
                "ホームから隠す", "アプリ情報", "アンインストール", "ホーム画面の設定", "フォルダに入れる" };
        if (a.members != null)
            choices = new String[]{choices[0], "移動する", "名前を変更", "フォルダを解除"};
        new AlertDialog.Builder(this).setTitle(a.label).setItems(choices, (d, which) -> {
            if (a.members != null && which == 3) {
                List<String> all = saved("folders");
                all.remove(a.id);
                save("folders", all);
                prefs.edit().remove(a.id).remove("name_" + a.id).apply();
                refresh();
                return;
            }
            if (which == 7) { chooseFolder(a); return; }
            Uri uri = Uri.parse("package:" + a.pkg);
            if (which == 0) {
                if (docked) ids.remove(a.id);
                else if (ids.size() < prefs.getInt("dockMax", 4)) ids.add(a.id);
                else Toast.makeText(this, "Dockがいっぱいです", Toast.LENGTH_SHORT).show();
                save("dock", ids);
                render();
            } else if (which == 1) {
                moving = a.id;
                Toast.makeText(this, "移動先のアプリをタップ(その前に入ります)", Toast.LENGTH_LONG).show();
            } else if (which == 2) rename(a);
            else if (which == 3) {
                List<String> hidden = saved("hidden");
                hidden.add(a.id);
                save("hidden", hidden);
                render();
            } else if (which == 4) open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri));
            else if (which == 5) open(new Intent(Intent.ACTION_DELETE, uri));
            else openSettings();
        }).show();
    }

    private void rename(App a) {
        EditText input = new EditText(this);
        input.setText(a.label);
        input.setSingleLine();
        new AlertDialog.Builder(this).setTitle("名前を変更(空欄で元に戻す)").setView(input)
                .setPositiveButton("保存", (d, w) -> {
                    String name = input.getText().toString().trim();
                    SharedPreferences.Editor e = prefs.edit();
                    if (name.isEmpty()) e.remove("name_" + a.id);
                    else e.putString("name_" + a.id, name);
                    e.apply();
                    loadApps();
                    render();
                }).setNegativeButton("やめる", null).show();
    }

    private void open(Intent i) {
        try { startActivity(i); }
        catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "開けませんでした", Toast.LENGTH_SHORT).show();
        }
    }

    /** アイコンを角丸の連続曲線(スクワークル)で切り抜く */
    private Bitmap squircle(Drawable d) {
        int s = dp(ICON_BITMAP);
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Path p = new Path();
        float h = s / 2f;
        int shape = prefs.getInt("shape", 0);
        if (shape == 3) { // 元のまま
            d.setBounds(0, 0, s, s);
            d.draw(c);
            return out;
        }
        if (shape == 1) p.addCircle(h, h, h, Path.Direction.CW);
        else if (shape == 2) p.addRoundRect(0, 0, s, s, s / 6f, s / 6f, Path.Direction.CW);
        else {
            for (int i = 0; i < 360; i += 3) {
                double cos = Math.cos(Math.toRadians(i)), sin = Math.sin(Math.toRadians(i));
                float x = h + h * (float) (Math.signum(cos) * Math.pow(Math.abs(cos), 0.4));
                float y = h + h * (float) (Math.signum(sin) * Math.pow(Math.abs(sin), 0.4));
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            p.close();
        }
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
