import React, { useEffect, useState } from 'react';
import JSZip from 'jszip';
import { Download } from 'lucide-react';
import { AndroidSimulator } from './components/AndroidSimulator';
import { ProjectInspector } from './components/ProjectInspector';
import {
  ANDROID_PROJECT_FILES,
  PAYLOAD_ASSETS,
  TOTAL_BUNDLE_BYTES,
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
  const [assetBuffers, setAssetBuffers] = useState<Record<string, ArrayBuffer>>({});
  const [patchSymbols, setPatchSymbols] = useState<string[]>([]);
  const [isExporting, setIsExporting] = useState(false);

  useEffect(() => {
    let active = true;
    Promise.all(
      PAYLOAD_ASSETS.map(async (asset) => {
        try {
          const res = await fetch(asset.publicUrl);
          if (!res.ok) return [asset.fileName, new ArrayBuffer(0)] as const;
          const buf = await res.arrayBuffer();
          return [asset.fileName, buf] as const;
        } catch {
          return [asset.fileName, new ArrayBuffer(0)] as const;
        }
      })
    ).then((entries) => {
      if (!active) return;
      const nextMap: Record<string, ArrayBuffer> = {};
      for (const [name, buf] of entries) {
        nextMap[name] = buf;
        if (name === 'Assembly-CSharp-patch.bytes' && buf.byteLength > 0) {
          setPatchSymbols(extractReadableSymbols(buf));
        }
      }
      setAssetBuffers(nextMap);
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

      for (const asset of PAYLOAD_ASSETS) {
        const cached = assetBuffers[asset.fileName];
        if (cached && cached.byteLength > 0) {
          root.file(asset.destPath, cached);
        } else {
          const res = await fetch(asset.publicUrl);
          if (res.ok) {
            const buf = await res.arrayBuffer();
            root.file(asset.destPath, buf);
          }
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

  const loadedSizeBytes = Object.values(assetBuffers).reduce(
    (sum, buf) => sum + buf.byteLength,
    0
  );
  const bundleSizeBytes = loadedSizeBytes > 0 ? loadedSizeBytes : TOTAL_BUNDLE_BYTES;
  const bundleLoaded =
    PAYLOAD_ASSETS.every((a) => (assetBuffers[a.fileName]?.byteLength ?? 0) > 0);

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
              <span>Download APK (14.4 MB)</span>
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
              patchSizeBytes={bundleSizeBytes}
              patchLoaded={bundleLoaded}
            />
          </div>

          <div id="source" className="lg:col-span-7 flex flex-col">
            <ProjectInspector
              patchSizeBytes={bundleSizeBytes}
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
              4-File Bundle &amp; Multi-API Fallback
            </h3>
            <p className="text-xs leading-relaxed text-[#888888]">
              <code className="font-mono text-[#00C8FF]">AdbInjector</code> deploys all 4 assets (
              <code className="font-mono text-[#E0E0E0]">Assembly-CSharp-patch.bytes</code>,{' '}
              <code className="font-mono text-[#E0E0E0]">localConfig.json</code>,{' '}
              <code className="font-mono text-[#E0E0E0]">auth.txt</code>,{' '}
              <code className="font-mono text-[#E0E0E0]">ffrtc_log.txt</code>) with per-file{' '}
              <code className="font-mono text-[#E0E0E0]">.bak</code> backup,{' '}
              <code className="font-mono text-[#E0E0E0]">chmod 644</code>, and{' '}
              <code className="font-mono text-[#E0E0E0]">mv -f</code>. Fallback uses direct storage
              on Android 8–10 and <code className="font-mono text-[#E0E0E0]">SAF</code> on Android 11+.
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
