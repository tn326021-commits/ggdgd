package com.proxy.injector.util;

import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;

/**
 * Color-coded monospace console buffer capped at 200 lines with automatic bottom scroll.
 */
public final class LogConsole {
    public enum Level {
        INFO("#888888"),
        SUCCESS("#00FF41"),
        ERROR("#FF3333"),
        ADB("#00C8FF");

        final int color;

        Level(String hex) {
            this.color = Color.parseColor(hex);
        }
    }

    public static final class Entry {
        public final String formattedLine;
        public final Level level;

        public Entry(String formattedLine, Level level) {
            this.formattedLine = formattedLine;
            this.level = level;
        }
    }

    private static final int MAX_LINES = 200;
    private static final SimpleDateFormat TIME_FORMAT = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private final Deque<Entry> entries = new ArrayDeque<>(MAX_LINES);

    public synchronized Entry append(Level level, String message) {
        String timestamp = TIME_FORMAT.format(new Date());
        String line = "[" + timestamp + "] " + message;
        Entry entry = new Entry(line, level);
        if (entries.size() >= MAX_LINES) {
            entries.removeFirst();
        }
        entries.addLast(entry);
        return entry;
    }

    public synchronized void renderTo(TextView textView, ScrollView scrollView) {
        SpannableStringBuilder builder = new SpannableStringBuilder();
        int index = 0;
        int total = entries.size();
        for (Entry entry : entries) {
            int start = builder.length();
            builder.append(entry.formattedLine);
            if (index < total - 1) {
                builder.append('\n');
            }
            builder.setSpan(
                    new ForegroundColorSpan(entry.level.color),
                    start,
                    builder.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
            index++;
        }
        textView.setText(builder);
        scrollView.post(() -> scrollView.fullScroll(ScrollView.FOCUS_DOWN));
    }
}
