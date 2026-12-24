package com.iotbt.ambilight;

/** Кадры IOTBT701. Байт в байт как в docs/PROTOCOL.md и src/ambilight_gui.cs. */
public final class Protocol {
    public static final String NAME = "IOTBT701";
    public static final String MAC = "08:65:F0:DE:37:01";
    public static final String SERVICE = "0000ffff-0000-1000-8000-00805f9b34fb";
    public static final String WRITE_CHAR = "0000ff01-0000-1000-8000-00805f9b34fb";

    /** Самый длинный кадр (цвет) 23 байта + 3 байта заголовка ATT. */
    public static final int MIN_MTU = 26;

    private Protocol() { }

    public static byte[] frame(int seq, byte[] payload) {
        int sum = 0;
        for (byte b : payload) sum = (sum + b) & 0xFF;
        int n = payload.length + 2;              // 0x0B + payload + checksum
        byte[] f = new byte[7 + n];
        f[1] = (byte) seq;
        f[2] = (byte) 0x80;
        f[5] = (byte) (n - 1);
        f[6] = (byte) n;
        f[7] = 0x0B;
        System.arraycopy(payload, 0, f, 8, payload.length);
        f[f.length - 1] = (byte) sum;
        return f;
    }

    public static byte[] powerOn() {
        return new byte[] {0x3B, 0x23, 0, 0, 0, 0, 0, 0, 0, 0x32, 0, 0};
    }

    /** colour_data_v3. Оттенок только чётный: особенность прошивки. */
    public static byte[] color(int hue, int sat, int bri) {
        sat = clamp(sat, 0, 100);
        bri = clamp(bri, 1, 100);
        hue = sat < 1 ? 0 : clamp(hue, 0, 359) & ~1;
        int packed = (hue << 7) | sat;
        return new byte[] {(byte) 0xE0, 0x01, 0x00, (byte) 0xA1,
                (byte) (packed >> 8), (byte) packed, (byte) bri,
                0, 0, 0, 0, 0x14, 0, 0};
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
