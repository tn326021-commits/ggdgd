import React, { useMemo, useState } from 'react';
import { Check, Copy, Download, FileCode2, FolderTree } from 'lucide-react';
import { ANDROID_PROJECT_FILES, ProjectFile } from '../data/projectFiles';

interface ProjectInspectorProps {
  patchSizeBytes: number;
  patchPreviewStrings: string[];
  onDownloadZip: () => void;
  isExporting: boolean;
}

const CATEGORY_LABELS: Record<ProjectFile['category'] | 'all', string> = {
  all: 'All Files',
  java: 'Java Source',
  manifest: 'Manifest',
  layout: 'Layout XML',
  resources: 'Resources',
  gradle: 'Gradle & ProGuard',
};

export const ProjectInspector: React.FC<ProjectInspectorProps> = ({
  patchSizeBytes,
  patchPreviewStrings,
  onDownloadZip,
  isExporting,
}) => {
  const [selectedCategory, setSelectedCategory] = useState<ProjectFile['category'] | 'all'>('all');
  const [selectedPath, setSelectedPath] = useState<string>(ANDROID_PROJECT_FILES[0].path);
  const [copied, setCopied] = useState(false);

  const filteredFiles = useMemo(() => {
    if (selectedCategory === 'all') return ANDROID_PROJECT_FILES;
    return ANDROID_PROJECT_FILES.filter((f) => f.category === selectedCategory);
  }, [selectedCategory]);

  const activeFile = useMemo(() => {
    return (
      ANDROID_PROJECT_FILES.find((f) => f.path === selectedPath) ||
      filteredFiles[0] ||
      ANDROID_PROJECT_FILES[0]
    );
  }, [selectedPath, filteredFiles]);

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(activeFile.content);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      // Clipboard blocked in restricted context
    }
  };

  return (
    <div className="flex flex-col h-full bg-[#111111] border border-[#1A1A1A] rounded overflow-hidden">
      {/* Header & Filter Bar */}
      <div className="px-4 py-3 border-b border-[#1A1A1A] flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5 min-w-0">
          <FolderTree className="w-4 h-4 text-[#00FF41] shrink-0" />
          <h2 className="text-sm font-semibold text-[#E0E0E0] truncate">
            Android Studio Project Source (com.proxy.injector)
          </h2>
        </div>

        <button
          type="button"
          onClick={onDownloadZip}
          disabled={isExporting}
          className="px-3.5 py-2 text-xs font-mono font-semibold border border-[#00FF41] text-[#00FF41] rounded-[2px] hover:bg-[#00FF41]/10 transition-colors flex items-center gap-1.5 whitespace-nowrap shrink-0 cursor-pointer disabled:opacity-60"
        >
          <Download className="w-3.5 h-3.5" />
          <span>{isExporting ? 'Packaging ZIP...' : 'Export Project (.zip)'}</span>
        </button>
      </div>

      {/* Compiled APK Build Bar */}
      <div className="px-4 py-2.5 border-b border-[#1A1A1A] bg-[#0D0D0D] flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2 text-xs font-mono tabular-nums text-[#888888]">
          <span className="text-[#00FF41] font-semibold">ProxyInjector-debug.apk</span>
          <span aria-hidden="true">·</span>
          <span>14.4 MB</span>
          <span aria-hidden="true">·</span>
          <span>minSdk 26 / targetSdk 34</span>
          <span aria-hidden="true">·</span>
          <span>Debug Signed</span>
        </div>
        <a
          href="/downloads/ProxyInjector-debug.apk"
          download="ProxyInjector-debug.apk"
          className="text-xs font-mono font-semibold text-[#00C8FF] hover:underline whitespace-nowrap shrink-0 flex items-center gap-1.5"
        >
          <Download className="w-3.5 h-3.5" />
          <span>Download APK</span>
        </a>
      </div>

      {/* Category Filter Tabs */}
      <div className="px-4 py-2 border-b border-[#1A1A1A] bg-[#0A0A0A] flex items-center gap-1.5 overflow-x-auto">
        {(Object.keys(CATEGORY_LABELS) as Array<ProjectFile['category'] | 'all'>).map((cat) => (
          <button
            key={cat}
            type="button"
            onClick={() => setSelectedCategory(cat)}
            className={`px-2.5 py-1.5 text-xs font-medium rounded-[2px] transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
              selectedCategory === cat
                ? 'bg-[#1A1A1A] text-[#00FF41]'
                : 'text-[#888888] hover:text-[#E0E0E0]'
            }`}
          >
            {CATEGORY_LABELS[cat]}
          </button>
        ))}
      </div>

      {/* Split Explorer: File List + Code View */}
      <div className="flex-1 grid grid-cols-1 md:grid-cols-12 min-h-[520px] max-h-[640px]">
        {/* File Tree */}
        <div className="md:col-span-4 border-b md:border-b-0 md:border-r border-[#1A1A1A] bg-[#0A0A0A] overflow-y-auto p-2 flex flex-col gap-0.5">
          {filteredFiles.map((file) => {
            const isSelected = file.path === activeFile.path;
            return (
              <button
                key={file.path}
                type="button"
                onClick={() => setSelectedPath(file.path)}
                className={`w-full text-left px-2.5 py-2 rounded-[2px] font-mono text-[11px] flex items-center gap-2 transition-colors cursor-pointer ${
                  isSelected
                    ? 'bg-[#111111] text-[#00FF41] border border-[#00FF41]/40'
                    : 'text-[#888888] hover:text-[#E0E0E0] hover:bg-[#111111]/60 border border-transparent'
                }`}
                title={file.path}
              >
                <FileCode2 className="w-3.5 h-3.5 shrink-0 opacity-80" />
                <span className="truncate">{file.label}</span>
              </button>
            );
          })}

          {/* Bundled Patch Asset Summary */}
          <div className="mt-auto pt-3 px-2 border-t border-[#1A1A1A]">
            <div className="text-[11px] font-mono text-[#00C8FF] mb-1 truncate">
              assets/ (4 files · {(patchSizeBytes / 1024).toFixed(2)} KB)
            </div>
            <div className="text-[10px] font-mono text-[#888888] tabular-nums space-y-0.5">
              <div className="truncate">• Assembly-CSharp-patch.bytes</div>
              <div className="truncate">• localConfig.json</div>
              <div className="truncate">• auth.txt</div>
              <div className="truncate">• ffrtc_log.txt</div>
            </div>
            {patchPreviewStrings.length > 0 && (
              <div className="mt-1.5 text-[10px] font-mono text-[#555555] space-y-0.5">
                {patchPreviewStrings.slice(0, 2).map((sym, idx) => (
                  <div key={idx} className="truncate">
                    {sym}
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>

        {/* Code Viewer */}
        <div className="md:col-span-8 flex flex-col bg-[#050505] min-w-0">
          <div className="px-4 py-2 border-b border-[#1A1A1A] bg-[#0A0A0A] flex items-center justify-between gap-2">
            <span className="font-mono text-[11px] text-[#888888] truncate">
              {activeFile.path}
            </span>
            <button
              type="button"
              onClick={handleCopy}
              className="px-2.5 py-1 text-[11px] font-mono border border-[#1A1A1A] text-[#E0E0E0] hover:border-[#00FF41] hover:text-[#00FF41] rounded-[2px] flex items-center gap-1.5 shrink-0 cursor-pointer transition-colors"
            >
              {copied ? <Check className="w-3 h-3 text-[#00FF41]" /> : <Copy className="w-3 h-3" />}
              <span>{copied ? 'Copied' : 'Copy'}</span>
            </button>
          </div>

          <pre className="flex-1 overflow-auto p-4 font-mono text-[12px] leading-[1.6] text-[#E0E0E0] tabular-nums">
            <code>{activeFile.content}</code>
          </pre>
        </div>
      </div>
    </div>
  );
};
