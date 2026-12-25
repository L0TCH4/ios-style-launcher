package com.example.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;

public class SettingsActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout list;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("ホーム画面の設定");
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        build();
    }

    private void build() {
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 32, 48, 64);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);

        slider("列の数", "cols", 3, 6, 4);
        slider("アイコンの大きさ", "icon", 40, 76, 60);
        choice("アイコンの形", "shape", "スクワークル", "丸", "角丸", "元のまま");
        toggle("アプリ名を表示", "labels");
        slider("文字の大きさ", "labelSize", 9, 18, 12);
        choice("文字の色", "labelColor", "白", "黒");
        slider("Dockのアプリ数(0で非表示)", "dockMax", 0, 6, 4);
        slider("ガラスの濃さ", "glass", 0, 90, 25);
        choice("ガラスの色", "tint", "白", "黒", "青", "ピンク", "緑");
        slider("Dockの角の丸み", "radius", 0, 46, 32);
        slider("壁紙を暗くする", "dim", 0, 80, 0);
        slider("検索画面のぼかし(対応端末)", "blur", 0, 80, 30);
        toggle("検索ボタンを表示", "pill");
        toggle("下スワイプで検索", "swipe");
        toggle("ページのドットを表示", "dots");

        choice("時計の字体", "clockFont", "細字", "太字", "セリフ");
        choice("時計の色", "clockColor", "白", "ピンク", "水色", "ゴールド", "黒");
        slider("時計の大きさ", "clockSize", 64, 128, 104);

        button("壁紙を変更", () -> startActivity(Intent.createChooser(
                new Intent(Intent.ACTION_SET_WALLPAPER), "壁紙を変更")));
        button("ホームアプリを選ぶ", () -> startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)));
        button("非表示のアプリをすべて戻す", () -> prefs.edit().remove("hidden").apply());
        button("すべて初期状態に戻す", () -> new AlertDialog.Builder(this)
                .setMessage("設定、並び順、名前の変更をすべて消しますか?")
                .setPositiveButton("消す", (d, w) -> { prefs.edit().clear().apply(); build(); })
                .setNegativeButton("やめる", null).show());
    }

    private void slider(String name, String key, int min, int max, int def) {
        TextView t = new TextView(this);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(prefs.getInt(key, def));
        t.setText(name + ": " + bar.getProgress());
        t.setPadding(0, 32, 0, 8);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int value, boolean user) {
                t.setText(name + ": " + value);
                prefs.edit().putInt(key, value).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        list.addView(t);
        list.addView(bar);
    }

    private void toggle(String name, String key) {
        Switch s = new Switch(this);
        s.setText(name);
        s.setPadding(0, 32, 0, 8);
        s.setChecked(prefs.getBoolean(key, true));
        s.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean(key, on).apply());
        list.addView(s);
    }

    private void choice(String name, String key, String... options) {
        Button b = new Button(this);
        b.setText(name + ": " + options[prefs.getInt(key, 0)]);
        b.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(name)
                .setSingleChoiceItems(options, prefs.getInt(key, 0), (d, which) -> {
                    prefs.edit().putInt(key, which).apply();
                    b.setText(name + ": " + options[which]);
                    d.dismiss();
                }).show());
        list.addView(b);
    }

    private void button(String name, Runnable action) {
        Button b = new Button(this);
        b.setText(name);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }
}
