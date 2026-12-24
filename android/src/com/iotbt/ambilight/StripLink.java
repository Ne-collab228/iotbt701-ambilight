package com.iotbt.ambilight;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;

import java.util.Arrays;
import java.util.UUID;

/**
 * BLE-связь с лентой: поиск, подключение, запись, повторное подключение.
 * Все методы и обратные вызовы выполняются в потоке handler.
 * Разрешения проверяет MainActivity до запуска службы.
 */
@SuppressLint("MissingPermission")
final class StripLink {
    private static final long SCAN_MS = 10_000, SETUP_MS = 15_000, RETRY_MS = 6_000, WRITE_MS = 2_000;

    private final Context context;
    private final Handler handler;

    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic target;
    private int mtu = 23;
    private int seq;
    private int fails;
    private boolean closed, scanning, ready, busy;
    private String status = "Нет связи с лентой";
    private int readyCount;

    StripLink(Context context, Handler handler) {
        this.context = context;
        this.handler = handler;
    }

    String status() {
        return status;
    }

    boolean ready() {
        return ready;
    }

    /** Растёт при каждом новом подключении: после него цвет надо отправить заново. */
    int readyCount() {
        return readyCount;
    }

    void connect() {
        if (closed) return;
        reset();
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        scanner = adapter != null && adapter.isEnabled() ? adapter.getBluetoothLeScanner() : null;
        if (scanner == null) {
            fail("Bluetooth выключен");
            return;
        }
        status = "Ищу ленту…";
        AppLog.add("поиск " + Protocol.NAME);
        try {
            scanner.startScan(
                    Arrays.asList(new ScanFilter.Builder().setDeviceName(Protocol.NAME).build(),
                            new ScanFilter.Builder().setDeviceAddress(Protocol.MAC).build()),
                    new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                    scanCallback);
            scanning = true;
        } catch (RuntimeException e) {
            fail("Поиск не запустился: " + e.getMessage());
            return;
        }
        handler.postDelayed(scanTimeout, SCAN_MS);
    }

    /** @return true, если пакет принят системой на отправку */
    boolean send(byte[] payload) {
        if (!ready || busy) return false;
        return write(payload);
    }

    void close() {
        closed = true;
        reset();
        status = "Остановлено";
    }

    private boolean write(byte[] payload) {
        byte[] frame = Protocol.frame(++seq, payload);
        boolean ok;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                ok = gatt.writeCharacteristic(target, frame,
                        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS;
            } else {
                target.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                target.setValue(frame);
                ok = gatt.writeCharacteristic(target);
            }
        } catch (RuntimeException e) {
            AppLog.add("запись: " + e);
            ok = false;
        }
        if (ok) {
            busy = true;
            handler.postDelayed(writeTimeout, WRITE_MS);
        } else if (++fails >= 5) {
            fail("Запись не проходит");
        }
        return ok;
    }

    private void reset() {
        handler.removeCallbacks(scanTimeout);
        handler.removeCallbacks(setupTimeout);
        handler.removeCallbacks(writeTimeout);
        handler.removeCallbacks(retry);
        handler.removeCallbacks(markReady);
        stopScan();
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (RuntimeException e) {
                AppLog.add("закрытие: " + e);
            }
            gatt = null;
        }
        target = null;
        ready = false;
        busy = false;
        fails = 0;
        mtu = 23;
    }

    private void stopScan() {
        if (scanning && scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (RuntimeException e) {
                AppLog.add("остановка поиска: " + e);
            }
        }
        scanning = false;
    }

    private void fail(String why) {
        AppLog.add(why + "; повтор через " + RETRY_MS / 1000 + " с");
        reset();
        status = why;
        if (!closed) handler.postDelayed(retry, RETRY_MS);
    }

    private final Runnable retry = this::connect;
    private final Runnable scanTimeout = () -> fail("Лента не найдена");
    private final Runnable setupTimeout = () -> fail("Лента не отвечает");
    private final Runnable writeTimeout = () -> {
        busy = false;
        AppLog.add("нет подтверждения записи");
        if (++fails >= 3) fail("Связь потеряна");
    };
    private final Runnable markReady = () -> {
        ready = true;
        readyCount++;
        status = "Лента подключена";
        AppLog.add("готово, MTU " + mtu);
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            final BluetoothDevice device = result.getDevice();
            final int rssi = result.getRssi();
            handler.post(() -> {
                if (!scanning || closed) return;
                stopScan();
                handler.removeCallbacks(scanTimeout);
                AppLog.add("найдена " + device.getAddress() + ", RSSI " + rssi);
                status = "Подключаюсь…";
                gatt = device.connectGatt(context, false, gattCallback,
                        BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler);
                if (gatt == null) fail("Подключение не началось");
                else handler.postDelayed(setupTimeout, SETUP_MS);
            });
        }

        @Override
        public void onScanFailed(int errorCode) {
            handler.post(() -> {
                if (scanning && !closed) fail("Ошибка поиска " + errorCode);
            });
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int code, int state) {
            if (g != gatt) return;
            if (state == BluetoothProfile.STATE_CONNECTED && code == BluetoothGatt.GATT_SUCCESS) {
                AppLog.add("соединение есть");
                // без этого Android пропускает не больше 20 байт, а кадр цвета 23
                if (!g.requestMtu(247)) g.discoverServices();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED || code != BluetoothGatt.GATT_SUCCESS) {
                fail("Связь потеряна (код " + code + ")");
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int newMtu, int code) {
            // target != null: MTU сменили уже после настройки, заново искать сервисы не нужно
            if (g != gatt) return;
            if (code == BluetoothGatt.GATT_SUCCESS) mtu = newMtu;
            AppLog.add("MTU " + newMtu + " (код " + code + ")");
            if (target == null) g.discoverServices();
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int code) {
            if (g != gatt || target != null) return;
            BluetoothGattService service = g.getService(UUID.fromString(Protocol.SERVICE));
            BluetoothGattCharacteristic found = service == null ? null
                    : service.getCharacteristic(UUID.fromString(Protocol.WRITE_CHAR));
            if (found == null) {
                fail("Нет характеристики FF01");
                return;
            }
            if (mtu < Protocol.MIN_MTU) {
                fail("Слишком маленький MTU: " + mtu);
                return;
            }
            target = found;
            handler.removeCallbacks(setupTimeout);
            write(Protocol.powerOn());
            handler.postDelayed(markReady, 1200);
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int code) {
            if (g != gatt) return;
            handler.removeCallbacks(writeTimeout);
            busy = false;
            if (code == BluetoothGatt.GATT_SUCCESS) fails = 0;
            else {
                AppLog.add("ошибка записи " + code);
                if (++fails >= 3) fail("Запись не проходит");
            }
        }
    };
}
