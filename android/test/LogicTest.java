import com.iotbt.ambilight.ColorEngine;
import com.iotbt.ambilight.Protocol;

import java.util.Arrays;

/** Проверки без телефона: кадры сверяются с эталонами из docs/PROTOCOL.md. */
public final class LogicTest {
    private static int checks, failed;

    public static void main(String[] args) {
        same("красный", "00 01 80 00 00 0F 10 0B E0 01 00 A1 00 64 64 00 00 00 00 14 00 00 5E",
                hex(Protocol.frame(1, Protocol.color(0, 100, 100))));
        same("жёлтый", "00 01 80 00 00 0F 10 0B E0 01 00 A1 1E 64 64 00 00 00 00 14 00 00 7C",
                hex(Protocol.frame(1, Protocol.color(60, 100, 100))));
        same("синий", "00 01 80 00 00 0F 10 0B E0 01 00 A1 78 64 64 00 00 00 00 14 00 00 D6",
                hex(Protocol.frame(1, Protocol.color(240, 100, 100))));
        same("включение", "00 01 80 00 00 0D 0E 0B 3B 23 00 00 00 00 00 00 00 32 00 00 90",
                hex(Protocol.frame(1, Protocol.powerOn())));
        same("нечётный оттенок округляется", hex(Protocol.color(192, 100, 50)), hex(Protocol.color(193, 100, 50)));
        check("кадр цвета помещается в MTU", Protocol.frame(1, Protocol.color(0, 100, 100)).length + 3 <= Protocol.MIN_MTU);

        check("красный экран", Arrays.equals(new int[] {255, 0, 0}, average(255, 0, 0)));
        check("чёрный экран", Arrays.equals(new int[] {0, 0, 0}, average(0, 0, 0)));
        // половина чёрная, половина синяя: чёрное почти не должно влиять
        byte[] half = new byte[4 * 4 * 4];
        for (int i = 0; i < 8; i++) half[i * 4 + 2] = (byte) 200;
        check("чёрные поля не гасят цвет", ColorEngine.dominant(half, 16, 4, 0, 0, 4, 4)[2] >= 195);
        // строки с хвостом выравнивания и обрезка по прямоугольнику
        byte[] padded = new byte[2 * 12];
        padded[12 + 4 + 1] = (byte) 255;      // пиксель (1,1) зелёный при rowStride 12
        check("rowStride и прямоугольник",
                Arrays.equals(new int[] {0, 255, 0}, ColorEngine.dominant(padded, 12, 4, 1, 1, 1, 1)));

        ColorEngine.Params p = new ColorEngine.Params();
        int[] red = new ColorEngine().step(255, 0, 0, 0.3, p);
        check("красный -> h0 s100 b100", Arrays.equals(new int[] {0, 100, 100}, red));
        int[] grey = new ColorEngine().step(128, 128, 128, 0.3, p);
        check("серый -> тёплый белый", grey[0] == 48 && grey[1] == 5);
        int[] black = new ColorEngine().step(0, 0, 0, 0.3, p);
        check("чёрный -> минимальная яркость", black[2] == p.minBri);

        ColorEngine engine = new ColorEngine();
        engine.step(255, 0, 0, 0.3, p);
        int[] mid = engine.step(0, 0, 255, 0.3, p);
        check("переход постепенный, по короткой дуге", mid[0] > 240 && mid[0] < 360);
        int[] end = mid;
        for (int i = 0; i < 40; i++) end = engine.step(0, 0, 255, 0.3, p);
        check("переход доходит до синего", end[0] == 240);
        p.fade = 1;
        engine.step(255, 0, 0, 0.3, p);
        check("плавность 1 = сразу", engine.step(0, 255, 0, 0.3, p)[0] == 120);

        System.out.println(checks - failed + " из " + checks + " проверок прошло");
        if (failed > 0) System.exit(1);
    }

    private static int[] average(int r, int g, int b) {
        byte[] px = new byte[4 * 4 * 4];
        for (int i = 0; i < 16; i++) {
            px[i * 4] = (byte) r;
            px[i * 4 + 1] = (byte) g;
            px[i * 4 + 2] = (byte) b;
        }
        return ColorEngine.dominant(px, 16, 4, 0, 0, 4, 4);
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02X ", b));
        return sb.toString().trim();
    }

    private static void same(String name, String expected, String actual) {
        check(name, expected.equals(actual));
        if (!expected.equals(actual)) System.out.println("  ждали " + expected + "\n  есть  " + actual);
    }

    private static void check(String name, boolean ok) {
        checks++;
        if (!ok) failed++;
        System.out.println((ok ? "ok   " : "FAIL ") + name);
    }
}
