package au.h6gt.wireless;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.provider.Settings;
import android.util.Log;

import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Resolves the launcher/side-menu icons the active head-unit theme chooses for
 * Android Auto and CarPlay, so our overlays match the theme instead of a
 * hand-drawn mark. Chain: theme override entry in the theme apk, then the
 * stock app's own icon, then null (callers keep their drawn fallback).
 */
public final class ThemeIcons {

    private ThemeIcons() {}

    /** Active theme package, e.g. com.gwmv3.theme0301; null when unset. */
    public static String activeThemePackage(Context ctx) {
        try {
            String v = Settings.Secure.getString(ctx.getContentResolver(),
                    "app_aptiv_config_current_theme_package_name");
            if (v != null && !v.isEmpty()) return v;
        } catch (Throwable ignored) {}
        try {
            String v = Settings.Global.getString(ctx.getContentResolver(),
                    "app_aptiv_config_current_theme_package_name");
            if (v != null && !v.isEmpty()) return v;
        } catch (Throwable ignored) {}
        return null;
    }

    /** Theme-chosen AA icon, or null to fall back. */
    public static Bitmap aaIcon(Context ctx) {
        Bitmap b = themedEntry(ctx, "androidauto|googleauto|side_menu_aa");
        if (b != null) return b;
        b = entryFromPackage(ctx, "com.android.systemui", "common_android_auto_icon01");
        if (b != null) return b;
        return entryFromPackage(ctx, "com.citos.androidauto", "ic_launcher");
    }

    /** Theme-chosen CarPlay icon, or null to fall back. */
    public static Bitmap carplayIcon(Context ctx) {
        return themedIcon(ctx, "applecarplay",
                "com.apple.carplay", "ic_launcher");
    }

    private static Bitmap themedEntry(Context ctx, String regex) {
        try {
            String theme = activeThemePackage(ctx);
            if (theme == null) return null;
            String apk = apkPath(ctx, theme);
            if (apk == null) return null;
            return entryBitmap(apk, regex);
        } catch (Throwable t) {
            Log.w("H6GTWirelessAA", "ThemeIcons themed: " + t);
            return null;
        }
    }

    private static Bitmap entryFromPackage(Context ctx, String pkg, String regex) {
        try {
            String apk = apkPath(ctx, pkg);
            if (apk == null) return null;
            return entryBitmap(apk, regex);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap themedIcon(Context ctx, String themeEntryRegex,
                                    String stockPackage, String stockEntry) {
        try {
            String theme = activeThemePackage(ctx);
            if (theme != null) {
                String apk = apkPath(ctx, theme);
                if (apk != null) {
                    Bitmap b = entryBitmap(apk, themeEntryRegex);
                    if (b != null) return b;
                }
            }
            String stockApk = apkPath(ctx, stockPackage);
            if (stockApk != null) {
                Bitmap b = entryBitmap(stockApk, stockEntry);
                if (b != null) return b;
            }
        } catch (Throwable t) {
            Log.w("H6GTWirelessAA", "ThemeIcons: " + t);
        }
        return null;
    }

    private static String apkPath(Context ctx, String pkg) {
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
            return ai.sourceDir;
        } catch (Throwable t) {
            return null;
        }
    }

    /** First zip entry whose name matches the regex, decoded; null when none. */
    private static Bitmap entryBitmap(String apk, String regex) throws Exception {
        try (ZipFile zip = new ZipFile(apk)) {
            java.util.Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (n.startsWith("res/") && n.toLowerCase().matches(".*" + regex + ".*\\.png")) {
                    try (InputStream in = zip.getInputStream(e)) {
                        Bitmap b = BitmapFactory.decodeStream(in);
                        if (b != null) return b;
                    }
                }
            }
        }
        return null;
    }
}