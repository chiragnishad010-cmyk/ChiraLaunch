import { useRef, useState } from 'react';
import JSZip from 'jszip';
import {
  Copy,
  Download,
  FolderOpen,
  LayoutGrid,
  List,
  Pencil,
  Play,
  Plus,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import type {
  ControlProfile,
  LauncherInstance,
  ModLoader,
  RendererId,
  VersionSummary,
} from '../types';
import { formatPlaytime, recommendedJavaForVersion } from '../lib/minecraft';

interface InstancesViewProps {
  instances: LauncherInstance[];
  selectedId: string;
  versions: VersionSummary[];
  controlProfiles: ControlProfile[];
  onSelect: (id: string) => void;
  onCreate: (inst: LauncherInstance) => void;
  onUpdate: (inst: LauncherInstance) => void;
  onDuplicate: (id: string) => void;
  onDelete: (id: string) => void;
  onLaunch: (id: string) => void;
  onLog: (level: 'INFO' | 'WARN' | 'ERROR', source: string, msg: string) => void;
}

const ICON_COLORS = ['#10B981', '#0EA5E9', '#D97706', '#6366F1', '#EC4899', '#64748B'];
const LOADERS: Array<{ id: ModLoader; label: string }> = [
  { id: 'vanilla', label: 'Vanilla' },
  { id: 'fabric', label: 'Fabric' },
  { id: 'quilt', label: 'Quilt' },
  { id: 'forge', label: 'Forge' },
  { id: 'neoforge', label: 'NeoForge' },
];

export function InstancesView({
  instances,
  selectedId,
  versions,
  controlProfiles,
  onSelect,
  onCreate,
  onUpdate,
  onDuplicate,
  onDelete,
  onLaunch,
  onLog,
}: InstancesViewProps) {
  const [layout, setLayout] = useState<'grid' | 'list'>('grid');
  const [wizardOpen, setWizardOpen] = useState(false);
  const [editingInst, setEditingInst] = useState<LauncherInstance | null>(null);
  const [folderInst, setFolderInst] = useState<LauncherInstance | null>(null);
  const [folderTab, setFolderTab] = useState<'mods' | 'resourcepacks' | 'shaderpacks' | 'saves'>('mods');
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  // Wizard state
  const [name, setName] = useState('');
  const [mcVersion, setMcVersion] = useState('1.21.4');
  const [loader, setLoader] = useState<ModLoader>('fabric');
  const [loaderVersion, setLoaderVersion] = useState('0.16.9');
  const [loaderOptions, setLoaderOptions] = useState<string[]>([]);
  const [loadingLoaderList, setLoadingLoaderList] = useState(false);
  const [ramMb, setRamMb] = useState(2048);
  const [resW, setResW] = useState(1280);
  const [resH, setResH] = useState(720);
  const [jvmArgs, setJvmArgs] = useState('-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions');
  const [iconColor, setIconColor] = useState(ICON_COLORS[0]);
  const [controlProfileId, setControlProfileId] = useState(controlProfiles[0]?.id ?? 'default');
  const [renderer, setRenderer] = useState<RendererId>('mobileglues');

  const importRef = useRef<HTMLInputElement>(null);

  const releaseVersions = versions.filter((v) => v.type === 'release').slice(0, 40);

  async function fetchLoaderVersions(targetLoader: ModLoader, targetMc: string) {
    if (targetLoader !== 'fabric' && targetLoader !== 'quilt') {
      setLoaderOptions([]);
      setLoaderVersion(targetLoader === 'vanilla' ? '' : targetLoader === 'forge' ? '54.0.12' : '21.4.40-beta');
      return;
    }
    setLoadingLoaderList(true);
    try {
      const resp = await fetch(`/api/loaders/${targetLoader}/${encodeURIComponent(targetMc)}`);
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const json = await resp.json();
      const rows = Array.isArray(json.data) ? json.data : [];
      const extracted = rows
        .map((r: { loader?: { version?: string } }) => r?.loader?.version)
        .filter((v: unknown): v is string => typeof v === 'string')
        .slice(0, 12);
      setLoaderOptions(extracted);
      if (extracted.length > 0) {
        setLoaderVersion(extracted[0]);
      }
      onLog('INFO', 'LoaderMeta', `Fetched ${extracted.length} ${targetLoader} versions for MC ${targetMc}.`);
    } catch {
      setLoaderOptions([]);
      setLoaderVersion(targetLoader === 'fabric' ? '0.16.9' : '0.27.1');
    } finally {
      setLoadingLoaderList(false);
    }
  }

  function openCreateWizard() {
    setEditingInst(null);
    setName('');
    const latest = releaseVersions[0]?.id ?? '1.21.4';
    setMcVersion(latest);
    setLoader('fabric');
    setLoaderVersion('0.16.9');
    setRamMb(2048);
    setResW(1280);
    setResH(720);
    setJvmArgs('-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions');
    setIconColor(ICON_COLORS[instances.length % ICON_COLORS.length]);
    setControlProfileId(controlProfiles[0]?.id ?? 'default');
    setRenderer('mobileglues');
    setWizardOpen(true);
    void fetchLoaderVersions('fabric', latest);
  }

  function openEditWizard(inst: LauncherInstance) {
    setEditingInst(inst);
    setName(inst.name);
    setMcVersion(inst.minecraftVersion);
    setLoader(inst.modLoader);
    setLoaderVersion(inst.loaderVersion);
    setRamMb(inst.ramMb);
    setResW(inst.resolutionWidth);
    setResH(inst.resolutionHeight);
    setJvmArgs(inst.jvmArgs);
    setIconColor(inst.iconColor);
    setControlProfileId(inst.controlProfileId);
    setRenderer(inst.renderer);
    setWizardOpen(true);
  }

  function handleSaveWizard(e: React.FormEvent) {
    e.preventDefault();
    const cleanName = name.trim() || `${loader === 'vanilla' ? 'Minecraft' : loader} ${mcVersion}`;
    const javaMajor = recommendedJavaForVersion(mcVersion);
    if (editingInst) {
      onUpdate({
        ...editingInst,
        name: cleanName,
        minecraftVersion: mcVersion,
        modLoader: loader,
        loaderVersion: loader === 'vanilla' ? '' : loaderVersion.trim(),
        ramMb,
        resolutionWidth: resW,
        resolutionHeight: resH,
        jvmArgs,
        iconColor,
        iconLetter: cleanName.charAt(0).toUpperCase(),
        controlProfileId,
        javaMajorVersion: javaMajor,
        renderer,
      });
      setStatusMessage(`Updated instance "${cleanName}".`);
    } else {
      const created: LauncherInstance = {
        id: `${cleanName.toLowerCase().replace(/[^a-z0-9]+/g, '-')}-${Date.now().toString(36)}`,
        name: cleanName,
        minecraftVersion: mcVersion,
        modLoader: loader,
        loaderVersion: loader === 'vanilla' ? '' : loaderVersion.trim(),
        ramMb,
        jvmArgs,
        gameArgs: '',
        resolutionWidth: resW,
        resolutionHeight: resH,
        iconColor,
        iconLetter: cleanName.charAt(0).toUpperCase(),
        controlProfileId,
        javaMajorVersion: javaMajor,
        renderer,
        lastPlayed: null,
        playtimeMinutes: 0,
        createdAt: new Date().toISOString().slice(0, 10),
        mods: [],
        resourcePacks: [],
        shaderPacks: [],
        saves: [],
      };
      onCreate(created);
      setStatusMessage(`Created instance "${cleanName}" (Java ${javaMajor}).`);
    }
    setWizardOpen(false);
  }

  async function handleExportZip(inst: LauncherInstance) {
    const zip = new JSZip();
    zip.file('instance.json', JSON.stringify(inst, null, 2));
    zip.folder('mods');
    zip.folder('resourcepacks');
    zip.folder('shaderpacks');
    zip.folder('saves');
    const blob = await zip.generateAsync({ type: 'blob' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${inst.id}.chirainstance.zip`;
    a.click();
    URL.revokeObjectURL(url);
    onLog('INFO', 'Instances', `Exported instance "${inst.name}" as ZIP archive.`);
    setStatusMessage(`Exported ${inst.id}.chirainstance.zip`);
  }

  async function handleImportZip(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      let parsed: Partial<LauncherInstance>;
      if (file.name.endsWith('.zip')) {
        const zip = await JSZip.loadAsync(file);
        const manifestFile = zip.file('instance.json');
        if (!manifestFile) {
          throw new Error('Archive does not contain an instance.json manifest.');
        }
        parsed = JSON.parse(await manifestFile.async('string'));
      } else {
        parsed = JSON.parse(await file.text());
      }
      if (!parsed.name || !parsed.minecraftVersion) {
        throw new Error('Invalid instance manifest: missing name or minecraftVersion.');
      }
      const imported: LauncherInstance = {
        id: `import-${Date.now().toString(36)}`,
        name: String(parsed.name),
        minecraftVersion: String(parsed.minecraftVersion),
        modLoader: (parsed.modLoader as ModLoader) || 'vanilla',
        loaderVersion: String(parsed.loaderVersion || ''),
        ramMb: Number(parsed.ramMb) || 2048,
        jvmArgs: String(parsed.jvmArgs || '-XX:+UseG1GC'),
        gameArgs: String(parsed.gameArgs || ''),
        resolutionWidth: Number(parsed.resolutionWidth) || 1280,
        resolutionHeight: Number(parsed.resolutionHeight) || 720,
        iconColor: String(parsed.iconColor || '#10B981'),
        iconLetter: String(parsed.name).charAt(0).toUpperCase(),
        controlProfileId: String(parsed.controlProfileId || 'default'),
        javaMajorVersion: recommendedJavaForVersion(String(parsed.minecraftVersion)),
        renderer: (parsed.renderer as RendererId) || 'mobileglues',
        lastPlayed: null,
        playtimeMinutes: 0,
        createdAt: new Date().toISOString().slice(0, 10),
        mods: Array.isArray(parsed.mods) ? parsed.mods : [],
        resourcePacks: Array.isArray(parsed.resourcePacks) ? parsed.resourcePacks : [],
        shaderPacks: Array.isArray(parsed.shaderPacks) ? parsed.shaderPacks : [],
        saves: Array.isArray(parsed.saves) ? parsed.saves : [],
      };
      onCreate(imported);
      onLog('INFO', 'Instances', `Imported instance "${imported.name}" from ${file.name}.`);
      setStatusMessage(`Imported "${imported.name}".`);
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Failed importing instance.';
      setStatusMessage(msg);
      onLog('ERROR', 'Instances', msg);
    } finally {
      e.target.value = '';
    }
  }

  return (
    <div className="space-y-6">
      {/* Toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
            Instances
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            Isolated game directories with separate mods, worlds, RAM, and control profiles
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2.5">
          <div className="flex items-center p-0.5 rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
            <button
              type="button"
              onClick={() => setLayout('grid')}
              aria-label="Grid layout"
              className={`p-2 rounded-md transition-colors cursor-pointer ${
                layout === 'grid'
                  ? 'bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-white'
                  : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
              }`}
            >
              <LayoutGrid className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => setLayout('list')}
              aria-label="List layout"
              className={`p-2 rounded-md transition-colors cursor-pointer ${
                layout === 'list'
                  ? 'bg-slate-100 dark:bg-slate-800 text-slate-900 dark:text-white'
                  : 'text-slate-500 hover:text-slate-800 dark:hover:text-slate-200'
              }`}
            >
              <List className="w-4 h-4" />
            </button>
          </div>

          <input
            ref={importRef}
            type="file"
            accept=".zip,.json"
            onChange={handleImportZip}
            className="hidden"
          />
          <button
            type="button"
            onClick={() => importRef.current?.click()}
            className="inline-flex items-center gap-2 px-3.5 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer whitespace-nowrap"
          >
            <Upload className="w-3.5 h-3.5" />
            Import ZIP
          </button>

          <button
            type="button"
            onClick={openCreateWizard}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
          >
            <Plus className="w-4 h-4" />
            New Instance
          </button>
        </div>
      </div>

      {statusMessage && (
        <div className="flex items-center justify-between gap-4 px-4 py-2.5 rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] text-xs text-slate-700 dark:text-slate-300">
          <span>{statusMessage}</span>
          <button
            type="button"
            onClick={() => setStatusMessage(null)}
            className="text-slate-400 hover:text-slate-700 dark:hover:text-slate-200 cursor-pointer"
            aria-label="Dismiss notice"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Grid or Table List */}
      {layout === 'grid' ? (
        <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-5">
          {instances.map((inst) => {
            const active = inst.id === selectedId;
            return (
              <article
                key={inst.id}
                className={`rounded-xl border p-5 bg-white dark:bg-[#111720] flex flex-col justify-between gap-5 transition-colors ${
                  active
                    ? 'border-emerald-500/70'
                    : 'border-slate-200 dark:border-slate-800 hover:border-slate-300 dark:hover:border-slate-700'
                }`}
              >
                <div className="space-y-4">
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-center gap-3 min-w-0">
                      <div
                        className="w-11 h-11 rounded-lg flex items-center justify-center text-white font-display font-bold text-lg shrink-0"
                        style={{ backgroundColor: inst.iconColor }}
                      >
                        {inst.iconLetter}
                      </div>
                      <div className="min-w-0">
                        <h2 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100 truncate">
                          {inst.name}
                        </h2>
                        <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                          <span className="font-mono tabular-nums">{inst.minecraftVersion}</span> ·{' '}
                          <span className="capitalize">{inst.modLoader}</span>
                          {inst.loaderVersion ? ` ${inst.loaderVersion}` : ''}
                        </p>
                      </div>
                    </div>
                    {active && (
                      <span className="text-xs font-medium text-emerald-600 dark:text-emerald-400 shrink-0">
                        Active
                      </span>
                    )}
                  </div>

                  <div className="grid grid-cols-3 gap-2 pt-3 border-t border-slate-100 dark:border-slate-800/80 text-xs">
                    <div>
                      <span className="text-slate-500 dark:text-slate-400 block">Memory</span>
                      <span className="font-mono tabular-nums text-slate-800 dark:text-slate-200">
                        {inst.ramMb} MB
                      </span>
                    </div>
                    <div>
                      <span className="text-slate-500 dark:text-slate-400 block">Runtime</span>
                      <span className="font-mono tabular-nums text-slate-800 dark:text-slate-200">
                        Java {inst.javaMajorVersion}
                      </span>
                    </div>
                    <div>
                      <span className="text-slate-500 dark:text-slate-400 block">Playtime</span>
                      <span className="font-mono tabular-nums text-slate-800 dark:text-slate-200">
                        {formatPlaytime(inst.playtimeMinutes)}
                      </span>
                    </div>
                  </div>

                  <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                    {inst.mods.length} mods · {inst.resourcePacks.length} packs · {inst.saves.length} worlds ·{' '}
                    {inst.renderer}
                  </p>
                </div>

                <div className="flex items-center justify-between gap-2 pt-3 border-t border-slate-100 dark:border-slate-800/80">
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => onLaunch(inst.id)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
                    >
                      <Play className="w-3.5 h-3.5 fill-current" />
                      Play
                    </button>
                    {!active && (
                      <button
                        type="button"
                        onClick={() => onSelect(inst.id)}
                        className="px-2.5 py-1.5 rounded-md border border-slate-200 dark:border-slate-700 text-xs text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                      >
                        Select
                      </button>
                    )}
                  </div>
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={() => {
                        setFolderInst(inst);
                        setFolderTab('mods');
                      }}
                      title="Inspect folders"
                      aria-label={`Inspect folders for ${inst.name}`}
                      className="p-1.5 rounded text-slate-500 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                    >
                      <FolderOpen className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => openEditWizard(inst)}
                      title="Edit instance"
                      aria-label={`Edit ${inst.name}`}
                      className="p-1.5 rounded text-slate-500 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                    >
                      <Pencil className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => onDuplicate(inst.id)}
                      title="Duplicate instance"
                      aria-label={`Duplicate ${inst.name}`}
                      className="p-1.5 rounded text-slate-500 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                    >
                      <Copy className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => void handleExportZip(inst)}
                      title="Export as ZIP"
                      aria-label={`Export ${inst.name} as ZIP`}
                      className="p-1.5 rounded text-slate-500 hover:text-slate-900 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                    >
                      <Download className="w-3.5 h-3.5" />
                    </button>
                    {instances.length > 1 && (
                      <button
                        type="button"
                        onClick={() => onDelete(inst.id)}
                        title="Delete instance"
                        aria-label={`Delete ${inst.name}`}
                        className="p-1.5 rounded text-slate-500 hover:text-red-600 dark:hover:text-red-400 hover:bg-red-500/10 cursor-pointer"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </div>
                </div>
              </article>
            );
          })}
        </div>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
          <table className="w-full text-left text-xs">
            <thead className="border-b border-slate-200 dark:border-slate-800 text-slate-500 dark:text-slate-400">
              <tr>
                <th className="py-3 px-4 font-medium">Name</th>
                <th className="py-3 px-4 font-medium">Version</th>
                <th className="py-3 px-4 font-medium">Loader</th>
                <th className="py-3 px-4 font-medium text-right">RAM</th>
                <th className="py-3 px-4 font-medium text-right">Mods</th>
                <th className="py-3 px-4 font-medium text-right">Playtime</th>
                <th className="py-3 px-4 font-medium text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
              {instances.map((inst) => (
                <tr key={inst.id} className="hover:bg-slate-50 dark:hover:bg-slate-800/40">
                  <td className="py-3 px-4 font-medium text-slate-900 dark:text-slate-100">
                    {inst.name}
                    {inst.id === selectedId && (
                      <span className="ml-2 text-emerald-600 dark:text-emerald-400">· Active</span>
                    )}
                  </td>
                  <td className="py-3 px-4 font-mono tabular-nums">{inst.minecraftVersion}</td>
                  <td className="py-3 px-4 capitalize">{inst.modLoader}</td>
                  <td className="py-3 px-4 text-right font-mono tabular-nums">{inst.ramMb} MB</td>
                  <td className="py-3 px-4 text-right font-mono tabular-nums">{inst.mods.length}</td>
                  <td className="py-3 px-4 text-right font-mono tabular-nums">
                    {formatPlaytime(inst.playtimeMinutes)}
                  </td>
                  <td className="py-3 px-4 text-right whitespace-nowrap space-x-2">
                    <button
                      type="button"
                      onClick={() => onLaunch(inst.id)}
                      className="text-emerald-600 dark:text-emerald-400 font-semibold hover:underline cursor-pointer"
                    >
                      Play
                    </button>
                    <button
                      type="button"
                      onClick={() => openEditWizard(inst)}
                      className="text-slate-600 dark:text-slate-300 hover:underline cursor-pointer"
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      onClick={() => void handleExportZip(inst)}
                      className="text-slate-600 dark:text-slate-300 hover:underline cursor-pointer"
                    >
                      Export
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {/* Per-instance folder viewer modal */}
      {folderInst && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4">
          <div className="w-full max-w-lg rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-4">
            <div className="flex items-center justify-between gap-4">
              <div>
                <h3 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100">
                  {folderInst.name} — Directory
                </h3>
                <p className="text-xs font-mono text-slate-500 dark:text-slate-400 break-all">
                  ChiraLaunch/instances/{folderInst.id}/{folderTab}/
                </p>
              </div>
              <button
                type="button"
                onClick={() => setFolderInst(null)}
                className="p-1.5 rounded text-slate-400 hover:text-slate-900 dark:hover:text-white cursor-pointer"
                aria-label="Close"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-100 dark:bg-slate-800/70 text-xs">
              {(['mods', 'resourcepacks', 'shaderpacks', 'saves'] as const).map((tab) => (
                <button
                  key={tab}
                  type="button"
                  onClick={() => setFolderTab(tab)}
                  className={`flex-1 py-1.5 px-2 rounded-md font-medium cursor-pointer transition-colors ${
                    folderTab === tab
                      ? 'bg-white dark:bg-[#111720] text-slate-900 dark:text-white'
                      : 'text-slate-600 dark:text-slate-400'
                  }`}
                >
                  {tab}/
                </button>
              ))}
            </div>
            <div className="min-h-36 max-h-64 overflow-y-auto divide-y divide-slate-200 dark:divide-slate-800 text-xs">
              {folderTab === 'mods' &&
                (folderInst.mods.length > 0 ? (
                  folderInst.mods.map((m) => (
                    <div key={m.id} className="py-2 flex items-center justify-between font-mono">
                      <span className="truncate text-slate-800 dark:text-slate-200">{m.fileName}</span>
                      <span className="text-slate-400 shrink-0 ml-3">{m.enabled ? 'Enabled' : 'Disabled'}</span>
                    </div>
                  ))
                ) : (
                  <p className="py-8 text-center text-slate-500">No .jar mods installed yet.</p>
                ))}
              {folderTab === 'resourcepacks' &&
                (folderInst.resourcePacks.length > 0 ? (
                  folderInst.resourcePacks.map((f) => (
                    <div key={f} className="py-2 font-mono text-slate-800 dark:text-slate-200">{f}</div>
                  ))
                ) : (
                  <p className="py-8 text-center text-slate-500">resourcepacks/ is empty.</p>
                ))}
              {folderTab === 'shaderpacks' &&
                (folderInst.shaderPacks.length > 0 ? (
                  folderInst.shaderPacks.map((f) => (
                    <div key={f} className="py-2 font-mono text-slate-800 dark:text-slate-200">{f}</div>
                  ))
                ) : (
                  <p className="py-8 text-center text-slate-500">shaderpacks/ is empty.</p>
                ))}
              {folderTab === 'saves' &&
                (folderInst.saves.length > 0 ? (
                  folderInst.saves.map((f) => (
                    <div key={f} className="py-2 font-mono text-slate-800 dark:text-slate-200">{f}/</div>
                  ))
                ) : (
                  <p className="py-8 text-center text-slate-500">No saved worlds yet.</p>
                ))}
            </div>
          </div>
        </div>
      )}

      {/* Create / Edit Instance Wizard Modal */}
      {wizardOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4 overflow-y-auto">
          <form
            onSubmit={handleSaveWizard}
            className="w-full max-w-xl rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-5 my-auto"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-lg font-display font-bold text-slate-900 dark:text-slate-100">
                {editingInst ? 'Edit Instance' : 'Create New Instance'}
              </h2>
              <button
                type="button"
                onClick={() => setWizardOpen(false)}
                className="p-1.5 rounded text-slate-400 hover:text-slate-900 dark:hover:text-white cursor-pointer"
                aria-label="Close"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
              <label className="sm:col-span-2 space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300">Instance name</span>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Survival 1.21.4"
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent text-sm text-slate-900 dark:text-slate-100 focus:outline-none focus:border-emerald-500"
                />
              </label>

              <label className="space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300">Minecraft version</span>
                <select
                  value={mcVersion}
                  onChange={(e) => {
                    setMcVersion(e.target.value);
                    void fetchLoaderVersions(loader, e.target.value);
                  }}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B] text-sm font-mono text-slate-900 dark:text-slate-100"
                >
                  {releaseVersions.map((v) => (
                    <option key={v.id} value={v.id}>
                      {v.id}
                    </option>
                  ))}
                </select>
              </label>

              <label className="space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300">
                  Control profile
                </span>
                <select
                  value={controlProfileId}
                  onChange={(e) => setControlProfileId(e.target.value)}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B] text-sm text-slate-900 dark:text-slate-100"
                >
                  {controlProfiles.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.name}
                    </option>
                  ))}
                </select>
              </label>

              <div className="sm:col-span-2 space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300 block">Mod loader</span>
                <div className="grid grid-cols-5 gap-1.5">
                  {LOADERS.map((item) => (
                    <button
                      key={item.id}
                      type="button"
                      onClick={() => {
                        setLoader(item.id);
                        void fetchLoaderVersions(item.id, mcVersion);
                      }}
                      className={`py-2 rounded-lg text-xs font-medium border transition-colors cursor-pointer ${
                        loader === item.id
                          ? 'border-emerald-500 bg-emerald-500/10 text-emerald-600 dark:text-emerald-400'
                          : 'border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300'
                      }`}
                    >
                      {item.label}
                    </button>
                  ))}
                </div>
              </div>

              {loader !== 'vanilla' && (
                <label className="space-y-1.5">
                  <span className="font-medium text-slate-700 dark:text-slate-300">
                    Loader version {loadingLoaderList ? '(fetching...)' : ''}
                  </span>
                  {loaderOptions.length > 0 ? (
                    <select
                      value={loaderVersion}
                      onChange={(e) => setLoaderVersion(e.target.value)}
                      className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B] text-sm font-mono"
                    >
                      {loaderOptions.map((lv) => (
                        <option key={lv} value={lv}>
                          {lv}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <input
                      type="text"
                      value={loaderVersion}
                      onChange={(e) => setLoaderVersion(e.target.value)}
                      className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent text-sm font-mono"
                    />
                  )}
                </label>
              )}

              <label className="space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300">Renderer</span>
                <select
                  value={renderer}
                  onChange={(e) => setRenderer(e.target.value as RendererId)}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B] text-sm"
                >
                  <option value="mobileglues">MobileGlues (OpenGL 4.0+)</option>
                  <option value="gl4es">GL4ES (Legacy OpenGL 2.1/3.x)</option>
                  <option value="zink">Zink + Mesa (Vulkan)</option>
                  <option value="angle">ANGLE (OpenGL ES)</option>
                </select>
              </label>

              <label className="sm:col-span-2 space-y-1.5">
                <div className="flex justify-between">
                  <span className="font-medium text-slate-700 dark:text-slate-300">Allocated RAM (-Xmx)</span>
                  <span className="font-mono tabular-nums text-emerald-600 dark:text-emerald-400">{ramMb} MB</span>
                </div>
                <input
                  type="range"
                  min={512}
                  max={8192}
                  step={256}
                  value={ramMb}
                  onChange={(e) => setRamMb(Number(e.target.value))}
                  className="w-full accent-emerald-500"
                />
              </label>

              <label className="space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300">Width (px)</span>
                <input
                  type="number"
                  min={640}
                  max={3840}
                  value={resW}
                  onChange={(e) => setResW(Number(e.target.value) || 1280)}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent font-mono"
                />
              </label>
              <label className="space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300">Height (px)</span>
                <input
                  type="number"
                  min={360}
                  max={2160}
                  value={resH}
                  onChange={(e) => setResH(Number(e.target.value) || 720)}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent font-mono"
                />
              </label>

              <label className="sm:col-span-2 space-y-1.5">
                <span className="font-medium text-slate-700 dark:text-slate-300">JVM arguments</span>
                <input
                  type="text"
                  value={jvmArgs}
                  onChange={(e) => setJvmArgs(e.target.value)}
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent font-mono text-xs"
                />
              </label>

              <div className="sm:col-span-2 flex items-center justify-between">
                <span className="font-medium text-slate-700 dark:text-slate-300">Accent color</span>
                <div className="flex items-center gap-2">
                  {ICON_COLORS.map((hex) => (
                    <button
                      key={hex}
                      type="button"
                      onClick={() => setIconColor(hex)}
                      aria-label={`Select color ${hex}`}
                      className={`w-6 h-6 rounded-md cursor-pointer ${
                        iconColor === hex ? 'ring-2 ring-offset-2 ring-emerald-500 dark:ring-offset-[#111720]' : ''
                      }`}
                      style={{ backgroundColor: hex }}
                    />
                  ))}
                </div>
              </div>
            </div>

            <div className="flex items-center justify-end gap-2.5 pt-3 border-t border-slate-200 dark:border-slate-800">
              <button
                type="button"
                onClick={() => setWizardOpen(false)}
                className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium cursor-pointer"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="px-5 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer"
              >
                {editingInst ? 'Save Changes' : 'Create Instance'}
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
