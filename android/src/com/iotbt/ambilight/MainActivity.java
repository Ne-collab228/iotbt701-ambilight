package com.iotbt.ambilight;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/** Единственный экран: предпросмотр цвета, ПУСК/СТОП, настройки, журнал. */
public class MainActivity extends Activity {
    private static final int REQ_PERMISSIONS = 1, REQ_BLUETOOTH = 2, REQ_CAPTURE = 3;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final GradientDrawable swatch = new GradientDrawable();
    private TextView status, color, log;
    private Button start;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(24));

        TextView title = text(box, "Ambilight", 28);
        title.setTextColor(Color.WHITE);
        status = text(box, "", 15);

        View preview = new View(this);
        swatch.setCornerRadius(dp(16));
        preview.setBackground(swatch);
        add(box, preview, dp(120));
        color = text(box, "", 14);

        start = new Button(this);
        start.setOnClickListener(v -> {
            if (AmbilightService.running) {
                startService(new Intent(this, AmbilightService.class).setAction(AmbilightService.ACTION_STOP));
            } else {
                askPermissions();
            }
        });
        add(box, start, dp(64));

        text(box, "Пока это приложение открыто, цвет с экрана не берётся: переключитесь на видео "
                + "или игру. Ползунки действуют сразу.", 13);

        slider(box, "Плавность", Settings.FADE, 1, 10, 1, Settings.DEF_FADE, v -> v + " / 10");
        slider(box, "Яркость", Settings.BRI, 10, 20, 1, Settings.DEF_BRI, v -> "x" + v / 10.0);
        slider(box, "Насыщенность", Settings.SAT, 5, 30, 1, Settings.DEF_SAT, v -> "x" + v / 10.0);
        slider(box, "Теплота белого", Settings.WARM, 0, 15, 1, Settings.DEF_WARM, v -> v + " %");
        slider(box, "Обновление раз в", Settings.INTERVAL, 100, 1000, 50, Settings.DEF_INTERVAL, v -> v + " мс");

        text(box, "Перед запуском закройте программу на ПК и приложение Surplife/Zengge: "
                + "лента принимает только одно подключение.", 13);

        Button copy = new Button(this);
        copy.setText("Скопировать журнал");
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("Ambilight", AppLog.text()));
            Toast.makeText(this, "Журнал скопирован", Toast.LENGTH_SHORT).show();
        });
        add(box, copy, LinearLayout.LayoutParams.WRAP_CONTENT);
        log = text(box, "", 11);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(Color.rgb(22, 24, 30));
        scroll.addView(box);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        AmbilightService.appVisible = true;
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        AmbilightService.appVisible = false;
        super.onPause();
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            int[] c = AmbilightService.shown;
            status.setText(AmbilightService.status);
            swatch.setColor(c == null ? Color.rgb(33, 36, 46)
                    : Color.HSVToColor(new float[] {c[0], c[1] / 100f, c[2] / 100f}));
            color.setText(c == null ? "" : "оттенок " + c[0] + "°, насыщенность " + c[1] + "%, яркость " + c[2] + "%");
            start.setText(AmbilightService.running ? "СТОП" : "ПУСК");
            String lines = AppLog.text();
            if (!lines.contentEquals(log.getText())) log.setText(lines);
            handler.postDelayed(this, 250);
        }
    };

    // ----- запуск: разрешения -> Bluetooth -> согласие на захват экрана -----

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            need(need, Manifest.permission.BLUETOOTH_SCAN);
            need(need, Manifest.permission.BLUETOOTH_CONNECT);
        } else {
            need(need, Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33) need(need, Manifest.permission.POST_NOTIFICATIONS);
        if (need.isEmpty()) askBluetooth();
        else requestPermissions(need.toArray(new String[0]), REQ_PERMISSIONS);
    }

    private void need(List<String> list, String permission) {
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) list.add(permission);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request != REQ_PERMISSIONS || results.length == 0) return;
        for (int i = 0; i < results.length; i++) {
            // без уведомлений работать можно, без Bluetooth нет
            if (results[i] != PackageManager.PERMISSION_GRANTED
                    && !Manifest.permission.POST_NOTIFICATIONS.equals(permissions[i])) {
                Toast.makeText(this, "Без разрешения Bluetooth лентой управлять нельзя", Toast.LENGTH_LONG).show();
                return;
            }
        }
        askBluetooth();
    }

    private void askBluetooth() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        if (manager.getAdapter() == null) return;
        if (!manager.getAdapter().isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BLUETOOTH);
            return;
        }
        MediaProjectionManager projection = getSystemService(MediaProjectionManager.class);
        Intent capture = Build.VERSION.SDK_INT >= 34
                // сразу весь экран, без выбора «одно приложение»
                ? projection.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : projection.createScreenCaptureIntent();
        startActivityForResult(capture, REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK) return;
        if (request == REQ_BLUETOOTH) askBluetooth();
        if (request == REQ_CAPTURE) {
            startForegroundService(new Intent(this, AmbilightService.class)
                    .putExtra(AmbilightService.EXTRA_CODE, result)
                    .putExtra(AmbilightService.EXTRA_DATA, data));
        }
    }

    // ----- построение интерфейса -----

    private void slider(LinearLayout box, String name, String key, int min, int max, int step, int def,
                        IntFunction<String> format) {
        SharedPreferences prefs = Settings.prefs(this);
        TextView label = text(box, "", 15);
        SeekBar bar = new SeekBar(this);
        bar.setMax((max - min) / step);
        int value = prefs.getInt(key, def);
        bar.setProgress((value - min) / step);
        label.setText(name + ": " + format.apply(value));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean user) {
                int v = min + progress * step;
                label.setText(name + ": " + format.apply(v));
                if (user) prefs.edit().putInt(key, v).apply();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) { }

            @Override
            public void onStopTrackingTouch(SeekBar s) { }
        });
        add(box, bar, dp(40));
    }

    private TextView text(LinearLayout box, String value, int sp) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        add(box, view, LinearLayout.LayoutParams.WRAP_CONTENT);
        return view;
    }

    private void add(LinearLayout box, View view, int height) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height);
        lp.topMargin = dp(10);
        box.addView(view, lp);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
