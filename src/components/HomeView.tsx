import {
  ArrowRight,
  Download,
  FolderGit2,
  Gamepad2,
  Play,
  Terminal,
  User,
} from 'lucide-react';
import type {
  ControlProfile,
  LauncherAccount,
  LauncherInstance,
  LauncherSettings,
  NavScreen,
  VersionSummary,
} from '../types';
import { formatPlaytime } from '../lib/minecraft';

interface HomeViewProps {
  instances: LauncherInstance[];
  selectedInstance: LauncherInstance;
  onSelectInstance: (id: string) => void;
  activeAccount: LauncherAccount | null;
  controlProfiles: ControlProfile[];
  settings: LauncherSettings;
  latestRelease: string;
  latestSnapshot: string;
  recentVersions: VersionSummary[];
  manifestSource: 'live' | 'fallback' | 'loading';
  onLaunch: () => void;
  onNavigate: (screen: NavScreen) => void;
  onDownloadApkRepo: () => void;
}

export function HomeView({
  instances,
  selectedInstance,
  onSelectInstance,
  activeAccount,
  controlProfiles,
  settings,
  latestRelease,
  latestSnapshot,
  recentVersions,
  manifestSource,
  onLaunch,
  onNavigate,
  onDownloadApkRepo,
}: HomeViewProps) {
  const assignedProfile =
    controlProfiles.find((p) => p.id === selectedInstance.controlProfileId) ??
    controlProfiles[0];
  const runtimeKey = `jre-${selectedInstance.javaMajorVersion}` as
    | 'jre-8'
    | 'jre-17'
    | 'jre-21';
  const runtimeInstalled = settings.installedRuntimes[runtimeKey];
  const totalPlaytime = instances.reduce((acc, i) => acc + i.playtimeMinutes, 0);
  const totalMods = instances.reduce((acc, i) => acc + i.mods.length, 0);

  return (
    <div className="space-y-8">
      {/* Primary Dominant Hero Anchor: Selected Instance + Play */}
      <section className="relative overflow-hidden rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
        {/* Crisp geometric horizon linework backdrop */}
        <svg
          aria-hidden="true"
          viewBox="0 0 1200 320"
          preserveAspectRatio="xMidYMid slice"
          className="pointer-events-none absolute inset-0 h-full w-full opacity-[0.07] dark:opacity-[0.14]"
        >
          <defs>
            <linearGradient id="chiraHeroGrad" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0%" stopColor="#10B981" />
              <stop offset="100%" stopColor="#0EA5E9" stopOpacity="0" />
            </linearGradient>
          </defs>
          <rect width="1200" height="320" fill="url(#chiraHeroGrad)" />
          <g stroke="#10B981" strokeWidth="1" fill="none">
            <path d="M760 40L860 98V214L760 272L660 214V98L760 40Z" />
            <path d="M960 72L1060 130V246L960 304L860 246V130L960 72Z" />
            <path d="M860 98L960 40L1060 98" />
            <path d="M760 40V156L860 214M760 156L660 214" />
            <path d="M0 268H1200M0 296H1200" strokeOpacity="0.4" />
          </g>
        </svg>

        <div className="relative p-6 sm:p-8 lg:p-10 flex flex-col lg:flex-row lg:items-end justify-between gap-8">
          <div className="space-y-4 max-w-2xl">
            <div className="flex flex-wrap items-center gap-2 text-xs text-slate-500 dark:text-slate-400">
              <span>Selected instance</span>
              <span aria-hidden="true">·</span>
              <span className="font-mono tabular-nums text-slate-700 dark:text-slate-300">
                Minecraft {selectedInstance.minecraftVersion}
              </span>
              <span aria-hidden="true">·</span>
              <span className="capitalize">
                {selectedInstance.modLoader}
                {selectedInstance.loaderVersion ? ` ${selectedInstance.loaderVersion}` : ''}
              </span>
              <span aria-hidden="true">·</span>
              <span className="font-mono tabular-nums">
                Java {selectedInstance.javaMajorVersion}
              </span>
            </div>

            <div className="flex items-center gap-4">
              <div
                className="w-14 h-14 rounded-lg flex items-center justify-center text-white font-display font-bold text-2xl shrink-0"
                style={{ backgroundColor: selectedInstance.iconColor }}
              >
                {selectedInstance.iconLetter}
              </div>
              <div className="min-w-0">
                <h1 className="text-2xl sm:text-4xl font-display font-bold tracking-tight text-slate-900 dark:text-slate-50 truncate">
                  {selectedInstance.name}
                </h1>
                <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
                  {selectedInstance.ramMb} MB RAM allocated · {selectedInstance.renderer} renderer ·{' '}
                  {assignedProfile?.name ?? 'Default'} controls
                  {selectedInstance.lastPlayed ? ` · Last played ${selectedInstance.lastPlayed}` : ''}
                </p>
              </div>
            </div>

            <div className="pt-2 flex flex-wrap items-center gap-3">
              <button
                type="button"
                onClick={onLaunch}
                className="inline-flex items-center gap-2.5 px-7 py-3 rounded-lg bg-emerald-600 hover:bg-emerald-500 active:scale-[0.99] text-white font-display font-semibold text-sm transition-all cursor-pointer whitespace-nowrap shrink-0 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-500"
              >
                <Play className="w-4 h-4 fill-current" />
                Play Instance
              </button>

              <button
                type="button"
                onClick={() => onNavigate('controls')}
                className="inline-flex items-center gap-2 px-4 py-3 rounded-lg border border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800/70 text-sm font-medium transition-colors cursor-pointer whitespace-nowrap shrink-0"
              >
                <Gamepad2 className="w-4 h-4" />
                Edit Controls
              </button>

              <button
                type="button"
                onClick={() => onNavigate('console')}
                className="inline-flex items-center gap-2 px-4 py-3 rounded-lg border border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800/70 text-sm font-medium transition-colors cursor-pointer whitespace-nowrap shrink-0"
              >
                <Terminal className="w-4 h-4" />
                Launch Command
              </button>
            </div>
          </div>

          {/* Right concise account & runtime readiness column */}
          <div className="w-full lg:w-80 border-t lg:border-t-0 lg:border-l border-slate-200 dark:border-slate-800 pt-5 lg:pt-0 lg:pl-7 space-y-4">
            <div className="flex items-center justify-between gap-3">
              <div className="flex items-center gap-3 min-w-0">
                <div className="w-9 h-9 rounded-lg bg-slate-100 dark:bg-slate-800 flex items-center justify-center text-slate-700 dark:text-slate-300 shrink-0">
                  <User className="w-4 h-4" />
                </div>
                <div className="min-w-0">
                  <p className="text-sm font-semibold text-slate-900 dark:text-slate-100 truncate">
                    {activeAccount ? activeAccount.username : 'No account selected'}
                  </p>
                  <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                    {activeAccount
                      ? activeAccount.type === 'microsoft'
                        ? 'Microsoft account · Verified'
                        : 'Offline mode · Singleplayer only'
                      : 'Add an account to launch'}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => onNavigate('accounts')}
                className="text-xs font-medium text-emerald-600 dark:text-emerald-400 hover:underline whitespace-nowrap shrink-0 cursor-pointer"
              >
                Switch
              </button>
            </div>

            <div className="pt-3 border-t border-slate-200 dark:border-slate-800 text-xs space-y-1.5">
              <div className="flex items-center justify-between">
                <span className="text-slate-500 dark:text-slate-400">Android JRE {selectedInstance.javaMajorVersion}</span>
                <span
                  className={
                    runtimeInstalled
                      ? 'font-medium text-emerald-600 dark:text-emerald-400'
                      : 'font-medium text-amber-600 dark:text-amber-400'
                  }
                >
                  {runtimeInstalled ? 'Marked ready' : 'Missing binary'}
                </span>
              </div>
              <div className="flex items-center justify-between">
                <span className="text-slate-500 dark:text-slate-400">Target resolution</span>
                <span className="font-mono tabular-nums text-slate-700 dark:text-slate-300">
                  {selectedInstance.resolutionWidth} × {selectedInstance.resolutionHeight}
                </span>
              </div>
              <div className="flex items-center justify-between">
                <span className="text-slate-500 dark:text-slate-400">Mods installed</span>
                <span className="font-mono tabular-nums text-slate-700 dark:text-slate-300">
                  {selectedInstance.mods.length}
                </span>
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* 4-column flat metric strip below hero */}
      <section className="grid grid-cols-2 lg:grid-cols-4 border border-slate-200 dark:border-slate-800 rounded-xl bg-white dark:bg-[#111720] divide-y lg:divide-y-0 divide-x divide-slate-200 dark:divide-slate-800 overflow-hidden">
        <div className="p-5">
          <p className="text-xs text-slate-500 dark:text-slate-400">Latest release</p>
          <p className="mt-1 text-xl font-display font-bold font-mono tabular-nums text-slate-900 dark:text-slate-50">
            {latestRelease}
          </p>
          <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
            Snapshot {latestSnapshot}
          </p>
        </div>
        <div className="p-5">
          <p className="text-xs text-slate-500 dark:text-slate-400">Instances</p>
          <p className="mt-1 text-xl font-display font-bold font-mono tabular-nums text-slate-900 dark:text-slate-50">
            {instances.length}
          </p>
          <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
            {totalMods} total mods configured
          </p>
        </div>
        <div className="p-5">
          <p className="text-xs text-slate-500 dark:text-slate-400">Tracked playtime</p>
          <p className="mt-1 text-xl font-display font-bold font-mono tabular-nums text-slate-900 dark:text-slate-50">
            {formatPlaytime(totalPlaytime)}
          </p>
          <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
            Across local profiles
          </p>
        </div>
        <div className="p-5">
          <p className="text-xs text-slate-500 dark:text-slate-400">Control profiles</p>
          <p className="mt-1 text-xl font-display font-bold font-mono tabular-nums text-slate-900 dark:text-slate-50">
            {controlProfiles.length}
          </p>
          <p className="mt-0.5 text-xs text-slate-500 dark:text-slate-400">
            Pojav JSON compatible
          </p>
        </div>
      </section>

      {/* Two balanced columns: Switch Instance & Android APK Repository Export */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-stretch">
        <section className="lg:col-span-7 rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 flex flex-col justify-between">
          <div>
            <div className="flex items-center justify-between gap-4 pb-4 border-b border-slate-200 dark:border-slate-800">
              <div>
                <h2 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100">
                  Quick instance switcher
                </h2>
                <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                  Select an active profile to configure, mod, or launch
                </p>
              </div>
              <button
                type="button"
                onClick={() => onNavigate('instances')}
                className="inline-flex items-center gap-1 text-xs font-medium text-emerald-600 dark:text-emerald-400 hover:underline whitespace-nowrap cursor-pointer"
              >
                Manage all
                <ArrowRight className="w-3.5 h-3.5" />
              </button>
            </div>

            <ul className="divide-y divide-slate-200 dark:divide-slate-800">
              {instances.map((inst) => {
                const isSelected = inst.id === selectedInstance.id;
                return (
                  <li key={inst.id}>
                    <button
                      type="button"
                      onClick={() => onSelectInstance(inst.id)}
                      className={`w-full py-3.5 px-2 -mx-2 rounded-lg flex items-center justify-between gap-4 text-left transition-colors cursor-pointer ${
                        isSelected
                          ? 'bg-emerald-500/8 dark:bg-emerald-500/10'
                          : 'hover:bg-slate-50 dark:hover:bg-slate-800/40'
                      }`}
                    >
                      <div className="flex items-center gap-3 min-w-0">
                        <span
                          className="w-9 h-9 rounded-md flex items-center justify-center text-white font-display font-bold text-sm shrink-0"
                          style={{ backgroundColor: inst.iconColor }}
                        >
                          {inst.iconLetter}
                        </span>
                        <div className="min-w-0">
                          <p className="text-sm font-medium text-slate-900 dark:text-slate-100 truncate">
                            {inst.name}
                          </p>
                          <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                            <span className="font-mono tabular-nums">{inst.minecraftVersion}</span> ·{' '}
                            <span className="capitalize">{inst.modLoader}</span> ·{' '}
                            <span className="font-mono tabular-nums">{inst.ramMb} MB</span> ·{' '}
                            {inst.mods.length} mods
                          </p>
                        </div>
                      </div>
                      <span className="text-xs font-medium shrink-0 text-right">
                        {isSelected ? (
                          <span className="text-emerald-600 dark:text-emerald-400">Active</span>
                        ) : (
                          <span className="text-slate-400 dark:text-slate-500 font-mono tabular-nums">
                            {formatPlaytime(inst.playtimeMinutes)}
                          </span>
                        )}
                      </span>
                    </button>
                  </li>
                );
              })}
            </ul>
          </div>

          {/* Recent Mojang Releases Feed */}
          <div className="mt-6 pt-4 border-t border-slate-200 dark:border-slate-800">
            <div className="flex items-center justify-between text-xs mb-2.5">
              <span className="font-medium text-slate-700 dark:text-slate-300">
                Recent Mojang releases
              </span>
              <span className="text-slate-500 dark:text-slate-400">
                {manifestSource === 'live'
                  ? 'Live from launchermeta.mojang.com'
                  : manifestSource === 'loading'
                  ? 'Syncing manifest...'
                  : 'Offline snapshot list'}
              </span>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-1.5 text-xs">
              {recentVersions.slice(0, 4).map((v) => (
                <div
                  key={v.id}
                  className="flex items-center justify-between py-1 text-slate-600 dark:text-slate-300"
                >
                  <span className="font-mono tabular-nums font-medium">{v.id}</span>
                  <span className="text-slate-400 dark:text-slate-500 font-mono tabular-nums">
                    {v.type} · {v.releaseTime.slice(0, 10)}
                  </span>
                </div>
              ))}
            </div>
          </div>
        </section>

        {/* Honest Android APK GitHub Actions Repo Card */}
        <section className="lg:col-span-5 rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 flex flex-col justify-between gap-6">
          <div className="space-y-3">
            <div className="flex items-center gap-2 text-xs font-medium text-emerald-600 dark:text-emerald-400">
              <FolderGit2 className="w-4 h-4" />
              <span>Android Kotlin Repository · com.chira.launch</span>
            </div>
            <h2 className="text-lg font-display font-bold text-slate-900 dark:text-slate-50">
              Build the installable Android APK from your phone
            </h2>
            <p className="text-sm text-slate-600 dark:text-slate-400 leading-relaxed">
              Browsers cannot run bionic OpenJDK or desktop LWJGL directly. ChiraLaunch generates a
              complete Kotlin, Jetpack Compose (Material 3), Gradle 8.9, and GitHub Actions
              repository ready to upload from a phone and compile <code className="font-mono text-xs">ChiraLaunch.apk</code>{' '}
              on <code className="font-mono text-xs">ubuntu-latest</code> — including any custom control layouts you
              design here.
            </p>
            <dl className="pt-2 space-y-2 text-xs border-t border-slate-200 dark:border-slate-800">
              <div className="flex justify-between gap-4">
                <dt className="text-slate-500 dark:text-slate-400">Platform target</dt>
                <dd className="font-mono text-slate-800 dark:text-slate-200">Android 8.0+ (minSdk 26 · arm64-v8a)</dd>
              </div>
              <div className="flex justify-between gap-4">
                <dt className="text-slate-500 dark:text-slate-400">Runtime strategy</dt>
                <dd className="text-slate-800 dark:text-slate-200">Strategy (b) pinned external JRE + GL4ES</dd>
              </div>
              <div className="flex justify-between gap-4">
                <dt className="text-slate-500 dark:text-slate-400">CI artifact</dt>
                <dd className="font-mono text-slate-800 dark:text-slate-200">ChiraLaunch-apk (ChiraLaunch.apk)</dd>
              </div>
            </dl>
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={onDownloadApkRepo}
              className="flex-1 inline-flex items-center justify-center gap-2 px-4 py-2.5 rounded-lg bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-950 hover:opacity-90 text-xs font-semibold transition-opacity cursor-pointer whitespace-nowrap"
            >
              <Download className="w-4 h-4" />
              Download Repo ZIP
            </button>
            <button
              type="button"
              onClick={() => onNavigate('repo')}
              className="inline-flex items-center justify-center gap-1.5 px-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 text-xs font-medium transition-colors cursor-pointer whitespace-nowrap"
            >
              Inspect Files
            </button>
          </div>
        </section>
      </div>
    </div>
  );
}
