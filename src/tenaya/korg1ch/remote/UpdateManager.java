// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight GitHub Releases auto-updater:
 * - Background check throttled to once per 24 hours.
 * - Caches downloaded signed APK in cacheDir/updates/ so re-taps don't re-download.
 * - Automatically purges cached APK once installed version >= cached version.
 * - Routes to ACTION_MANAGE_UNKNOWN_APP_SOURCES if install permission is missing (API 26+).
 */
public final class UpdateManager {
    private static final String RELEASES_URL = "https://api.github.com/repos/Korg1ch/tenaya.remote/releases/latest";
    private static final long CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    private static final String PREFS = "tenaya_updater";
    private static final String KEY_LAST_CHECK = "last_check_ms";
    private static final String KEY_AVAIL_VER = "avail_ver";
    private static final String KEY_AVAIL_URL = "avail_url";
    private static final String KEY_CACHED_VER = "cached_ver";

    public interface CheckCallback {
        void onResult(boolean updateAvailable, String version, boolean error);
    }

    public interface DownloadCallback {
        void onProgress(int percent);
        void onReady();
        void onError();
    }

    private final Context appCtx;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final AtomicBoolean checking = new AtomicBoolean(false);
    private final AtomicBoolean downloading = new AtomicBoolean(false);
    private final String currentVersion;

    public UpdateManager(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.currentVersion = resolveCurrentVersion(appCtx);
        cleanupInstalledCache();
    }

    public String getCurrentVersion() {
        return currentVersion;
    }

    public String getAvailableVersion() {
        String v = prefs.getString(KEY_AVAIL_VER, null);
        if (v != null && compareSemver(v, currentVersion) > 0) return v;
        return null;
    }

    public boolean isUpdateAvailable() {
        return getAvailableVersion() != null && prefs.getString(KEY_AVAIL_URL, null) != null;
    }

    public boolean isCachedReady() {
        String avail = getAvailableVersion();
        if (avail == null) return false;
        String cached = prefs.getString(KEY_CACHED_VER, null);
        File f = UpdateFileProvider.getApkFile(appCtx);
        return avail.equals(cached) && f.exists() && f.length() > 50_000L;
    }

    public boolean isBusy() {
        return checking.get() || downloading.get();
    }

    /** Deletes cached APK and stale metadata once the app has been updated. */
    public void cleanupInstalledCache() {
        String cached = prefs.getString(KEY_CACHED_VER, null);
        String avail = prefs.getString(KEY_AVAIL_VER, null);
        File apk = UpdateFileProvider.getApkFile(appCtx);
        File part = new File(apk.getParentFile(), apk.getName() + ".part");
        if (part.exists()) part.delete();

        SharedPreferences.Editor ed = prefs.edit();
        boolean dirty = false;
        if (cached != null && compareSemver(cached, currentVersion) <= 0) {
            if (apk.exists()) apk.delete();
            ed.remove(KEY_CACHED_VER);
            dirty = true;
        }
        if (avail != null && compareSemver(avail, currentVersion) <= 0) {
            ed.remove(KEY_AVAIL_VER).remove(KEY_AVAIL_URL);
            dirty = true;
        }
        if (dirty) ed.apply();
    }

