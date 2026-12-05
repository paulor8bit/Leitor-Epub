package com.chatlivro;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Build;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Saves why the app closed, so the next launch can show it (and the user can copy it to report the bug). */
final class CrashLog {
    private static boolean installed;

    static void install(Context c) {
        if (installed) return;
        installed = true;
        final File f = new File(c.getApplicationContext().getFilesDir(), "crash.txt");
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    String s = stamp() + " · Android " + Build.VERSION.RELEASE + " · " + Build.MODEL
                            + "\nthread " + t.getName() + "\n\n" + sw;
                    Library.writeFile(f, s);
                } catch (Throwable ignored) {
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    private static String stamp() {
        return new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date());
    }

    /** Shows the last crash, if any, once. */
    static void check(final Activity a) {
        File f = new File(a.getFilesDir(), "crash.txt");
        String text = null;
        if (f.exists()) {
            try {
                text = Library.readFile(f);
            } catch (Exception e) {
                text = null;
            }
            f.delete();
            Ui.prefs(a).edit().putLong("exitSeen", System.currentTimeMillis()).apply();
        } else {
            text = nativeExit(a);
        }
        if (text == null || text.isEmpty()) return;
        final String report = text;
        new AlertDialog.Builder(a).setTitle("O ChatLivro fechou com um erro")
                .setMessage("Copie o texto abaixo e envie para corrigirmos:\n\n"
                        + (report.length() > 1800 ? report.substring(0, 1800) + "…" : report))
                .setNegativeButton("Fechar", null)
                .setPositiveButton("Copiar", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("erro", report));
                        android.widget.Toast.makeText(a, "Erro copiado", android.widget.Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    /** Android 11+: a crash in native code (the voice engine) leaves no Java trace, but the system records it. */
    private static String nativeExit(Activity a) {
        if (Build.VERSION.SDK_INT < 30) return null;
        try {
            ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
            List<?> l = (List<?>) am.getClass().getMethod("getHistoricalProcessExitReasons", String.class, int.class, int.class)
                    .invoke(am, a.getPackageName(), 0, 8);
            // Java crash: the system keeps no trace text, but the reason and time still help
            if (l == null) return null;
            Object x = null;
            int reason = 0;
            long ts = 0;
            for (Object o : l) { // newest first; skip exits like "app updated" or "closed by the user"
                int r = (Integer) o.getClass().getMethod("getReason").invoke(o);
                if (r >= 4 && r <= 6) {
                    x = o;
                    reason = r;
                    ts = (Long) o.getClass().getMethod("getTimestamp").invoke(o);
                    break;
                }
            }
            if (x == null) return null;
            long seen = Ui.prefs(a).getLong("exitSeen", 0);
            Ui.prefs(a).edit().putLong("exitSeen", Math.max(seen, ts)).apply();
            // first run with this check: still report a crash from the last few hours
            if (ts <= seen || (seen == 0 && ts < System.currentTimeMillis() - 6 * 3600000L)) return null;
            // REASON_CRASH = 4 (Java), REASON_CRASH_NATIVE = 5, REASON_ANR = 6
            if (reason < 4 || reason > 6) return null;
            Object desc = x.getClass().getMethod("getDescription").invoke(x);
            return new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date(ts)) + " · Android "
                    + Build.VERSION.RELEASE + " · " + Build.MODEL + "\n"
                    + (reason == 5 ? "falha no código nativo (motor de voz)" : reason == 4 ? "falha no código Java" : "o app travou (ANR)")
                    + (desc != null ? "\n" + desc : "");
        } catch (Throwable e) {
            return null;
        }
    }
}
