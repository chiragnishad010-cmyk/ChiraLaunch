import type { ControlElement, ControlProfile, GamepadMapping } from '../types';

export interface GlfwKeyOption {
  code: number;
  label: string;
  group: 'Letters' | 'Numbers' | 'Function' | 'Modifiers & Control' | 'Navigation' | 'Numpad';
}

export const GLFW_KEYS: GlfwKeyOption[] = [
  // Letters
  ...'ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('').map((ch) => ({
    code: ch.charCodeAt(0),
    label: ch,
    group: 'Letters' as const,
  })),
  // Numbers
  ...'0123456789'.split('').map((ch) => ({
    code: ch.charCodeAt(0),
    label: ch,
    group: 'Numbers' as const,
  })),
  // Function keys F1-F12
  ...Array.from({ length: 12 }, (_, i) => ({
    code: 290 + i,
    label: `F${i + 1}`,
    group: 'Function' as const,
  })),
  // Modifiers & Control
  { code: 32, label: 'SPACE', group: 'Modifiers & Control' },
  { code: 256, label: 'ESCAPE', group: 'Modifiers & Control' },
  { code: 257, label: 'ENTER', group: 'Modifiers & Control' },
  { code: 258, label: 'TAB', group: 'Modifiers & Control' },
  { code: 259, label: 'BACKSPACE', group: 'Modifiers & Control' },
  { code: 340, label: 'LSHIFT', group: 'Modifiers & Control' },
  { code: 341, label: 'LCTRL', group: 'Modifiers & Control' },
  { code: 342, label: 'LALT', group: 'Modifiers & Control' },
  { code: 344, label: 'RSHIFT', group: 'Modifiers & Control' },
  { code: 345, label: 'RCTRL', group: 'Modifiers & Control' },
  { code: 346, label: 'RALT', group: 'Modifiers & Control' },
  { code: 47, label: 'SLASH (/)', group: 'Modifiers & Control' },
  { code: 96, label: 'GRAVE (`)', group: 'Modifiers & Control' },
  // Navigation
  { code: 262, label: 'RIGHT', group: 'Navigation' },
  { code: 263, label: 'LEFT', group: 'Navigation' },
  { code: 264, label: 'DOWN', group: 'Navigation' },
  { code: 265, label: 'UP', group: 'Navigation' },
  { code: 266, label: 'PAGE_UP', group: 'Navigation' },
  { code: 267, label: 'PAGE_DOWN', group: 'Navigation' },
  { code: 268, label: 'HOME', group: 'Navigation' },
  { code: 269, label: 'END', group: 'Navigation' },
  // Numpad
  ...Array.from({ length: 10 }, (_, i) => ({
    code: 320 + i,
    label: `KP_${i}`,
    group: 'Numpad' as const,
  })),
];

export const MOUSE_BUTTONS = [
  { code: 0, label: 'Mouse 1 (Attack / Left)' },
  { code: 1, label: 'Mouse 2 (Use / Right)' },
  { code: 2, label: 'Mouse 3 (Pick Block / Middle)' },
  { code: 3, label: 'Mouse 4 (Side Back)' },
  { code: 4, label: 'Mouse 5 (Side Forward)' },
];

export function keyCodeToName(code: number): string {
  return GLFW_KEYS.find((k) => k.code === code)?.label ?? `GLFW_${code}`;
}

export function evaluateJoystick(
  nx: number,
  ny: number,
  deadzone: number,
  sprintLockEnabled: boolean
) {
  const dz = Math.min(Math.max(deadzone, 0.02), 0.75);
  const mag = Math.hypot(nx, ny);
  if (mag < dz) {
    return { w: false, a: false, s: false, d: false, sprintLocked: false };
  }
  const angle = (Math.atan2(-ny, nx) * 180) / Math.PI;
  const norm = angle < 0 ? angle + 360 : angle;
  const d = norm <= 67.5 || norm >= 292.5;
  const w = norm >= 22.5 && norm <= 157.5;
  const a = norm >= 112.5 && norm <= 247.5;
  const s = norm >= 202.5 && norm <= 337.5;
  const sprintLocked = sprintLockEnabled && w && !s && ny <= -0.9 && Math.abs(nx) <= 0.35;
  return { w, a, s, d, sprintLocked };
}

