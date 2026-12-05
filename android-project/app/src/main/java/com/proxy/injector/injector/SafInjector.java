package com.proxy.injector.injector;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;

import com.proxy.injector.service.PairingService;
import com.proxy.injector.util.LogConsole;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Storage & SAF fallback engine supporting all 4 payload files across:
 * - Android 8-10 (API 26-29): Runtime WRITE_EXTERNAL_STORAGE + direct File I/O to /Android/data
 * - Android 11+ (API 30+): SAF ACTION_OPEN_DOCUMENT_TREE (and MANAGE_EXTERNAL_STORAGE fallback)
 */
public final class SafInjector {

    public static final int REQ_LEGACY_STORAGE = 2000;
    public static final int REQ_MANAGE_STORAGE = 2001;
    public static final int REQ_OPEN_DOCUMENT_TREE = 2002;

    private static final String PREF_NAME = "proxy_injector_prefs";
    private static final String KEY_SAF_TREE_URI = "saf_tree_uri";
    private static final String KEY_BACKUP_EXISTS = "backup_exists";
    private static final String KEY_LAST_METHOD = "last_method";

    private final Context context;
    private final SharedPreferences prefs;

    public SafInjector(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public boolean isLegacyAndroid() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.R;
    }

    public boolean hasLegacyStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return true;
        }
        boolean writeGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean readGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        return writeGranted && readGranted;
    }

    public void requestLegacyStoragePermission(Activity activity) {
        ActivityCompat.requestPermissions(
                activity,
                new String[]{
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                },
                REQ_LEGACY_STORAGE
        );
    }

    public boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return hasLegacyStoragePermission();
    }

    public void requestAllFilesAccess(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivityForResult(intent, REQ_MANAGE_STORAGE);
            } catch (Exception e) {
                Intent fallback = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                activity.startActivityForResult(fallback, REQ_MANAGE_STORAGE);
            }
        } else {
            requestLegacyStoragePermission(activity);
        }
    }

    public void requestSafDirectoryGrant(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Uri initialUri = Uri.parse(
                    "content://com.android.externalstorage.documents/document/primary%3AAndroid%2Fdata%2Fcom.dts.freefireth%2Ffiles"
            );
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
        }
        activity.startActivityForResult(intent, REQ_OPEN_DOCUMENT_TREE);
    }

    public void persistTreePermission(Intent data) {
        if (data == null || data.getData() == null) return;
        Uri treeUri = data.getData();
        int takeFlags = data.getFlags()
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (takeFlags == 0) {
            takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        }
        try {
            context.getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
        } catch (SecurityException ignored) {
            // Some OEM document providers do not support persistable flags
        }
        prefs.edit().putString(KEY_SAF_TREE_URI, treeUri.toString()).apply();
    }

    public boolean hasSafTreeGrant() {
        String uriStr = prefs.getString(KEY_SAF_TREE_URI, null);
        if (uriStr == null) return false;
        DocumentFile dir = DocumentFile.fromTreeUri(context, Uri.parse(uriStr));
        return dir != null && dir.exists() && dir.canWrite();
    }

    public boolean hasWriteAccess() {
        if (isLegacyAndroid()) {
            return hasLegacyStoragePermission() || hasSafTreeGrant();
        }
        return hasSafTreeGrant();
    }

    public String getRecommendedFallbackMethodLabel() {
        if (isLegacyAndroid()) {
            return hasSafTreeGrant() ? "SAF DIRECT" : "STORAGE DIRECT";
        }
        return "SAF DIRECT";
    }

    public void requestAppropriateAccess(Activity activity, PairingService.LogListener logger) {
        if (isLegacyAndroid()) {
            if (!hasLegacyStoragePermission()) {
                logger.onLog(LogConsole.Level.INFO,
                        "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "): requesting WRITE_EXTERNAL_STORAGE...");
                requestLegacyStoragePermission(activity);
            } else {
                logger.onLog(LogConsole.Level.INFO, "Requesting SAF directory grant fallback...");
                requestSafDirectoryGrant(activity);
            }
        } else {
            logger.onLog(LogConsole.Level.INFO,
                    "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "): select Android/data/com.dts.freefireth/files...");
            requestSafDirectoryGrant(activity);
        }
    }

    public void inject(PairingService.LogListener logger) throws IOException {
        String uriString = prefs.getString(KEY_SAF_TREE_URI, null);

        if (isLegacyAndroid() && hasLegacyStoragePermission()) {
            long totalBytes = injectViaDirectFile(logger);
            prefs.edit().putString(KEY_LAST_METHOD, "STORAGE DIRECT").apply();
            logger.onLog(LogConsole.Level.SUCCESS,
                    "Bundle injection complete via STORAGE DIRECT (" + AdbInjector.PAYLOAD_FILES.length + " files, " + totalBytes + " bytes).");
            return;
        }

        if (uriString != null) {
            long totalBytes = injectViaSafTree(Uri.parse(uriString), logger);
            prefs.edit().putString(KEY_LAST_METHOD, "SAF DIRECT").apply();
            logger.onLog(LogConsole.Level.SUCCESS,
                    "Bundle injection complete via SAF DIRECT (" + AdbInjector.PAYLOAD_FILES.length + " files, " + totalBytes + " bytes).");
            return;
        }

        if (hasAllFilesAccess()) {
            long totalBytes = injectViaDirectFile(logger);
            prefs.edit().putString(KEY_LAST_METHOD, "STORAGE DIRECT").apply();
            logger.onLog(LogConsole.Level.SUCCESS,
                    "Bundle injection complete via STORAGE DIRECT (" + AdbInjector.PAYLOAD_FILES.length + " files, " + totalBytes + " bytes).");
            return;
        }

        throw new IOException("Write permission not granted for target data directory.");
    }

    public void reset(PairingService.LogListener logger) throws IOException {
        String uriString = prefs.getString(KEY_SAF_TREE_URI, null);

        if (isLegacyAndroid() && hasLegacyStoragePermission()) {
            resetViaDirectFile(logger);
        } else if (uriString != null) {
            resetViaSafTree(Uri.parse(uriString), logger);
        } else if (hasAllFilesAccess()) {
            resetViaDirectFile(logger);
        } else {
            throw new IOException("Write permission missing for restore.");
        }

        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, false).apply();
        logger.onLog(LogConsole.Level.SUCCESS,
                "Backup restored for all " + AdbInjector.PAYLOAD_FILES.length + " payload files.");
    }

    private DocumentFile resolveTargetFilesDir(DocumentFile pickedRoot) throws IOException {
        if (pickedRoot == null || !pickedRoot.canWrite()) {
            throw new IOException("Granted directory is not writable.");
        }
        String name = pickedRoot.getName();
        if ("files".equals(name)) {
            return pickedRoot;
        }
        if (AdbInjector.TARGET_PACKAGE.equals(name)) {
            DocumentFile filesDir = pickedRoot.findFile("files");
            if (filesDir == null) {
                filesDir = pickedRoot.createDirectory("files");
            }
            if (filesDir == null) {
                throw new IOException("Unable to access or create files/ directory.");
            }
            return filesDir;
        }
        if ("data".equals(name)) {
            DocumentFile pkgDir = pickedRoot.findFile(AdbInjector.TARGET_PACKAGE);
            if (pkgDir == null) {
                pkgDir = pickedRoot.createDirectory(AdbInjector.TARGET_PACKAGE);
            }
            if (pkgDir == null) {
                throw new IOException("Package folder com.dts.freefireth not found in Android/data.");
            }
            DocumentFile filesDir = pkgDir.findFile("files");
            if (filesDir == null) {
                filesDir = pkgDir.createDirectory("files");
            }
            if (filesDir == null) {
                throw new IOException("Unable to access files/ inside com.dts.freefireth.");
            }
            return filesDir;
        }
        return pickedRoot;
    }

    private long injectViaSafTree(Uri treeUri, PairingService.LogListener logger) throws IOException {
        DocumentFile pickedRoot = DocumentFile.fromTreeUri(context, treeUri);
        DocumentFile targetDir = resolveTargetFilesDir(pickedRoot);
        ContentResolver resolver = context.getContentResolver();
        long totalBytes = 0L;

        for (int i = 0; i < AdbInjector.PAYLOAD_FILES.length; i++) {
            String fileName = AdbInjector.PAYLOAD_FILES[i];
            byte[] payloadBytes = readAssetBytes(fileName);
            totalBytes += payloadBytes.length;

            DocumentFile existingTarget = targetDir.findFile(fileName);
            if (existingTarget != null && existingTarget.exists()) {
                byte[] originalBytes = readContentUri(resolver, existingTarget.getUri());
                DocumentFile backupDoc = targetDir.findFile(fileName + ".bak");
                if (backupDoc == null) {
                    backupDoc = targetDir.createFile("*/*", fileName + ".bak");
                }
                if (backupDoc != null) {
                    writeContentUri(resolver, backupDoc.getUri(), originalBytes);
                }
                logger.onLog(LogConsole.Level.INFO, "SAF backup created: " + fileName + ".bak");
            }

            DocumentFile targetDoc = existingTarget != null
                    ? existingTarget
                    : targetDir.createFile(resolveMimeType(fileName), fileName);
            if (targetDoc == null) {
                throw new IOException("Failed to create " + fileName + " via SAF.");
            }
            writeContentUri(resolver, targetDoc.getUri(), payloadBytes);
            logger.onLog(LogConsole.Level.INFO,
                    "(" + (i + 1) + "/" + AdbInjector.PAYLOAD_FILES.length + ") SAF wrote " + fileName + " (" + payloadBytes.length + " bytes)");
        }

        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, true).apply();
        return totalBytes;
    }

    private void resetViaSafTree(Uri treeUri, PairingService.LogListener logger) throws IOException {
        DocumentFile pickedRoot = DocumentFile.fromTreeUri(context, treeUri);
        DocumentFile targetDir = resolveTargetFilesDir(pickedRoot);
        ContentResolver resolver = context.getContentResolver();

        for (String fileName : AdbInjector.PAYLOAD_FILES) {
            DocumentFile backupDoc = targetDir.findFile(fileName + ".bak");
            DocumentFile targetDoc = targetDir.findFile(fileName);

            if (backupDoc != null && backupDoc.exists()) {
                byte[] backupBytes = readContentUri(resolver, backupDoc.getUri());
                if (targetDoc == null) {
                    targetDoc = targetDir.createFile(resolveMimeType(fileName), fileName);
                }
                if (targetDoc != null) {
                    writeContentUri(resolver, targetDoc.getUri(), backupBytes);
                }
                backupDoc.delete();
                logger.onLog(LogConsole.Level.INFO, "Restored " + fileName + " from SAF backup.");
            } else if (targetDoc != null && targetDoc.exists()) {
                targetDoc.delete();
                logger.onLog(LogConsole.Level.INFO, "Removed injected " + fileName + " via SAF.");
            }
        }
    }

    private long injectViaDirectFile(PairingService.LogListener logger) throws IOException {
        File dir = new File(AdbInjector.TARGET_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Permission denied creating " + AdbInjector.TARGET_DIR);
        }
        if (!dir.canWrite()) {
            throw new IOException("Directory not writable: " + AdbInjector.TARGET_DIR);
        }

        long totalBytes = 0L;
        for (int i = 0; i < AdbInjector.PAYLOAD_FILES.length; i++) {
            String fileName = AdbInjector.PAYLOAD_FILES[i];
            byte[] payloadBytes = readAssetBytes(fileName);
            totalBytes += payloadBytes.length;

            File target = new File(dir, fileName);
            File backup = new File(dir, fileName + ".bak");
            if (target.exists()) {
                copyFile(target, backup);
                logger.onLog(LogConsole.Level.INFO, "Backup written: " + backup.getName());
            }

            try (FileOutputStream fos = new FileOutputStream(target, false)) {
                fos.write(payloadBytes);
                fos.flush();
            }
            if (!target.exists() || target.length() != payloadBytes.length) {
                throw new IOException("Verification failed after writing " + fileName);
            }
            logger.onLog(LogConsole.Level.INFO,
                    "(" + (i + 1) + "/" + AdbInjector.PAYLOAD_FILES.length + ") Wrote " + fileName + " (" + payloadBytes.length + " bytes)");
        }

        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, true).apply();
        return totalBytes;
    }

    private void resetViaDirectFile(PairingService.LogListener logger) throws IOException {
        File dir = new File(AdbInjector.TARGET_DIR);
        for (String fileName : AdbInjector.PAYLOAD_FILES) {
            File target = new File(dir, fileName);
            File backup = new File(dir, fileName + ".bak");
            if (backup.exists()) {
                copyFile(backup, target);
                backup.delete();
                logger.onLog(LogConsole.Level.INFO, "Restored " + fileName + " from backup.");
            } else if (target.exists()) {
                target.delete();
                logger.onLog(LogConsole.Level.INFO, "Removed injected " + fileName + ".");
            }
        }
    }

    private String resolveMimeType(String fileName) {
        if (fileName.endsWith(".json")) return "application/json";
        if (fileName.endsWith(".txt")) return "text/plain";
        return "*/*";
    }

    private byte[] readAssetBytes(String assetName) throws IOException {
        try (InputStream in = context.getAssets().open(assetName);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private byte[] readContentUri(ContentResolver resolver, Uri uri) throws IOException {
        try (InputStream in = resolver.openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IOException("Unable to open InputStream for " + uri);
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private void writeContentUri(ContentResolver resolver, Uri uri, byte[] data) throws IOException {
        try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("Unable to open OutputStream for " + uri);
            out.write(data);
            out.flush();
        }
    }

    private void copyFile(File src, File dst) throws IOException {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst, false)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
    }
}
