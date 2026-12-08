import { AlertCircle, CheckCircle2, Download, Gamepad2, Terminal, X } from 'lucide-react';
import type { ControlProfile, LauncherAccount, LauncherInstance, LauncherSettings } from '../types';

interface LaunchModalProps {
  instance: LauncherInstance;
  account: LauncherAccount | null;
  profile: ControlProfile;
  settings: LauncherSettings;
  onClose: () => void;
  onOpenControlsTest: () => void;
  onOpenCommand: () => void;
  onDownloadRepo: () => void;
}

export function LaunchModal({
  instance,
  account,
  profile,
  settings,
  onClose,
  onOpenControlsTest,
  onOpenCommand,
  onDownloadRepo,
}: LaunchModalProps) {
  const jreKey = `jre-${instance.javaMajorVersion}` as 'jre-8' | 'jre-17' | 'jre-21';
  const jreReady = settings.installedRuntimes[jreKey];

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/65 p-4">
      <div className="w-full max-w-lg rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-5">
        <div className="flex items-start justify-between gap-4">
          <div>
            <h2 className="text-lg font-display font-bold text-slate-900 dark:text-slate-100">
              Pre-Launch Verification
            </h2>
            <p className="text-xs text-slate-500 mt-0.5">
              {instance.name} · Minecraft {instance.minecraftVersion} ({instance.modLoader})
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close launch dialog"
            className="p-1.5 rounded text-slate-400 hover:text-slate-900 dark:hover:text-white cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <ul className="space-y-2.5 text-xs border-y border-slate-200 dark:border-slate-800 py-4">
          <li className="flex items-center justify-between gap-3">
            <span className="inline-flex items-center gap-2 text-slate-700 dark:text-slate-200">
              <CheckCircle2 className="w-4 h-4 text-emerald-500 shrink-0" />
              Account & UUID v3
            </span>
            <span className="font-mono text-slate-500 truncate max-w-[200px]">
              {account ? `${account.username} (${account.type})` : 'None'}
            </span>
          </li>
          <li className="flex items-center justify-between gap-3">
            <span className="inline-flex items-center gap-2 text-slate-700 dark:text-slate-200">
              <CheckCircle2 className="w-4 h-4 text-emerald-500 shrink-0" />
              Touch controls profile
            </span>
            <span className="text-slate-500">{profile.name} ({profile.elements.length} items)</span>
          </li>
          <li className="flex items-center justify-between gap-3">
            <span className="inline-flex items-center gap-2 text-slate-700 dark:text-slate-200">
              <CheckCircle2 className="w-4 h-4 text-emerald-500 shrink-0" />
              JVM launch command & placeholders
            </span>
            <span className="font-mono text-emerald-600 dark:text-emerald-400">Compiled</span>
          </li>
          <li className="flex items-center justify-between gap-3">
            <span className="inline-flex items-center gap-2 text-slate-700 dark:text-slate-200">
              <AlertCircle className="w-4 h-4 text-amber-500 shrink-0" />
              Native bionic OpenJDK {instance.javaMajorVersion} + {instance.renderer}
            </span>
            <span className="font-mono text-amber-600 dark:text-amber-400">
              {jreReady ? 'Web preview only' : 'Required on Android'}
            </span>
          </li>
        </ul>

        <p className="text-xs text-slate-600 dark:text-slate-400 leading-relaxed">
          ChiraLaunch does not fake game execution when native binaries are absent. A web browser
          cannot launch a bionic-compiled OpenJDK process or desktop LWJGL/OpenGL context. Use the
          Android repository ZIP to build <code className="font-mono">app-debug.apk</code> via
          GitHub Actions, or test your touch controls and inspect the generated JVM command right now.
        </p>

        <div className="flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            onClick={onOpenControlsTest}
            className="flex-1 inline-flex items-center justify-center gap-1.5 px-3.5 py-2.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
          >
            <Gamepad2 className="w-3.5 h-3.5" />
            Test Controls Overlay
          </button>
          <button
            type="button"
            onClick={onOpenCommand}
            className="inline-flex items-center justify-center gap-1.5 px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer whitespace-nowrap"
          >
            <Terminal className="w-3.5 h-3.5" />
            JVM Command
          </button>
          <button
            type="button"
            onClick={onDownloadRepo}
            className="inline-flex items-center justify-center gap-1.5 px-3.5 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer whitespace-nowrap"
          >
            <Download className="w-3.5 h-3.5" />
            APK Repo ZIP
          </button>
        </div>
      </div>
    </div>
  );
}