function makeEl(partial: Partial<ControlElement> & Pick<ControlElement, 'id' | 'type' | 'label' | 'xPercent' | 'yPercent'>): ControlElement {
  return {
    offsetXDp: 0,
    offsetYDp: 0,
    widthDp: 54,
    heightDp: 54,
    opacity: 0.78,
    cornerRadiusDp: 10,
    normalColorHex: '#151D28',
    pressedColorHex: '#10B981',
    borderColorHex: '#334155',
    visibility: 'ALWAYS',
    haptics: true,
    swipeable: false,
    holdMode: true,
    keys: [],
    mouseButton: null,
    ...partial,
  };
}

export const BUILTIN_CONTROL_PROFILES: ControlProfile[] = [
  {
    schemaVersion: 1,
    id: 'default',
    name: 'Default Survival',
    presetTag: 'Default',
    globalScale: 1.0,
    globalOpacity: 0.9,
    joystickDeadzone: 0.18,
    joystickSensitivity: 1.0,
    cameraSensitivity: 1.0,
    cameraSmoothing: 0.25,
    invertY: false,
    gyroAiming: false,
    hapticsStrength: 0.6,
    autoHideSeconds: 0,
    gestures: {
      shortTap: 'Use / Place (Mouse 2)',
      longPress: 'Attack / Break (Mouse 1)',
      twoFingerTap: 'Open Inventory (E)',
    },
    elements: [
      makeEl({ id: 'menu-quick', type: 'QUICK_MENU', label: 'Quick', xPercent: 5, yPercent: 10, widthDp: 52, heightDp: 34, keys: [256] }),
      makeEl({ id: 'btn-chat', type: 'BUTTON', label: 'Chat', xPercent: 43, yPercent: 9, widthDp: 48, heightDp: 32, keys: [84] }),
      makeEl({ id: 'btn-f5', type: 'BUTTON', label: 'F5', xPercent: 50, yPercent: 9, widthDp: 38, heightDp: 32, keys: [294] }),
      makeEl({ id: 'btn-f3', type: 'BUTTON', label: 'F3', xPercent: 56, yPercent: 9, widthDp: 38, heightDp: 32, keys: [292] }),
      makeEl({ id: 'btn-f1', type: 'BUTTON', label: 'F1', xPercent: 62, yPercent: 9, widthDp: 38, heightDp: 32, keys: [290] }),
      makeEl({ id: 'btn-tab', type: 'BUTTON', label: 'Tab', xPercent: 69, yPercent: 9, widthDp: 44, heightDp: 32, keys: [258] }),
      makeEl({ id: 'btn-shot', type: 'BUTTON', label: 'F2', xPercent: 76, yPercent: 9, widthDp: 38, heightDp: 32, keys: [291] }),
      makeEl({ id: 'btn-esc', type: 'BUTTON', label: 'Esc', xPercent: 94, yPercent: 10, widthDp: 48, heightDp: 34, keys: [256] }),
      makeEl({ id: 'joy-move', type: 'JOYSTICK', label: 'Move', xPercent: 13, yPercent: 68, widthDp: 124, heightDp: 124, cornerRadiusDp: 999, sprintLock: true, visibility: 'IN_GAME' }),
      makeEl({ id: 'pad-look', type: 'LOOK_PAD', label: 'Camera Look', xPercent: 64, yPercent: 42, widthDp: 170, heightDp: 112, opacity: 0.25, borderColorHex: '#475569', visibility: 'IN_GAME' }),
      makeEl({ id: 'btn-sprint', type: 'TOGGLE', label: 'Sprint', xPercent: 13, yPercent: 39, widthDp: 56, heightDp: 34, keys: [341], visibility: 'IN_GAME' }),
      makeEl({ id: 'btn-drop', type: 'BUTTON', label: 'Drop', xPercent: 25, yPercent: 78, widthDp: 46, heightDp: 42, keys: [81], visibility: 'IN_GAME' }),
      makeEl({ id: 'btn-swap', type: 'BUTTON', label: 'Swap', xPercent: 25, yPercent: 62, widthDp: 46, heightDp: 42, keys: [70], visibility: 'IN_GAME' }),
      makeEl({ id: 'btn-attack', type: 'BUTTON', label: 'ATK', xPercent: 90, yPercent: 52, widthDp: 60, heightDp: 60, mouseButton: 0, normalColorHex: '#1F2937', pressedColorHex: '#EF4444' }),
      makeEl({ id: 'btn-use', type: 'BUTTON', label: 'USE', xPercent: 79, yPercent: 58, widthDp: 54, heightDp: 54, mouseButton: 1 }),
      makeEl({ id: 'btn-jump', type: 'BUTTON', label: 'Jump', xPercent: 89, yPercent: 76, widthDp: 62, heightDp: 62, keys: [32] }),
      makeEl({ id: 'btn-sneak', type: 'TOGGLE', label: 'Sneak', xPercent: 78, yPercent: 79, widthDp: 52, heightDp: 52, keys: [340] }),
      makeEl({ id: 'btn-inv', type: 'BUTTON', label: 'INV', xPercent: 69, yPercent: 89, widthDp: 46, heightDp: 38, keys: [69] }),
      makeEl({ id: 'btn-scroll-l', type: 'SCROLL_UP', label: '<', xPercent: 28, yPercent: 90, widthDp: 30, heightDp: 36 }),
      makeEl({ id: 'hotbar-main', type: 'HOTBAR', label: 'Hotbar 1-9', xPercent: 48, yPercent: 90, widthDp: 252, heightDp: 38, cornerRadiusDp: 6 }),
      makeEl({ id: 'btn-scroll-r', type: 'SCROLL_DOWN', label: '>', xPercent: 65, yPercent: 90, widthDp: 30, heightDp: 36 }),
    ],
  },
  {
    schemaVersion: 1,
    id: 'pvp',
    name: 'Crystal & Sword PvP',
    presetTag: 'PvP',
    globalScale: 1.05,
    globalOpacity: 0.85,
    joystickDeadzone: 0.12,
    joystickSensitivity: 1.25,
    cameraSensitivity: 1.45,
    cameraSmoothing: 0.08,
    invertY: false,
    gyroAiming: false,
    hapticsStrength: 0.4,
    autoHideSeconds: 0,
    gestures: {
      shortTap: 'Attack / Hit (Mouse 1)',
      longPress: 'Use / Shield (Mouse 2)',
      twoFingerTap: 'Disabled',
    },
    elements: [
      makeEl({ id: 'pvp-joy', type: 'JOYSTICK', label: 'Move', xPercent: 12, yPercent: 70, widthDp: 118, heightDp: 118, cornerRadiusDp: 999, sprintLock: true }),
      makeEl({ id: 'pvp-atk', type: 'BUTTON', label: 'LMB', xPercent: 89, yPercent: 48, widthDp: 70, heightDp: 70, mouseButton: 0, pressedColorHex: '#EF4444' }),
      makeEl({ id: 'pvp-use', type: 'BUTTON', label: 'RMB', xPercent: 77, yPercent: 52, widthDp: 62, heightDp: 62, mouseButton: 1 }),
      makeEl({ id: 'pvp-jump', type: 'BUTTON', label: 'Jump', xPercent: 89, yPercent: 76, widthDp: 66, heightDp: 62, keys: [32] }),
      makeEl({ id: 'pvp-sprint', type: 'TOGGLE', label: 'Sprint', xPercent: 12, yPercent: 40, widthDp: 56, heightDp: 36, keys: [341] }),
      makeEl({ id: 'pvp-dropstack', type: 'COMBO', label: 'Ctrl+Q', xPercent: 25, yPercent: 70, widthDp: 54, heightDp: 40, keys: [341, 81] }),
      makeEl({ id: 'pvp-f3b', type: 'COMBO', label: 'Hitbox', xPercent: 56, yPercent: 9, widthDp: 56, heightDp: 32, keys: [292, 66] }),
      makeEl({ id: 'pvp-swap', type: 'BUTTON', label: 'Offhand', xPercent: 77, yPercent: 77, widthDp: 56, heightDp: 46, keys: [70] }),
      makeEl({ id: 'pvp-inv', type: 'BUTTON', label: 'INV', xPercent: 68, yPercent: 90, widthDp: 46, heightDp: 38, keys: [69] }),
      makeEl({ id: 'pvp-hotbar', type: 'HOTBAR', label: 'Hotbar 1-9', xPercent: 46, yPercent: 90, widthDp: 252, heightDp: 38 }),
    ],
  },
  {
    schemaVersion: 1,
    id: 'lefthanded',
    name: 'Left-Handed Mirror',
    presetTag: 'Left-handed',
    globalScale: 1.0,
    globalOpacity: 0.88,
    joystickDeadzone: 0.18,
    joystickSensitivity: 1.0,
    cameraSensitivity: 1.0,
    cameraSmoothing: 0.25,
    invertY: false,
    gyroAiming: false,
    hapticsStrength: 0.6,
    autoHideSeconds: 0,
    gestures: {
      shortTap: 'Use / Place (Mouse 2)',
      longPress: 'Attack / Break (Mouse 1)',
      twoFingerTap: 'Open Inventory (E)',
    },
    elements: [
      makeEl({ id: 'lh-joy', type: 'JOYSTICK', label: 'Move', xPercent: 86, yPercent: 68, widthDp: 124, heightDp: 124, cornerRadiusDp: 999, sprintLock: true }),
      makeEl({ id: 'lh-atk', type: 'BUTTON', label: 'ATK', xPercent: 10, yPercent: 52, widthDp: 60, heightDp: 60, mouseButton: 0 }),
      makeEl({ id: 'lh-use', type: 'BUTTON', label: 'USE', xPercent: 21, yPercent: 58, widthDp: 54, heightDp: 54, mouseButton: 1 }),
      makeEl({ id: 'lh-jump', type: 'BUTTON', label: 'Jump', xPercent: 11, yPercent: 76, widthDp: 62, heightDp: 62, keys: [32] }),
      makeEl({ id: 'lh-sneak', type: 'TOGGLE', label: 'Sneak', xPercent: 22, yPercent: 79, widthDp: 52, heightDp: 52, keys: [340] }),
      makeEl({ id: 'lh-chat', type: 'BUTTON', label: 'Chat', xPercent: 48, yPercent: 9, widthDp: 48, heightDp: 32, keys: [84] }),
      makeEl({ id: 'lh-esc', type: 'BUTTON', label: 'Esc', xPercent: 6, yPercent: 10, widthDp: 48, heightDp: 34, keys: [256] }),
      makeEl({ id: 'lh-hotbar', type: 'HOTBAR', label: 'Hotbar 1-9', xPercent: 50, yPercent: 90, widthDp: 252, heightDp: 38 }),
    ],
  },
  {
    schemaVersion: 1,
    id: 'minimal',
    name: 'Minimalist Exploration',
    presetTag: 'Minimal',
    globalScale: 0.92,
    globalOpacity: 0.55,
    joystickDeadzone: 0.2,
    joystickSensitivity: 1.0,
    cameraSensitivity: 0.95,
    cameraSmoothing: 0.3,
    invertY: false,
    gyroAiming: false,
    hapticsStrength: 0.3,
    autoHideSeconds: 8,
    gestures: {
      shortTap: 'Use / Place (Mouse 2)',
      longPress: 'Attack / Break (Mouse 1)',
      twoFingerTap: 'Open Inventory (E)',
    },
    elements: [
      makeEl({ id: 'min-joy', type: 'JOYSTICK', label: 'Move', xPercent: 12, yPercent: 74, widthDp: 108, heightDp: 108, cornerRadiusDp: 999, opacity: 0.45 }),
      makeEl({ id: 'min-jump', type: 'BUTTON', label: 'Jump', xPercent: 89, yPercent: 78, widthDp: 58, heightDp: 58, keys: [32], opacity: 0.45 }),
      makeEl({ id: 'min-menu', type: 'QUICK_MENU', label: 'Menu', xPercent: 5, yPercent: 10, widthDp: 46, heightDp: 30, keys: [256], opacity: 0.45 }),
      makeEl({ id: 'min-hotbar', type: 'HOTBAR', label: 'Hotbar 1-9', xPercent: 50, yPercent: 91, widthDp: 230, heightDp: 34, opacity: 0.5 }),
    ],
  },
  {
    schemaVersion: 1,
    id: 'tablet',
    name: 'Tablet Building',
    presetTag: 'Tablet',
    globalScale: 1.2,
    globalOpacity: 0.82,
    joystickDeadzone: 0.16,
    joystickSensitivity: 1.0,
    cameraSensitivity: 1.1,
    cameraSmoothing: 0.2,
    invertY: false,
    gyroAiming: false,
    hapticsStrength: 0.5,
    autoHideSeconds: 0,
    gestures: {
      shortTap: 'Use / Place (Mouse 2)',
      longPress: 'Attack / Break (Mouse 1)',
      twoFingerTap: 'Pick Block (Mouse 3)',
    },
    elements: [
      makeEl({ id: 'tab-dpad', type: 'DPAD', label: 'D-Pad', xPercent: 12, yPercent: 68, widthDp: 118, heightDp: 118 }),
      makeEl({ id: 'tab-cmd', type: 'COMMAND', label: '/gm c', xPercent: 34, yPercent: 9, widthDp: 56, heightDp: 32, commandText: '/gamemode creative' }),
      makeEl({ id: 'tab-day', type: 'COMMAND', label: '/day', xPercent: 43, yPercent: 9, widthDp: 48, heightDp: 32, commandText: '/time set day' }),
      makeEl({ id: 'tab-pick', type: 'BUTTON', label: 'Pick', xPercent: 78, yPercent: 38, widthDp: 52, heightDp: 44, mouseButton: 2 }),
      makeEl({ id: 'tab-atk', type: 'BUTTON', label: 'Break', xPercent: 90, yPercent: 52, widthDp: 58, heightDp: 58, mouseButton: 0 }),
      makeEl({ id: 'tab-use', type: 'BUTTON', label: 'Place', xPercent: 78, yPercent: 58, widthDp: 58, heightDp: 58, mouseButton: 1 }),
      makeEl({ id: 'tab-jump', type: 'BUTTON', label: 'Up', xPercent: 90, yPercent: 76, widthDp: 58, heightDp: 58, keys: [32] }),
      makeEl({ id: 'tab-sneak', type: 'BUTTON', label: 'Down', xPercent: 78, yPercent: 79, widthDp: 54, heightDp: 52, keys: [340] }),
      makeEl({ id: 'tab-hotbar', type: 'HOTBAR', label: 'Hotbar 1-9', xPercent: 48, yPercent: 90, widthDp: 270, heightDp: 40 }),
    ],
  },
  {
    schemaVersion: 1,
    id: 'gamepad_style',
    name: 'Gamepad Touch Layout',
    presetTag: 'Gamepad-style',
    globalScale: 1.0,
    globalOpacity: 0.85,
    joystickDeadzone: 0.16,
    joystickSensitivity: 1.05,
    cameraSensitivity: 1.2,
    cameraSmoothing: 0.2,
    invertY: false,
    gyroAiming: false,
    hapticsStrength: 0.7,
    autoHideSeconds: 0,
    gestures: {
      shortTap: 'Disabled',
      longPress: 'Disabled',
      twoFingerTap: 'Open Inventory (E)',
    },
    elements: [
      makeEl({ id: 'gp-l2', type: 'BUTTON', label: 'LT', xPercent: 10, yPercent: 18, widthDp: 68, heightDp: 38, mouseButton: 1 }),
      makeEl({ id: 'gp-l1', type: 'SCROLL_UP', label: 'LB', xPercent: 21, yPercent: 18, widthDp: 56, heightDp: 32 }),
      makeEl({ id: 'gp-r1', type: 'SCROLL_DOWN', label: 'RB', xPercent: 79, yPercent: 18, widthDp: 56, heightDp: 32 }),
      makeEl({ id: 'gp-r2', type: 'BUTTON', label: 'RT', xPercent: 90, yPercent: 18, widthDp: 68, heightDp: 38, mouseButton: 0 }),
      makeEl({ id: 'gp-joy', type: 'JOYSTICK', label: 'L-Stick', xPercent: 14, yPercent: 64, widthDp: 118, heightDp: 118, cornerRadiusDp: 999 }),
      makeEl({ id: 'gp-a', type: 'BUTTON', label: 'A', xPercent: 86, yPercent: 77, widthDp: 48, heightDp: 48, cornerRadiusDp: 999, keys: [32] }),
      makeEl({ id: 'gp-b', type: 'TOGGLE', label: 'B', xPercent: 93, yPercent: 64, widthDp: 48, heightDp: 48, cornerRadiusDp: 999, keys: [340] }),
      makeEl({ id: 'gp-x', type: 'BUTTON', label: 'X', xPercent: 79, yPercent: 64, widthDp: 48, heightDp: 48, cornerRadiusDp: 999, keys: [69] }),
      makeEl({ id: 'gp-y', type: 'BUTTON', label: 'Y', xPercent: 86, yPercent: 51, widthDp: 48, heightDp: 48, cornerRadiusDp: 999, keys: [81] }),
      makeEl({ id: 'gp-hotbar', type: 'HOTBAR', label: 'Hotbar 1-9', xPercent: 50, yPercent: 90, widthDp: 244, heightDp: 36 }),
    ],
  },
];

