import React, { useEffect, useRef, useState } from 'react';
import { PAYLOAD_ASSETS, TOTAL_BUNDLE_BYTES } from '../data/projectFiles';

export type AdbState = 'CONNECTING' | 'PAIRED' | 'READY' | 'DISCONNECTED' | 'ERROR';
export type InjectStatus = 'IDLE' | 'INJECTING' | 'INJECTED' | 'RESET';
export type LogLevel = 'INFO' | 'SUCCESS' | 'ERROR' | 'ADB';
export type AndroidApiProfile = 'API34' | 'API29';

export interface LogEntry {
  id: number;
  timestamp: string;
  level: LogLevel;
  message: string;
}

interface AndroidSimulatorProps {
  patchSizeBytes: number;
  patchLoaded: boolean;
}

const MAX_LOG_LINES = 200;

function formatTimestamp(): string {
  const now = new Date();
  const hh = String(now.getHours()).padStart(2, '0');
  const mm = String(now.getMinutes()).padStart(2, '0');
  const ss = String(now.getSeconds()).padStart(2, '0');
  return `${hh}:${mm}:${ss}`;
}

function formatSizeKb(bytes: number): string {
  if (bytes <= 0) return '0.00 KB';
  return `${(bytes / 1024).toFixed(2)} KB (${bytes} B)`;
}

const LOG_COLORS: Record<LogLevel, string> = {
  INFO: '#888888',
  SUCCESS: '#00FF41',
  ERROR: '#FF3333',
  ADB: '#00C8FF',
};