    /** Silently checks GitHub once per 24h. */
    public void checkIfDue(final CheckCallback cb) {
        long last = prefs.getLong(KEY_LAST_CHECK, 0L);
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) {
            if (cb != null) main.post(() -> cb.onResult(isUpdateAvailable(), getAvailableVersion(), false));
            return;
        }
        checkNow(cb);
    }

    public void checkNow(final CheckCallback cb) {
        if (!checking.compareAndSet(false, true)) return;
        exec.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(RELEASES_URL).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "tenaya.remote/" + currentVersion);
                int code = conn.getResponseCode();
                if (code != 200) throw new RuntimeException("HTTP " + code);

                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                try (InputStream in = new BufferedInputStream(conn.getInputStream())) {
                    byte[] buf = new byte[4096];
                    int r;
                    while ((r = in.read(buf)) != -1) bos.write(buf, 0, r);
                }
                JSONObject json = new JSONObject(bos.toString("UTF-8"));
                String tag = json.optString("tag_name", "").trim();
                String remoteVer = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;

                String apkUrl = null;
                JSONArray assets = json.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.optJSONObject(i);
                        if (a == null) continue;
                        String name = a.optString("name", "").toLowerCase(Locale.US);
                        if (name.endsWith(".apk") && !name.contains("unsigned")) {
                            apkUrl = a.optString("browser_download_url", null);
                            break;
                        }
                    }
                }

                SharedPreferences.Editor ed = prefs.edit();
                ed.putLong(KEY_LAST_CHECK, System.currentTimeMillis());
                boolean hasNew = !remoteVer.isEmpty() && apkUrl != null && compareSemver(remoteVer, currentVersion) > 0;
                if (hasNew) {
                    ed.putString(KEY_AVAIL_VER, remoteVer).putString(KEY_AVAIL_URL, apkUrl);
                } else {
                    ed.remove(KEY_AVAIL_VER).remove(KEY_AVAIL_URL);
                }
                ed.apply();

                final String finalVer = hasNew ? remoteVer : null;
                checking.set(false);
                if (cb != null) main.post(() -> cb.onResult(hasNew, finalVer, false));
            } catch (Throwable ignored) {
                checking.set(false);
                if (cb != null) main.post(() -> cb.onResult(isUpdateAvailable(), getAvailableVersion(), true));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public void downloadUpdate(final DownloadCallback cb) {
        if (isCachedReady()) {
            if (cb != null) main.post(cb::onReady);
            return;
        }
        final String ver = getAvailableVersion();
        final String url = prefs.getString(KEY_AVAIL_URL, null);
        if (ver == null || url == null) {
            if (cb != null) main.post(cb::onError);
            return;
        }
        if (!downloading.compareAndSet(false, true)) return;

        exec.execute(() -> {
            HttpURLConnection conn = null;
            File apk = UpdateFileProvider.getApkFile(appCtx);
            File part = new File(apk.getParentFile(), apk.getName() + ".part");
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "tenaya.remote/" + currentVersion);
                int code = conn.getResponseCode();
                if (code != 200) throw new RuntimeException("HTTP " + code);

                long total = conn.getContentLengthLong();
                long downloaded = 0L;
                int lastPct = -1;
                byte[] header = new byte[2];
                int hdrRead = 0;

                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream fos = new FileOutputStream(part)) {
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) != -1) {
                        if (hdrRead < 2) {
                            int copy = Math.min(2 - hdrRead, r);
                            System.arraycopy(buf, 0, header, hdrRead, copy);
                            hdrRead += copy;
                        }
                        fos.write(buf, 0, r);
                        downloaded += r;
                        if (total > 0 && cb != null) {
                            int pct = (int) Math.min(99L, (downloaded * 100L) / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                final int p = pct;
                                main.post(() -> cb.onProgress(p));
                            }
                        }
                    }
                    fos.getFD().sync();
                }

                // Verify ZIP/APK magic header ("PK") and sane size
                if (downloaded < 50_000L || header[0] != 'P' || header[1] != 'K') {
                    part.delete();
                    throw new RuntimeException("Invalid APK payload");
                }
                if (apk.exists()) apk.delete();
                if (!part.renameTo(apk)) {
                    part.delete();
                    throw new RuntimeException("Rename failed");
                }
                prefs.edit().putString(KEY_CACHED_VER, ver).apply();
                downloading.set(false);
                if (cb != null) main.post(cb::onReady);
            } catch (Throwable ignored) {
                if (part.exists()) part.delete();
                downloading.set(false);
                if (cb != null) main.post(cb::onError);
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    /**
     * Launches system package installer for the cached APK.
     * Returns false if redirected to Unknown Sources settings on API 26+.
     */
    public boolean installCachedApk(Activity act) {
        if (!isCachedReady()) return false;
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName()));
            act.startActivity(perm);
            return false;
        }
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(UpdateFileProvider.CONTENT_URI, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(install);
        return true;
    }

    public void shutdown() {
        exec.shutdownNow();
    }

    private static String resolveCurrentVersion(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "0.0.0";
        } catch (Throwable ignored) {
            return "0.0.0";
        }
    }

    static int compareSemver(String a, String b) {
        int[] pa = parseSemver(a);
        int[] pb = parseSemver(b);
        for (int i = 0; i < 3; i++) {
            if (pa[i] != pb[i]) return Integer.compare(pa[i], pb[i]);
        }
        return 0;
    }

    private static int[] parseSemver(String s) {
        int[] out = new int[]{0, 0, 0};
        if (s == null) return out;
        String clean = s.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) clean = clean.substring(1);
        int dash = clean.indexOf('-');
        if (dash >= 0) clean = clean.substring(0, dash);
        String[] parts = clean.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try { out[i] = Integer.parseInt(parts[i].trim()); } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
