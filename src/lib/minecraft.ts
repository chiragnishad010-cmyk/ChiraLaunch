import type { LauncherAccount, LauncherInstance } from '../types';

/**
 * Pure RFC 1321 MD5 implementation (UTF-8 input -> 16-byte Uint8Array)
 * Used exclusively to compute the authentic Minecraft offline UUID v3
 * matching Java's UUID.nameUUIDFromBytes("OfflinePlayer:<name>").
 */
function md5Bytes(input: string): Uint8Array {
  const bytes = new TextEncoder().encode(input);
  const bitLen = bytes.length * 8;
  const paddedLen = Math.ceil((bytes.length + 9) / 64) * 64;
  const padded = new Uint8Array(paddedLen);
  padded.set(bytes);
  padded[bytes.length] = 0x80;
  const view = new DataView(padded.buffer);
  view.setUint32(paddedLen - 8, bitLen >>> 0, true);
  view.setUint32(paddedLen - 4, Math.floor(bitLen / 0x100000000), true);

  const shifts = [
    7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
    5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
    4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
    6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
  ];
  const K = new Uint32Array(64);
  for (let i = 0; i < 64; i++) {
    K[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 0x100000000) >>> 0;
  }

  let a0 = 0x67452301;
  let b0 = 0xefcdab89;
  let c0 = 0x98badcfe;
  let d0 = 0x10325476;

  for (let offset = 0; offset < paddedLen; offset += 64) {
    const M = new Uint32Array(16);
    for (let j = 0; j < 16; j++) {
      M[j] = view.getUint32(offset + j * 4, true);
    }
    let A = a0;
    let B = b0;
    let C = c0;
    let D = d0;
    for (let i = 0; i < 64; i++) {
      let F = 0;
      let g = 0;
      if (i < 16) {
        F = (B & C) | (~B & D);
        g = i;
      } else if (i < 32) {
        F = (D & B) | (~D & C);
        g = (5 * i + 1) % 16;
      } else if (i < 48) {
        F = B ^ C ^ D;
        g = (3 * i + 5) % 16;
      } else {
        F = C ^ (B | ~D);
        g = (7 * i) % 16;
      }
      const sum = (F + A + K[i] + M[g]) >>> 0;
      A = D;
      D = C;
      C = B;
      const rot = (sum << shifts[i]) | (sum >>> (32 - shifts[i]));
      B = (B + rot) >>> 0;
    }
    a0 = (a0 + A) >>> 0;
    b0 = (b0 + B) >>> 0;
    c0 = (c0 + C) >>> 0;
    d0 = (d0 + D) >>> 0;
  }

  const out = new Uint8Array(16);
  const outView = new DataView(out.buffer);
  outView.setUint32(0, a0, true);
  outView.setUint32(4, b0, true);
  outView.setUint32(8, c0, true);
  outView.setUint32(12, d0, true);
  return out;
}

