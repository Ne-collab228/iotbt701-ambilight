package com.iotbt.ambilight;

/** Расчёт цвета ленты по кадру экрана. Перенесён из src/ambilight_gui.cs (v1.10). */
public final class ColorEngine {

    public static final class Params {
        public double satGain = 1.6;
        public double briGain = 1.4;
        public int minBri = 8;
        public int whiteThr = 16;
        public int warmHue = 48;
        public int warmSat = 5;
        public int fade = 3;          // 1 = без перехода, 10 = самый плавный
    }

    private double curH, curS, curB;
    private boolean haveCur;

    public void reset() {
        haveCur = false;
    }

    /**
     * Взвешенный средний цвет прямоугольника кадра RGBA. Яркие и насыщенные
     * пиксели весят больше, почти чёрные не учитываются.
     */
    public static int[] dominant(byte[] rgba, int rowStride, int pixelStride,
                                 int left, int top, int width, int height) {
        double rs = 0, gs = 0, bs = 0, ws = 0;
        for (int y = top; y < top + height; y++) {
            for (int x = left; x < left + width; x++) {
                int off = y * rowStride + x * pixelStride;
                int r = rgba[off] & 0xFF, g = rgba[off + 1] & 0xFF, b = rgba[off + 2] & 0xFF;
                int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
                double satN = mx == 0 ? 0 : (double) (mx - mn) / mx;
                double w = (0.25 + 1.75 * satN) * (0.35 + 0.65 * (mx / 255.0));
                if (mx < 12) w = 0.02;
                rs += w * r;
                gs += w * g;
                bs += w * b;
                ws += w;
            }
        }
        if (ws <= 0.1) return new int[] {0, 0, 0};
        return new int[] {(int) (rs / ws), (int) (gs / ws), (int) (bs / ws)};
    }

    /** @return {оттенок 0..359, насыщенность %, яркость %} */
    public static int[] rgbToHsv(int r, int g, int b) {
        double rf = r / 255.0, gf = g / 255.0, bf = b / 255.0;
        double mx = Math.max(rf, Math.max(gf, bf)), mn = Math.min(rf, Math.min(gf, bf));
        double d = mx - mn;
        double h = 0;
        if (d > 1e-9) {
            if (mx == rf) h = 60 * (((gf - bf) / d) % 6);
            else if (mx == gf) h = 60 * (((bf - rf) / d) + 2);
            else h = 60 * (((rf - gf) / d) + 4);
            if (h < 0) h += 360;
        }
        return new int[] {(int) Math.round(h) % 360,
                (int) Math.round((mx <= 1e-9 ? 0 : d / mx) * 100),
                (int) Math.round(mx * 100)};
    }

    /**
     * Шаг плавного перехода к цвету (r, g, b).
     *
     * @param dt секунд с прошлого шага
     * @return {оттенок (чётный), насыщенность %, яркость %} для отправки на ленту
     */
    public int[] step(int r, int g, int b, double dt, Params p) {
        dt = Math.max(0.005, Math.min(1.0, dt));
        int[] hsv = rgbToHsv(r, g, b);
        int hue = hsv[0], sat = hsv[1], val = hsv[2];

        double tS = Math.pow(Math.min(100.0, sat * p.satGain) / 100.0, 0.75) * 100.0;
        double tB = Math.max(p.minBri, Math.min(100.0, val * p.briGain));
        double tH = hue;
        // серая или очень тёмная сцена -> тёплый белый, переход без скачка
        double wf = Math.min(clamp01((tS - p.whiteThr) / 10.0), clamp01((val - 6) / 8.0));
        if (wf < 1.0) {
            double arc = ((hue - p.warmHue + 540.0) % 360.0) - 180.0;
            tH = (p.warmHue + arc * wf + 360.0) % 360.0;
            tS = p.warmSat + (tS - p.warmSat) * wf;
        }

        if (!haveCur) {
            curH = tH;
            curS = tS;
            curB = tB;
            haveCur = true;
        } else {
            double tau = (p.fade - 1) * 0.25;
            double a = tau <= 0.001 ? 1.0 : 1.0 - Math.exp(-dt / tau);
            if (curS < 15.0) {
                curH = tH;                       // оттенок не виден: сразу
            } else if (tS >= 15.0) {             // по короткой дуге
                double dh = ((tH - curH + 540.0) % 360.0) - 180.0;
                curH = (curH + dh * a + 360.0) % 360.0;
            }
            curS += (tS - curS) * a;
            curB += (tB - curB) * a;
        }

        int qh = ((int) Math.round(curH / 2.0) * 2) % 360;
        int qs = Math.max(0, Math.min(100, (int) Math.round(curS)));
        int qb = Math.max(1, Math.min(100, (int) Math.round(curB)));
        if (qs < 1) qh = 0;
        return new int[] {qh, qs, qb};
    }

    private static double clamp01(double v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }
}
