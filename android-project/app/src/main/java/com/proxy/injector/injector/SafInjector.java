package com.proxy.injector.injector;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;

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
 * Fallback injection engine using Storage Access Framework (SAF) or MANAGE_EXTERNAL_STORAGE
 * when ADB wireless is unavailable.
 */
public final class SafInjector {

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

    public boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return true;
    }

    public void requestAllFilesAccess(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            intent.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivityForResult(intent, REQ_MANAGE_STORAGE);
        }
    }

    public void requestSafDirectoryGrant(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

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
        context.getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
        prefs.edit().putString(KEY_SAF_TREE_URI, treeUri.toString()).apply();
    }

    public boolean hasSafTreeGrant() {
        return prefs.getString(KEY_SAF_TREE_URI, null) != null;
    }

    public void inject(PairingService.LogListener logger) throws IOException {
        byte[] patchBytes = readAssetBytes();
        String uriString = prefs.getString(KEY_SAF_TREE_URI, null);

        if (uriString != null) {
            injectViaSafTree(Uri.parse(uriString), patchBytes, logger);
        } else if (hasAllFilesAccess()) {
            injectViaDirectFile(patchBytes, logger);
        } else {
            throw new IOException("SAF directory grant or MANAGE_EXTERNAL_STORAGE required.");
        }

        prefs.edit().putString(KEY_LAST_METHOD, "SAF DIRECT").apply();
        logger.onLog(LogConsole.Level.SUCCESS, "Injection complete via SAF DIRECT (" + patchBytes.length + " bytes).");
    }

    public void reset(PairingService.LogListener logger) throws IOException {
        String uriString = prefs.getString(KEY_SAF_TREE_URI, null);
        if (uriString != null) {
            resetViaSafTree(Uri.parse(uriString), logger);
        } else if (hasAllFilesAccess()) {
            resetViaDirectFile(logger);
        } else {
            throw new IOException("SAF directory grant missing for restore.");
        }
        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, false).apply();
        logger.onLog(LogConsole.Level.SUCCESS, "Backup restored via SAF DIRECT.");
    }

    private void injectViaSafTree(Uri treeUri, byte[] patchBytes, PairingService.LogListener logger) throws IOException {
        DocumentFile rootDir = DocumentFile.fromTreeUri(context, treeUri);
        if (rootDir == null || !rootDir.canWrite()) {
            throw new IOException("Cannot write to granted SAF directory.");
        }

        ContentResolver resolver = context.getContentResolver();
        DocumentFile existingTarget = rootDir.findFile(AdbInjector.ASSET_PATCH_NAME);
        if (existingTarget != null && existingTarget.exists()) {
            byte[] originalBytes = readContentUri(resolver, existingTarget.getUri());
            DocumentFile backupDoc = rootDir.findFile(AdbInjector.ASSET_PATCH_NAME + ".bak");
            if (backupDoc == null) {
                backupDoc = rootDir.createFile("application/octet-stream", AdbInjector.ASSET_PATCH_NAME + ".bak");
            }
            if (backupDoc != null) {
                writeContentUri(resolver, backupDoc.getUri(), originalBytes);
            }
            logger.onLog(LogConsole.Level.INFO, "SAF backup created: " + AdbInjector.ASSET_PATCH_NAME + ".bak");
        } else {
            // Persist empty marker in app cache so Reset knows it can safely remove the injected file
            File marker = new File(context.getFilesDir(), "saf_clean_backup.marker");
            try (FileOutputStream fos = new FileOutputStream(marker, false)) {
                fos.write(0);
            }
        }
        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, true).apply();

        DocumentFile targetDoc = existingTarget != null
                ? existingTarget
                : rootDir.createFile("application/octet-stream", AdbInjector.ASSET_PATCH_NAME);
        if (targetDoc == null) {
            throw new IOException("Failed to create target patch document via SAF.");
        }
        writeContentUri(resolver, targetDoc.getUri(), patchBytes);
    }

    private void resetViaSafTree(Uri treeUri, PairingService.LogListener logger) throws IOException {
        DocumentFile rootDir = DocumentFile.fromTreeUri(context, treeUri);
        if (rootDir == null || !rootDir.canWrite()) {
            throw new IOException("Cannot access granted SAF directory.");
        }
        ContentResolver resolver = context.getContentResolver();
        DocumentFile backupDoc = rootDir.findFile(AdbInjector.ASSET_PATCH_NAME + ".bak");
        DocumentFile targetDoc = rootDir.findFile(AdbInjector.ASSET_PATCH_NAME);

        if (backupDoc != null && backupDoc.exists()) {
            byte[] backupBytes = readContentUri(resolver, backupDoc.getUri());
            if (targetDoc == null) {
                targetDoc = rootDir.createFile("application/octet-stream", AdbInjector.ASSET_PATCH_NAME);
            }
            if (targetDoc != null) {
                writeContentUri(resolver, targetDoc.getUri(), backupBytes);
            }
            backupDoc.delete();
            logger.onLog(LogConsole.Level.INFO, "Overwrote target with backup bytes via ContentResolver.");
        } else if (targetDoc != null && targetDoc.exists()) {
            targetDoc.delete();
            logger.onLog(LogConsole.Level.INFO, "Removed injected patch file via SAF.");
        }
    }

    private void injectViaDirectFile(byte[] patchBytes, PairingService.LogListener logger) throws IOException {
        File dir = new File(AdbInjector.TARGET_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Unable to access " + AdbInjector.TARGET_DIR);
        }
        File target = new File(dir, AdbInjector.ASSET_PATCH_NAME);
        File backup = new File(dir, AdbInjector.ASSET_PATCH_NAME + ".bak");
        if (target.exists()) {
            copyFile(target, backup);
            logger.onLog(LogConsole.Level.INFO, "Direct backup written to " + backup.getName());
        }
        prefs.edit().putBoolean(KEY_BACKUP_EXISTS, true).apply();
        try (FileOutputStream fos = new FileOutputStream(target, false)) {
            fos.write(patchBytes);
            fos.flush();
        }
    }

    private void resetViaDirectFile(PairingService.LogListener logger) throws IOException {
        File dir = new File(AdbInjector.TARGET_DIR);
        File target = new File(dir, AdbInjector.ASSET_PATCH_NAME);
        File backup = new File(dir, AdbInjector.ASSET_PATCH_NAME + ".bak");
        if (backup.exists()) {
            copyFile(backup, target);
            backup.delete();
            logger.onLog(LogConsole.Level.INFO, "Restored original file from " + backup.getName());
        } else if (target.exists()) {
            target.delete();
            logger.onLog(LogConsole.Level.INFO, "Removed injected patch file.");
        }
    }

    private byte[] readAssetBytes() throws IOException {
        try (InputStream in = context.getAssets().open(AdbInjector.ASSET_PATCH_NAME);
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
