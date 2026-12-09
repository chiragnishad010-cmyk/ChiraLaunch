import express from 'express';
import fs from 'fs';
import path from 'path';
import JSZip from 'jszip';

const PORT = 3000;
const ROOT_DIR = process.cwd();
const REPO_DIR = path.resolve(ROOT_DIR, 'android-repo');
const ALLOWED_MOJANG_HOSTS = new Set([
  'launchermeta.mojang.com',
  'piston-meta.mojang.com',
]);
const SAFE_ID_REGEX = /^[A-Za-z0-9._+-]{1,64}$/;
const USER_AGENT = 'ChiraLaunch/0.1.0 (https://github.com/chira/ChiraLaunch)';

interface RepoFileEntry {
  path: string;
  size: number;
  lines: number;
  category: string;
}

function walkRepo(dir: string, base: string, out: RepoFileEntry[]): void {
  if (!fs.existsSync(dir)) return;
  const entries = fs.readdirSync(dir, { withFileTypes: true });
  entries.sort((a, b) => {
    if (a.isDirectory() !== b.isDirectory()) return a.isDirectory() ? -1 : 1;
    return a.name.localeCompare(b.name);
  });
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    const rel = path.relative(base, full).split(path.sep).join('/');
    if (entry.isDirectory()) {
      walkRepo(full, base, out);
    } else if (entry.isFile()) {
      const content = fs.readFileSync(full, 'utf8');
      const lines = content.length === 0 ? 0 : content.split(/\r?\n/).length;
      const category = classifyRepoFile(rel);
      out.push({ path: rel, size: Buffer.byteLength(content, 'utf8'), lines, category });
    }
  }
}

function classifyRepoFile(relPath: string): string {
  if (relPath.startsWith('.github/')) return 'CI / GitHub Actions';
  if (relPath.endsWith('.gradle.kts') || relPath.endsWith('.toml') || relPath === 'gradle.properties') return 'Gradle Build';
  if (relPath.includes('/test/')) return 'Unit Tests';
  if (relPath.endsWith('.kt')) return 'Kotlin Source';
  if (relPath.endsWith('.xml')) return 'Android Resources';
  if (relPath.endsWith('.md')) return 'Documentation';
  return 'Config';
}

function resolveSafeRepoFile(requestedPath: string): string | null {
  if (!requestedPath || typeof requestedPath !== 'string') return null;
  const cleaned = requestedPath.replace(/^\/+/, '');
  const resolved = path.resolve(REPO_DIR, cleaned);
  if (!resolved.startsWith(REPO_DIR + path.sep)) return null;
  if (!fs.existsSync(resolved) || !fs.statSync(resolved).isFile()) return null;
  return resolved;
}

async function fetchJsonWithTimeout(url: string, timeoutMs = 9000): Promise<unknown> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch(url, {
      headers: {
        'User-Agent': USER_AGENT,
        Accept: 'application/json',
      },
      signal: controller.signal,
    });
    if (!response.ok) {
      throw new Error(`Upstream HTTP ${response.status}`);
    }
    return await response.json();
  } finally {
    clearTimeout(timer);
  }
}

