import { Check, Download, Moon, Sun, Trash2 } from 'lucide-react';
import type { LauncherSettings, RendererId } from '../types';
import { RUNTIME_CATALOG } from '../lib/defaultData';

interface SettingsViewProps {
  settings: LauncherSettings;
  onUpdate: (patch: Partial<LauncherSettings>) => void;
  onQueueRuntime: (id: 'jre-8' | 'jre-17' | 'jre-21', label: string) => void;
  onClearCache: () => void;
}

export function SettingsView({
  settings,
  onUpdate,
  onQueueRuntime,
  onClearCache,
}: SettingsViewProps) {
  return (
    <div className="space-y-6 max-w-4xl">
      <div>
        <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
          Settings
        </h1>
        <p className="text-sm text-slate-500 dark:text-slate-400">
          Appearance, JVM defaults, OpenJDK Android runtimes, renderer, and API overrides
        </p>
      </div>

      {/* Appearance & Defaults */}
      <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] divide-y divide-slate-200 dark:divide-slate-800 text-xs">
        <div className="p-5 flex items-center justify-between gap-4">
          <div>
            <p className="text-sm font-medium text-slate-900 dark:text-slate-100">Theme</p>
            <p className="text-slate-500">Switch between obsidian dark and crisp slate light</p>
          </div>
          <button
            type="button"
            onClick={() => onUpdate({ darkTheme: !settings.darkTheme })}
            className="inline-flex items-center gap-2 px-3.5 py-2 rounded-lg border border-slate-300 dark:border-slate-700 font-medium cursor-pointer"
          >
            {settings.darkTheme ? <Moon className="w-3.5 h-3.5" /> : <Sun className="w-3.5 h-3.5" />}
            {settings.darkTheme ? 'Dark Mode' : 'Light Mode'}
          </button>
        </div>

        <div className="p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <p className="text-sm font-medium text-slate-900 dark:text-slate-100">Language</p>
            <p className="text-slate-500">Localized via Android strings.xml (English default)</p>
          </div>
          <select
            value={settings.language}
            onChange={(e) => onUpdate({ language: e.target.value })}
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B]"
          >
            <option>English (US)</option>
            <option>English (UK)</option>
            <option>Hindi (Pending strings-hi)</option>
            <option>Spanish (Pending strings-es)</option>
          </select>
        </div>

        <div className="p-5 space-y-2">
          <div className="flex justify-between">
            <span className="text-sm font-medium text-slate-900 dark:text-slate-100">
              Default memory allocation (-Xmx)
            </span>
            <span className="font-mono tabular-nums text-emerald-600 dark:text-emerald-400">
              {settings.defaultRamMb} MB
            </span>
          </div>
          <input
            type="range"
            min={512}
            max={8192}
            step={256}
            value={settings.defaultRamMb}
            onChange={(e) => onUpdate({ defaultRamMb: Number(e.target.value) })}
            className="w-full accent-emerald-500"
          />
        </div>

        <div className="p-5 space-y-2">
          <div className="flex justify-between">
            <span className="text-sm font-medium text-slate-900 dark:text-slate-100">
              Parallel download threads
            </span>
            <span className="font-mono tabular-nums text-emerald-600 dark:text-emerald-400">
              {settings.downloadThreads} threads
            </span>
          </div>
          <input
            type="range"
            min={4}
            max={16}
            step={1}
            value={settings.downloadThreads}
            onChange={(e) => onUpdate({ downloadThreads: Number(e.target.value) })}
            className="w-full accent-emerald-500"
          />
        </div>

        <div className="p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <p className="text-sm font-medium text-slate-900 dark:text-slate-100">
              OpenGL translation renderer
            </p>
            <p className="text-slate-500">MobileGlues for 1.17+, GL4ES for legacy 1.16.5 and older</p>
          </div>
          <select
            value={settings.renderer}
            onChange={(e) => onUpdate({ renderer: e.target.value as RendererId })}
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B]"
          >
            <option value="mobileglues">MobileGlues (OpenGL 4.0+)</option>
            <option value="gl4es">GL4ES (OpenGL 2.1 / 3.x)</option>
            <option value="zink">Zink + Mesa (Vulkan)</option>
            <option value="angle">ANGLE (OpenGL ES)</option>
          </select>
        </div>

        <div className="p-5 flex items-center justify-between gap-4">
          <div>
            <p className="text-sm font-medium text-slate-900 dark:text-slate-100">
              Auto-hide on-screen controls on keyboard/gamepad
            </p>
            <p className="text-slate-500">Hides touch overlay when external HID input is active</p>
          </div>
          <input
            type="checkbox"
            checked={settings.autoHideOnHardwareInput}
            onChange={(e) => onUpdate({ autoHideOnHardwareInput: e.target.checked })}
            className="accent-emerald-500 w-4 h-4 cursor-pointer"
          />
        </div>
      </section>

      {/* Java Runtimes (Strategy b) */}
      <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-5 space-y-4">
        <div>
          <h2 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100">
            Java Runtimes for Android (Strategy b)
          </h2>
          <p className="text-xs text-slate-500 mt-0.5">
            Android cannot execute desktop JDKs without bionic libc builds. In the APK, runtimes are stored inside app-private storage and verified with pinned SHA-256 checksums.
          </p>
        </div>
        <div className="divide-y divide-slate-200 dark:divide-slate-800 text-xs">
          {RUNTIME_CATALOG.map((rt) => {
            const installed = settings.installedRuntimes[rt.id];
            return (
              <div key={rt.id} className="py-3.5 flex flex-wrap items-center justify-between gap-4">
                <div>
                  <p className="font-semibold text-slate-900 dark:text-slate-100">{rt.label}</p>
                  <p className="text-slate-500">
                    {rt.mcRange} · <span className="font-mono">{rt.abi}</span> ·{' '}
                    <span className="font-mono tabular-nums">{rt.size}</span> · {rt.license}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => onQueueRuntime(rt.id, rt.label)}
                  className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg font-medium cursor-pointer ${
                    installed
                      ? 'border border-emerald-500/40 text-emerald-600 dark:text-emerald-400'
                      : 'bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-950'
                  }`}
                >
                  {installed ? (
                    <>
                      <Check className="w-3.5 h-3.5" />
                      Simulated Ready
                    </>
                  ) : (
                    <>
                      <Download className="w-3.5 h-3.5" />
                      Queue Package
                    </>
                  )}
                </button>
              </div>
            );
          })}
        </div>
      </section>

      {/* Azure & Storage */}
      <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-5 space-y-4 text-xs">
        <h2 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100">
          BuildConfig & Storage
        </h2>
        <label className="block space-y-1.5">
          <span className="text-slate-600 dark:text-slate-300 font-medium">
            Azure Client ID override (public OAuth client ID — never put secrets here)
          </span>
          <input
            type="text"
            value={settings.azureClientId}
            onChange={(e) => onUpdate({ azureClientId: e.target.value })}
            placeholder="Injected via GitHub secret AZURE_CLIENT_ID at APK build time"
            className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent font-mono"
          />
        </label>
        <p className="text-slate-500">
          Scoped storage root on Android:{' '}
          <code className="font-mono">getExternalFilesDir(null)/ChiraLaunch/</code> (no{' '}
          <code className="font-mono">MANAGE_EXTERNAL_STORAGE</code> permission). Optional CurseForge API key is injected solely at APK CI build time via GitHub repository secret{' '}
          <code className="font-mono">CURSEFORGE_API_KEY</code>.
        </p>

        <div className="pt-3 border-t border-slate-200 dark:border-slate-800 flex flex-wrap items-center justify-between gap-4">
          <button
            type="button"
            onClick={onClearCache}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg border border-red-500/40 text-red-600 dark:text-red-400 hover:bg-red-500/10 font-medium cursor-pointer"
          >
            <Trash2 className="w-3.5 h-3.5" />
            Reset Local Workspace Cache
          </button>
          <p className="text-slate-500">
            ChiraLaunch v0.1.0 · com.chira.launch · Zero analytics
          </p>
        </div>
      </section>

      <p className="text-xs text-slate-500">
        Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
      </p>
    </div>
  );
}
