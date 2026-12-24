package com.iotbt.ambilight;

import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Последние события в памяти: их видно на экране и можно скопировать. */
final class AppLog {
    private static final int MAX = 200;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();

    private AppLog() { }

    static synchronized void add(String message) {
        Log.i("Ambilight", message);
        LINES.add(new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date()) + "  " + message);
        while (LINES.size() > MAX) LINES.removeFirst();
    }

    static synchronized String text() {
        StringBuilder sb = new StringBuilder();
        for (String s : LINES) sb.append(s).append('\n');
        return sb.toString();
    }
}
