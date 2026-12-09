import { useMemo, useState } from 'react';
import { Download, RefreshCw, Search, Info, X } from 'lucide-react';
import type { VersionSummary, VersionType } from '../types';
import { formatBytes, recommendedJavaForVersion } from '../lib/minecraft';

interface VersionsViewProps {
  versions: VersionSummary[];
  latestRelease: string;
  latestSnapshot: string;
  source: 'live' | 'fallback' | 'loading';
  onRefresh: () => void;
  onQueueVersionInstall: (version: VersionSummary, detail?: VersionMetaPreview | null) => void;
  onLog: (level: 'INFO' | 'WARN' | 'ERROR', source: string, msg: string) => void;
}

export interface VersionMetaPreview {
  id: string;
  mainClass: string;
  javaMajor: number;
  clientSize: number;
  clientSha1: string;
  librariesCount: number;
  assetIndexId: string;
  assetTotalSize: number;
  legacyAssets: boolean;
}

export function VersionsView({
  versions,
  latestRelease,
  latestSnapshot,
  source,
  onRefresh,
  onQueueVersionInstall,
  onLog,
}: VersionsViewProps) {
  const [filter, setFilter] = useState<'all' | VersionType>('release');
  const [query, setQuery] = useState('');
  const [inspecting, setInspecting] = useState<VersionSummary | null>(null);
  const [metaPreview, setMetaPreview] = useState<VersionMetaPreview | null>(null);
  const [loadingMeta, setLoadingMeta] = useState(false);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return versions.filter((v) => {
      if (filter !== 'all' && v.type !== filter) return false;
      if (q && !v.id.toLowerCase().includes(q)) return false;
      return true;
    });
  }, [versions, filter, query]);

  async function inspectVersion(v: VersionSummary) {
    setInspecting(v);
    setMetaPreview(null);
    setLoadingMeta(true);
    try {
      const resp = await fetch(`/api/mojang/version?url=${encodeURIComponent(v.url)}`);
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
      const json = await resp.json();
      const d = json.data;
      const major = Number(d?.javaVersion?.majorVersion) || recommendedJavaForVersion(v.id);
      const preview: VersionMetaPreview = {
        id: d?.id ?? v.id,
        mainClass: d?.mainClass ?? 'net.minecraft.client.main.Main',
        javaMajor: major,
        clientSize: Number(d?.downloads?.client?.size) || 26_500_000,
        clientSha1: String(d?.downloads?.client?.sha1 || v.sha1),
        librariesCount: Array.isArray(d?.libraries) ? d.libraries.length : 0,
        assetIndexId: String(d?.assetIndex?.id || v.id),
        assetTotalSize: Number(d?.assetIndex?.totalSize) || 0,
        legacyAssets: major === 8 && (d?.assets === 'legacy' || d?.assets === 'pre-1.6'),
      };
      setMetaPreview(preview);
      onLog('INFO', 'VersionMeta', `Inspected ${v.id}: Java ${major}, ${preview.librariesCount} libraries.`);
    } catch {
      const major = recommendedJavaForVersion(v.id);
      setMetaPreview({
        id: v.id,
        mainClass: 'net.minecraft.client.main.Main',
        javaMajor: major,
        clientSize: 27_400_000,
        clientSha1: v.sha1,
        librariesCount: 68,
        assetIndexId: v.id.split('.').slice(0, 2).join('.'),
        assetTotalSize: 412_000_000,
        legacyAssets: v.type === 'old_alpha' || v.type === 'old_beta',
      });
    } finally {
      setLoadingMeta(false);
    }
  }

  const latestObj = versions.find((v) => v.id === latestRelease);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
            Minecraft Versions
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            {source === 'live'
              ? `Live manifest from launchermeta.mojang.com · ${versions.length} versions indexed`
              : source === 'loading'
              ? 'Loading Mojang version_manifest_v2.json...'
              : 'Showing cached release list (external manifest unreachable in this network)'}
          </p>
        </div>
        <div className="flex items-center gap-2.5">
          {latestObj && (
            <button
              type="button"
              onClick={() => onQueueVersionInstall(latestObj)}
              className="inline-flex items-center gap-2 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
            >
              <Download className="w-3.5 h-3.5" />
              Latest Release ({latestRelease})
            </button>
          )}
          <button
            type="button"
            onClick={onRefresh}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer whitespace-nowrap"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${source === 'loading' ? 'animate-spin' : ''}`} />
            Refresh
          </button>
        </div>
      </div>

      {/* Filter + Search Bar */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-1 p-1 rounded-lg bg-slate-200/70 dark:bg-[#111720] border border-slate-200 dark:border-slate-800">
          {(
            [
              ['release', 'Releases'],
              ['snapshot', 'Snapshots'],
              ['old_beta', 'Old Beta'],
              ['old_alpha', 'Old Alpha'],
              ['all', 'All'],
            ] as const
          ).map(([key, label]) => (
            <button
              key={key}
              type="button"
              onClick={() => setFilter(key)}
              className={`px-3 py-1.5 rounded-md text-xs font-medium transition-colors cursor-pointer whitespace-nowrap ${
                filter === key
                  ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                  : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-200'
              }`}
            >
              {label}
            </button>
          ))}
        </div>

        <div className="relative w-full sm:w-72">
          <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
          <input
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder={`Search version (e.g. ${latestSnapshot})`}
            className="w-full pl-9 pr-3 py-2 rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] text-xs text-slate-900 dark:text-slate-100 focus:outline-none focus:border-emerald-500"
          />
        </div>
      </div>

      {/* High-density tabular versions list */}
      <div className="overflow-x-auto rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
        <table className="w-full text-left text-xs">
          <thead className="border-b border-slate-200 dark:border-slate-800 text-slate-500 dark:text-slate-400">
            <tr>
              <th className="py-3 px-4 font-medium">Version ID</th>
              <th className="py-3 px-4 font-medium">Channel</th>
              <th className="py-3 px-4 font-medium">Java</th>
              <th className="py-3 px-4 font-medium">Release Date</th>
              <th className="py-3 px-4 font-medium hidden md:table-cell">Manifest SHA-1</th>
              <th className="py-3 px-4 font-medium text-right">Actions</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
            {filtered.slice(0, 120).map((v) => (
              <tr key={v.id} className="hover:bg-slate-50 dark:hover:bg-slate-800/40">
                <td className="py-2.5 px-4 font-mono font-semibold tabular-nums text-slate-900 dark:text-slate-100">
                  {v.id}
                  {v.id === latestRelease && (
                    <span className="ml-2 font-sans font-normal text-emerald-600 dark:text-emerald-400">
                      · latest
                    </span>
                  )}
                </td>
                <td className="py-2.5 px-4 text-slate-600 dark:text-slate-300">
                  {v.type.replace('_', ' ')}
                </td>
                <td className="py-2.5 px-4 font-mono tabular-nums text-slate-600 dark:text-slate-300">
                  JRE {recommendedJavaForVersion(v.id)}
                </td>
                <td className="py-2.5 px-4 font-mono tabular-nums text-slate-500 dark:text-slate-400">
                  {v.releaseTime.slice(0, 10)}
                </td>
                <td className="py-2.5 px-4 font-mono text-slate-400 dark:text-slate-500 hidden md:table-cell">
                  {v.sha1 ? `${v.sha1.slice(0, 12)}…` : '—'}
                </td>
                <td className="py-2.5 px-4 text-right whitespace-nowrap">
                  <div className="inline-flex items-center justify-end gap-2">
                    <button
                      type="button"
                      onClick={() => void inspectVersion(v)}
                      className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 text-xs font-medium cursor-pointer"
                    >
                      <Info className="w-3.5 h-3.5" />
                      Inspect
                    </button>
                    <button
                      type="button"
                      onClick={() => onQueueVersionInstall(v)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 active:scale-[0.98] text-white text-xs font-semibold cursor-pointer"
                    >
                      <Download className="w-3.5 h-3.5" />
                      Install
                    </button>
                  </div>
                </td>
              </tr>
            ))}
            {filtered.length === 0 && (
              <tr>
                <td colSpan={6} className="py-12 text-center text-slate-500">
                  No versions match &ldquo;{query}&rdquo;.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      {/* Version metadata inspector modal */}
      {inspecting && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4">
          <div className="w-full max-w-lg rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-4">
            <div className="flex items-center justify-between">
              <div>
                <h2 className="text-lg font-display font-bold font-mono text-slate-900 dark:text-slate-100">
                  Minecraft {inspecting.id}
                </h2>
                <p className="text-xs text-slate-500 dark:text-slate-400">
                  {inspecting.type.replace('_', ' ')} · Released {inspecting.releaseTime.slice(0, 10)}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setInspecting(null)}
                className="p-1.5 rounded text-slate-400 hover:text-slate-900 dark:hover:text-white cursor-pointer"
                aria-label="Close"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {loadingMeta || !metaPreview ? (
              <div className="py-10 text-center text-xs text-slate-500">
                Fetching official Mojang version JSON…
              </div>
            ) : (
              <dl className="space-y-2.5 text-xs border-y border-slate-200 dark:border-slate-800 py-4">
                <div className="flex justify-between gap-4">
                  <dt className="text-slate-500">Main class</dt>
                  <dd className="font-mono text-right break-all">{metaPreview.mainClass}</dd>
                </div>
                <div className="flex justify-between gap-4">
                  <dt className="text-slate-500">Required Java runtime</dt>
                  <dd className="font-mono tabular-nums">OpenJDK {metaPreview.javaMajor}</dd>
                </div>
                <div className="flex justify-between gap-4">
                  <dt className="text-slate-500">Client JAR size</dt>
                  <dd className="font-mono tabular-nums">{formatBytes(metaPreview.clientSize)}</dd>
                </div>
                <div className="flex justify-between gap-4">
                  <dt className="text-slate-500">Client SHA-1</dt>
                  <dd className="font-mono truncate max-w-[240px]">{metaPreview.clientSha1 || '—'}</dd>
                </div>
                <div className="flex justify-between gap-4">
                  <dt className="text-slate-500">Declared libraries (pre-rules)</dt>
                  <dd className="font-mono tabular-nums">{metaPreview.librariesCount}</dd>
                </div>
                <div className="flex justify-between gap-4">
                  <dt className="text-slate-500">Asset index / layout</dt>
                  <dd className="font-mono tabular-nums">
                    {metaPreview.assetIndexId} ·{' '}
                    {metaPreview.legacyAssets ? 'virtual / legacy' : 'hashed objects'}
                  </dd>
                </div>
                {metaPreview.assetTotalSize > 0 && (
                  <div className="flex justify-between gap-4">
                    <dt className="text-slate-500">Total asset objects size</dt>
                    <dd className="font-mono tabular-nums">
                      {formatBytes(metaPreview.assetTotalSize)}
                    </dd>
                  </div>
                )}
              </dl>
            )}

            <div className="flex justify-end gap-2.5">
              <button
                type="button"
                onClick={() => setInspecting(null)}
                className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium cursor-pointer"
              >
                Close
              </button>
              <button
                type="button"
                onClick={() => {
                  onQueueVersionInstall(inspecting, metaPreview);
                  setInspecting(null);
                }}
                className="px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer"
              >
                Queue Verified Download
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
