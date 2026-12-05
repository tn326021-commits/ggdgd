package com.proxy.injector.injector;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.proxy.injector.service.PairingService;
import com.proxy.injector.util.LogConsole;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Primary injection engine over ADB wireless shell channel.
 */
public final class AdbInjector {

    public static final String ASSET_PATCH_NAME = "Assembly-CSharp-patch.bytes";
    public static final String TARGET_PACKAGE = "com.dts.freefireth";
    public static final String TARGET_DIR = "/sdcard/Android/data/" + TARGET_PACKAGE + "/files";
    public static final String TARGET_PATH = TARGET_DIR + "/" + ASSET_PATCH_NAME;
    public static final String BACKUP_PATH = TARGET_PATH + ".bak";
    private static final String TMP_PATH = "/data/local/tmp/" + ASSET_PATCH_NAME;

    private static final String PREF_NAME = "proxy_injector_prefs";
    private static final String KEY_BACKUP_EXISTS = "backup_exists";
    private static final String KEY_LAST_METHOD = "last_method";

    private final Context context;
    private final SharedPreferences prefs;

    public AdbInjector(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public long getAssetSizeBytes() {
        try (InputStream is = context.getAssets().open(ASSET_PATCH_NAME)) {
            byte[] buf = new byte[4096];
            long total = 0;
            int n;
            while ((n = is.read(buf)) != -1) {
                total += n;
            }
            return total;
        } catch (IOException e) {
            return 0L;
        }
    }

    public File copyAssetToCache() throws IOException {
        File cacheFile = new File(context.getCacheDir(), ASSET_PATCH_NAME);
        try (InputStream in = context.getAssets().open(ASSET_PATCH_NAME);
             FileOutputStream out = new FileOutputStream(cacheFile, false)) {
            byte[] buf = new byte[4096];
            int len;
            while ((len = in.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
            out.flush();
        }
        return cacheFile;
    }

    public void inject(PairingService service, PairingService.LogListener logger) throws IOException {
        logger.onLog(LogConsole.Level.INFO, "Copying assets/" + ASSET_PATCH_NAME + " to cache directory...");
        File cachedPatch = copyAssetToCache();
        byte[] patchBytes = readFileBytes(cachedPatch);

        logger.onLog(LogConsole.Level.ADB, "[ADB] Staging patch to " + TMP_PATH + " (" + patchBytes.length + " bytes)");
        String b64 = Base64.encodeToString(patchBytes, Base64.NO_WRAP);
        service.execShell("mkdir -p " + TARGET_DIR);

        // Stream base64 chunks safely over shell channel
        service.execShell("rm -f " + TMP_PATH);
        int chunkSize = 2048;
        for (int i = 0; i < b64.length(); i += chunkSize) {
            int end = Math.min(i + chunkSize, b64.length());
            String chunk = b64.substring(i, end);
            service.execShell("printf '%s' '" + chunk + "' >> " + TMP_PATH + ".b64");
        }
        service.execShell("base64 -d " + TMP_PATH + ".b64 > " + TMP_PATH + " && rm -f " + TMP_PATH + ".b64");

        // Backup existing patch if present
        String checkExisting = service.execShell("[ -f " + TARGET_PATH + " ] && echo EXISTS || echo MISSING");
        if (checkExisting.contains("EXISTS")) {
            logger.onLog(LogConsole.Level.ADB, "[ADB] cp " + TARGET_PATH + " " + BACKUP_PATH);
            service.execShell("cp " + TARGET_PATH + " " + BACKUP_PATH);
            setBackupExists(true);
        } else {
            logger.onLog(LogConsole.Level.INFO, "No prior patch at target; clean backup snapshot recorded.");
            service.execShell("touch " + BACKUP_PATH);
            setBackupExists(true);
        }

        // Permissions & atomic move
        logger.onLog(LogConsole.Level.ADB, "[ADB] chmod 644 " + TMP_PATH);
        service.execShell("chmod 644 " + TMP_PATH);

        logger.onLog(LogConsole.Level.ADB, "[ADB] mv -f " + TMP_PATH + " " + TARGET_PATH);
        service.execShell("mv -f " + TMP_PATH + " " + TARGET_PATH);

        // Verify injection
        String verifyOut = service.execShell("ls -la " + TARGET_PATH);
        logger.onLog(LogConsole.Level.ADB, "[ADB] Verify: " + verifyOut);
        if (!verifyOut.contains(ASSET_PATCH_NAME)) {
            throw new IOException("Verification failed: target file missing after move.");
        }

        prefs.edit().putString(KEY_LAST_METHOD, "ADB WIRELESS").apply();
        logger.onLog(LogConsole.Level.SUCCESS, "Injection complete via ADB WIRELESS.");
    }

    public void reset(PairingService service, PairingService.LogListener logger) throws IOException {
        logger.onLog(LogConsole.Level.ADB, "[ADB] mv -f " + BACKUP_PATH + " " + TARGET_PATH);
        String out = service.execShell("if [ -s " + BACKUP_PATH + " ]; then mv -f " + BACKUP_PATH + " " + TARGET_PATH + "; else rm -f " + TARGET_PATH + " " + BACKUP_PATH + "; fi");
        if (!out.isEmpty()) {
            logger.onLog(LogConsole.Level.ADB, "[ADB] " + out);
        }
        setBackupExists(false);
        logger.onLog(LogConsole.Level.SUCCESS, "Proxy reset complete. Original state restored.");
    }

    public boolean hasBackup() {
        return prefs.getBoolean(KEY_BACKUP_EXISTS, false);
    }

    public void setBackupExists(boolean exists) {
        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, exists).apply();
    }

    private byte[] readFileBytes(File file) throws IOException {
        try (InputStream in = context.openFileInput(file.getName())) {
            return readStream(in);
        } catch (Exception ignored) {
            try (InputStream in = new java.io.FileInputStream(file)) {
                return readStream(in);
            }
        }
    }

    private byte[] readStream(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