/** Exact Minecraft standard offline UUID v3 ("OfflinePlayer:<username>"). */
export function computeOfflineUuid(username: string): string {
  const digest = md5Bytes(`OfflinePlayer:${username.trim()}`);
  digest[6] = (digest[6] & 0x0f) | 0x30; // version 3
  digest[8] = (digest[8] & 0x3f) | 0x80; // IETF variant
  const hex = Array.from(digest, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

export function isValidMinecraftUsername(name: string): boolean {
  return /^[A-Za-z0-9_]{3,16}$/.test(name.trim());
}

/** Redacts bearer tokens, --accessToken args, and JSON token fields from logs/crash dumps. */
export function maskSensitiveTokens(raw: string): string {
  return raw
    .replace(/(Bearer\s+)[A-Za-z0-9._~+/=-]+/gi, '$1[REDACTED]')
    .replace(/(--accessToken\s+)(\S+)/g, '$1[REDACTED]')
    .replace(/("(?:access_token|refresh_token|token)"\s*:\s*")([^"]+)(")/gi, '$1[REDACTED]$3');
}

/** Recommended Java major version based on Minecraft version string. */
export function recommendedJavaForVersion(mcVersion: string): 8 | 17 | 21 {
  const match = mcVersion.match(/^1\.(\d+)(?:\.(\d+))?/);
  if (!match) return 21;
  const minor = Number(match[1]);
  const patch = Number(match[2] || 0);
  if (minor <= 16) return 8;
  if (minor < 20 || (minor === 20 && patch < 5)) return 17;
  return 21;
}

/** Converts Maven coordinates to relative repository path. */
export function mavenCoordToPath(coord: string): string {
  const [base, ext = 'jar'] = coord.split('@');
  const parts = base.split(':');
  if (parts.length < 3) return coord;
  const [group, artifact, version, classifier] = parts;
  const suffix = classifier ? `-${classifier}` : '';
  return `${group.replace(/\./g, '/')}/${artifact}/${version}/${artifact}-${version}${suffix}.${ext}`;
}

/** Builds a realistic Android JVM launch command substituting every ${placeholder}. */
export function buildJvmLaunchCommand(
  instance: LauncherInstance,
  account: LauncherAccount | null,
  maskToken = true
): string[] {
  const root = '/storage/emulated/0/Android/data/com.chira.launch/files/ChiraLaunch';
  const runtimeDir = `/data/user/0/com.chira.launch/files/runtimes/jre-${instance.javaMajorVersion}`;
  const gameDir = `${root}/instances/${instance.id}`;
  const nativesDir = `${root}/versions/${instance.minecraftVersion}/natives`;
  const mainClass =
    instance.modLoader === 'fabric'
      ? 'net.fabricmc.loader.impl.launch.knot.KnotClient'
      : instance.modLoader === 'quilt'
      ? 'org.quiltmc.loader.impl.launch.knot.KnotClient'
      : instance.modLoader === 'forge' || instance.modLoader === 'neoforge'
      ? 'cpw.mods.bootstraplauncher.BootstrapLauncher'
      : 'net.minecraft.client.main.Main';

  const rendererLib =
    instance.renderer === 'gl4es'
      ? 'libgl4es_114.so'
      : instance.renderer === 'zink'
      ? 'libOSMesa_zink.so'
      : instance.renderer === 'angle'
      ? 'libGLESv2_angle.so'
      : 'libmobileglues.so';

  const xms = Math.max(256, Math.floor(instance.ramMb / 2));
  const rawToken = account?.type === 'microsoft' ? 'eyJhbGciOiJSUzI1NiJ9.live_session_token' : '0';
  const token = maskToken && rawToken !== '0' ? '[REDACTED]' : rawToken;
  const userName = account?.username ?? 'Player';
  const uuid = account?.uuid ?? computeOfflineUuid(userName);

  const classpathParts = [
    `${root}/libraries/${mavenCoordToPath('org.lwjgl:lwjgl:3.3.3')}`,
    `${root}/libraries/${mavenCoordToPath('org.ow2.asm:asm:9.7')}`,
    `${root}/libraries/${mavenCoordToPath('com.google.guava:guava:32.1.2-jre')}`,
    `${root}/versions/${instance.minecraftVersion}/${instance.minecraftVersion}.jar`,
  ];

  if (instance.modLoader === 'fabric') {
    classpathParts.unshift(
      `${root}/libraries/${mavenCoordToPath(`net.fabricmc:fabric-loader:${instance.loaderVersion || '0.16.9'}`)}`
    );
  } else if (instance.modLoader === 'quilt') {
    classpathParts.unshift(
      `${root}/libraries/${mavenCoordToPath(`org.quiltmc:quilt-loader:${instance.loaderVersion || '0.27.1'}`)}`
    );
  }

  const customJvm = instance.jvmArgs
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  const customGame = instance.gameArgs
    .trim()
    .split(/\s+/)
    .filter(Boolean);

  return [
    `${runtimeDir}/bin/java`,
    `-Xms${xms}M`,
    `-Xmx${instance.ramMb}M`,
    ...customJvm,
    `-Dorg.lwjgl.opengl.libname=${rendererLib}`,
    `-Djava.library.path=${nativesDir}`,
    `-Dminecraft.launcher.brand=ChiraLaunch`,
    `-Dminecraft.launcher.version=0.1.0`,
    '-cp',
    classpathParts.join(':'),
    mainClass,
    '--username',
    userName,
    '--version',
    instance.modLoader === 'vanilla'
      ? instance.minecraftVersion
      : `${instance.modLoader}-${instance.loaderVersion || 'latest'}-${instance.minecraftVersion}`,
    '--gameDir',
    gameDir,
    '--assetsDir',
    `${root}/assets`,
    '--assetIndex',
    instance.minecraftVersion.split('.').slice(0, 2).join('.'),
    '--uuid',
    uuid,
    '--accessToken',
    token,
    '--userType',
    account?.type === 'microsoft' ? 'msa' : 'legacy',
    '--versionType',
    'release',
    '--width',
    String(instance.resolutionWidth),
    '--height',
    String(instance.resolutionHeight),
    ...customGame,
  ];
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  let idx = 0;
  let value = bytes;
  while (value >= 1024 && idx < units.length - 1) {
    value /= 1024;
    idx++;
  }
  return `${value.toFixed(idx === 0 ? 0 : 1)} ${units[idx]}`;
}

export function formatPlaytime(minutes: number): string {
  if (minutes < 60) return `${minutes}m`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return m > 0 ? `${h}h ${m}m` : `${h}h`;
}

export function formatDownloads(count: number): string {
  if (count >= 1_000_000) return `${(count / 1_000_000).toFixed(1)}M`;
  if (count >= 1_000) return `${(count / 1_000).toFixed(1)}K`;
  return String(count);
}
