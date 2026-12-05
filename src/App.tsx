import React, { useEffect, useState } from 'react';
import JSZip from 'jszip';
import { Download } from 'lucide-react';
import { AndroidSimulator } from './components/AndroidSimulator';
import { ProjectInspector } from './components/ProjectInspector';
import {
  ANDROID_PROJECT_FILES,
  PATCH_ASSET_DEST_PATH,
  PATCH_ASSET_PUBLIC_URL,
} from './data/projectFiles';

function extractReadableSymbols(buffer: ArrayBuffer): string[] {
  const bytes = new Uint8Array(buffer);
  const decoder = new TextDecoder('utf-8', { fatal: false });
  const text = decoder.decode(bytes.slice(0, Math.min(bytes.length, 4096)));
  const matches = text.match(/(?:IFix|COW\.GamePlay|UnityEngine)\.[A-Za-z0-9_.]+/g);
  if (!matches) return [];
  return Array.from(new Set(matches)).slice(0, 6);
}

export default function App() {
  const [patchBuffer, setPatchBuffer] = useState<ArrayBuffer | null>(null);
  const [patchSymbols, setPatchSymbols] = useState<string[]>([]);
  const [isExporting, setIsExporting] = useState(false);

  useEffect(() => {
    let active = true;
    fetch(PATCH_ASSET_PUBLIC_URL)
      .then((res) => {
        if (!res.ok) throw new Error('Failed to load patch asset');
        return res.arrayBuffer();
      })
      .then((buf) => {
        if (!active) return;
        setPatchBuffer(buf);
        setPatchSymbols(extractReadableSymbols(buf));
      })
      .catch(() => {
        if (!active) return;
        setPatchBuffer(new ArrayBuffer(0));
      });

    return () => {
      active = false;
    };
  }, []);

  const handleDownloadZip = async () => {
    setIsExporting(true);
    try {
      const zip = new JSZip();
      const root = zip.folder('ProxyInjector');
      if (!root) return;

      for (const file of ANDROID_PROJECT_FILES) {
        root.file(file.path, file.content);
      }

      if (patchBuffer && patchBuffer.byteLength > 0) {
        root.file(PATCH_ASSET_DEST_PATH, patchBuffer);
      } else {
        const res = await fetch(PATCH_ASSET_PUBLIC_URL);
        if (res.ok) {
          const buf = await res.arrayBuffer();
          root.file(PATCH_ASSET_DEST_PATH, buf);
        }
      }

      const apkRes = await fetch('/downloads/ProxyInjector-debug.apk');
      if (apkRes.ok) {
        const apkBuf = await apkRes.arrayBuffer();
        root.file('apk/ProxyInjector-debug.apk', apkBuf);
      }

      const blob = await zip.generateAsync({ type: 'blob' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'ProxyInjector-AndroidProject.zip';
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    } finally {
      setIsExporting(false);
    }
  };

  const patchSizeBytes = patchBuffer ? patchBuffer.byteLength : 10153;

  return (
    <div className="min-h-screen bg-[#0A0A0A] text-[#E0E0E0] font-sans flex flex-col">
      {/* 3-Zone Top Bar Contract */}
      <header className="border-b border-[#1A1A1A] bg-[#0A0A0A]">
        <div className="max-w-[1380px] mx-auto px-6 py-4 flex items-center justify-between gap-8">
          <a
            href="#simulator"
            className="font-mono text-sm font-bold tracking-[0.25em] text-[#00FF41] whitespace-nowrap shrink-0"
          >
            PROXY INJECTOR
          </a>

          <nav className="hidden md:flex items-center gap-6 text-sm font-medium text-[#888888]">
            <a
              href="#simulator"
              className="hover:text-[#E0E0E0] transition-colors whitespace-nowrap shrink-0"
            >
              Simulator
            </a>
            <a
              href="#source"
              className="hover:text-[#E0E0E0] transition-colors whitespace-nowrap shrink-0"
            >
              Java Source
            </a>
            <a
              href="#architecture"
              className="hover:text-[#E0E0E0] transition-colors whitespace-nowrap shrink-0"
            >
              Architecture
            </a>
          </nav>

          <div className="flex items-center shrink-0">
            <a
              href="/downloads/ProxyInjector-debug.apk"
              download="ProxyInjector-debug.apk"
              className="px-4 py-2 text-xs font-mono font-semibold bg-[#00FF41] text-[#0A0A0A] rounded-[2px] hover:bg-[#00FF41]/90 transition-colors flex items-center gap-2 whitespace-nowrap shrink-0"
            >
              <Download className="w-3.5 h-3.5" />
              <span>Download APK (14.3 MB)</span>
            </a>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="flex-1 max-w-[1380px] w-full mx-auto px-6 py-8 flex flex-col gap-12">
        {/* Two-column Workspace: Interactive Android Terminal + Source Inspector */}
        <section
          id="simulator"
          className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-stretch"
        >
          <div className="lg:col-span-5 flex flex-col">
            <AndroidSimulator
              patchSizeBytes={patchSizeBytes}
              patchLoaded={patchBuffer !== null && patchBuffer.byteLength > 0}
            />
          </div>

          <div id="source" className="lg:col-span-7 flex flex-col">
            <ProjectInspector
              patchSizeBytes={patchSizeBytes}
              patchPreviewStrings={patchSymbols}
              onDownloadZip={handleDownloadZip}
              isExporting={isExporting}
            />
          </div>
        </section>

        {/* Architecture & Build Specification */}
        <section
          id="architecture"
          className="border-t border-[#1A1A1A] pt-8 grid grid-cols-1 md:grid-cols-3 gap-6"
        >
          <div className="bg-[#111111] border border-[#1A1A1A] rounded p-5">
            <h3 className="text-sm font-semibold text-[#E0E0E0] mb-2">
              ADB Wireless Primary Bridge
            </h3>
            <p className="text-xs leading-relaxed text-[#888888]">
              <code className="font-mono text-[#00C8FF]">PairingService</code> runs in foreground
              (specialUse) and binds to localhost port 5555 or mDNS TLS ports via{' '}
              <code className="font-mono text-[#E0E0E0]">io.github.muntashirakon.adb</code>.
              SPAKE2 TLS pairing uses <code className="font-mono text-[#E0E0E0]">PairingConnectionCtx</code>,
              while <code className="font-mono text-[#E0E0E0]">AdbConnection</code> maintains a 5s{' '}
              <code className="font-mono text-[#00FF41]">echo ping</code> poll with 3s reconnect backoff.
            </p>
          </div>

          <div className="bg-[#111111] border border-[#1A1A1A] rounded p-5">
            <h3 className="text-sm font-semibold text-[#E0E0E0] mb-2">
              Atomic Patch &amp; SAF Fallback
            </h3>
            <p className="text-xs leading-relaxed text-[#888888]">
              <code className="font-mono text-[#00C8FF]">AdbInjector</code> caches{' '}
              <code className="font-mono text-[#E0E0E0]">Assembly-CSharp-patch.bytes</code>, backs up
              existing target bytes with <code className="font-mono text-[#E0E0E0]">cp</code>, applies{' '}
              <code className="font-mono text-[#E0E0E0]">chmod 644</code>, performs{' '}
              <code className="font-mono text-[#E0E0E0]">mv -f</code>, and verifies via{' '}
              <code className="font-mono text-[#E0E0E0]">ls -la</code>. When ADB is offline,{' '}
              <code className="font-mono text-[#E0E0E0]">SafInjector</code> requests{' '}
              <code className="font-mono text-[#E0E0E0]">ACTION_OPEN_DOCUMENT_TREE</code> or{' '}
              <code className="font-mono text-[#E0E0E0]">MANAGE_EXTERNAL_STORAGE</code>.
            </p>
          </div>

          <div className="bg-[#111111] border border-[#1A1A1A] rounded p-5">
            <h3 className="text-sm font-semibold text-[#E0E0E0] mb-2">
              Android SDK &amp; ProGuard Spec
            </h3>
            <p className="text-xs leading-relaxed text-[#888888] tabular-nums">
              Package <code className="font-mono text-[#E0E0E0]">com.proxy.injector</code> targets API
              26–34 in Java 17 without overlays or <code className="font-mono text-[#E0E0E0]">SYSTEM_ALERT_WINDOW</code>.
              Includes <code className="font-mono text-[#E0E0E0]">libadb-android:3.1.1</code>,{' '}
              <code className="font-mono text-[#E0E0E0]">conscrypt-android:2.5.3</code>,{' '}
              <code className="font-mono text-[#E0E0E0]">lifecycle-livedata:2.7.0</code>,{' '}
              <code className="font-mono text-[#E0E0E0]">appcompat:1.6.1</code>, and ProGuard keep rules.
            </p>
          </div>
        </section>
      </main>
    </div>
  );
}