export const DEFAULT_GAMEPAD_MAPPING: GamepadMapping = {
  controllerType: 'xbox',
  leftDeadzone: 0.16,
  rightDeadzone: 0.14,
  lookSensitivity: 1.25,
  invertY: false,
  virtualCursorInMenus: true,
  cursorSpeed: 1.4,
  bindings: {
    'Left Stick': 'Move (WASD)',
    'Right Stick': 'Look / Virtual Cursor',
    'RT (Right Trigger)': 'Attack / Destroy (Mouse 1)',
    'LT (Left Trigger)': 'Use / Place (Mouse 2)',
    'RB (Right Bumper)': 'Hotbar Next (Scroll Down)',
    'LB (Left Bumper)': 'Hotbar Prev (Scroll Up)',
    'A / Cross': 'Jump (Space)',
    'B / Circle': 'Drop Item (Q)',
    'X / Square': 'Crafting / Inventory (E)',
    'Y / Triangle': 'Swap Offhand (F)',
    'L3 (Left Stick Click)': 'Sprint (Left Ctrl)',
    'R3 (Right Stick Click)': 'Sneak Toggle (Left Shift)',
    'D-Pad Up': 'Perspective (F5)',
    'D-Pad Right': 'Open Chat (T)',
    'D-Pad Left': 'Player List (Tab)',
    'D-Pad Down': 'Debug Overlay (F3)',
    'Start / Options': 'Pause Menu (Escape)',
  },
};

