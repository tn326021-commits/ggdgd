package com.proxy.injector;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatButton;
import androidx.core.content.ContextCompat;

import com.proxy.injector.injector.AdbInjector;
import com.proxy.injector.injector.SafInjector;
import com.proxy.injector.service.PairingService;
import com.proxy.injector.util.LogConsole;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen terminal interface for PROXY INJECTOR targeting com.dts.freefireth.
 */
public class MainActivity extends AppCompatActivity {

    private enum InjectStatus {
        IDLE,
        INJECTING,
        INJECTED,
        RESET
    }

    private View viewAdbDot;
    private TextView tvAdbPill;
    private TextView tvStatusValue;
    private TextView tvMethodValue;
    private TextView tvPatchSize;
    private TextView tvBackupStatus;
    private TextView tvStorageStatus;
    private TextView btnGrantStorage;
    private ProgressBar progressInject;
    private AppCompatButton btnInjectProxy;
    private AppCompatButton btnResetProxy;
    private AppCompatButton btnLaunchGame;
    private ScrollView scrollConsole;
    private TextView tvConsoleLog;

    private final LogConsole logConsole = new LogConsole();
    private final ExecutorService workerExecutor = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private AdbInjector adbInjector;
    private SafInjector safInjector;
    private PairingService pairingService;
    private boolean isServiceBound = false;

    private InjectStatus currentStatus = InjectStatus.IDLE;
    private PairingService.AdbState currentAdbState = PairingService.AdbState.CONNECTING;
    private boolean cursorVisible = true;
    private boolean pendingInjectAfterGrant = false;

