import { useCallback, useEffect, useState } from 'react';
import {
  CloudDownload,
  Download,
  Folders,
  FolderGit2,
  Gamepad2,
  Home,
  Layers,
  Menu,
  Moon,
  Puzzle,
  Settings,
  Sun,
  Terminal,
  User,
  X,
} from 'lucide-react';
import type {
  ControlProfile,
  DownloadItem,
  InstalledMod,
  LauncherAccount,
  LauncherInstance,
  LauncherSettings,
  LogEntry,
  NavScreen,
  VersionSummary,
} from './types';
import { BUILTIN_CONTROL_PROFILES } from './lib/controlsData';
import {
  DEFAULT_ACCOUNTS,
  DEFAULT_INSTANCES,
  DEFAULT_SETTINGS,
  FALLBACK_VERSIONS,
  INITIAL_DOWNLOADS,
  INITIAL_LOGS,
} from './lib/defaultData';
import { computeOfflineUuid } from './lib/minecraft';
import { BrandMark } from './components/BrandMark';
import { HomeView } from './components/HomeView';
import { InstancesView } from './components/InstancesView';
import { VersionsView, type VersionMetaPreview } from './components/VersionsView';
import { ModsView } from './components/ModsView';
import { ControlsStudioView } from './components/ControlsStudioView';
import { AccountsView } from './components/AccountsView';
import { DownloadsView } from './components/DownloadsView';
import { ConsoleView } from './components/ConsoleView';
import { SettingsView } from './components/SettingsView';
import { AndroidRepoView } from './components/AndroidRepoView';
import { LaunchModal } from './components/LaunchModal';

const STORAGE_KEYS = {
  instances: 'chiralaunch_instances_v1',
  accounts: 'chiralaunch_accounts_v1',
  settings: 'chiralaunch_settings_v1',
  profiles: 'chiralaunch_controls_v1',
};

function readStored<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function nowTime(): string {
  return new Date().toTimeString().slice(0, 8);
}

const NAV_ITEMS: Array<{ id: NavScreen; label: string; icon: typeof Home; group: 'launcher' | 'system' }> = [
  { id: 'home', label: 'Home', icon: Home, group: 'launcher' },
  { id: 'instances', label: 'Instances', icon: Folders, group: 'launcher' },
  { id: 'versions', label: 'Versions', icon: Layers, group: 'launcher' },
  { id: 'mods', label: 'Mods', icon: Puzzle, group: 'launcher' },
  { id: 'controls', label: 'Controls Studio', icon: Gamepad2, group: 'launcher' },
  { id: 'accounts', label: 'Accounts', icon: User, group: 'launcher' },
  { id: 'downloads', label: 'Downloads', icon: CloudDownload, group: 'system' },
  { id: 'console', label: 'Console', icon: Terminal, group: 'system' },
  { id: 'settings', label: 'Settings', icon: Settings, group: 'system' },
  { id: 'repo', label: 'Android APK Repo', icon: FolderGit2, group: 'system' },
];