/**
 * Validates and imports either a ChiraLaunch versioned ControlProfile JSON
 * OR a PojavLauncher-compatible control layout JSON (`mControlDataList`).
 */
export function importControlProfileJson(raw: string): { profile: ControlProfile; format: 'chiralaunch' | 'pojav' } {
  const parsed = JSON.parse(raw);
  if (!parsed || typeof parsed !== 'object') {
    throw new Error('JSON root must be an object.');
  }

  // PojavLauncher format detection
  if (Array.isArray(parsed.mControlDataList)) {
    const mapped: ControlElement[] = parsed.mControlDataList.slice(0, 64).map((btn: Record<string, unknown>, idx: number) => {
      const codes = Array.isArray(btn.keycodes)
        ? (btn.keycodes as unknown[]).map(Number).filter((n) => Number.isFinite(n) && n !== 0)
        : [];
      let mouseButton: number | null = null;
      const keys: number[] = [];
      for (const code of codes) {
        if (code === -1) mouseButton = 0; // Pojav LWJGL_MOUSE_LEFT
        else if (code === -2) mouseButton = 1; // Pojav LWJGL_MOUSE_RIGHT
        else if (code === -3) mouseButton = 2; // Pojav LWJGL_MOUSE_MIDDLE
        else if (code > 0) keys.push(code);
      }
      const rawX = typeof btn.dynamicX === 'string' ? parseFloat(btn.dynamicX) : Number(btn.x ?? 50);
      const rawY = typeof btn.dynamicY === 'string' ? parseFloat(btn.dynamicY) : Number(btn.y ?? 50);
      const xPct = Number.isFinite(rawX) ? Math.min(Math.max(rawX > 1 ? rawX : rawX * 100, 4), 96) : 50;
      const yPct = Number.isFinite(rawY) ? Math.min(Math.max(rawY > 1 ? rawY : rawY * 100, 6), 94) : 50;
      const isToggle = Boolean(btn.isToggle);
      const inGame = btn.displayInGame !== false;
      const inMenu = btn.displayInMenu !== false;
      return makeEl({
        id: `pojav-${idx}-${Date.now()}`,
        type: isToggle ? 'TOGGLE' : keys.length > 1 ? 'COMBO' : 'BUTTON',
        label: typeof btn.name === 'string' && btn.name.trim() ? btn.name.slice(0, 12) : `Key ${idx + 1}`,
        xPercent: Math.round(xPct * 10) / 10,
        yPercent: Math.round(yPct * 10) / 10,
        widthDp: Math.min(Math.max(Number(btn.width) || 52, 28), 220),
        heightDp: Math.min(Math.max(Number(btn.height) || 52, 28), 220),
        opacity: Math.min(Math.max(Number(btn.opacity) || 0.78, 0.15), 1),
        cornerRadiusDp: Math.min(Math.max(Number(btn.cornerRadius) || 10, 0), 999),
        swipeable: Boolean(btn.isSwipeable),
        visibility: inGame && inMenu ? 'ALWAYS' : inGame ? 'IN_GAME' : 'IN_MENU',
        keys: keys.slice(0, 4),
        mouseButton,
      });
    });

    const profile: ControlProfile = {
      ...BUILTIN_CONTROL_PROFILES[0],
      id: `imported-pojav-${Date.now().toString(36)}`,
      name: typeof parsed.name === 'string' ? `${parsed.name} (Pojav)` : 'Imported Pojav Layout',
      presetTag: 'Imported',
      elements: mapped.length > 0 ? mapped : BUILTIN_CONTROL_PROFILES[0].elements,
    };
    return { profile, format: 'pojav' };
  }

  // ChiraLaunch versioned schema
  if (typeof parsed.schemaVersion === 'number' && Array.isArray(parsed.elements)) {
    const profile: ControlProfile = {
      ...BUILTIN_CONTROL_PROFILES[0],
      ...parsed,
      schemaVersion: 1,
      id: typeof parsed.id === 'string' && parsed.id.trim() ? parsed.id : `imported-${Date.now().toString(36)}`,
      name: typeof parsed.name === 'string' && parsed.name.trim() ? parsed.name : 'Imported Profile',
      globalScale: Math.min(Math.max(Number(parsed.globalScale) || 1, 0.5), 2.0),
      globalOpacity: Math.min(Math.max(Number(parsed.globalOpacity) || 0.9, 0.15), 1.0),
      joystickDeadzone: Math.min(Math.max(Number(parsed.joystickDeadzone) || 0.18, 0.05), 0.7),
      elements: parsed.elements.length > 0 ? parsed.elements : BUILTIN_CONTROL_PROFILES[0].elements,
    };
    return { profile, format: 'chiralaunch' };
  }

  throw new Error('Unrecognized control layout JSON. Provide a ChiraLaunch (schemaVersion) or PojavLauncher (mControlDataList) JSON file.');
}
