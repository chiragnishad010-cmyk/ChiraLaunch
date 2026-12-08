import { Pause, Play, RotateCcw, Trash2, X } from 'lucide-react';
import type { DownloadItem } from '../types';
import { formatBytes } from '../lib/minecraft';

interface DownloadsViewProps {
  downloads: DownloadItem[];
  threads: number;
  onPauseResume: (id: string) => void;
  onCancel: (id: string) => void;
  onRetry: (id: string) => void;
  onClearFinished: () => void;
}

export function DownloadsView({
  downloads,
  threads,
  onPauseResume,
  onCancel,
  onRetry,
  onClearFinished,
}: DownloadsViewProps) {
  const activeCount = downloads.filter(
    (d) => d.status === 'downloading' || d.status === 'verifying' || d.status === 'queued'
  ).length;
  const completedCount = downloads.filter((d) => d.status === 'completed').length;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
            Downloads Queue
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            <span className="font-mono tabular-nums">{threads}</span> parallel workers · retry ×3 ·{' '}
            <code className="font-mono text-xs">.part</code> resume · SHA-1 / SHA-512 hash verification
          </p>
        </div>
        <div className="flex items-center gap-3 text-xs">
          <span className="text-slate-500 tabular-nums">
            {activeCount} active · {completedCount} completed
          </span>
          {downloads.some((d) => d.status === 'completed' || d.status === 'cancelled') && (
            <button
              type="button"
              onClick={onClearFinished}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              <Trash2 className="w-3.5 h-3.5" />
              Clear finished
            </button>
          )}
        </div>
      </div>

      <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] divide-y divide-slate-200 dark:divide-slate-800">
        {downloads.length === 0 ? (
          <div className="py-16 text-center text-xs text-slate-500">
            Queue is empty. Install a Minecraft version or a Modrinth mod to track parallel verified downloads.
          </div>
        ) : (
          downloads.map((item) => {
            const pct =
              item.totalBytes > 0
                ? Math.min(100, Math.round((item.downloadedBytes / item.totalBytes) * 100))
                : 0;
            const statusText =
              item.status === 'completed'
                ? `${item.hashAlgorithm} verified`
                : item.status === 'verifying'
                ? `Verifying ${item.hashAlgorithm}…`
                : item.status === 'paused'
                ? 'Paused (.part saved)'
                : item.status === 'cancelled'
                ? 'Cancelled'
                : item.status === 'failed'
                ? `Failed (retry ${item.retries}/3)`
                : item.status === 'downloading'
                ? `Downloading · ${item.completedFiles}/${item.totalFiles} files`
                : 'Queued';

            const statusColor =
              item.status === 'completed'
                ? 'text-emerald-600 dark:text-emerald-400'
                : item.status === 'failed' || item.status === 'cancelled'
                ? 'text-red-600 dark:text-red-400'
                : item.status === 'paused'
                ? 'text-amber-600 dark:text-amber-400'
                : 'text-slate-600 dark:text-slate-300';

            return (
              <div key={item.id} className="p-5 space-y-3">
                <div className="flex flex-wrap items-start justify-between gap-4">
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-slate-900 dark:text-slate-100 truncate">
                      {item.label}
                    </p>
                    <p className="text-xs text-slate-500 mt-0.5 truncate">
                      <span className="capitalize">{item.category}</span> ·{' '}
                      <span className="font-mono">{item.fileName}</span> ·{' '}
                      <span className="font-mono">
                        {item.hashAlgorithm} {item.expectedHash.slice(0, 10)}…
                      </span>
                    </p>
                  </div>

                  <div className="flex items-center gap-2 shrink-0 text-xs">
                    <span className={`font-medium ${statusColor}`}>{statusText}</span>
                    {(item.status === 'downloading' || item.status === 'paused' || item.status === 'queued') && (
                      <>
                        <button
                          type="button"
                          onClick={() => onPauseResume(item.id)}
                          aria-label={item.status === 'paused' ? 'Resume' : 'Pause'}
                          className="p-1.5 rounded border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                        >
                          {item.status === 'paused' ? (
                            <Play className="w-3.5 h-3.5" />
                          ) : (
                            <Pause className="w-3.5 h-3.5" />
                          )}
                        </button>
                        <button
                          type="button"
                          onClick={() => onCancel(item.id)}
                          aria-label="Cancel download"
                          className="p-1.5 rounded border border-slate-200 dark:border-slate-700 text-red-500 hover:bg-red-500/10 cursor-pointer"
                        >
                          <X className="w-3.5 h-3.5" />
                        </button>
                      </>
                    )}
                    {(item.status === 'cancelled' || item.status === 'failed') && (
                      <button
                        type="button"
                        onClick={() => onRetry(item.id)}
                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-slate-300 dark:border-slate-700 cursor-pointer"
                      >
                        <RotateCcw className="w-3 h-3" />
                        Retry
                      </button>
                    )}
                  </div>
                </div>

                <div className="space-y-1">
                  <div className="h-1.5 w-full rounded-full bg-slate-200 dark:bg-slate-800 overflow-hidden">
                    <div
                      className={`h-full transition-all ${
                        item.status === 'cancelled' || item.status === 'failed'
                          ? 'bg-red-500'
                          : item.status === 'paused'
                          ? 'bg-amber-500'
                          : 'bg-emerald-500'
                      }`}
                      style={{ width: `${pct}%` }}
                    />
                  </div>
                  <div className="flex justify-between text-[11px] font-mono tabular-nums text-slate-500">
                    <span>
                      {formatBytes(item.downloadedBytes)} / {formatBytes(item.totalBytes)}
                    </span>
                    <span>{pct}%</span>
                  </div>
                </div>
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}
