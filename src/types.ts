export type NavScreen =
  | 'home'
  | 'instances'
  | 'versions'
  | 'mods'
  | 'controls'
  | 'accounts'
  | 'downloads'
  | 'console'
  | 'settings'
  | 'repo';

export type ModLoader = 'vanilla' | 'fabric' | 'quilt' | 'forge' | 'neoforge';
export type RendererId = 'mobileglues' | 'gl4es' | 'zink' | 'angle';
export type VersionType = 'release' | 'snapshot' | 'old_beta' | 'old_alpha';

export interface InstalledMod {
  id: string;
  projectId: string;
  slug: string;
  title: string;
  versionNumber: string;
  fileName: string;
  sha512: string;
  loader: ModLoader;
  gameVersion: string;
  sizeBytes: number;
  enabled: boolean;
  dependencies: string[];
  updateAvailable?: string;
}

export interface LauncherInstance {
  id: string;
  name: string;
  minecraftVersion: string;
  modLoader: ModLoader;
  loaderVersion: string;
  ramMb: number;
  jvmArgs: string;
  gameArgs: string;
  resolutionWidth: number;
  resolutionHeight: number;
  iconColor: string;
  iconLetter: string;
  controlProfileId: string;
  javaMajorVersion: 8 | 17 | 21;
  renderer: RendererId;
  lastPlayed: string | null;
  playtimeMinutes: number;
  createdAt: string;
  mods: InstalledMod[];
  resourcePacks: string[];
  shaderPacks: string[];
  saves: string[];
}

export interface LauncherAccount {
  uuid: string;
  username: string;
  type: 'microsoft' | 'offline';
  ownsGame: boolean;
  isActive: boolean;
  addedAt: string;
}

export interface VersionSummary {
  id: string;
  type: VersionType;
  url: string;
  time: string;
  releaseTime: string;
  sha1: string;
}

export interface DownloadItem {
  id: string;
  label: string;
  category: 'version' | 'library' | 'asset' | 'mod' | 'runtime';
  fileName: string;
  url: string;
  hashAlgorithm: 'SHA-1' | 'SHA-512' | 'SHA-256';
  expectedHash: string;
  totalFiles: number;
  completedFiles: number;
  totalBytes: number;
  downloadedBytes: number;
  retries: number;
  status: 'queued' | 'downloading' | 'paused' | 'verifying' | 'completed' | 'cancelled' | 'failed';
  resumePart: boolean;
}

export interface LogEntry {
  id: string;
  timestamp: string;
  level: 'INFO' | 'WARN' | 'ERROR' | 'INPUT';
  source: string;
  message: string;
}

export interface LauncherSettings {
  darkTheme: boolean;
  language: string;
  defaultRamMb: number;
  defaultJavaMajor: 8 | 17 | 21;
  renderer: RendererId;
  downloadThreads: number;
  azureClientId: string;
  curseForgeApiKeyConfigured: boolean;
  autoHideOnHardwareInput: boolean;
  pointerMode: 'mouse' | 'direct';
  maskTokensInConsole: boolean;
  githubRepo: string;
  githubBranch: string;
  installedCommitSha: string;
  installedRuntimes: Record<'jre-8' | 'jre-17' | 'jre-21', boolean>;
}

export type ControlElementType =
  | 'BUTTON'
  | 'COMBO'
  | 'TOGGLE'
  | 'JOYSTICK'
  | 'LOOK_PAD'
  | 'SCROLL_UP'
  | 'SCROLL_DOWN'
  | 'COMMAND'
  | 'HOTBAR'
  | 'DPAD'
  | 'QUICK_MENU';

export type VisibilityRule = 'ALWAYS' | 'IN_GAME' | 'IN_MENU';

export interface ControlElement {
  id: string;
  type: ControlElementType;
  label: string;
  xPercent: number;
  yPercent: number;
  offsetXDp: number;
  offsetYDp: number;
  widthDp: number;
  heightDp: number;
  opacity: number;
  cornerRadiusDp: number;
  normalColorHex: string;
  pressedColorHex: string;
  borderColorHex: string;
  visibility: VisibilityRule;
  haptics: boolean;
  swipeable: boolean;
  holdMode: boolean;
  keys: number[];
  mouseButton: number | null;
  sprintLock?: boolean;
  commandText?: string;
}

export interface ControlProfile {
  schemaVersion: number;
  id: string;
  name: string;
  presetTag: string;
  globalScale: number;
  globalOpacity: number;
  joystickDeadzone: number;
  joystickSensitivity: number;
  cameraSensitivity: number;
  cameraSmoothing: number;
  invertY: boolean;
  gyroAiming: boolean;
  hapticsStrength: number;
  autoHideSeconds: number;
  gestures: {
    shortTap: string;
    longPress: string;
    twoFingerTap: string;
  };
  elements: ControlElement[];
}

export interface GamepadMapping {
  controllerType: 'xbox' | 'playstation' | 'switch' | 'generic';
  leftDeadzone: number;
  rightDeadzone: number;
  lookSensitivity: number;
  invertY: boolean;
  virtualCursorInMenus: boolean;
  cursorSpeed: number;
  bindings: Record<string, string>;
}
