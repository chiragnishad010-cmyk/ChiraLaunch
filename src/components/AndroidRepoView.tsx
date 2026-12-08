import { useEffect, useMemo, useState } from 'react';
import { Check, Copy, Download, FileCode2, FolderGit2, ListChecks, Smartphone } from 'lucide-react';
import { MILESTONE_CHECKLIST } from '../lib/defaultData';
import { formatBytes } from '../lib/minecraft';

interface RepoFileEntry {
  path: string;
  size: number;
  lines: number;
  category: string;
}

interface AndroidRepoViewProps {
  profileCount: number;
  onDownloadZip: (includeProfiles: boolean) => Promise<void>;
  downloadingZip: boolean;
}

export function AndroidRepoView({
  profileCount,
  onDownloadZip,
  downloadingZip,
}: AndroidRepoViewProps) {
  const [tab, setTab] = useState<'files' | 'checklist' | 'guide'>('files');
  const [files, setFiles] = useState<RepoFileEntry[]>([]);
  const [totalBytes, setTotalBytes] = useState(0);
  const [totalLines, setTotalLines] = useState(0);
  const [categoryFilter, setCategoryFilter] = useState('All');
  const [selectedPath, setSelectedPath] = useState<string>('.github/workflows/build.yml');
  const [fileContent, setFileContent] = useState<string>('');
  const [loadingFile, setLoadingFile] = useState(false);
  const [copied, setCopied] = useState(false);
  const [includeProfiles, setIncludeProfiles] = useState(true);

  useEffect(() => {
    fetch('/api/repo/files')
      .then((r) => r.json())
      .then((data) => {
        const list = Array.isArray(data.files) ? (data.files as RepoFileEntry[]) : [];
        setFiles(list);
        setTotalBytes(Number(data.totalBytes) || 0);
        setTotalLines(Number(data.totalLines) || 0);
        if (list.length > 0 && !list.some((f) => f.path === selectedPath)) {
          setSelectedPath(list[0].path);
        }
      })
      .catch(() => {
        setFiles([]);
      });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!selectedPath) return;
    setLoadingFile(true);
    fetch(`/api/repo/file?path=${encodeURIComponent(selectedPath)}`)
      .then((r) => (r.ok ? r.json() : Promise.reject(new Error('Not found'))))
      .then((data) => setFileContent(String(data.content ?? '')))
      .catch(() => setFileContent('// Could not load file from server.'))
      .finally(() => setLoadingFile(false));
  }, [selectedPath]);

  const categories = useMemo(() => {
    const set = new Set<string>(['All']);
    for (const f of files) set.add(f.category);
    return Array.from(set);
  }, [files]);

  const filteredFiles = useMemo(
    () => (categoryFilter === 'All' ? files : files.filter((f) => f.category === categoryFilter)),
    [files, categoryFilter]
  );

  const [copiedWorkflow, setCopiedWorkflow] = useState(false);

  async function copyFile() {
    try {
      await navigator.clipboard.writeText(fileContent);
      setCopied(true);
      setTimeout(() => setCopied(false), 1600);
    } catch {
      // Ignore clipboard lock
    }
  }

  async function fetchWorkflowText(): Promise<string> {
    const resp = await fetch('/api/repo/file?path=.github%2Fworkflows%2Fbuild.yml');
    if (!resp.ok) throw new Error('Could not load build.yml');
    const data = await resp.json();
    return String(data.content ?? '');
  }

  async function copyWorkflowFile() {
    try {
      const text = await fetchWorkflowText();
      await navigator.clipboard.writeText(text);
      setCopiedWorkflow(true);
      setTimeout(() => setCopiedWorkflow(false), 1600);
    } catch {
      // Ignore clipboard lock
    }
  }

  async function downloadWorkflowFile() {
    try {
      const text = await fetchWorkflowText();
      const blob = new Blob([text], { type: 'text/yaml;charset=utf-8' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'build.yml';
      a.click();
      URL.revokeObjectURL(url);
    } catch {
      // Ignore download error
    }
  }

  const doneCount = MILESTONE_CHECKLIST.filter((m) => m.status === 'DONE').length;
  const partialCount = MILESTONE_CHECKLIST.filter((m) => m.status === 'PARTIAL').length;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
            Android APK Repository
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            <span className="font-mono">com.chira.launch</span> · Kotlin 2.0.21 · Jetpack Compose (Material 3) ·{' '}
            <span className="font-mono tabular-nums">{files.length}</span> complete files ·{' '}
            <span className="font-mono tabular-nums">{totalLines.toLocaleString()}</span> lines ({formatBytes(totalBytes)})
          </p>
        </div>

        <div className="flex flex-col items-end gap-2">
          <button
            type="button"
            disabled={downloadingZip}
            onClick={() => void onDownloadZip(includeProfiles)}
            className="inline-flex items-center gap-2 px-5 py-2.5 rounded-lg bg-emerald-600 hover:bg-emerald-500 disabled:opacity-60 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
          >
            <Download className="w-4 h-4" />
            {downloadingZip ? 'Packing ZIP…' : 'Download ChiraLaunch-android-repo.zip'}
          </button>
          <label className="inline-flex items-center gap-1.5 text-[11px] text-slate-500 cursor-pointer">
            <input
              type="checkbox"
              checked={includeProfiles}
              onChange={(e) => setIncludeProfiles(e.target.checked)}
              className="accent-emerald-500"
            />
            Bundle {profileCount} custom control profiles into <code className="font-mono">assets/controls/</code>
          </label>
        </div>
      </div>

      {/* Pinned GitHub Actions Workflow quick-access bar */}
      <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] px-4 py-3 flex flex-wrap items-center justify-between gap-3 text-xs">
        <div className="min-w-0">
          <p className="font-medium text-slate-900 dark:text-slate-100">
            Pinned workflow:{' '}
            <code className="font-mono text-emerald-600 dark:text-emerald-400">
              .github/workflows/build.yml
            </code>{' '}
            <span className="text-slate-500 font-normal">· Gradle 8.9 · JDK 17 Temurin</span>
          </p>
          <p className="text-[11px] text-slate-500 mt-0.5">
            Android file managers hide dotfolders like <code className="font-mono">.github</code> by default. Enable &ldquo;Show hidden files&rdquo; after unzipping, or download/copy <code className="font-mono">build.yml</code> separately here.
          </p>
        </div>
        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={() => {
              setTab('files');
              setCategoryFilter('All');
              setSelectedPath('.github/workflows/build.yml');
            }}
            className="px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 font-medium cursor-pointer whitespace-nowrap"
          >
            View
          </button>
          <button
            type="button"
            onClick={() => void copyWorkflowFile()}
            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 font-medium cursor-pointer whitespace-nowrap"
          >
            {copiedWorkflow ? <Check className="w-3.5 h-3.5 text-emerald-500" /> : <Copy className="w-3.5 h-3.5" />}
            {copiedWorkflow ? 'Copied' : 'Copy'}
          </button>
          <button
            type="button"
            onClick={() => void downloadWorkflowFile()}
            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-md bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-950 font-medium cursor-pointer whitespace-nowrap"
          >
            <Download className="w-3.5 h-3.5" />
            build.yml
          </button>
        </div>
      </div>

      {/* Sub-tabs */}
      <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-200/70 dark:bg-[#111720] border border-slate-200 dark:border-slate-800 w-fit text-xs">
        <button
          type="button"
          onClick={() => setTab('files')}
          className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium cursor-pointer ${
            tab === 'files'
              ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
              : 'text-slate-600 dark:text-slate-400'
          }`}
        >
          <FolderGit2 className="w-3.5 h-3.5" />
          Source Tree ({files.length})
        </button>
        <button
          type="button"
          onClick={() => setTab('checklist')}
          className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium cursor-pointer ${
            tab === 'checklist'
              ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
              : 'text-slate-600 dark:text-slate-400'
          }`}
        >
          <ListChecks className="w-3.5 h-3.5" />
          Milestone Status ({doneCount}/{MILESTONE_CHECKLIST.length} Done)
        </button>
        <button
          type="button"
          onClick={() => setTab('guide')}
          className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium cursor-pointer ${
            tab === 'guide'
              ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
              : 'text-slate-600 dark:text-slate-400'
          }`}
        >
          <Smartphone className="w-3.5 h-3.5" />
          Build APK from Phone
        </button>
      </div>

      {tab === 'files' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
          {/* File tree */}
          <aside className="lg:col-span-4 rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] overflow-hidden">
            <div className="p-3 border-b border-slate-200 dark:border-slate-800">
              <select
                value={categoryFilter}
                onChange={(e) => setCategoryFilter(e.target.value)}
                aria-label="Filter repository files by category"
                className="w-full px-2.5 py-1.5 rounded-md border border-slate-200 dark:border-slate-700 bg-transparent text-xs"
              >
                {categories.map((cat) => (
                  <option key={cat} value={cat} className="bg-white dark:bg-[#171F2B]">
                    {cat}
                  </option>
                ))}
              </select>
            </div>
            <ul className="max-h-[560px] overflow-y-auto divide-y divide-slate-100 dark:divide-slate-800/70 text-xs">
              {filteredFiles.map((f) => {
                const active = f.path === selectedPath;
                const shortName = f.path.split('/').pop() ?? f.path;
                const dir = f.path.includes('/') ? f.path.slice(0, f.path.lastIndexOf('/')) : '';
                return (
                  <li key={f.path}>
                    <button
                      type="button"
                      onClick={() => setSelectedPath(f.path)}
                      className={`w-full text-left px-3.5 py-2.5 transition-colors cursor-pointer ${
                        active
                          ? 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-300'
                          : 'text-slate-700 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800/40'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono font-medium truncate inline-flex items-center gap-1.5">
                          <FileCode2 className="w-3.5 h-3.5 shrink-0 opacity-70" />
                          {shortName}
                        </span>
                        <span className="font-mono text-[10px] text-slate-400 tabular-nums shrink-0">
                          {f.lines}L
                        </span>
                      </div>
                      {dir && (
                        <p className="font-mono text-[10px] text-slate-400 dark:text-slate-500 truncate mt-0.5 pl-5">
                          {dir}
                        </p>
                      )}
                    </button>
                  </li>
                );
              })}
            </ul>
          </aside>

          {/* Complete file code viewer */}
          <section className="lg:col-span-8 rounded-xl border border-slate-200 dark:border-slate-800 bg-[#0B0F14] overflow-hidden">
            <div className="px-4 py-2.5 border-b border-slate-800 flex items-center justify-between gap-3 text-xs text-slate-300">
              <span className="font-mono truncate">{selectedPath}</span>
              <button
                type="button"
                onClick={() => void copyFile()}
                className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded border border-slate-700 hover:bg-slate-800 text-xs cursor-pointer shrink-0"
              >
                {copied ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                {copied ? 'Copied' : 'Copy file'}
              </button>
            </div>
            <div className="max-h-[560px] overflow-auto p-4 font-mono text-xs leading-relaxed text-slate-200">
              {loadingFile ? (
                <p className="text-slate-500">Loading source file…</p>
              ) : (
                <pre className="whitespace-pre">{fileContent}</pre>
              )}
            </div>
          </section>
        </div>
      )}

      {tab === 'checklist' && (
        <div className="space-y-4">
          <p className="text-xs text-slate-500 dark:text-slate-400">
            Truthful status audit across all milestones requested in the build prompt:{' '}
            <span className="text-emerald-600 dark:text-emerald-400 font-medium">{doneCount} DONE</span> ·{' '}
            <span className="text-amber-600 dark:text-amber-400 font-medium">{partialCount} PARTIAL</span> ·{' '}
            <span className="text-slate-500 font-medium">
              {MILESTONE_CHECKLIST.length - doneCount - partialCount} NOT DONE
            </span>
            . Note: Kotlin/Gradle files could not be compiled inside this Node.js web environment; run GitHub Actions to verify APK compilation.
          </p>
          <div className="overflow-x-auto rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
            <table className="w-full text-left text-xs">
              <thead className="border-b border-slate-200 dark:border-slate-800 text-slate-500">
                <tr>
                  <th className="py-3 px-4 font-medium">ID</th>
                  <th className="py-3 px-4 font-medium">Milestone</th>
                  <th className="py-3 px-4 font-medium">Status</th>
                  <th className="py-3 px-4 font-medium">Implementation Notes</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                {MILESTONE_CHECKLIST.map((row) => (
                  <tr key={row.milestone}>
                    <td className="py-3 px-4 font-mono font-semibold text-slate-700 dark:text-slate-300 whitespace-nowrap">
                      {row.milestone}
                    </td>
                    <td className="py-3 px-4 font-medium text-slate-900 dark:text-slate-100">
                      {row.title}
                    </td>
                    <td className="py-3 px-4 font-mono font-semibold whitespace-nowrap">
                      <span
                        className={
                          row.status === 'DONE'
                            ? 'text-emerald-600 dark:text-emerald-400'
                            : row.status === 'PARTIAL'
                            ? 'text-amber-600 dark:text-amber-400'
                            : 'text-red-600 dark:text-red-400'
                        }
                      >
                        {row.status}
                      </span>
                    </td>
                    <td className="py-3 px-4 text-slate-600 dark:text-slate-400">{row.summary}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {tab === 'guide' && (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6 text-sm">
          <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-4">
            <h2 className="text-base font-display font-bold text-slate-900 dark:text-slate-100">
              01. Build the APK from an Android phone
            </h2>
            <ol className="list-decimal list-inside space-y-2.5 text-xs text-slate-600 dark:text-slate-300 leading-relaxed">
              <li>
                Tap <strong>Download ChiraLaunch-android-repo.zip</strong> above and extract it with your phone&apos;s file manager.
              </li>
              <li>
                Create a new repository on <strong>github.com/new</strong> named <code className="font-mono">ChiraLaunch</code> with branch <code className="font-mono">main</code>.
              </li>
              <li>
                Upload all extracted folders preserving paths — including <code className="font-mono">.github/workflows/build.yml</code>. No <code className="font-mono">gradle-wrapper.jar</code> is required.
              </li>
              <li>
                Open the <strong>Actions</strong> tab, select <strong>Build ChiraLaunch APK</strong>, and tap <strong>Run workflow</strong>.
              </li>
              <li>
                When the green check completes, open the run and download <strong>ChiraLaunch-debug-apk</strong> (<code className="font-mono">app-debug.apk</code>).
              </li>
              <li>
                If a step fails in red, expand it and copy the first line starting with <code className="font-mono">e: file://</code> to diagnose quickly.
              </li>
            </ol>
          </section>

          <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-4">
            <h2 className="text-base font-display font-bold text-slate-900 dark:text-slate-100">
              02. Runtime strategy (b) & optional secrets
            </h2>
            <p className="text-xs text-slate-600 dark:text-slate-300 leading-relaxed">
              Because Android lacks a desktop JVM, OpenGL, and GLFW, <code className="font-mono">RuntimeManager.kt</code> verifies external bionic-compiled packages inside <code className="font-mono">filesDir/runtimes/</code> using SHA-256 pinning:
            </p>
            <ul className="space-y-1.5 text-xs text-slate-600 dark:text-slate-300 font-mono">
              <li>· OpenJDK 8 / 17 / 21 arm64 (GPL-2.0 + CE)</li>
              <li>· GL4ES OpenGL 2.1/3.x (MIT)</li>
              <li>· MobileGlues OpenGL 4.0+ (LGPL-2.1)</li>
              <li>· Android GLFW surface bridge (LGPL-3.0)</li>
            </ul>
            <p className="text-xs text-slate-500 pt-2 border-t border-slate-200 dark:border-slate-800">
              Optional GitHub repository secrets: <code className="font-mono">AZURE_CLIENT_ID</code>,{' '}
              <code className="font-mono">CURSEFORGE_API_KEY</code>, and{' '}
              <code className="font-mono">KEYSTORE_BASE64</code> / passwords for signed <code className="font-mono">v*</code> release tags.
            </p>
          </section>
        </div>
      )}
    </div>
  );
}