export default function App() {
  const [screen, setScreen] = useState<NavScreen>('home');
  const [mobileNavOpen, setMobileNavOpen] = useState(false);

  const [instances, setInstances] = useState<LauncherInstance[]>(() =>
    readStored(STORAGE_KEYS.instances, DEFAULT_INSTANCES)
  );
  const [selectedInstanceId, setSelectedInstanceId] = useState<string>(
    () => readStored(STORAGE_KEYS.instances, DEFAULT_INSTANCES)[0]?.id ?? DEFAULT_INSTANCES[0].id
  );
  const [accounts, setAccounts] = useState<LauncherAccount[]>(() =>
    readStored(STORAGE_KEYS.accounts, DEFAULT_ACCOUNTS)
  );
  const [settings, setSettings] = useState<LauncherSettings>(() =>
    readStored(STORAGE_KEYS.settings, DEFAULT_SETTINGS)
  );
  const [controlProfiles, setControlProfiles] = useState<ControlProfile[]>(() =>
    readStored(STORAGE_KEYS.profiles, BUILTIN_CONTROL_PROFILES)
  );
  const [activeControlProfileId, setActiveControlProfileId] = useState<string>('default');

  const [versions, setVersions] = useState<VersionSummary[]>(FALLBACK_VERSIONS);
  const [latestRelease, setLatestRelease] = useState('1.21.4');
  const [latestSnapshot, setLatestSnapshot] = useState('25w06a');
  const [manifestSource, setManifestSource] = useState<'live' | 'fallback' | 'loading'>('loading');

  const [downloads, setDownloads] = useState<DownloadItem[]>(INITIAL_DOWNLOADS);
  const [logs, setLogs] = useState<LogEntry[]>(INITIAL_LOGS);
  const [launchModalOpen, setLaunchModalOpen] = useState(false);
  const [downloadingZip, setDownloadingZip] = useState(false);

  const addLog = useCallback((level: LogEntry['level'], source: string, message: string) => {
    setLogs((prev) => [
      ...prev.slice(-240),
      {
        id: `log-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
        timestamp: nowTime(),
        level,
        source,
        message,
      },
    ]);
  }, []);

  // Sync dual-theme `.dark` class on <html>
  useEffect(() => {
    document.documentElement.classList.toggle('dark', settings.darkTheme);
  }, [settings.darkTheme]);

  // Persist launcher state locally
  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEYS.instances, JSON.stringify(instances));
    } catch {
      // Ignore quota errors
    }
  }, [instances]);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEYS.accounts, JSON.stringify(accounts));
    } catch {
      // Ignore
    }
  }, [accounts]);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEYS.settings, JSON.stringify(settings));
    } catch {
      // Ignore
    }
  }, [settings]);

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEYS.profiles, JSON.stringify(controlProfiles));
    } catch {
      // Ignore
    }
  }, [controlProfiles]);

  // Live Mojang version_manifest_v2.json fetch
  const refreshManifest = useCallback(async () => {
    setManifestSource('loading');
    try {
      const resp = await fetch('/api/mojang/manifest');
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const json = await resp.json();
      const list = Array.isArray(json.data?.versions) ? (json.data.versions as VersionSummary[]) : [];
      if (list.length > 0) {
        setVersions(list);
        if (json.data?.latest?.release) setLatestRelease(String(json.data.latest.release));
        if (json.data?.latest?.snapshot) setLatestSnapshot(String(json.data.latest.snapshot));
        setManifestSource('live');
        addLog('INFO', 'MojangManifest', `Synced ${list.length} versions (latest release ${json.data?.latest?.release}).`);
        return;
      }
      throw new Error('Empty version list');
    } catch {
      setVersions(FALLBACK_VERSIONS);
      setManifestSource('fallback');
      addLog('WARN', 'MojangManifest', 'External manifest unavailable; using cached version snapshot.');
    }
  }, [addLog]);

  useEffect(() => {
    void refreshManifest();
  }, [refreshManifest]);

  // Smooth parallel download queue progression tick
  useEffect(() => {
    const hasActive = downloads.some(
      (d) => d.status === 'queued' || d.status === 'downloading' || d.status === 'verifying'
    );
    if (!hasActive) return;
    const timer = window.setInterval(() => {
      setDownloads((prev) =>
        prev.map((item) => {
          if (item.status === 'queued') {
            return { ...item, status: 'downloading' };
          }
          if (item.status === 'downloading') {
            const stepBytes = Math.max(
              220_000,
              Math.floor(item.totalBytes * (0.09 + settings.downloadThreads * 0.008))
            );
            const nextBytes = Math.min(item.totalBytes, item.downloadedBytes + stepBytes);
            const ratio = item.totalBytes > 0 ? nextBytes / item.totalBytes : 1;
            const nextFiles = Math.min(item.totalFiles, Math.max(1, Math.round(item.totalFiles * ratio)));
            if (nextBytes >= item.totalBytes) {
              return {
                ...item,
                downloadedBytes: item.totalBytes,
                completedFiles: item.totalFiles,
                status: 'verifying',
              };
            }
            return {
              ...item,
              downloadedBytes: nextBytes,
              completedFiles: nextFiles,
            };
          }
          if (item.status === 'verifying') {
            return { ...item, status: 'completed', resumePart: false };
          }
          return item;
        })
      );
    }, 350);
    return () => window.clearInterval(timer);
  }, [downloads, settings.downloadThreads]);

  const selectedInstance =
    instances.find((i) => i.id === selectedInstanceId) ?? instances[0] ?? DEFAULT_INSTANCES[0];
  const activeAccount = accounts.find((a) => a.isActive) ?? accounts[0] ?? null;
  const activeProfileForInstance =
    controlProfiles.find((p) => p.id === selectedInstance.controlProfileId) ?? controlProfiles[0];
  const activeDownloadsCount = downloads.filter(
    (d) => d.status === 'downloading' || d.status === 'queued' || d.status === 'verifying'
  ).length;

  async function handleDownloadRepoZip(includeProfiles = true) {
    setDownloadingZip(true);
    try {
      const resp = includeProfiles
        ? await fetch('/api/repo/download.zip', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ profiles: controlProfiles }),
          })
        : await fetch('/api/repo/download.zip');
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const blob = await resp.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'ChiraLaunch-android-repo.zip';
      a.click();
      URL.revokeObjectURL(url);
      addLog(
        'INFO',
        'RepoExport',
        `Exported ChiraLaunch-android-repo.zip${
          includeProfiles ? ` with ${controlProfiles.length} bundled control profile(s)` : ''
        }.`
      );
    } catch (err) {
      addLog('ERROR', 'RepoExport', `ZIP export failed: ${err instanceof Error ? err.message : 'error'}`);
    } finally {
      setDownloadingZip(false);
    }
  }

  function handleQueueVersionInstall(v: VersionSummary, detail?: VersionMetaPreview | null) {
    const newItem: DownloadItem = {
      id: `dl-mc-${v.id}-${Date.now().toString(36)}`,
      label: `Minecraft ${v.id} (client + libraries + assets)`,
      category: 'version',
      fileName: `${v.id}.jar`,
      url: v.url,
      hashAlgorithm: 'SHA-1',
      expectedHash: detail?.clientSha1 || v.sha1 || '0000000000000000000000000000000000000000',
      totalFiles: (detail?.librariesCount ?? 64) + 12,
      completedFiles: 0,
      totalBytes: (detail?.clientSize ?? 26_800_000) + 18_400_000,
      downloadedBytes: 0,
      retries: 0,
      status: 'queued',
      resumePart: true,
    };
    setDownloads((prev) => [newItem, ...prev]);
    addLog('INFO', 'Installer', `Queued Minecraft ${v.id} (${newItem.totalFiles} files, SHA-1 verify, ${settings.downloadThreads} threads).`);
    setScreen('downloads');
  }

  function handleInstallMod(mod: InstalledMod, downloadUrl: string) {
    setInstances((prev) =>
      prev.map((inst) =>
        inst.id === selectedInstance.id
          ? { ...inst, mods: [mod, ...inst.mods.filter((m) => m.projectId !== mod.projectId)] }
          : inst
      )
    );
    setDownloads((prev) => [
      {
        id: `dl-mod-${mod.slug}-${Date.now().toString(36)}`,
        label: `${mod.title} ${mod.versionNumber}`,
        category: 'mod',
        fileName: mod.fileName,
        url: downloadUrl,
        hashAlgorithm: 'SHA-512',
        expectedHash: mod.sha512,
        totalFiles: 1,
        completedFiles: 0,
        totalBytes: mod.sizeBytes,
        downloadedBytes: 0,
        retries: 0,
        status: 'queued',
        resumePart: true,
      },
      ...prev,
    ]);
    addLog('INFO', 'Modrinth', `Installed ${mod.title} (${mod.versionNumber}) -> SHA-512 ${mod.sha512.slice(0, 12)}…`);
  }

  function handleQueueRuntime(id: 'jre-8' | 'jre-17' | 'jre-21', label: string) {
    setSettings((prev) => ({
      ...prev,
      installedRuntimes: { ...prev.installedRuntimes, [id]: true },
    }));
    setDownloads((prev) => [
      {
        id: `dl-rt-${id}-${Date.now().toString(36)}`,
        label: `${label} — arm64-v8a`,
        category: 'runtime',
        fileName: `${id}-android-arm64.tar.xz`,
        url: 'https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch/releases',
        hashAlgorithm: 'SHA-256',
        expectedHash: 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
        totalFiles: 1,
        completedFiles: 0,
        totalBytes: id === 'jre-8' ? 48_000_000 : id === 'jre-17' ? 64_000_000 : 71_000_000,
        downloadedBytes: 0,
        retries: 0,
        status: 'queued',
        resumePart: true,
      },
      ...prev,
    ]);
    addLog('INFO', 'RuntimeManager', `Marked ${label} ready in web preview & queued package manifest check.`);
  }

  const currentNavMeta = NAV_ITEMS.find((n) => n.id === screen) ?? NAV_ITEMS[0];

  return (
    <div className="min-h-screen flex bg-[#F5F7FA] dark:bg-[#0B0F14] text-slate-900 dark:text-slate-100">
      {/* Mobile Drawer Backdrop */}
      {mobileNavOpen && (
        <div
          className="fixed inset-0 z-40 bg-black/55 lg:hidden"
          onClick={() => setMobileNavOpen(false)}
        />
      )}

      {/* Left Sidebar Rail (248px desktop, slide-over drawer mobile) */}
      <aside
        className={`fixed lg:sticky top-0 left-0 z-50 h-screen w-[248px] shrink-0 flex flex-col border-r border-slate-200 dark:border-slate-800 bg-white dark:bg-[#0E131B] transition-transform duration-200 ${
          mobileNavOpen ? 'translate-x-0' : '-translate-x-full lg:translate-x-0'
        }`}
      >
        <div className="h-14 px-5 flex items-center justify-between border-b border-slate-200 dark:border-slate-800 shrink-0">
          <button
            type="button"
            onClick={() => {
              setScreen('home');
              setMobileNavOpen(false);
            }}
            className="flex items-center gap-2.5 cursor-pointer whitespace-nowrap"
          >
            <BrandMark className="w-6 h-6 shrink-0" />
            <span className="font-display font-bold text-base tracking-tight text-slate-900 dark:text-slate-50">
              ChiraLaunch
            </span>
          </button>
          <button
            type="button"
            onClick={() => setMobileNavOpen(false)}
            className="lg:hidden p-1 text-slate-400 hover:text-slate-900 dark:hover:text-white cursor-pointer"
            aria-label="Close navigation"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <nav className="flex-1 overflow-y-auto px-3 py-4 space-y-6" aria-label="Main navigation">
          <div className="space-y-0.5">
            {NAV_ITEMS.filter((i) => i.group === 'launcher').map((item) => {
              const Icon = item.icon;
              const active = screen === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    setScreen(item.id);
                    setMobileNavOpen(false);
                  }}
                  className={`w-full flex items-center gap-3 px-3 py-2 rounded-lg text-[13px] font-medium transition-colors cursor-pointer whitespace-nowrap ${
                    active
                      ? 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-400'
                      : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800/50'
                  }`}
                >
                  <Icon className="w-4 h-4 shrink-0" />
                  <span className="truncate">{item.label}</span>
                </button>
              );
            })}
          </div>

          <div className="pt-4 border-t border-slate-200 dark:border-slate-800 space-y-0.5">
            {NAV_ITEMS.filter((i) => i.group === 'system').map((item) => {
              const Icon = item.icon;
              const active = screen === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    setScreen(item.id);
                    setMobileNavOpen(false);
                  }}
                  className={`w-full flex items-center justify-between gap-2 px-3 py-2 rounded-lg text-[13px] font-medium transition-colors cursor-pointer whitespace-nowrap ${
                    active
                      ? 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-400'
                      : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800/50'
                  }`}
                >
                  <span className="inline-flex items-center gap-3 truncate">
                    <Icon className="w-4 h-4 shrink-0" />
                    <span className="truncate">{item.label}</span>
                  </span>
                  {item.id === 'downloads' && activeDownloadsCount > 0 && (
                    <span className="font-mono text-[11px] tabular-nums text-emerald-600 dark:text-emerald-400">
                      {activeDownloadsCount}
                    </span>
                  )}
                </button>
              );
            })}
          </div>
        </nav>

        <div className="p-4 border-t border-slate-200 dark:border-slate-800 text-[11px] text-slate-500 leading-snug">
          Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
        </div>
      </aside>

      {/* Main Content Area */}
      <div className="flex-1 min-w-0 flex flex-col">
        {/* Clean single-row contextual top header */}
        <header className="sticky top-0 z-30 h-14 px-4 sm:px-6 lg:px-8 border-b border-slate-200 dark:border-slate-800 bg-[#F5F7FA]/90 dark:bg-[#0B0F14]/90 backdrop-blur flex items-center justify-between gap-4">
          <div className="flex items-center gap-3 min-w-0">
            <button
              type="button"
              onClick={() => setMobileNavOpen(true)}
              className="lg:hidden p-2 -ml-2 rounded-lg text-slate-600 dark:text-slate-300 hover:bg-slate-200/70 dark:hover:bg-slate-800 cursor-pointer"
              aria-label="Open navigation menu"
            >
              <Menu className="w-4 h-4" />
            </button>
            <div className="flex items-center gap-2 text-xs text-slate-500 dark:text-slate-400 truncate">
              <span className="hidden sm:inline">ChiraLaunch</span>
              <span className="hidden sm:inline" aria-hidden="true">/</span>
              <span className="font-medium text-slate-900 dark:text-slate-100 truncate">
                {currentNavMeta.label}
              </span>
            </div>
          </div>

          <div className="flex items-center gap-2.5 shrink-0">
            <button
              type="button"
              onClick={() => setSettings((s) => ({ ...s, darkTheme: !s.darkTheme }))}
              aria-label="Toggle light or dark theme"
              className="p-2 rounded-lg border border-slate-200 dark:border-slate-800 text-slate-600 dark:text-slate-300 hover:bg-slate-200/60 dark:hover:bg-slate-800 cursor-pointer shrink-0"
            >
              {settings.darkTheme ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
            </button>
            <button
              type="button"
              disabled={downloadingZip}
              onClick={() => void handleDownloadRepoZip(true)}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap shrink-0 disabled:opacity-60"
            >
              <Download className="w-3.5 h-3.5" />
              {downloadingZip ? 'Packing…' : 'Export APK Repo'}
            </button>
          </div>
        </header>

        <main className="flex-1 p-4 sm:p-6 lg:p-8 max-w-[1360px] w-full mx-auto">
          {screen === 'home' && (
            <HomeView
              instances={instances}
              selectedInstance={selectedInstance}
              onSelectInstance={setSelectedInstanceId}
              activeAccount={activeAccount}
              controlProfiles={controlProfiles}
              settings={settings}
              latestRelease={latestRelease}
              latestSnapshot={latestSnapshot}
              recentVersions={versions}
              manifestSource={manifestSource}
              onLaunch={() => {
                addLog(
                  'INFO',
                  'Launcher',
                  `Pre-launch check for "${selectedInstance.name}" (MC ${selectedInstance.minecraftVersion}, Java ${selectedInstance.javaMajorVersion}, ${selectedInstance.renderer}).`
                );
                setLaunchModalOpen(true);
              }}
              onNavigate={setScreen}
              onDownloadApkRepo={() => void handleDownloadRepoZip(true)}
            />
          )}

          {screen === 'instances' && (
            <InstancesView
              instances={instances}
              selectedId={selectedInstance.id}
              versions={versions}
              controlProfiles={controlProfiles}
              onSelect={setSelectedInstanceId}
              onCreate={(inst) => {
                setInstances((prev) => [inst, ...prev]);
                setSelectedInstanceId(inst.id);
                addLog('INFO', 'Instances', `Created instance "${inst.name}" (${inst.minecraftVersion} ${inst.modLoader}).`);
              }}
              onUpdate={(updated) => {
                setInstances((prev) => prev.map((i) => (i.id === updated.id ? updated : i)));
                addLog('INFO', 'Instances', `Updated instance "${updated.name}".`);
              }}
              onDuplicate={(id) => {
                const src = instances.find((i) => i.id === id);
                if (!src) return;
                const copy: LauncherInstance = {
                  ...src,
                  id: `${src.id}-copy-${Date.now().toString(36)}`,
                  name: `${src.name} (Copy)`,
                  playtimeMinutes: 0,
                  lastPlayed: null,
                };
                setInstances((prev) => [copy, ...prev]);
                addLog('INFO', 'Instances', `Duplicated instance "${src.name}".`);
              }}
              onDelete={(id) => {
                setInstances((prev) => {
                  const next = prev.filter((i) => i.id !== id);
                  if (selectedInstanceId === id && next[0]) setSelectedInstanceId(next[0].id);
                  return next;
                });
                addLog('INFO', 'Instances', `Deleted instance ${id}.`);
              }}
              onLaunch={(id) => {
                setSelectedInstanceId(id);
                setLaunchModalOpen(true);
              }}
              onLog={addLog}
            />
          )}

          {screen === 'versions' && (
            <VersionsView
              versions={versions}
              latestRelease={latestRelease}
              latestSnapshot={latestSnapshot}
              source={manifestSource}
              onRefresh={() => void refreshManifest()}
              onQueueVersionInstall={handleQueueVersionInstall}
              onLog={addLog}
            />
          )}

          {screen === 'mods' && (
            <ModsView
              instance={selectedInstance}
              onInstallMod={handleInstallMod}
              onToggleMod={(modId) => {
                setInstances((prev) =>
                  prev.map((inst) =>
                    inst.id === selectedInstance.id
                      ? {
                          ...inst,
                          mods: inst.mods.map((m) => (m.id === modId ? { ...m, enabled: !m.enabled } : m)),
                        }
                      : inst
                  )
                );
              }}
              onRemoveMod={(modId) => {
                setInstances((prev) =>
                  prev.map((inst) =>
                    inst.id === selectedInstance.id
                      ? { ...inst, mods: inst.mods.filter((m) => m.id !== modId) }
                      : inst
                  )
                );
                addLog('INFO', 'Mods', `Removed mod ${modId} from ${selectedInstance.name}.`);
              }}
              onUpdateMod={(modId) => {
                setInstances((prev) =>
                  prev.map((inst) =>
                    inst.id === selectedInstance.id
                      ? {
                          ...inst,
                          mods: inst.mods.map((m) =>
                            m.id === modId && m.updateAvailable
                              ? { ...m, versionNumber: m.updateAvailable, updateAvailable: undefined }
                              : m
                          ),
                        }
                      : inst
                  )
                );
                addLog('INFO', 'Modrinth', `Updated mod ${modId} with SHA-512 verification.`);
              }}
              onLog={addLog}
            />
          )}

          {screen === 'controls' && (
            <ControlsStudioView
              profiles={controlProfiles}
              activeProfileId={activeControlProfileId}
              onSelectProfile={setActiveControlProfileId}
              onSaveProfile={(updated) =>
                setControlProfiles((prev) => prev.map((p) => (p.id === updated.id ? updated : p)))
              }
              onAddProfile={(created) => {
                setControlProfiles((prev) => [...prev, created]);
                addLog('INFO', 'Controls', `Added control profile "${created.name}" (${created.elements.length} controls).`);
              }}
              onDeleteProfile={(id) => {
                setControlProfiles((prev) => {
                  const next = prev.filter((p) => p.id !== id);
                  if (activeControlProfileId === id && next[0]) setActiveControlProfileId(next[0].id);
                  return next;
                });
              }}
              onLogInput={(msg) => addLog('INPUT', 'InputBridge', msg)}
            />
          )}

          {screen === 'accounts' && (
            <AccountsView
              accounts={accounts}
              azureClientId={settings.azureClientId}
              onAddOffline={(username) => {
                const uuid = computeOfflineUuid(username);
                const nextAcc: LauncherAccount = {
                  uuid,
                  username,
                  type: 'offline',
                  ownsGame: false,
                  isActive: true,
                  addedAt: new Date().toISOString().slice(0, 10),
                };
                setAccounts((prev) => [
                  nextAcc,
                  ...prev.filter((a) => a.uuid !== uuid).map((a) => ({ ...a, isActive: false })),
                ]);
                addLog('INFO', 'Auth', `Added offline account "${username}" (UUID v3 ${uuid}).`);
              }}
              onSwitch={(uuid) => {
                setAccounts((prev) => prev.map((a) => ({ ...a, isActive: a.uuid === uuid })));
              }}
              onRemove={(uuid) => {
                setAccounts((prev) => {
                  const next = prev.filter((a) => a.uuid !== uuid);
                  if (next.length > 0 && !next.some((a) => a.isActive)) {
                    next[0] = { ...next[0], isActive: true };
                  }
                  return next;
                });
              }}
            />
          )}

          {screen === 'downloads' && (
            <DownloadsView
              downloads={downloads}
              threads={settings.downloadThreads}
              onPauseResume={(id) =>
                setDownloads((prev) =>
                  prev.map((d) =>
                    d.id === id
                      ? { ...d, status: d.status === 'paused' ? 'downloading' : 'paused' }
                      : d
                  )
                )
              }
              onCancel={(id) =>
                setDownloads((prev) =>
                  prev.map((d) => (d.id === id ? { ...d, status: 'cancelled' } : d))
                )
              }
              onRetry={(id) =>
                setDownloads((prev) =>
                  prev.map((d) =>
                    d.id === id
                      ? { ...d, status: 'queued', downloadedBytes: 0, completedFiles: 0, retries: d.retries + 1 }
                      : d
                  )
                )
              }
              onClearFinished={() =>
                setDownloads((prev) =>
                  prev.filter((d) => d.status !== 'completed' && d.status !== 'cancelled')
                )
              }
            />
          )}

          {screen === 'console' && (
            <ConsoleView
              logs={logs}
              instance={selectedInstance}
              account={activeAccount}
              maskTokens={settings.maskTokensInConsole}
              onToggleMask={(val) => setSettings((s) => ({ ...s, maskTokensInConsole: val }))}
              onClearLogs={() => setLogs([])}
              onInjectSampleCrash={() => {
                addLog(
                  'ERROR',
                  'CrashHandler',
                  'Simulated crash report captured: java.lang.UnsatisfiedLinkError: libmobileglues.so missing (Authorization: Bearer eyJhbGciOi.demo_secret_token --accessToken tok_9988776655)'
                );
              }}
            />
          )}

          {screen === 'settings' && (
            <SettingsView
              settings={settings}
              onUpdate={(patch) => setSettings((prev) => ({ ...prev, ...patch }))}
              onQueueRuntime={handleQueueRuntime}
              onSyncControlProfile={(profile) => {
                setControlProfiles((prev) => {
                  const exists = prev.some((p) => p.id === profile.id);
                  return exists
                    ? prev.map((p) => (p.id === profile.id ? profile : p))
                    : [...prev, profile];
                });
              }}
              onLogInfo={(source, message) => addLog('INFO', source, message)}
              onClearCache={() => {
                Object.values(STORAGE_KEYS).forEach((k) => localStorage.removeItem(k));
                setInstances(DEFAULT_INSTANCES);
                setAccounts(DEFAULT_ACCOUNTS);
                setSettings(DEFAULT_SETTINGS);
                setControlProfiles(BUILTIN_CONTROL_PROFILES);
                addLog('INFO', 'Storage', 'Cleared local workspace cache and restored defaults.');
              }}
            />
          )}

          {screen === 'repo' && (
            <AndroidRepoView
              profileCount={controlProfiles.length}
              onDownloadZip={handleDownloadRepoZip}
              downloadingZip={downloadingZip}
            />
          )}
        </main>
      </div>

      {launchModalOpen && (
        <LaunchModal
          instance={selectedInstance}
          account={activeAccount}
          profile={activeProfileForInstance}
          settings={settings}
          onClose={() => setLaunchModalOpen(false)}
          onOpenControlsTest={() => {
            setLaunchModalOpen(false);
            setActiveControlProfileId(activeProfileForInstance.id);
            setScreen('controls');
          }}
          onOpenCommand={() => {
            setLaunchModalOpen(false);
            setScreen('console');
          }}
          onDownloadRepo={() => {
            setLaunchModalOpen(false);
            void handleDownloadRepoZip(true);
          }}
        />
      )}
    </div>
  );
}