    private final Runnable cursorBlinkRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentStatus == InjectStatus.INJECTING) {
                cursorVisible = !cursorVisible;
                tvStatusValue.setText(cursorVisible ? "INJECTING ▌" : "INJECTING  ");
                uiHandler.postDelayed(this, 450L);
            }
        }
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            PairingService.LocalBinder localBinder = (PairingService.LocalBinder) binder;
            pairingService = localBinder.getService();
            isServiceBound = true;

            pairingService.setLogListener((level, message) -> appendLog(level, message));
            pairingService.getAdbState().observe(MainActivity.this, state -> {
                updateAdbStatusUi(state);
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isServiceBound = false;
            pairingService = null;
            updateAdbStatusUi(PairingService.AdbState.DISCONNECTED);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        adbInjector = new AdbInjector(this);
        safInjector = new SafInjector(this);

        bindViews();
        initializeSystemStatus();
        setupButtonListeners();
        startAndBindPairingService();

        appendLog(LogConsole.Level.INFO, "PROXY INJECTOR initialized (Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT + ").");
        appendLog(LogConsole.Level.INFO, "Target package: " + AdbInjector.TARGET_PACKAGE);
        appendLog(LogConsole.Level.INFO, "Payload bundle: " + AdbInjector.PAYLOAD_FILES.length + " files (" + formatSizeKb(adbInjector.getTotalAssetSizeBytes()) + ")");

        // Prompt legacy Android (8-10) immediately if storage permission isn't granted yet
        if (safInjector.isLegacyAndroid() && !safInjector.hasLegacyStoragePermission()) {
            appendLog(LogConsole.Level.INFO, "Requesting storage permission for Android " + Build.VERSION.RELEASE + " data access...");
            safInjector.requestLegacyStoragePermission(this);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStorageUi();
        updateAdbStatusUi(currentAdbState);
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(cursorBlinkRunnable);
        if (isServiceBound) {
            if (pairingService != null) {
                pairingService.setLogListener(null);
            }
            unbindService(serviceConnection);
            isServiceBound = false;
        }
        workerExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SafInjector.REQ_LEGACY_STORAGE) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            refreshStorageUi();
            updateAdbStatusUi(currentAdbState);

            if (granted && safInjector.hasLegacyStoragePermission()) {
                appendLog(LogConsole.Level.SUCCESS, "Storage write permission granted (Android " + Build.VERSION.RELEASE + ").");
                if (pendingInjectAfterGrant) {
                    pendingInjectAfterGrant = false;
                    performInjection();
                }
            } else {
                appendLog(LogConsole.Level.ERROR, "Storage permission denied. Enable Files permission or pick directory via SAF.");
                if (!shouldShowRequestPermissionRationale(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                    // Permanently denied: offer SAF tree fallback or app settings
                    safInjector.requestSafDirectoryGrant(this);
                } else {
                    pendingInjectAfterGrant = false;
                    setInjectStatus(InjectStatus.IDLE);
                }
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SafInjector.REQ_MANAGE_STORAGE) {
            refreshStorageUi();
            if (safInjector.hasAllFilesAccess()) {
                appendLog(LogConsole.Level.SUCCESS, "MANAGE_EXTERNAL_STORAGE permission granted.");
                if (pendingInjectAfterGrant) {
                    pendingInjectAfterGrant = false;
                    performInjection();
                }
            } else {
                appendLog(LogConsole.Level.ERROR, "All files access denied; requesting SAF directory tree...");
                safInjector.requestSafDirectoryGrant(this);
            }
        } else if (requestCode == SafInjector.REQ_OPEN_DOCUMENT_TREE) {
            if (resultCode == RESULT_OK && data != null) {
                safInjector.persistTreePermission(data);
                refreshStorageUi();
                updateAdbStatusUi(currentAdbState);
                appendLog(LogConsole.Level.SUCCESS, "Directory write grant acquired for game files.");
                if (pendingInjectAfterGrant) {
                    pendingInjectAfterGrant = false;
                    performInjection();
                }
            } else {
                pendingInjectAfterGrant = false;
                setInjectStatus(InjectStatus.IDLE);
                appendLog(LogConsole.Level.ERROR, "Directory access selection cancelled.");
            }
        }
    }

    private void bindViews() {
        viewAdbDot = findViewById(R.id.viewAdbDot);
        tvAdbPill = findViewById(R.id.tvAdbPill);
        tvStatusValue = findViewById(R.id.tvStatusValue);
        tvMethodValue = findViewById(R.id.tvMethodValue);
        tvPatchSize = findViewById(R.id.tvPatchSize);
        tvBackupStatus = findViewById(R.id.tvBackupStatus);
        tvStorageStatus = findViewById(R.id.tvStorageStatus);
        btnGrantStorage = findViewById(R.id.btnGrantStorage);
        progressInject = findViewById(R.id.progressInject);
        btnInjectProxy = findViewById(R.id.btnInjectProxy);
        btnResetProxy = findViewById(R.id.btnResetProxy);
        btnLaunchGame = findViewById(R.id.btnLaunchGame);
        scrollConsole = findViewById(R.id.scrollConsole);
        tvConsoleLog = findViewById(R.id.tvConsoleLog);
    }

    private void initializeSystemStatus() {
        long sizeBytes = adbInjector.getTotalAssetSizeBytes();
        tvPatchSize.setText(formatSizeKb(sizeBytes));
        refreshBackupUi();
        refreshStorageUi();
        setInjectStatus(InjectStatus.IDLE);
        updateAdbStatusUi(PairingService.AdbState.CONNECTING);
    }

    private void setupButtonListeners() {
        btnInjectProxy.setOnClickListener(v -> performInjection());
        btnResetProxy.setOnClickListener(v -> performReset());
        btnLaunchGame.setOnClickListener(v -> launchFreeFire());
        btnGrantStorage.setOnClickListener(v -> {
            pendingInjectAfterGrant = false;
            if (safInjector.isLegacyAndroid()
                    && !safInjector.hasLegacyStoragePermission()
                    && !shouldShowRequestPermissionRationale(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    && hasRequestedLegacyBefore()) {
                Intent settingsIntent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(settingsIntent);
                appendLog(LogConsole.Level.INFO, "Opening App Info to grant Storage permission.");
            } else {
                markLegacyRequested();
                safInjector.requestAppropriateAccess(this, (level, msg) -> appendLog(level, msg));
            }
        });
    }

    private boolean hasRequestedLegacyBefore() {
        return getSharedPreferences("proxy_injector_prefs", MODE_PRIVATE)
                .getBoolean("legacy_perm_requested", false);
    }

    private void markLegacyRequested() {
        getSharedPreferences("proxy_injector_prefs", MODE_PRIVATE)
                .edit()
                .putBoolean("legacy_perm_requested", true)
                .apply();
    }

    private void startAndBindPairingService() {
        Intent serviceIntent = new Intent(this, PairingService.class);
        ContextCompat.startForegroundService(this, serviceIntent);
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);
    }

    private void updateAdbStatusUi(PairingService.AdbState state) {
        currentAdbState = state;
        boolean ready = state == PairingService.AdbState.READY;
        if (ready) {
            viewAdbDot.setBackgroundResource(R.drawable.dot_green);
            tvAdbPill.setText(R.string.adb_ready);
            tvAdbPill.setTextColor(Color.parseColor("#00FF41"));
            tvMethodValue.setText("ADB WIRELESS");
            tvMethodValue.setTextColor(Color.parseColor("#00C8FF"));
        } else {
            viewAdbDot.setBackgroundResource(R.drawable.dot_red);
            tvAdbPill.setText(R.string.adb_offline);
            tvAdbPill.setTextColor(Color.parseColor("#FF3333"));
            tvMethodValue.setText(safInjector.getRecommendedFallbackMethodLabel());
            tvMethodValue.setTextColor(Color.parseColor("#E0E0E0"));
        }
    }

    private void refreshStorageUi() {
        boolean granted = safInjector.hasWriteAccess();
        if (granted) {
            tvStorageStatus.setText("GRANTED");
            tvStorageStatus.setTextColor(Color.parseColor("#00FF41"));
            btnGrantStorage.setVisibility(View.GONE);
        } else {
            tvStorageStatus.setText("REQUIRED");
            tvStorageStatus.setTextColor(Color.parseColor("#FF3333"));
            btnGrantStorage.setVisibility(View.VISIBLE);
        }
    }

    private void setInjectStatus(InjectStatus status) {
        currentStatus = status;
        uiHandler.removeCallbacks(cursorBlinkRunnable);

        switch (status) {
            case IDLE:
                tvStatusValue.setText("IDLE");
                tvStatusValue.setTextColor(Color.parseColor("#E0E0E0"));
                progressInject.setVisibility(View.INVISIBLE);
                btnInjectProxy.setEnabled(true);
                btnInjectProxy.setText(R.string.btn_inject);
                btnInjectProxy.setTextColor(Color.parseColor("#00FF41"));
                break;

            case INJECTING:
                cursorVisible = true;
                tvStatusValue.setText("INJECTING ▌");
                tvStatusValue.setTextColor(Color.parseColor("#00FF41"));
                progressInject.setVisibility(View.VISIBLE);
                progressInject.setIndeterminate(true);
                btnInjectProxy.setEnabled(false);
                btnInjectProxy.setText(R.string.btn_injecting);
                btnInjectProxy.setTextColor(Color.parseColor("#555555"));
                uiHandler.postDelayed(cursorBlinkRunnable, 450L);
                break;

            case INJECTED:
                tvStatusValue.setText("INJECTED");
                tvStatusValue.setTextColor(Color.parseColor("#00FF41"));
                progressInject.setVisibility(View.VISIBLE);
                progressInject.setIndeterminate(false);
                progressInject.setProgress(100);
                btnInjectProxy.setEnabled(true);
                btnInjectProxy.setText(R.string.btn_inject);
                btnInjectProxy.setTextColor(Color.parseColor("#00FF41"));
                break;

            case RESET:
                tvStatusValue.setText("RESET");
                tvStatusValue.setTextColor(Color.parseColor("#00C8FF"));
                progressInject.setVisibility(View.INVISIBLE);
                btnInjectProxy.setEnabled(true);
                btnInjectProxy.setText(R.string.btn_inject);
                btnInjectProxy.setTextColor(Color.parseColor("#00FF41"));
                break;
        }
        refreshBackupUi();
    }

    private void refreshBackupUi() {
        boolean hasBackup = adbInjector.hasBackup();
        tvBackupStatus.setText(hasBackup ? "EXISTS" : "NONE");
        tvBackupStatus.setTextColor(Color.parseColor(hasBackup ? "#00FF41" : "#555555"));
        btnResetProxy.setEnabled(hasBackup && currentStatus != InjectStatus.INJECTING);
        btnResetProxy.setTextColor(Color.parseColor(btnResetProxy.isEnabled() ? "#FF3333" : "#555555"));
    }

    private void performInjection() {
        boolean useAdb = isServiceBound && pairingService != null && pairingService.isAdbReady();
        if (!useAdb && !safInjector.hasWriteAccess()) {
            pendingInjectAfterGrant = true;
            markLegacyRequested();
            safInjector.requestAppropriateAccess(this, (level, msg) -> appendLog(level, msg));
            return;
        }

        setInjectStatus(InjectStatus.INJECTING);
        workerExecutor.execute(() -> {
            try {
                if (useAdb) {
                    adbInjector.inject(pairingService, (level, msg) -> uiHandler.post(() -> appendLog(level, msg)));
                } else {
                    safInjector.inject((level, msg) -> uiHandler.post(() -> appendLog(level, msg)));
                }
                uiHandler.post(() -> setInjectStatus(InjectStatus.INJECTED));
            } catch (Exception e) {
                uiHandler.post(() -> {
                    appendLog(LogConsole.Level.ERROR, "Injection failed: " + e.getMessage());
                    setInjectStatus(InjectStatus.IDLE);
                });
            }
        });
    }

    private void performReset() {
        if (!adbInjector.hasBackup()) return;
        boolean useAdb = isServiceBound && pairingService != null && pairingService.isAdbReady();
        if (!useAdb && !safInjector.hasWriteAccess()) {
            pendingInjectAfterGrant = false;
            safInjector.requestAppropriateAccess(this, (level, msg) -> appendLog(level, msg));
            return;
        }

        setInjectStatus(InjectStatus.INJECTING);
        workerExecutor.execute(() -> {
            try {
                if (useAdb) {
                    adbInjector.reset(pairingService, (level, msg) -> uiHandler.post(() -> appendLog(level, msg)));
                } else {
                    safInjector.reset((level, msg) -> uiHandler.post(() -> appendLog(level, msg)));
                }
                uiHandler.post(() -> setInjectStatus(InjectStatus.RESET));
            } catch (Exception e) {
                uiHandler.post(() -> {
                    appendLog(LogConsole.Level.ERROR, "Reset failed: " + e.getMessage());
                    setInjectStatus(InjectStatus.IDLE);
                });
            }
        });
    }

    private void launchFreeFire() {
        PackageManager pm = getPackageManager();
        Intent launchIntent = pm.getLaunchIntentForPackage(AdbInjector.TARGET_PACKAGE);
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            appendLog(LogConsole.Level.SUCCESS, "Launching " + AdbInjector.TARGET_PACKAGE + "...");
            startActivity(launchIntent);
        } else {
            appendLog(LogConsole.Level.ERROR, "Package not installed: " + AdbInjector.TARGET_PACKAGE);
        }
    }

    private void appendLog(LogConsole.Level level, String message) {
        logConsole.append(level, message);
        logConsole.renderTo(tvConsoleLog, scrollConsole);
    }

    private String formatSizeKb(long bytes) {
        double kb = bytes / 1024.0;
        return String.format(Locale.US, "%.2f KB (%d B)", kb, bytes);
    }
}
