import { useMemo, useState } from 'react';
import { AlertTriangle, Check, Copy, Download, Trash2 } from 'lucide-react';
import type { LauncherAccount, LauncherInstance, LogEntry } from '../types';
import { buildJvmLaunchCommand, maskSensitiveTokens } from '../lib/minecraft';

interface ConsoleViewProps {
  logs: LogEntry[];
  instance: LauncherInstance;
  account: LauncherAccount | null;
  maskTokens: boolean;
  onToggleMask: (val: boolean) => void;
  onClearLogs: () => void;
  onInjectSampleCrash: () => void;
}

export function ConsoleView({
  logs,
  instance,
  account,
  maskTokens,
  onToggleMask,
  onClearLogs,
  onInjectSampleCrash,
}: ConsoleViewProps) {
  const [levelFilter, setLevelFilter] = useState<'ALL' | LogEntry['level']>('ALL');
  const [copied, setCopied] = useState<'logs' | 'cmd' | null>(null);
  const [tab, setTab] = useState<'logs' | 'command'>('logs');

  const commandArgs = useMemo(
    () => buildJvmLaunchCommand(instance, account, maskTokens),
    [instance, account, maskTokens]
  );

  const visibleLogs = useMemo(
    () => (levelFilter === 'ALL' ? logs : logs.filter((l) => l.level === levelFilter)),
    [logs, levelFilter]
  );

  function formatLogLine(entry: LogEntry): string {
    const raw = `[${entry.timestamp}] [${entry.level}] [${entry.source}] ${entry.message}`;
    return maskTokens ? maskSensitiveTokens(raw) : raw;
  }

  async function copyText(text: string, which: 'logs' | 'cmd') {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(which);
      setTimeout(() => setCopied(null), 1600);
    } catch {
      // Fallback ignored in locked clipboard environments
    }
  }

  function exportLogs() {
    const body = logs.map((l) => maskSensitiveTokens(formatLogLine(l))).join('\n');
    const blob = new Blob([body], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `chiralaunch-log-${new Date().toISOString().slice(0, 10)}.txt`;
    a.click();
    URL.revokeObjectURL(url);
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
            Console & Command Builder
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            Live output, GLFW input trace, crash report capture, and substituted JVM launch command
          </p>
        </div>

        <label className="inline-flex items-center gap-2 text-xs text-slate-600 dark:text-slate-300 cursor-pointer">
          <input
            type="checkbox"
            checked={maskTokens}
            onChange={(e) => onToggleMask(e.target.checked)}
            className="accent-emerald-500"
          />
          Mask access tokens in output & exports
        </label>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-200/70 dark:bg-[#111720] border border-slate-200 dark:border-slate-800 text-xs">
          <button
            type="button"
            onClick={() => setTab('logs')}
            className={`px-3 py-1.5 rounded-md font-medium cursor-pointer ${
              tab === 'logs'
                ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            Live Logs ({logs.length})
          </button>
          <button
            type="button"
            onClick={() => setTab('command')}
            className={`px-3 py-1.5 rounded-md font-medium cursor-pointer ${
              tab === 'command'
                ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            JVM Launch Command
          </button>
        </div>

        {tab === 'logs' ? (
          <div className="flex flex-wrap items-center gap-2 text-xs">
            <select
              value={levelFilter}
              onChange={(e) => setLevelFilter(e.target.value as typeof levelFilter)}
              className="px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#111720]"
            >
              <option value="ALL">All levels</option>
              <option value="INFO">INFO</option>
              <option value="WARN">WARN</option>
              <option value="ERROR">ERROR</option>
              <option value="INPUT">INPUT (GLFW)</option>
            </select>
            <button
              type="button"
              onClick={onInjectSampleCrash}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              <AlertTriangle className="w-3.5 h-3.5 text-amber-500" />
              Test Crash Redaction
            </button>
            <button
              type="button"
              onClick={() => void copyText(visibleLogs.map(formatLogLine).join('\n'), 'logs')}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              {copied === 'logs' ? <Check className="w-3.5 h-3.5 text-emerald-500" /> : <Copy className="w-3.5 h-3.5" />}
              Copy
            </button>
            <button
              type="button"
              onClick={exportLogs}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              <Download className="w-3.5 h-3.5" />
              Export .txt
            </button>
            <button
              type="button"
              onClick={onClearLogs}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 text-red-500 hover:bg-red-500/10 cursor-pointer"
            >
              <Trash2 className="w-3.5 h-3.5" />
              Clear
            </button>
          </div>
        ) : (
          <button
            type="button"
            onClick={() => void copyText(commandArgs.join(' \\\n  '), 'cmd')}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium cursor-pointer"
          >
            {copied === 'cmd' ? <Check className="w-3.5 h-3.5 text-emerald-500" /> : <Copy className="w-3.5 h-3.5" />}
            Copy Full Command
          </button>
        )}
      </div>

      {tab === 'logs' ? (
        <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-[#0B0F14] text-slate-200 p-4 font-mono text-xs min-h-[420px] max-h-[560px] overflow-y-auto space-y-1.5">
          {visibleLogs.length === 0 ? (
            <p className="text-slate-500">No log lines match the current filter.</p>
          ) : (
            visibleLogs.map((entry) => {
              const color =
                entry.level === 'ERROR'
                  ? 'text-red-400'
                  : entry.level === 'WARN'
                  ? 'text-amber-400'
                  : entry.level === 'INPUT'
                  ? 'text-emerald-400'
                  : 'text-slate-300';
              return (
                <div key={entry.id} className="leading-relaxed break-all">
                  <span className="text-slate-500 tabular-nums">[{entry.timestamp}]</span>{' '}
                  <span className={color}>[{entry.level}]</span>{' '}
                  <span className="text-sky-400/90">[{entry.source}]</span>{' '}
                  <span>{maskTokens ? maskSensitiveTokens(entry.message) : entry.message}</span>
                </div>
              );
            })
          )}
        </div>
      ) : (
        <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-5 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-slate-500">
            <span>
              Instance: <strong className="text-slate-800 dark:text-slate-200">{instance.name}</strong> ·{' '}
              Java {instance.javaMajorVersion} · {instance.renderer}
            </span>
            <span className="font-mono tabular-nums">{commandArgs.length} argv tokens</span>
          </div>
          <pre className="p-4 rounded-lg bg-[#0B0F14] text-emerald-300/95 font-mono text-xs overflow-x-auto leading-relaxed whitespace-pre-wrap break-all">
            {commandArgs.join(' \\\n  ')}
          </pre>
        </div>
      )}
    </div>
  );
}
