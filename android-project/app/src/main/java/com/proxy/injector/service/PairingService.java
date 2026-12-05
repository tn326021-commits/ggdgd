package com.proxy.injector.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.proxy.injector.util.AdbKeyManager;
import com.proxy.injector.util.LogConsole;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.cert.Certificate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import io.github.muntashirakon.adb.AdbConnection;
import io.github.muntashirakon.adb.AdbStream;
import io.github.muntashirakon.adb.LocalServices;
import io.github.muntashirakon.adb.PairingConnectionCtx;

/**
 * Foreground service managing localhost ADB wireless connection lifecycle,
 * SPAKE2 TLS pairing handshake, 5s shell health polling, and 3s reconnect backoff.
 */
public class PairingService extends Service {

    public enum AdbState {
        CONNECTING,
        PAIRED,
        READY,
        DISCONNECTED,
        ERROR
    }

    public interface LogListener {
        void onLog(LogConsole.Level level, String message);
    }

    private static final String CHANNEL_ID = "proxy_injector_adb_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final String LOCALHOST = "127.0.0.1";
    private static final int DEFAULT_ADB_PORT = 5555;
    private static final String MDNS_CONNECT_TYPE = "_adb-tls-connect._tcp.";
    private static final long POLL_INTERVAL_SEC = 5L;
    private static final long RETRY_BACKOFF_MS = 3000L;

    private final IBinder binder = new LocalBinder();
    private final MutableLiveData<AdbState> adbStateLiveData = new MutableLiveData<>(AdbState.DISCONNECTED);
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private AdbConnection adbConnection;
    private NsdManager nsdManager;
    private NsdManager.DiscoveryListener discoveryListener;
    private ScheduledFuture<?> pollFuture;
    private LogListener logListener;
    private volatile int discoveredPort = DEFAULT_ADB_PORT;
    private volatile boolean isRunning = false;

    public class LocalBinder extends Binder {
        public PairingService getService() {
            return PairingService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification("Initializing ADB wireless bridge..."));
        nsdManager = (NsdManager) getSystemService(Context.NSD_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!isRunning) {
            isRunning = true;
            startMdnsDiscovery();
            connectLocalAdb();
        }
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        stopMdnsDiscovery();
        stopHealthPoll();
        closeConnectionQuietly();
        scheduler.shutdownNow();
        ioExecutor.shutdownNow();
        super.onDestroy();
    }

    public LiveData<AdbState> getAdbState() {
        return adbStateLiveData;
    }

    public void setLogListener(@Nullable LogListener listener) {
        this.logListener = listener;
    }

    public boolean isAdbReady() {
        return adbStateLiveData.getValue() == AdbState.READY && adbConnection != null;
    }

    /**
     * Executes SPAKE2 TLS pairing handshake against localhost/mDNS pairing port.
     */
    public void pairWithCode(int pairingPort, String pairingCode, Runnable onPairedCallback) {
        ioExecutor.execute(() -> {
            adbStateLiveData.postValue(AdbState.CONNECTING);
            emitLog(LogConsole.Level.ADB, "[ADB] Starting SPAKE2 TLS pairing on " + LOCALHOST + ":" + pairingPort + "...");
            try {
                KeyPair keyPair = AdbKeyManager.getOrCreateKeyPair(getApplicationContext());
                Certificate certificate = AdbKeyManager.getOrCreateCertificate(getApplicationContext(), keyPair);
                byte[] codeBytes = AdbKeyManager.getPairingCodeBytes(pairingCode);
                String deviceName = AdbKeyManager.getDeviceIdentifier();

                try (PairingConnectionCtx pairingCtx = new PairingConnectionCtx(
                        LOCALHOST,
                        pairingPort,
                        codeBytes,
                        keyPair.getPrivate(),
                        certificate,
                        deviceName
                )) {
                    pairingCtx.start();
                }

                adbStateLiveData.postValue(AdbState.PAIRED);
                emitLog(LogConsole.Level.SUCCESS, "[ADB] SPAKE2 pairing handshake verified.");
                if (onPairedCallback != null) {
                    mainHandler.post(onPairedCallback);
                }
                connectLocalAdb();
            } catch (Exception e) {
                adbStateLiveData.postValue(AdbState.ERROR);
                emitLog(LogConsole.Level.ERROR, "[ADB] SPAKE2 pairing failed: " + e.getMessage());
            }
        });
    }