async function createServer() {
  const app = express();
  app.disable('x-powered-by');
  app.use(express.json({ limit: '1mb' }));

  // Live Mojang version manifest v2 proxy
  app.get('/api/mojang/manifest', async (_req, res) => {
    try {
      const data = await fetchJsonWithTimeout(
        'https://launchermeta.mojang.com/mc/game/version_manifest_v2.json'
      );
      res.setHeader('Cache-Control', 'public, max-age=300');
      res.json({ source: 'live', data });
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unable to reach Mojang servers';
      res.status(502).json({ error: message });
    }
  });

  // Live Mojang single version JSON proxy (strict hostname allowlist)
  app.get('/api/mojang/version', async (req, res) => {
    const rawUrl = typeof req.query.url === 'string' ? req.query.url : '';
    let parsed: URL;
    try {
      parsed = new URL(rawUrl);
    } catch {
      res.status(400).json({ error: 'Invalid version metadata URL.' });
      return;
    }
    if (parsed.protocol !== 'https:' || !ALLOWED_MOJANG_HOSTS.has(parsed.hostname)) {
      res.status(400).json({ error: 'Only official Mojang HTTPS metadata URLs are allowed.' });
      return;
    }
    try {
      const data = await fetchJsonWithTimeout(parsed.toString());
      res.setHeader('Cache-Control', 'public, max-age=600');
      res.json({ source: 'live', data });
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Failed fetching version metadata';
      res.status(502).json({ error: message });
    }
  });

  // Fabric & Quilt loader version lists
  app.get('/api/loaders/:loader/:mcVersion', async (req, res) => {
    const { loader, mcVersion } = req.params;
    if ((loader !== 'fabric' && loader !== 'quilt') || !SAFE_ID_REGEX.test(mcVersion)) {
      res.status(400).json({ error: 'Invalid loader or Minecraft version.' });
      return;
    }
    const targetUrl =
      loader === 'fabric'
        ? `https://meta.fabricmc.net/v2/versions/loader/${encodeURIComponent(mcVersion)}`
        : `https://meta.quiltmc.org/v3/versions/loader/${encodeURIComponent(mcVersion)}`;
    try {
      const data = await fetchJsonWithTimeout(targetUrl);
      res.setHeader('Cache-Control', 'public, max-age=300');
      res.json({ source: 'live', data });
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Failed fetching loader versions';
      res.status(502).json({ error: message });
    }
  });

  // Modrinth API v2 search proxy
  app.get('/api/modrinth/search', async (req, res) => {
    const query = typeof req.query.q === 'string' ? req.query.q.slice(0, 120) : '';
    const version = typeof req.query.version === 'string' && SAFE_ID_REGEX.test(req.query.version)
      ? req.query.version
      : '';
    const loader = typeof req.query.loader === 'string' && SAFE_ID_REGEX.test(req.query.loader)
      ? req.query.loader
      : '';
    const projectType = req.query.type === 'modpack' ? 'modpack' : req.query.type === 'shader' ? 'shader' : req.query.type === 'resourcepack' ? 'resourcepack' : 'mod';
    const limitNum = Math.min(Math.max(Number(req.query.limit) || 18, 1), 30);

    const facets: string[][] = [[`project_type:${projectType}`]];
    if (version) facets.push([`versions:${version}`]);
    if (loader && loader !== 'vanilla' && loader !== 'all' && projectType !== 'resourcepack') {
      facets.push([`categories:${loader}`]);
    }

    const url = new URL('https://api.modrinth.com/v2/search');
    url.searchParams.set('query', query);
    url.searchParams.set('facets', JSON.stringify(facets));
    url.searchParams.set('limit', String(limitNum));

    try {
      const data = await fetchJsonWithTimeout(url.toString());
      res.setHeader('Cache-Control', 'public, max-age=120');
      res.json({ source: 'live', data });
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unable to reach Modrinth API v2';
      res.status(502).json({ error: message });
    }
  });

  // Modrinth project versions (for one-tap install + SHA-512 hash + dependencies)
  app.get('/api/modrinth/project/:id/versions', async (req, res) => {
    const { id } = req.params;
    if (!SAFE_ID_REGEX.test(id)) {
      res.status(400).json({ error: 'Invalid Modrinth project ID.' });
      return;
    }
    const url = new URL(`https://api.modrinth.com/v2/project/${encodeURIComponent(id)}/version`);
    if (typeof req.query.version === 'string' && SAFE_ID_REGEX.test(req.query.version)) {
      url.searchParams.set('game_versions', JSON.stringify([req.query.version]));
    }
    if (typeof req.query.loader === 'string' && SAFE_ID_REGEX.test(req.query.loader) && req.query.loader !== 'vanilla') {
      url.searchParams.set('loaders', JSON.stringify([req.query.loader]));
    }
    try {
      const data = await fetchJsonWithTimeout(url.toString());
      res.json({ source: 'live', data });
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unable to load project versions';
      res.status(502).json({ error: message });
    }
  });

  // Public GitHub repository update check (commits, changed files, rolling 'latest' ChiraLaunch.apk release)
  app.get('/api/github/check-update', async (req, res) => {
    const repo = typeof req.query.repo === 'string' ? req.query.repo.trim() : '';
    const branch = typeof req.query.branch === 'string' && req.query.branch.trim() ? req.query.branch.trim() : 'main';
    const since = typeof req.query.since === 'string' ? req.query.since.trim() : '';

    if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(repo)) {
      res.status(400).json({ error: 'Invalid GitHub repository (use owner/repo).' });
      return;
    }
    if (!/^[A-Za-z0-9._/-]{1,64}$/.test(branch)) {
      res.status(400).json({ error: 'Invalid branch name.' });
      return;
    }
    if (since && !/^[a-fA-F0-9]{7,40}$/.test(since)) {
      res.status(400).json({ error: 'Invalid commit SHA format.' });
      return;
    }

    try {
      const commitData = (await fetchJsonWithTimeout(
        `https://api.github.com/repos/${repo}/commits/${encodeURIComponent(branch)}`
      )) as {
        sha?: string;
        commit?: { message?: string; author?: { name?: string; date?: string } };
        files?: Array<{ filename: string; status: string; additions: number; deletions: number }>;
      };

      const latestSha = String(commitData.sha || '');
      let aheadBy = since && latestSha.startsWith(since) ? 0 : 1;
      let changedFiles = Array.isArray(commitData.files) ? commitData.files : [];

      if (since && latestSha && !latestSha.startsWith(since)) {
        try {
          const cmp = (await fetchJsonWithTimeout(
            `https://api.github.com/repos/${repo}/compare/${encodeURIComponent(since)}...${encodeURIComponent(latestSha)}`
          )) as {
            ahead_by?: number;
            files?: Array<{ filename: string; status: string; additions: number; deletions: number }>;
          };
          if (typeof cmp.ahead_by === 'number') aheadBy = cmp.ahead_by;
          if (Array.isArray(cmp.files) && cmp.files.length > 0) changedFiles = cmp.files;
        } catch {
          // Fall back to latest commit file list if compare fails
        }
      }

      let releaseApkUrl: string | null = null;
      let releaseApkSize = 0;
      let releaseManifest: Record<string, unknown> | null = null;
      try {
        const rel = (await fetchJsonWithTimeout(
          `https://api.github.com/repos/${repo}/releases/tags/latest`
        )) as {
          assets?: Array<{ name: string; size: number; browser_download_url: string }>;
        };
        const assets = Array.isArray(rel.assets) ? rel.assets : [];
        const apk =
          assets.find((a) => a.name.toLowerCase() === 'chiralaunch.apk') ??
          assets.find((a) => a.name.toLowerCase().endsWith('.apk'));
        if (apk) {
          releaseApkUrl = apk.browser_download_url;
          releaseApkSize = apk.size;
        }
        const manifestAsset = assets.find((a) => a.name === 'update-manifest.json');
        if (manifestAsset && manifestAsset.browser_download_url.startsWith('https://github.com/')) {
          releaseManifest = (await fetchJsonWithTimeout(manifestAsset.browser_download_url)) as Record<string, unknown>;
        }
      } catch {
        // Rolling 'latest' release may not exist before first main push CI run
      }

      res.json({
        repo,
        branch,
        latestSha,
        shortSha: latestSha.slice(0, 7),
        commitMessage: String(commitData.commit?.message || '').split('\n')[0],
        commitAuthor: String(commitData.commit?.author?.name || ''),
        commitDate: String(commitData.commit?.author?.date || ''),
        aheadBy,
        changedFiles: changedFiles.map((f) => ({
          filename: f.filename,
          status: f.status,
          additions: f.additions,
          deletions: f.deletions,
        })),
        releaseApkUrl,
        releaseApkSize,
        releaseManifest,
        apkMatchesLatestCommit:
          typeof releaseManifest?.commitSha === 'string' &&
          releaseManifest.commitSha.toLowerCase() === latestSha.toLowerCase(),
      });
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unable to reach GitHub API';
      res.status(502).json({ error: message });
    }
  });

  // Safe raw control profile JSON fetcher for hot-syncing changed control JSONs from public repo
  app.get('/api/github/raw-control', async (req, res) => {
    const repo = typeof req.query.repo === 'string' ? req.query.repo.trim() : '';
    const ref = typeof req.query.ref === 'string' ? req.query.ref.trim() : 'main';
    const filePath = typeof req.query.path === 'string' ? req.query.path.trim().replace(/^\/+/, '') : '';

    if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(repo) || !/^[A-Za-z0-9._/-]{1,64}$/.test(ref)) {
      res.status(400).json({ error: 'Invalid repository or ref.' });
      return;
    }
    if (
      filePath.includes('..') ||
      !/^(?:android-repo\/)?(?:app\/src\/main\/assets\/)?controls\/[A-Za-z0-9._-]+\.json$/.test(filePath)
    ) {
      res.status(400).json({ error: 'Only controls/*.json files may be synced directly.' });
      return;
    }
    try {
      const data = await fetchJsonWithTimeout(
        `https://raw.githubusercontent.com/${repo}/${encodeURIComponent(ref)}/${filePath}`
      );
      res.json({ path: filePath, profile: data });
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unable to fetch control JSON';
      res.status(502).json({ error: message });
    }
  });

  // Android Kotlin repository listing
  app.get('/api/repo/files', (_req, res) => {
    const files: RepoFileEntry[] = [];
    walkRepo(REPO_DIR, REPO_DIR, files);
    const totalBytes = files.reduce((sum, f) => sum + f.size, 0);
    const totalLines = files.reduce((sum, f) => sum + f.lines, 0);
    res.json({ files, totalBytes, totalLines });
  });

  // Android Kotlin repository single file view (confined to REPO_DIR)
  app.get('/api/repo/file', (req, res) => {
    const reqPath = typeof req.query.path === 'string' ? req.query.path : '';
    const resolved = resolveSafeRepoFile(reqPath);
    if (!resolved) {
      res.status(404).json({ error: 'Repository file not found.' });
      return;
    }
    const content = fs.readFileSync(resolved, 'utf8');
    const rel = path.relative(REPO_DIR, resolved).split(path.sep).join('/');
    res.json({ path: rel, content, size: Buffer.byteLength(content, 'utf8') });
  });

  // Download complete Android Kotlin + Gradle + GitHub Actions repo as ZIP
  app.get('/api/repo/download.zip', async (_req, res) => {
    try {
      const zip = new JSZip();
      const files: RepoFileEntry[] = [];
      walkRepo(REPO_DIR, REPO_DIR, files);
      for (const entry of files) {
        const resolved = resolveSafeRepoFile(entry.path);
        if (!resolved) continue;
        zip.file(`ChiraLaunch/${entry.path}`, fs.readFileSync(resolved));
      }
      const buffer = await zip.generateAsync({
        type: 'nodebuffer',
        compression: 'DEFLATE',
        compressionOptions: { level: 6 },
      });
      res.setHeader('Content-Type', 'application/zip');
      res.setHeader('Content-Disposition', 'attachment; filename="ChiraLaunch-android-repo.zip"');
      res.setHeader('Content-Length', String(buffer.length));
      res.send(buffer);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Failed generating ZIP archive';
      res.status(500).json({ error: message });
    }
  });

  // Also allow POST /api/repo/download.zip to bundle user's exported custom control profiles into the APK assets
  app.post('/api/repo/download.zip', async (req, res) => {
    try {
      const zip = new JSZip();
      const files: RepoFileEntry[] = [];
      walkRepo(REPO_DIR, REPO_DIR, files);
      for (const entry of files) {
        const resolved = resolveSafeRepoFile(entry.path);
        if (!resolved) continue;
        zip.file(`ChiraLaunch/${entry.path}`, fs.readFileSync(resolved));
      }

      const profiles = Array.isArray(req.body?.profiles) ? req.body.profiles.slice(0, 12) : [];
      for (const prof of profiles) {
        if (prof && typeof prof.id === 'string' && SAFE_ID_REGEX.test(prof.id)) {
          zip.file(
            `ChiraLaunch/app/src/main/assets/controls/${prof.id}.json`,
            JSON.stringify(prof, null, 2)
          );
        }
      }

      const buffer = await zip.generateAsync({
        type: 'nodebuffer',
        compression: 'DEFLATE',
        compressionOptions: { level: 6 },
      });
      res.setHeader('Content-Type', 'application/zip');
      res.setHeader('Content-Disposition', 'attachment; filename="ChiraLaunch-android-repo.zip"');
      res.setHeader('Content-Length', String(buffer.length));
      res.send(buffer);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Failed generating ZIP archive';
      res.status(500).json({ error: message });
    }
  });

  const isProd = process.env.NODE_ENV === 'production';
  if (!isProd) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(ROOT_DIR, 'dist');
    app.use(express.static(distDir));
    app.use((_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`ChiraLaunch running at http://0.0.0.0:${PORT}`);
  });
}

createServer();
