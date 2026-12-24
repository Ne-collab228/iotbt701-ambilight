package com.iotbt.ambilight;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;

import java.nio.ByteBuffer;

/** Служба переднего плана: захват экрана -> цвет -> лента. */
public class AmbilightService extends Service {
    static final String ACTION_STOP = "com.iotbt.ambilight.STOP";
    static final String EXTRA_CODE = "code", EXTRA_DATA = "data";

    /** Сторона квадратного виртуального экрана: хватает для среднего цвета. */
    private static final int SIZE = 96;
    private static final String CHANNEL = "ambilight";
    private static final long KEEPALIVE_MS = 25_000;

    // состояние для экрана приложения
    static volatile boolean running;
    static volatile String status = "Выключено";
    static volatile int[] shown;          // {h, s, b} или null
    /** Открыт ли экран приложения: свой предпросмотр захватывать нельзя, цвет зациклится. */
    static volatile boolean appVisible;

    private HandlerThread thread;
    private Handler handler;
    private StripLink link;
    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader reader;

    private final ColorEngine engine = new ColorEngine();
    private final ColorEngine.Params params = new ColorEngine.Params();
    private byte[] frame;
    private int rowStride, pixelStride;
    private long lastTick, lastSend;
    private int[] sent;
    /** Последний цвет чужого экрана; до него тёплый белый, чтобы было видно связь. */
    private int[] rgb = {128, 128, 128};
    private int sentOnLink;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        try {
            begin(intent.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED), intent.getParcelableExtra(EXTRA_DATA));
        } catch (RuntimeException e) {
            AppLog.add("запуск не удался: " + e);
            status = "Ошибка запуска: " + e.getMessage();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void begin(int code, Intent data) {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(
                new NotificationChannel(CHANNEL, "Ambilight", NotificationManager.IMPORTANCE_LOW));
        // Android 14+: служба переднего плана должна стартовать до getMediaProjection
        if (Build.VERSION.SDK_INT >= 29) {
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            if (Build.VERSION.SDK_INT >= 30) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
            startForeground(1, notification(), type);
        } else {
            startForeground(1, notification());
        }

        thread = new HandlerThread("ambilight");
        thread.start();
        handler = new Handler(thread.getLooper());

        projection = getSystemService(MediaProjectionManager.class).getMediaProjection(code, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                AppLog.add("система остановила захват экрана");
                stopSelf();
            }
        }, handler);

        reader = ImageReader.newInstance(SIZE, SIZE, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(this::onImage, handler);
        virtualDisplay = projection.createVirtualDisplay("ambilight", SIZE, SIZE, 160,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, handler);

        running = true;
        status = "Запуск…";
        AppLog.add("захват экрана запущен, Android " + Build.VERSION.RELEASE + ", " + Build.MODEL);
        link = new StripLink(this, handler);
        handler.post(link::connect);
        handler.post(tick);
    }

    /** Копирует каждый новый кадр, чтобы не застрять на устаревшем из очереди. */
    private void onImage(ImageReader source) {
        try (Image image = source.acquireLatestImage()) {
            if (image == null) return;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            if (frame == null || frame.length < buffer.remaining()) frame = new byte[buffer.remaining()];
            buffer.get(frame, 0, buffer.remaining());
            rowStride = plane.getRowStride();
            pixelStride = plane.getPixelStride();
        } catch (RuntimeException e) {
            AppLog.add("кадр: " + e);
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            int interval = Settings.prefs(AmbilightService.this).getInt(Settings.INTERVAL, Settings.DEF_INTERVAL);
            try {
                update();
            } catch (RuntimeException e) {
                AppLog.add("цикл: " + e);
            }
            handler.postDelayed(this, interval);
        }
    };

    private void update() {
        status = link.status();
        if (frame == null || !getSystemService(PowerManager.class).isInteractive()) return;
        if (!appVisible) rgb = screenColor();

        Settings.load(Settings.prefs(this), params);
        long now = SystemClock.elapsedRealtime();
        int[] c = engine.step(rgb[0], rgb[1], rgb[2], lastTick == 0 ? 0.3 : (now - lastTick) / 1000.0, params);
        lastTick = now;
        shown = c;

        if (!link.ready()) return;
        boolean changed = sent == null || sentOnLink != link.readyCount()
                || c[0] != sent[0] || c[1] != sent[1] || c[2] != sent[2];
        if ((changed || now - lastSend > KEEPALIVE_MS) && link.send(Protocol.color(c[0], c[1], c[2]))) {
            sent = c;
            sentOnLink = link.readyCount();
            lastSend = now;
        }
    }

    private int[] screenColor() {
        // квадратный виртуальный экран получает картинку с чёрными полями: считаем только её
        DisplayMetrics m = new DisplayMetrics();
        Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        display.getRealMetrics(m);
        int longSide = Math.max(m.widthPixels, m.heightPixels);
        int w = Math.max(1, SIZE * m.widthPixels / longSide);
        int h = Math.max(1, SIZE * m.heightPixels / longSide);
        return ColorEngine.dominant(frame, rowStride, pixelStride, (SIZE - w) / 2, (SIZE - h) / 2, w, h);
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, AmbilightService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Ambilight работает")
                .setContentText("Лента повторяет цвет экрана")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Стоп", stop).build())
                .build();
    }

    @Override
    public void onDestroy() {
        boolean wasRunning = running;
        running = false;
        shown = null;
        if (handler != null) {
            // всё закрываем в рабочем потоке, чтобы не столкнуться с тиком
            handler.post(() -> {
                handler.removeCallbacks(tick);
                if (link != null) link.close();
                if (virtualDisplay != null) virtualDisplay.release();
                if (reader != null) reader.close();
                if (projection != null) projection.stop();
                thread.quitSafely();
            });
        }
        if (wasRunning) {
            status = "Выключено";
            AppLog.add("остановлено");
        }
        super.onDestroy();
    }
}