    public void connectLocalAdb() {
        if (!isRunning) return;
        ioExecutor.execute(() -> {
            if (adbConnection != null && adbConnection.isConnected()) {
                adbStateLiveData.postValue(AdbState.READY);
                return;
            }

            adbStateLiveData.postValue(AdbState.CONNECTING);
            int targetPort = discoveredPort > 0 ? discoveredPort : DEFAULT_ADB_PORT;
            emitLog(LogConsole.Level.ADB, "[ADB] Connecting to " + LOCALHOST + ":" + targetPort + "...");

            try {
                KeyPair keyPair = AdbKeyManager.getOrCreateKeyPair(getApplicationContext());
                Certificate certificate = AdbKeyManager.getOrCreateCertificate(getApplicationContext(), keyPair);
                AdbConnection.Builder builder = new AdbConnection.Builder(LOCALHOST, targetPort)
                        .setPrivateKey(keyPair.getPrivate())
                        .setCertificate(certificate)
                        .setApi(Build.VERSION.SDK_INT)
                        .setDeviceName(AdbKeyManager.getDeviceIdentifier());

                adbConnection = builder.build();
                boolean connected = adbConnection.connect(5000, TimeUnit.MILLISECONDS, false);
                if (connected) {
                    adbStateLiveData.postValue(AdbState.READY);
                    emitLog(LogConsole.Level.ADB, "[ADB] Connected to localhost:" + targetPort + " (shell channel ready).");
                    updateNotification("ADB READY · " + LOCALHOST + ":" + targetPort);
                    startHealthPoll();
                } else {
                    handleDisconnect("Daemon handshake timed out.");
                }
            } catch (Exception e) {
                handleDisconnect(e.getMessage() != null ? e.getMessage() : "Connection refused");
            }
        });
    }

    /**
     * Executes a shell command synchronously over the active ADB shell: channel.
     */
    public synchronized String execShell(String command) throws IOException {
        if (adbConnection == null || !adbConnection.isConnected()) {
            throw new IOException("ADB connection is not active.");
        }

        try (AdbStream stream = adbConnection.open(LocalServices.SHELL)) {
            OutputStream out = stream.openOutputStream();
            InputStream in = stream.openInputStream();

            String wrapped = command + "; echo __CMD_DONE__\n";
            out.write(wrapped.getBytes(StandardCharsets.UTF_8));
            out.flush();

            ByteArrayOutputStream bufferOut = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            long deadline = System.currentTimeMillis() + 8000L;

            while (System.currentTimeMillis() < deadline) {
                if (in.available() > 0) {
                    int read = in.read(chunk);
                    if (read == -1) break;
                    bufferOut.write(chunk, 0, read);
                    String current = bufferOut.toString(StandardCharsets.UTF_8.name());
                    if (current.contains("__CMD_DONE__")) {
                        return current.replace("__CMD_DONE__", "").trim();
                    }
                } else {
                    Thread.sleep(25L);
                }
            }
            return bufferOut.toString(StandardCharsets.UTF_8.name()).trim();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IOException("ADB shell execution interrupted.", ie);
        } catch (io.github.muntashirakon.adb.AdbPairingRequiredException ape) {
            throw new IOException("ADB pairing required before opening shell.", ape);
        }
    }

    private void startHealthPoll() {
        stopHealthPoll();
        pollFuture = scheduler.scheduleAtFixedRate(() -> {
            if (!isRunning) return;
            try {
                String response = execShell("echo ping");
                if (response == null || !response.contains("ping")) {
                    throw new IOException("Invalid ping response");
                }
            } catch (Exception e) {
                emitLog(LogConsole.Level.ADB, "[ADB] Connection lost. Retrying...");
                handleDisconnect("Health check failed");
            }
        }, POLL_INTERVAL_SEC, POLL_INTERVAL_SEC, TimeUnit.SECONDS);
    }

    private void stopHealthPoll() {
        if (pollFuture != null) {
            pollFuture.cancel(true);
            pollFuture = null;
        }
    }

    private void handleDisconnect(String reason) {
        stopHealthPoll();
        closeConnectionQuietly();
        adbStateLiveData.postValue(AdbState.DISCONNECTED);
        updateNotification("ADB OFFLINE · Retrying in 3s");
        emitLog(LogConsole.Level.ERROR, "[ADB] " + reason + " — fallback SAF available.");

        if (isRunning) {
            mainHandler.removeCallbacks(retryRunnable);
            mainHandler.postDelayed(retryRunnable, RETRY_BACKOFF_MS);
        }
    }

    private final Runnable retryRunnable = this::connectLocalAdb;

    private void closeConnectionQuietly() {
        if (adbConnection != null) {
            try {
                adbConnection.close();
            } catch (IOException ignored) {
            }
            adbConnection = null;
        }
    }

    private void startMdnsDiscovery() {
        if (nsdManager == null || discoveryListener != null) return;
        discoveryListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String serviceType) {}

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                nsdManager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                    @Override
                    public void onResolveFailed(NsdServiceInfo info, int errorCode) {}

                    @Override
                    public void onServiceResolved(NsdServiceInfo info) {
                        if (info.getPort() > 0) {
                            discoveredPort = info.getPort();
                            emitLog(LogConsole.Level.ADB, "[ADB] mDNS resolved TLS port: " + discoveredPort);
                        }
                    }
                });
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {}

            @Override
            public void onDiscoveryStopped(String serviceType) {}

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {}

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {}
        };
        try {
            nsdManager.discoverServices(MDNS_CONNECT_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Exception ignored) {
        }
    }

    private void stopMdnsDiscovery() {
        if (nsdManager != null && discoveryListener != null) {
            try {
                nsdManager.stopServiceDiscovery(discoveryListener);
            } catch (Exception ignored) {
            }
            discoveryListener = null;
        }
    }

    private void emitLog(LogConsole.Level level, String msg) {
        if (logListener != null) {
            mainHandler.post(() -> logListener.onLog(level, msg));
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "ADB Bridge Lifecycle",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String content) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("PROXY INJECTOR")
                .setContentText(content)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String content) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(content));
        }
    }
}
