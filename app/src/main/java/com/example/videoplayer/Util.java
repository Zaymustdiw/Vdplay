package com.example.videoplayer;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.util.Locale;

/** Small shared helpers: formatting, file names and resume-position storage. */
final class Util {

    private Util() {}

    static String fmtTime(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        }
        return String.format(Locale.US, "%d:%02d", m, sec);
    }

    static String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static String displayName(Context c, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cur = c.getContentResolver().query(
                    uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cur != null && cur.moveToFirst()) {
                    name = cur.getString(0);
                }
            } catch (Exception ignored) {
            }
        }
        if (name == null) {
            name = uri.getLastPathSegment();
        }
        return name == null ? uri.toString() : name;
    }

    // ---- resume positions -------------------------------------------------

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("player", Context.MODE_PRIVATE);
    }

    static void saveProgress(Context c, String id, long pos, long dur) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (dur <= 0 || pos < 5000 || pos > dur - 15000) {
            e.remove("pos:" + id).remove("dur:" + id);
        } else {
            e.putLong("pos:" + id, pos).putLong("dur:" + id, dur);
        }
        e.apply();
    }

    static long resumePos(Context c, String id) {
        return prefs(c).getLong("pos:" + id, 0);
    }

    static long resumeDur(Context c, String id) {
        return prefs(c).getLong("dur:" + id, 0);
    }
}
