package com.proxy.injector.injector;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.proxy.injector.service.PairingService;
import com.proxy.injector.util.LogConsole;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Primary multi-file injection engine over ADB wireless shell channel.
 * Injects the complete Free Fire bundle into /sdcard/Android/data/com.dts.freefireth/files/.
 */
public final class AdbInjector {

    public static final String ASSET_PATCH_NAME = "Assembly-CSharp-patch.bytes";
    public static final String[] PAYLOAD_FILES = {
            "Assembly-CSharp-patch.bytes",
            "localConfig.json",
            "auth.txt",
            "ffrtc_log.txt"
    };

    public static final String TARGET_PACKAGE = "com.dts.freefireth";
    public static final String TARGET_DIR = "/sdcard/Android/data/" + TARGET_PACKAGE + "/files";
    public static final String TARGET_PATH = TARGET_DIR + "/" + ASSET_PATCH_NAME;
    public static final String BACKUP_PATH = TARGET_PATH + ".bak";
    private static final String TMP_DIR = "/data/local/tmp";

    private static final String PREF_NAME = "proxy_injector_prefs";
    private static final String KEY_BACKUP_EXISTS = "backup_exists";
    private static final String KEY_LAST_METHOD = "last_method";

    private final Context context;
    private final SharedPreferences prefs;

    public AdbInjector(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public long getTotalAssetSizeBytes() {
        long total = 0L;
        for (String fileName : PAYLOAD_FILES) {
            total += getAssetSizeBytes(fileName);
        }
        return total;
    }

    public long getAssetSizeBytes(String assetName) {
        try (InputStream is = context.getAssets().open(assetName)) {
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

    public File copyAssetToCache(String assetName) throws IOException {
        File cacheFile = new File(context.getCacheDir(), assetName);
        try (InputStream in = context.getAssets().open(assetName);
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
        logger.onLog(LogConsole.Level.INFO,
                "Preparing " + PAYLOAD_FILES.length + " payload files from assets/...");

        service.execShell("mkdir -p " + TARGET_DIR);

        for (int idx = 0; idx < PAYLOAD_FILES.length; idx++) {
            String fileName = PAYLOAD_FILES[idx];
            String tmpPath = TMP_DIR + "/" + fileName;
            String targetPath = TARGET_DIR + "/" + fileName;
            String backupPath = targetPath + ".bak";

            File cachedFile = copyAssetToCache(fileName);
            byte[] payloadBytes = readFileBytes(cachedFile);

            logger.onLog(LogConsole.Level.ADB,
                    "[ADB] (" + (idx + 1) + "/" + PAYLOAD_FILES.length + ") Staging " + fileName + " (" + payloadBytes.length + " bytes)");

            String b64 = Base64.encodeToString(payloadBytes, Base64.NO_WRAP);
            service.execShell("rm -f " + tmpPath + " " + tmpPath + ".b64");
            int chunkSize = 8192;
            for (int i = 0; i < b64.length(); i += chunkSize) {
                int end = Math.min(i + chunkSize, b64.length());
                String chunk = b64.substring(i, end);
                service.execShell("printf '%s' '" + chunk + "' >> " + tmpPath + ".b64");
            }
            service.execShell("base64 -d " + tmpPath + ".b64 > " + tmpPath + " && rm -f " + tmpPath + ".b64");

            // Backup existing target file if present, else record clean marker
            String checkExisting = service.execShell("[ -f " + targetPath + " ] && echo EXISTS || echo MISSING");
            if (checkExisting.contains("EXISTS")) {
                logger.onLog(LogConsole.Level.ADB, "[ADB] cp " + targetPath + " " + backupPath);
                service.execShell("cp " + targetPath + " " + backupPath);
            } else {
                service.execShell("rm -f " + backupPath + " && touch " + backupPath);
            }

            logger.onLog(LogConsole.Level.ADB, "[ADB] chmod 644 " + tmpPath + " && mv -f -> " + fileName);
            service.execShell("chmod 644 " + tmpPath + " && mv -f " + tmpPath + " " + targetPath);
        }

        setBackupExists(true);

        // Verify all payload files at destination
        String verifyOut = service.execShell("ls -la " + TARGET_DIR);
        for (String fileName : PAYLOAD_FILES) {
            if (!verifyOut.contains(fileName)) {
                throw new IOException("Verification failed: missing " + fileName + " at target.");
            }
        }
        logger.onLog(LogConsole.Level.ADB, "[ADB] Verify OK: all " + PAYLOAD_FILES.length + " files present in " + TARGET_DIR);

        prefs.edit().putString(KEY_LAST_METHOD, "ADB WIRELESS").apply();
        logger.onLog(LogConsole.Level.SUCCESS,
                "Bundle injection complete via ADB WIRELESS (" + PAYLOAD_FILES.length + " files).");
    }

    public void reset(PairingService service, PairingService.LogListener logger) throws IOException {
        for (String fileName : PAYLOAD_FILES) {
            String targetPath = TARGET_DIR + "/" + fileName;
            String backupPath = targetPath + ".bak";
            logger.onLog(LogConsole.Level.ADB, "[ADB] Restoring " + fileName + "...");
            service.execShell("if [ -s " + backupPath + " ]; then mv -f " + backupPath + " " + targetPath + "; else rm -f " + targetPath + " " + backupPath + "; fi");
        }
        setBackupExists(false);
        logger.onLog(LogConsole.Level.SUCCESS, "Proxy reset complete. All " + PAYLOAD_FILES.length + " files restored.");
    }

    public boolean hasBackup() {
        return prefs.getBoolean(KEY_BACKUP_EXISTS, false);
    }

    public void setBackupExists(boolean exists) {
        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, exists).apply();
    }

    private byte[] readFileBytes(File file) throws IOException {
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
