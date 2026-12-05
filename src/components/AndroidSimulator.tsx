import React, { useEffect, useRef, useState } from 'react';

export type AdbState = 'CONNECTING' | 'PAIRED' | 'READY' | 'DISCONNECTED' | 'ERROR';
export type InjectStatus = 'IDLE' | 'INJECTING' | 'INJECTED' | 'RESET';
export type LogLevel = 'INFO' | 'SUCCESS' | 'ERROR' | 'ADB';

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
  const [adbState, setAdbState] = useState<AdbState>('CONNECTING');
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
    // Initial boot & PairingService localhost:5555 auto-connect sequence
    addLog('INFO', 'PROXY INJECTOR initialized (API 34 / Android 14).');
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
      addLog('INFO', `Asset verified: Assembly-CSharp-patch.bytes (${formatSizeKb(patchSizeBytes)})`);
    }
  }, [patchLoaded, patchSizeBytes]);

  useEffect(() => {
    consoleEndRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' });
  }, [logs]);

  const isAdbReady = adbState === 'READY';
  const isInjecting = injectStatus === 'INJECTING';

  const handleInject = () => {
    if (isInjecting) return;

    setInjectStatus('INJECTING');
    setProgressMode('indeterminate');
    addLog('INFO', 'Copying assets/Assembly-CSharp-patch.bytes to app cache dir...');

    if (isAdbReady) {
      schedule(() => {
        addLog('ADB', `[ADB] Staging patch to /data/local/tmp/Assembly-CSharp-patch.bytes (${patchSizeBytes || 10153} bytes)`);
      }, 300);

      schedule(() => {
        addLog('ADB', '[ADB] cp /sdcard/Android/data/com.dts.freefireth/files/Assembly-CSharp-patch.bytes /sdcard/Android/data/com.dts.freefireth/files/Assembly-CSharp-patch.bytes.bak');
        setHasBackup(true);
      }, 750);

      schedule(() => {
        addLog('ADB', '[ADB] chmod 644 /data/local/tmp/Assembly-CSharp-patch.bytes');
        addLog('ADB', '[ADB] mv -f /data/local/tmp/Assembly-CSharp-patch.bytes /sdcard/Android/data/com.dts.freefireth/files/Assembly-CSharp-patch.bytes');
      }, 1200);

      schedule(() => {
        addLog('ADB', `[ADB] Verify: ls -la -> -rw-r--r-- 1 shell shell ${patchSizeBytes || 10153} Assembly-CSharp-patch.bytes`);
        addLog('SUCCESS', 'Injection complete via ADB WIRELESS.');
        setProgressMode('complete');
        setInjectStatus('INJECTED');
      }, 1650);
    } else {
      schedule(() => {
        addLog('INFO', 'ADB offline — switching to SAF DIRECT fallback.');
        addLog('INFO', 'Using persisted ACTION_OPEN_DOCUMENT_TREE grant for Android/data/com.dts.freefireth/files');
      }, 350);

      schedule(() => {
        addLog('INFO', 'SAF backup created: Assembly-CSharp-patch.bytes.bak');
        setHasBackup(true);
      }, 850);

      schedule(() => {
        addLog('INFO', `Writing ${patchSizeBytes || 10153} bytes via ContentResolver.openOutputStream()...`);
      }, 1250);

      schedule(() => {
        addLog('SUCCESS', `Injection complete via SAF DIRECT (${patchSizeBytes || 10153} bytes).`);
        setProgressMode('complete');
        setInjectStatus('INJECTED');
      }, 1650);
    }
  };

  const handleReset = () => {
    if (!hasBackup || isInjecting) return;

    setInjectStatus('INJECTING');
    setProgressMode('indeterminate');

    if (isAdbReady) {
      addLog('ADB', '[ADB] mv -f /sdcard/Android/data/com.dts.freefireth/files/Assembly-CSharp-patch.bytes.bak /sdcard/Android/data/com.dts.freefireth/files/Assembly-CSharp-patch.bytes');
    } else {
      addLog('INFO', 'Overwriting target with backup bytes via ContentResolver...');
    }

    schedule(() => {
      setHasBackup(false);
      setProgressMode('hidden');
      setInjectStatus('RESET');
      addLog('SUCCESS', 'Proxy reset complete. Original file restored.');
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
    addLog('ERROR', '[ADB] Daemon unreachable — fallback SAF available.');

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
      addLog('INFO', 'ADB wireless disconnected. Switched active method to SAF DIRECT.');
    } else {
      setAdbState('CONNECTING');
      addLog('ADB', '[ADB] Connecting to 127.0.0.1:5555...');
      schedule(() => {
        setAdbState('READY');
        addLog('ADB', '[ADB] Connected to localhost:5555 (shell: channel ready).');
      }, 450);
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
      {/* Android Device Viewport (Full screen MainActivity simulation, no overlay) */}
      <div
        className="w-full max-w-[400px] mx-auto rounded-lg border border-[#1A1A1A] bg-[#0A0A0A] overflow-hidden flex flex-col font-mono shadow-2xl"
        style={{ height: '720px' }}
        aria-label="PROXY INJECTOR Android Screen"
      >
        {/* Upper 65% Main Workspace */}
        <div className="h-[65%] p-4 flex flex-col bg-[#0A0A0A]">
          {/* TOP BAR */}
          <div className="flex items-center justify-between gap-2 pb-3.5">
            <span className="text-[14px] font-bold tracking-[0.3em] text-[#00FF41] whitespace-nowrap">
              PROXY INJECTOR
            </span>

            <div className="flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-[#111111] border border-[#1A1A1A] shrink-0">
              <span
                className="w-[7px] h-[7px] rounded-full shrink-0"
                style={{ backgroundColor: isAdbReady ? '#00FF41' : '#FF3333' }}
              />
              <span
                className="text-[10px] font-bold tracking-wider whitespace-nowrap"
                style={{ color: isAdbReady ? '#00FF41' : '#FF3333' }}
              >
                {isAdbReady ? 'ADB READY' : 'ADB OFFLINE'}
              </span>
            </div>
          </div>

          {/* STATUS PANEL — card with 1dp border in accent color */}
          <div className="bg-[#111111] border border-[#00FF41] rounded-[2px] p-3.5 text-[12px] leading-[1.45]">
            <div className="text-[11px] font-bold text-[#00FF41]/60 mb-2">
              [ SYSTEM STATUS ]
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
                  {isAdbReady ? 'ADB WIRELESS' : 'SAF DIRECT'}
                </span>
              </div>
              <div className="flex">
                <span className="w-[84px] shrink-0 text-[#555555]">PATCH   :</span>
                <span className="text-[#E0E0E0] truncate">Assembly-CSharp-patch.bytes</span>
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

          {/* PROGRESS BAR — 4dp height, hidden unless injecting or completed */}
          <div
            className={`w-full h-[4px] bg-[#1A1A1A] mt-3 overflow-hidden transition-opacity duration-150 ${
              progressMode === 'hidden' ? 'opacity-0' : 'opacity-100'
            }`}
          >
            {progressMode === 'indeterminate' && (
              <div className="h-full w-1/2 bg-[#00FF41] animate-indeterminate" />
            )}
            {progressMode === 'complete' && <div className="h-full w-full bg-[#00FF41]" />}
          </div>

          <div className="flex-1" />

          {/* ACTION BUTTONS — 3 buttons stacked vertically, full width */}
          <div className="flex flex-col gap-2.5">
            <button
              type="button"
              onClick={handleInject}
              disabled={isInjecting}
              className={`w-full h-[44px] rounded-[2px] border text-[13px] font-bold tracking-[0.08em] transition-colors flex items-center justify-center gap-2 cursor-pointer disabled:cursor-not-allowed ${
                isInjecting
                  ? 'border-[#00FF41]/30 text-[#555555]'
                  : 'border-[#00FF41] text-[#00FF41] hover:bg-[#00FF41]/10'
              }`}
            >
              <span aria-hidden="true">▶</span>
              <span>{isInjecting ? '[ INJECTING... ]' : '[ INJECT PROXY ]'}</span>
            </button>

            <button
              type="button"
              onClick={handleReset}
              disabled={!hasBackup || isInjecting}
              className={`w-full h-[44px] rounded-[2px] border text-[13px] font-bold tracking-[0.08em] transition-colors flex items-center justify-center gap-2 ${
                hasBackup && !isInjecting
                  ? 'border-[#FF3333] text-[#FF3333] hover:bg-[#FF3333]/10 cursor-pointer'
                  : 'border-[#FF3333]/25 text-[#555555] cursor-not-allowed'
              }`}
            >
              <span aria-hidden="true">↺</span>
              <span>[ RESET PROXY ]</span>
            </button>

            <button
              type="button"
              onClick={handleLaunch}
              className="w-full h-[44px] rounded-[2px] bg-[#00FF41] text-[#0A0A0A] text-[13px] font-bold tracking-[0.08em] hover:bg-[#00FF41]/90 transition-colors flex items-center justify-center gap-2 cursor-pointer"
            >
              <span aria-hidden="true">▶▶</span>
              <span>LAUNCH FREE FIRE</span>
            </button>
          </div>
        </div>

        {/* LOG CONSOLE — scrollable, bottom 35% of screen */}
        <div className="h-[35%] bg-[#050505] border-t border-[#1A1A1A] flex flex-col">
          <div className="px-4 pt-2 pb-1.5 text-[10px] font-bold text-[#555555] tracking-wider shrink-0">
            [ CONSOLE OUTPUT ]
          </div>
          <div className="flex-1 overflow-y-auto px-4 pb-3 text-[11px] leading-[1.6] tabular-nums">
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

      {/* Simulation Harness Controls for testing ADB / SPAKE2 / SAF flows */}
      <div className="w-full max-w-[400px] mx-auto bg-[#111111] border border-[#1A1A1A] rounded p-3">
        <div className="text-[11px] font-medium text-[#888888] mb-2.5">
          PairingService Test Controls
        </div>
        <div className="grid grid-cols-3 gap-2">
          <button
            type="button"
            onClick={toggleAdbMode}
            className="px-2.5 py-2 text-[11px] font-mono border border-[#1A1A1A] bg-[#0A0A0A] text-[#E0E0E0] hover:border-[#00C8FF] hover:text-[#00C8FF] transition-colors rounded-[2px] cursor-pointer whitespace-nowrap truncate"
          >
            {isAdbReady ? 'Force SAF' : 'Connect ADB'}
          </button>
          <button
            type="button"
            onClick={handleSimulateSpake2}
            className="px-2.5 py-2 text-[11px] font-mono border border-[#1A1A1A] bg-[#0A0A0A] text-[#E0E0E0] hover:border-[#00FF41] hover:text-[#00FF41] transition-colors rounded-[2px] cursor-pointer whitespace-nowrap truncate"
          >
            SPAKE2 Pair
          </button>
          <button
            type="button"
            onClick={handleSimulateDrop}
            className="px-2.5 py-2 text-[11px] font-mono border border-[#1A1A1A] bg-[#0A0A0A] text-[#E0E0E0] hover:border-[#FF3333] hover:text-[#FF3333] transition-colors rounded-[2px] cursor-pointer whitespace-nowrap truncate"
          >
            Drop Ping
          </button>
        </div>
      </div>
    </div>
  );
};