export const AndroidSimulator: React.FC<AndroidSimulatorProps> = ({
  patchSizeBytes,
  patchLoaded,
}) => {
  const [apiProfile, setApiProfile] = useState<AndroidApiProfile>('API34');
  const [adbState, setAdbState] = useState<AdbState>('CONNECTING');
  const [storageGranted, setStorageGranted] = useState<boolean>(false);
  const [injectStatus, setInjectStatus] = useState<InjectStatus>('IDLE');
  const [hasBackup, setHasBackup] = useState<boolean>(false);
  const [progressMode, setProgressMode] = useState<'hidden' | 'indeterminate' | 'complete'>('hidden');
  const [logs, setLogs] = useState<LogEntry[]>([]);

  const logIdRef = useRef(1);
  const consoleEndRef = useRef<HTMLDivElement | null>(null);
  const timersRef = useRef<number[]>([]);

  const addLog = (level: LogLevel, message: string) => {
    const entry: LogEntry = {
      id: logIdRef.current++,
      timestamp: formatTimestamp(),
      level,
      message,
    };
    setLogs((prev) => {
      const next = [...prev, entry];
      if (next.length > MAX_LOG_LINES) {
        return next.slice(next.length - MAX_LOG_LINES);
      }
      return next;
    });
  };

  const schedule = (fn: () => void, ms: number) => {
    const id = window.setTimeout(fn, ms);
    timersRef.current.push(id);
    return id;
  };

  useEffect(() => {
    addLog('INFO', 'PROXY INJECTOR initialized (Android 14 / API 34).');
    addLog('INFO', 'Target package: com.dts.freefireth');
    addLog('ADB', '[ADB] PairingService started in foreground (specialUse).');
    addLog('ADB', '[ADB] Connecting to 127.0.0.1:5555...');

    const bootTimer = window.setTimeout(() => {
      setAdbState('READY');
      addLog('ADB', '[ADB] Connected to localhost:5555 (shell: channel ready).');
      addLog('ADB', '[ADB] 5s echo ping health monitor active.');
    }, 650);

    return () => {
      window.clearTimeout(bootTimer);
      timersRef.current.forEach((id) => window.clearTimeout(id));
      timersRef.current = [];
    };
  }, []);

  useEffect(() => {
    if (patchLoaded && patchSizeBytes > 0) {
      addLog(
        'INFO',
        `Bundle verified: ${PAYLOAD_ASSETS.length} payload files (${formatSizeKb(patchSizeBytes)})`
      );
    }
  }, [patchLoaded, patchSizeBytes]);

  useEffect(() => {
    consoleEndRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [logs]);

  const isAdbReady = adbState === 'READY';
  const isInjecting = injectStatus === 'INJECTING';

  const activeMethodLabel = isAdbReady
    ? 'ADB WIRELESS'
    : apiProfile === 'API29'
    ? 'STORAGE DIRECT'
    : 'SAF DIRECT';

  const handleGrantAccess = (runInjectAfter = false) => {
    if (apiProfile === 'API29') {
      addLog('INFO', 'Android 10 (API 29): requesting WRITE_EXTERNAL_STORAGE runtime permission...');
      schedule(() => {
        setStorageGranted(true);
        addLog('SUCCESS', 'Storage write permission granted (Android 10).');
        if (runInjectAfter) {
          executeInjectSequence();
        }
      }, 450);
    } else {
      addLog('INFO', 'Android 14 (API 34): opening SAF tree for Android/data/com.dts.freefireth/files...');
      schedule(() => {
        setStorageGranted(true);
        addLog('SUCCESS', 'Directory write grant acquired for game files.');
        if (runInjectAfter) {
          executeInjectSequence();
        }
      }, 550);
    }
  };

  const executeInjectSequence = () => {
    setInjectStatus('INJECTING');
    setProgressMode('indeterminate');
    addLog('INFO', `Preparing ${PAYLOAD_ASSETS.length} payload files from assets/...`);

    const effectiveBytes = patchSizeBytes || TOTAL_BUNDLE_BYTES;

    if (isAdbReady) {
      PAYLOAD_ASSETS.forEach((asset, idx) => {
        schedule(() => {
          addLog(
            'ADB',
            `[ADB] (${idx + 1}/${PAYLOAD_ASSETS.length}) Staging ${asset.fileName} (${asset.sizeBytes} bytes)`
          );
          if (idx === 0) {
            addLog('ADB', `[ADB] cp /sdcard/Android/data/com.dts.freefireth/files/${asset.fileName} ...bak`);
            setHasBackup(true);
          }
          addLog('ADB', `[ADB] chmod 644 /data/local/tmp/${asset.fileName} && mv -f -> ${asset.fileName}`);
        }, 280 + idx * 320);
      });

      schedule(() => {
        addLog(
          'ADB',
          `[ADB] Verify OK: all ${PAYLOAD_ASSETS.length} files present in /sdcard/Android/data/com.dts.freefireth/files`
        );
        addLog(
          'SUCCESS',
          `Bundle injection complete via ADB WIRELESS (${PAYLOAD_ASSETS.length} files, ${effectiveBytes} bytes).`
        );
        setProgressMode('complete');
        setInjectStatus('INJECTED');
      }, 280 + PAYLOAD_ASSETS.length * 320 + 250);
    } else if (apiProfile === 'API29') {
      schedule(() => {
        addLog('INFO', 'Using granted WRITE_EXTERNAL_STORAGE (legacy direct File I/O)...');
        setHasBackup(true);
      }, 250);

      PAYLOAD_ASSETS.forEach((asset, idx) => {
        schedule(() => {
          addLog(
            'INFO',
            `(${idx + 1}/${PAYLOAD_ASSETS.length}) Wrote ${asset.fileName} (${asset.sizeBytes} bytes)`
          );
        }, 450 + idx * 280);
      });

      schedule(() => {
        addLog(
          'SUCCESS',
          `Bundle injection complete via STORAGE DIRECT (${PAYLOAD_ASSETS.length} files, ${effectiveBytes} bytes).`
        );
        setProgressMode('complete');
        setInjectStatus('INJECTED');
      }, 450 + PAYLOAD_ASSETS.length * 280 + 220);
    } else {
      schedule(() => {
        addLog('INFO', 'ADB offline — writing via persisted ACTION_OPEN_DOCUMENT_TREE grant.');
        setHasBackup(true);
      }, 250);

      PAYLOAD_ASSETS.forEach((asset, idx) => {
        schedule(() => {
          addLog(
            'INFO',
            `(${idx + 1}/${PAYLOAD_ASSETS.length}) SAF wrote ${asset.fileName} (${asset.sizeBytes} bytes)`
          );
        }, 480 + idx * 300);
      });

      schedule(() => {
        addLog(
          'SUCCESS',
          `Bundle injection complete via SAF DIRECT (${PAYLOAD_ASSETS.length} files, ${effectiveBytes} bytes).`
        );
        setProgressMode('complete');
        setInjectStatus('INJECTED');
      }, 480 + PAYLOAD_ASSETS.length * 300 + 250);
    }
  };

  const handleInject = () => {
    if (isInjecting) return;
    if (!isAdbReady && !storageGranted) {
      handleGrantAccess(true);
      return;
    }
    executeInjectSequence();
  };

  const handleReset = () => {
    if (!hasBackup || isInjecting) return;

    setInjectStatus('INJECTING');
    setProgressMode('indeterminate');

    if (isAdbReady) {
      addLog('ADB', `[ADB] Restoring all ${PAYLOAD_ASSETS.length} files from .bak markers...`);
    } else if (apiProfile === 'API29') {
      addLog('INFO', `Restoring original state for ${PAYLOAD_ASSETS.length} files via File I/O...`);
    } else {
      addLog('INFO', `Restoring backup for ${PAYLOAD_ASSETS.length} files via ContentResolver...`);
    }

    schedule(() => {
      setHasBackup(false);
      setProgressMode('hidden');
      setInjectStatus('RESET');
      addLog('SUCCESS', `Proxy reset complete. All ${PAYLOAD_ASSETS.length} files restored.`);
    }, 900);
  };

  const handleLaunch = () => {
    addLog('INFO', 'Resolving launch intent via getLaunchIntentForPackage("com.dts.freefireth")...');
    schedule(() => {
      addLog('SUCCESS', 'Launching com.dts.freefireth (MainActivity)...');
    }, 250);
  };

  const handleSimulateSpake2 = () => {
    setAdbState('CONNECTING');
    addLog('ADB', '[ADB] mDNS discovered _adb-tls-pairing._tcp on 127.0.0.1:37845');
    addLog('ADB', '[ADB] Initiating SPAKE2 pairing handshake (PairingConnectionCtx)...');
    schedule(() => {
      setAdbState('PAIRED');
      addLog('SUCCESS', '[ADB] SPAKE2 TLS pairing handshake verified.');
    }, 800);
    schedule(() => {
      setAdbState('READY');
      addLog('ADB', '[ADB] Connected to localhost:5555 (shell: channel ready).');
    }, 1350);
  };

  const handleSimulateDrop = () => {
    setAdbState('DISCONNECTED');
    addLog('ADB', '[ADB] echo ping -> timeout');
    addLog('ADB', '[ADB] Connection lost. Retrying...');
    addLog('ERROR', '[ADB] Daemon unreachable — fallback storage access available.');

    schedule(() => {
      setAdbState('CONNECTING');
      addLog('ADB', '[ADB] 3s backoff elapsed. Reconnecting to 127.0.0.1:5555...');
    }, 3000);

    schedule(() => {
      setAdbState('READY');
      addLog('ADB', '[ADB] Reconnected to localhost:5555 (echo ping -> ping).');
    }, 3700);
  };

  const toggleAdbMode = () => {
    if (isAdbReady) {
      setAdbState('DISCONNECTED');
      addLog('INFO', `ADB wireless disconnected. Active fallback: ${apiProfile === 'API29' ? 'STORAGE DIRECT' : 'SAF DIRECT'}.`);
    } else {
      setAdbState('CONNECTING');
      addLog('ADB', '[ADB] Connecting to 127.0.0.1:5555...');
      schedule(() => {
        setAdbState('READY');
        addLog('ADB', '[ADB] Connected to localhost:5555 (shell: channel ready).');
      }, 450);
    }
  };

  const switchProfile = (profile: AndroidApiProfile) => {
    setApiProfile(profile);
    setStorageGranted(false);
    if (profile === 'API29') {
      setAdbState('DISCONNECTED');
      addLog('INFO', 'Switched simulator profile: Android 10 (API 29 · Legacy Storage mode).');
    } else {
      setAdbState('READY');
      addLog('INFO', 'Switched simulator profile: Android 14 (API 34 · ADB Wireless / SAF).');
    }
  };

  const statusColor =
    injectStatus === 'INJECTED' || injectStatus === 'INJECTING'
      ? '#00FF41'
      : injectStatus === 'RESET'
      ? '#00C8FF'
      : '#E0E0E0';

  return (
    <div className="flex flex-col gap-4">
      {/* Polished Android Device Viewport */}
      <div
        className="w-full max-w-[400px] mx-auto rounded-2xl border border-[#242424] bg-[#0A0A0A] overflow-hidden flex flex-col font-mono shadow-2xl"
        style={{ height: '740px' }}
        aria-label="PROXY INJECTOR Android Screen"
      >
        {/* Upper 65% Main Workspace */}
        <div className="h-[65%] px-[18px] pt-4 pb-3.5 flex flex-col bg-[#0A0A0A]">
          {/* TOP BAR */}
          <div className="flex items-center justify-between gap-2 pb-3.5">
            <span className="text-[14px] font-bold tracking-[0.28em] text-[#00FF41] whitespace-nowrap">
              PROXY INJECTOR
            </span>

            <div className="flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-[#111111] border border-[#242424] shrink-0">
              <span
                className="w-[7px] h-[7px] rounded-full shrink-0"
                style={{ backgroundColor: isAdbReady ? '#00FF41' : '#FF3333' }}
              />
              <span
                className="text-[10px] font-bold tracking-[0.06em] whitespace-nowrap"
                style={{ color: isAdbReady ? '#00FF41' : '#FF3333' }}
              >
                {isAdbReady ? 'ADB READY' : 'ADB OFFLINE'}
              </span>
            </div>
          </div>

          {/* STATUS PANEL — rounded 10px card with subtle green accent border */}
          <div className="bg-[#111111] border border-[#00FF41]/40 rounded-[10px] px-4 py-3 text-[12px] leading-[1.4]">
            <div className="flex items-center justify-between gap-2 pb-2 mb-2.5 border-b border-[#1D1D1D]">
              <span className="text-[11px] font-bold tracking-[0.08em] text-[#00FF41]/60">
                [ SYSTEM STATUS ]
              </span>
              {!storageGranted && (
                <button
                  type="button"
                  onClick={() => handleGrantAccess(false)}
                  className="px-2 py-0.5 text-[10px] font-bold rounded-[6px] bg-[#221111] border border-[#FF3333] text-[#FF3333] hover:bg-[#FF3333]/20 transition-colors cursor-pointer"
                >
                  GRANT ACCESS
                </button>
              )}
            </div>

            <div className="space-y-1 tabular-nums">
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">TARGET  :</span>
                <span className="text-[#E0E0E0] truncate">com.dts.freefireth</span>
              </div>
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">STATUS  :</span>
                <span className="font-bold flex items-center" style={{ color: statusColor }}>
                  {injectStatus}
                  {isInjecting && (
                    <span className="ml-1 inline-block animate-cursor-blink text-[#00FF41]">▌</span>
                  )}
                </span>
              </div>
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">METHOD  :</span>
                <span style={{ color: isAdbReady ? '#00C8FF' : '#E0E0E0' }}>
                  {activeMethodLabel}
                </span>
              </div>
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">STORAGE :</span>
                <span
                  className="font-bold"
                  style={{ color: storageGranted ? '#00FF41' : '#FF3333' }}
                >
                  {storageGranted ? 'GRANTED' : 'REQUIRED'}
                </span>
              </div>
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">PATCH   :</span>
                <span className="text-[#E0E0E0] truncate">4 files (patch + config + bundle)</span>
              </div>
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">SIZE    :</span>
                <span className="text-[#E0E0E0]">{formatSizeKb(patchSizeBytes)}</span>
              </div>
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">BACKUP  :</span>
                <span style={{ color: hasBackup ? '#00FF41' : '#555555' }}>
                  {hasBackup ? 'EXISTS' : 'NONE'}
                </span>
              </div>
            </div>
          </div>

          {/* PROGRESS BAR — 4dp height */}
          <div
            className={`w-full h-[4px] bg-[#1A1A1A] rounded-full mt-2.5 overflow-hidden transition-opacity duration-150 ${
              progressMode === 'hidden' ? 'opacity-0' : 'opacity-100'
            }`}
          >
            {progressMode === 'indeterminate' && (
              <div className="h-full w-1/2 bg-[#00FF41] animate-indeterminate" />
            )}
            {progressMode === 'complete' && <div className="h-full w-full bg-[#00FF41]" />}
          </div>

          <div className="flex-1" />

          {/* ACTION BUTTONS — 8dp corners, tinted dark fills, 44-48dp touch height */}
          <div className="flex flex-col gap-2">
            <button
              type="button"
              onClick={handleInject}
              disabled={isInjecting}
              className={`w-full h-[44px] rounded-[8px] border text-[13px] font-bold tracking-[0.08em] transition-colors flex items-center justify-center gap-2 cursor-pointer disabled:cursor-not-allowed ${
                isInjecting
                  ? 'bg-[#0C140E] border-[#00FF41]/25 text-[#555555]'
                  : 'bg-[#0E1C12] border-[#00FF41] text-[#00FF41] hover:bg-[#00FF41]/20'
              }`}
            >
              <span aria-hidden="true">▶</span>
              <span>{isInjecting ? '[ INJECTING... ]' : '[ INJECT PROXY ]'}</span>
            </button>

            <button
              type="button"
              onClick={handleReset}
              disabled={!hasBackup || isInjecting}
              className={`w-full h-[44px] rounded-[8px] border text-[13px] font-bold tracking-[0.08em] transition-colors flex items-center justify-center gap-2 ${
                hasBackup && !isInjecting
                  ? 'bg-[#1A0E0E] border-[#FF3333] text-[#FF3333] hover:bg-[#FF3333]/20 cursor-pointer'
                  : 'bg-[#110D0D] border-[#FF3333]/20 text-[#555555] cursor-not-allowed'
              }`}
            >
              <span aria-hidden="true">↺</span>
              <span>[ RESET PROXY ]</span>
            </button>

            <button
              type="button"
              onClick={handleLaunch}
              className="w-full h-[44px] rounded-[8px] bg-[#00FF41] text-[#0A0A0A] text-[13px] font-bold tracking-[0.08em] hover:bg-[#00FF41]/90 transition-colors flex items-center justify-center gap-2 cursor-pointer"
            >
              <span aria-hidden="true">▶▶</span>
              <span>LAUNCH FREE FIRE</span>
            </button>
          </div>
        </div>

        {/* LOG CONSOLE — recessed drawer with 14px top corners, bottom 35% */}
        <div className="h-[35%] bg-[#050505] border-t border-x border-[#1A1A1A] rounded-t-[14px] flex flex-col">
          <div className="px-[18px] pt-2.5 pb-1.5 text-[10px] font-bold tracking-[0.08em] text-[#555555] border-b border-[#141414] shrink-0">
            [ CONSOLE OUTPUT ]
          </div>
          <div className="flex-1 overflow-y-auto px-[18px] py-2 text-[11px] leading-[1.6] tabular-nums">
            {logs.map((entry) => (
              <div
                key={entry.id}
                className="break-words"
                style={{ color: LOG_COLORS[entry.level] }}
              >
                <span className="opacity-70">[{entry.timestamp}] </span>
                <span>{entry.message}</span>
              </div>
            ))}
            <div ref={consoleEndRef} />
          </div>
        </div>
      </div>

      {/* Simulation Controls: Android Version Profile + ADB/Storage Testing */}
      <div className="w-full max-w-[400px] mx-auto bg-[#111111] border border-[#1A1A1A] rounded-lg p-3 flex flex-col gap-2.5">
        <div className="flex items-center justify-between gap-2">
          <span className="text-[11px] font-medium text-[#888888]">
            Device &amp; Service Simulator
          </span>
          <div className="flex items-center gap-1 bg-[#0A0A0A] p-0.5 rounded border border-[#1A1A1A]">
            <button
              type="button"
              onClick={() => switchProfile('API34')}
              className={`px-2 py-1 text-[10px] font-mono rounded-[2px] cursor-pointer transition-colors ${
                apiProfile === 'API34' ? 'bg-[#1A1A1A] text-[#00FF41]' : 'text-[#666666]'
              }`}
            >
              Android 11–14
            </button>
            <button
              type="button"
              onClick={() => switchProfile('API29')}
              className={`px-2 py-1 text-[10px] font-mono rounded-[2px] cursor-pointer transition-colors ${
                apiProfile === 'API29' ? 'bg-[#1A1A1A] text-[#00C8FF]' : 'text-[#666666]'
              }`}
            >
              Android 8–10
            </button>
          </div>
        </div>

        <div className="grid grid-cols-3 gap-2">
          <button
            type="button"
            onClick={toggleAdbMode}
            className="px-2.5 py-2 text-[11px] font-mono border border-[#1A1A1A] bg-[#0A0A0A] text-[#E0E0E0] hover:border-[#00C8FF] hover:text-[#00C8FF] transition-colors rounded cursor-pointer whitespace-nowrap truncate"
          >
            {isAdbReady ? 'Force Fallback' : 'Connect ADB'}
          </button>
          <button
            type="button"
            onClick={handleSimulateSpake2}
            className="px-2.5 py-2 text-[11px] font-mono border border-[#1A1A1A] bg-[#0A0A0A] text-[#E0E0E0] hover:border-[#00FF41] hover:text-[#00FF41] transition-colors rounded cursor-pointer whitespace-nowrap truncate"
          >
            SPAKE2 Pair
          </button>
          <button
            type="button"
            onClick={handleSimulateDrop}
            className="px-2.5 py-2 text-[11px] font-mono border border-[#1A1A1A] bg-[#0A0A0A] text-[#E0E0E0] hover:border-[#FF3333] hover:text-[#FF3333] transition-colors rounded cursor-pointer whitespace-nowrap truncate"
          >
            Drop Ping
          </button>
        </div>
      </div>
    </div>
  );
};
