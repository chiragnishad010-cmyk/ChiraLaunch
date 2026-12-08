import { useMemo, useRef, useState } from 'react';
import {
  Copy,
  Download,
  Eye,
  Gamepad2,
  Grid3X3,
  Play,
  Plus,
  Redo2,
  Sliders,
  Trash2,
  Undo2,
  Upload,
  Wrench,
} from 'lucide-react';
import type {
  ControlElement,
  ControlElementType,
  ControlProfile,
  GamepadMapping,
  VisibilityRule,
} from '../types';
import {
  DEFAULT_GAMEPAD_MAPPING,
  GLFW_KEYS,
  MOUSE_BUTTONS,
  evaluateJoystick,
  importControlProfileJson,
  keyCodeToName,
} from '../lib/controlsData';

interface ControlsStudioViewProps {
  profiles: ControlProfile[];
  activeProfileId: string;
  onSelectProfile: (id: string) => void;
  onSaveProfile: (profile: ControlProfile) => void;
  onAddProfile: (profile: ControlProfile) => void;
  onDeleteProfile: (id: string) => void;
  onLogInput: (message: string) => void;
}

const ELEMENT_TYPES: Array<{ type: ControlElementType; label: string; defaultW: number; defaultH: number }> = [
  { type: 'BUTTON', label: 'Button', defaultW: 54, defaultH: 54 },
  { type: 'COMBO', label: 'Multi-key Combo', defaultW: 62, defaultH: 40 },
  { type: 'TOGGLE', label: 'Toggle Button', defaultW: 54, defaultH: 48 },
  { type: 'JOYSTICK', label: 'Joystick', defaultW: 120, defaultH: 120 },
  { type: 'LOOK_PAD', label: 'Look Pad', defaultW: 160, defaultH: 100 },
  { type: 'SCROLL_UP', label: 'Scroll Up', defaultW: 36, defaultH: 36 },
  { type: 'SCROLL_DOWN', label: 'Scroll Down', defaultW: 36, defaultH: 36 },
  { type: 'COMMAND', label: 'Send Command', defaultW: 64, defaultH: 34 },
  { type: 'HOTBAR', label: 'Hotbar 1-9', defaultW: 252, defaultH: 38 },
  { type: 'DPAD', label: 'D-Pad', defaultW: 112, defaultH: 112 },
  { type: 'QUICK_MENU', label: 'Quick Menu', defaultW: 54, defaultH: 34 },
];

const POJAV_SAMPLE = JSON.stringify(
  {
    name: 'Pojav PvP Sample',
    mControlDataList: [
      { name: 'PRI', dynamicX: 88, dynamicY: 50, width: 64, height: 64, keycodes: [-1], opacity: 0.85, displayInGame: true, displayInMenu: false },
      { name: 'SEC', dynamicX: 76, dynamicY: 56, width: 58, height: 58, keycodes: [-2], opacity: 0.85, displayInGame: true, displayInMenu: false },
      { name: 'JUMP', dynamicX: 88, dynamicY: 78, width: 62, height: 62, keycodes: [32], opacity: 0.85 },
      { name: 'SNEAK', dynamicX: 76, dynamicY: 80, width: 54, height: 54, keycodes: [340], isToggle: true, opacity: 0.8 },
      { name: 'F3+B', dynamicX: 52, dynamicY: 12, width: 56, height: 34, keycodes: [292, 66], opacity: 0.75 },
    ],
  },
  null,
  2
);

export function ControlsStudioView({
  profiles,
  activeProfileId,
  onSelectProfile,
  onSaveProfile,
  onAddProfile,
  onDeleteProfile,
  onLogInput,
}: ControlsStudioViewProps) {
  const profile = profiles.find((p) => p.id === activeProfileId) ?? profiles[0];

  const [subTab, setSubTab] = useState<'editor' | 'global' | 'gamepad'>('editor');
  const [mode, setMode] = useState<'edit' | 'test'>('edit');
  const [inMenuPreview, setInMenuPreview] = useState(false);
  const [snapGrid, setSnapGrid] = useState(true);
  const [selectedElId, setSelectedElId] = useState<string | null>(profile.elements[0]?.id ?? null);
  const [keySearch, setKeySearch] = useState('');
  const [notice, setNotice] = useState<string | null>(null);

  // Undo / Redo stacks per active edit session
  const [undoStack, setUndoStack] = useState<ControlProfile[]>([]);
  const [redoStack, setRedoStack] = useState<ControlProfile[]>([]);

  // Test mode interactive state
  const [pressedIds, setPressedIds] = useState<Set<string>>(new Set());
  const [toggledIds, setToggledIds] = useState<Set<string>>(new Set());
  const [activeSlot, setActiveSlot] = useState(1);
  const [joyKnob, setJoyKnob] = useState<{ x: number; y: number }>({ x: 0, y: 0 });
  const [joyState, setJoyState] = useState({ w: false, a: false, s: false, d: false, sprintLocked: false });
  const [virtualCursor, setVirtualCursor] = useState({ x: 50, y: 50 });
  const [recentEvents, setRecentEvents] = useState<string[]>([
    'Ready — switch to Test Mode and tap any button or drag the joystick.',
  ]);
  const [quickMenuOpen, setQuickMenuOpen] = useState(false);

  // Gamepad mapping state
  const [gamepad, setGamepad] = useState<GamepadMapping>(DEFAULT_GAMEPAD_MAPPING);

  const canvasRef = useRef<HTMLDivElement>(null);
  const dragRef = useRef<{ id: string; startX: number; startY: number; origXPct: number; origYPct: number } | null>(null);
  const joyDragRef = useRef<{ el: ControlElement; rect: DOMRect } | null>(null);
  const fileImportRef = useRef<HTMLInputElement>(null);

  const selectedEl = profile.elements.find((e) => e.id === selectedElId) ?? null;

  const filteredKeys = useMemo(() => {
    const q = keySearch.trim().toLowerCase();
    if (!q) return GLFW_KEYS.slice(0, 48);
    return GLFW_KEYS.filter(
      (k) => k.label.toLowerCase().includes(q) || String(k.code).includes(q)
    ).slice(0, 48);
  }, [keySearch]);

  function pushEvent(evt: string) {
    setRecentEvents((prev) => [evt, ...prev].slice(0, 8));
    onLogInput(evt);
  }

  function mutateProfile(next: ControlProfile, recordHistory = true) {
    if (recordHistory) {
      setUndoStack((prev) => [...prev.slice(-24), profile]);
      setRedoStack([]);
    }
    onSaveProfile(next);
  }

  function handleUndo() {
    if (undoStack.length === 0) return;
    const prev = undoStack[undoStack.length - 1];
    setUndoStack((s) => s.slice(0, -1));
    setRedoStack((r) => [...r, profile]);
    onSaveProfile(prev);
  }

  function handleRedo() {
    if (redoStack.length === 0) return;
    const next = redoStack[redoStack.length - 1];
    setRedoStack((r) => r.slice(0, -1));
    setUndoStack((s) => [...s, profile]);
    onSaveProfile(next);
  }

  function updateElement(id: string, patch: Partial<ControlElement>, recordHistory = true) {
    mutateProfile(
      {
        ...profile,
        elements: profile.elements.map((el) => (el.id === id ? { ...el, ...patch } : el)),
      },
      recordHistory
    );
  }

  function addElement(type: ControlElementType) {
    const spec = ELEMENT_TYPES.find((t) => t.type === type) ?? ELEMENT_TYPES[0];
    const id = `${type.toLowerCase()}-${Date.now().toString(36)}`;
    const created: ControlElement = {
      id,
      type,
      label: spec.label.split(' ')[0],
      xPercent: 50,
      yPercent: 50,
      offsetXDp: 0,
      offsetYDp: 0,
      widthDp: spec.defaultW,
      heightDp: spec.defaultH,
      opacity: 0.8,
      cornerRadiusDp: type === 'JOYSTICK' ? 999 : 10,
      normalColorHex: '#151D28',
      pressedColorHex: '#10B981',
      borderColorHex: '#334155',
      visibility: 'ALWAYS',
      haptics: true,
      swipeable: false,
      holdMode: true,
      keys: type === 'BUTTON' || type === 'TOGGLE' ? [71] : type === 'COMBO' ? [341, 81] : [],
      mouseButton: null,
      sprintLock: type === 'JOYSTICK',
      commandText: type === 'COMMAND' ? '/gamemode survival' : '',
    };
    mutateProfile({ ...profile, elements: [...profile.elements, created] });
    setSelectedElId(id);
    setMode('edit');
  }

  function duplicateSelected() {
    if (!selectedEl) return;
    const copy: ControlElement = {
      ...selectedEl,
      id: `${selectedEl.type.toLowerCase()}-${Date.now().toString(36)}`,
      label: `${selectedEl.label} 2`,
      xPercent: Math.min(94, selectedEl.xPercent + 4),
      yPercent: Math.min(92, selectedEl.yPercent + 4),
    };
    mutateProfile({ ...profile, elements: [...profile.elements, copy] });
    setSelectedElId(copy.id);
  }

  function deleteSelected() {
    if (!selectedEl) return;
    mutateProfile({
      ...profile,
      elements: profile.elements.filter((e) => e.id !== selectedEl.id),
    });
    setSelectedElId(null);
  }

  function handleCanvasPointerMove(e: React.PointerEvent) {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const rect = canvas.getBoundingClientRect();

    if (mode === 'edit' && dragRef.current) {
      const dx = ((e.clientX - dragRef.current.startX) / rect.width) * 100;
      const dy = ((e.clientY - dragRef.current.startY) / rect.height) * 100;
      let nextX = Math.min(96, Math.max(4, dragRef.current.origXPct + dx));
      let nextY = Math.min(94, Math.max(6, dragRef.current.origYPct + dy));
      if (snapGrid) {
        nextX = Math.round(nextX / 2) * 2;
        nextY = Math.round(nextY / 2) * 2;
      } else {
        nextX = Math.round(nextX * 10) / 10;
        nextY = Math.round(nextY * 10) / 10;
      }
      updateElement(dragRef.current.id, { xPercent: nextX, yPercent: nextY }, false);
    }

    if (mode === 'test' && joyDragRef.current) {
      const { el, rect: jRect } = joyDragRef.current;
      const r = jRect.width / 2;
      const cx = jRect.left + r;
      const cy = jRect.top + r;
      const dx = e.clientX - cx;
      const dy = e.clientY - cy;
      const dist = Math.hypot(dx, dy);
      const scale = dist > r ? r / dist : 1;
      const nx = (dx * scale) / r;
      const ny = (dy * scale) / r;
      setJoyKnob({ x: nx, y: ny });
      const next = evaluateJoystick(nx, ny, profile.joystickDeadzone, Boolean(el.sprintLock));
      if (
        next.w !== joyState.w ||
        next.a !== joyState.a ||
        next.s !== joyState.s ||
        next.d !== joyState.d ||
        next.sprintLocked !== joyState.sprintLocked
      ) {
        setJoyState(next);
        const dirs = [
          next.w && 'W(87)',
          next.a && 'A(65)',
          next.s && 'S(83)',
          next.d && 'D(68)',
          next.sprintLocked && 'SPRINT_LOCK(341)',
        ].filter(Boolean);
        pushEvent(dirs.length ? `sendKey -> ${dirs.join(' + ')}` : 'sendKey -> IDLE (released WASD)');
      }
    }

    if (mode === 'test' && inMenuPreview) {
      const cx = Math.min(100, Math.max(0, ((e.clientX - rect.left) / rect.width) * 100));
      const cy = Math.min(100, Math.max(0, ((e.clientY - rect.top) / rect.height) * 100));
      setVirtualCursor({ x: cx, y: cy });
    }
  }

  function handleCanvasPointerUp() {
    dragRef.current = null;
    if (joyDragRef.current) {
      joyDragRef.current = null;
      setJoyKnob({ x: 0, y: 0 });
      if (joyState.w || joyState.a || joyState.s || joyState.d || joyState.sprintLocked) {
        setJoyState({ w: false, a: false, s: false, d: false, sprintLocked: false });
        pushEvent('sendKey -> RELEASE WASD');
      }
    }
    if (pressedIds.size > 0) {
      for (const id of pressedIds) {
        const el = profile.elements.find((item) => item.id === id);
        if (el && el.type === 'COMBO' && el.keys.length > 0) {
          pushEvent(`sendKey LIFO RELEASE [${[...el.keys].reverse().map(keyCodeToName).join(', ')}]`);
        } else if (el && el.mouseButton !== null) {
          pushEvent(`sendMouseButton(btn=${el.mouseButton}, action=RELEASE)`);
        } else if (el && el.keys.length > 0 && el.type === 'BUTTON') {
          pushEvent(`sendKey(glfw=${el.keys[0]} [${keyCodeToName(el.keys[0])}], action=RELEASE)`);
        }
      }
      setPressedIds(new Set());
    }
  }

  function handleElementPointerDown(e: React.PointerEvent, el: ControlElement) {
    e.stopPropagation();
    if (mode === 'edit') {
      setSelectedElId(el.id);
      setUndoStack((prev) => [...prev.slice(-24), profile]);
      setRedoStack([]);
      dragRef.current = {
        id: el.id,
        startX: e.clientX,
        startY: e.clientY,
        origXPct: el.xPercent,
        origYPct: el.yPercent,
      };
      return;
    }

    // Live Test Mode dispatch
    if (el.type === 'JOYSTICK') {
      const targetRect = (e.currentTarget as HTMLElement).getBoundingClientRect();
      joyDragRef.current = { el, rect: targetRect };
      return;
    }
    if (el.type === 'QUICK_MENU') {
      setQuickMenuOpen((v) => !v);
      pushEvent('QuickMenu -> toggled floating actions');
      return;
    }
    if (el.type === 'TOGGLE') {
      setToggledIds((prev) => {
        const next = new Set(prev);
        const nowOn = !next.has(el.id);
        if (nowOn) next.add(el.id);
        else next.delete(el.id);
        const k = el.keys[0] ?? 0;
        pushEvent(`sendKey(glfw=${k} [${keyCodeToName(k)}], action=${nowOn ? 'PRESS (LOCKED)' : 'RELEASE'})`);
        return next;
      });
      return;
    }
    if (el.type === 'SCROLL_UP') {
      setActiveSlot((s) => (s <= 1 ? 9 : s - 1));
      pushEvent('sendScroll(dx=0, dy=+1.0)');
      return;
    }
    if (el.type === 'SCROLL_DOWN') {
      setActiveSlot((s) => (s >= 9 ? 1 : s + 1));
      pushEvent('sendScroll(dx=0, dy=-1.0)');
      return;
    }
    if (el.type === 'COMMAND') {
      pushEvent(`sendChar -> "${el.commandText || '/help'}" + ENTER(257)`);
      return;
    }
    if (el.type === 'LOOK_PAD') {
      pushEvent(`sendCursorPos(sens=${profile.cameraSensitivity.toFixed(2)}, invertY=${profile.invertY})`);
      return;
    }

    setPressedIds((prev) => new Set(prev).add(el.id));
    if (el.mouseButton !== null) {
      pushEvent(`sendMouseButton(btn=${el.mouseButton}, action=PRESS)`);
    } else if (el.type === 'COMBO' && el.keys.length > 0) {
      pushEvent(`sendKey COMBO PRESS [${el.keys.map(keyCodeToName).join(' + ')}]`);
    } else if (el.keys.length > 0) {
      pushEvent(`sendKey(glfw=${el.keys[0]} [${keyCodeToName(el.keys[0])}], action=PRESS)`);
    }
  }

  function handleExportProfile() {
    const blob = new Blob([JSON.stringify(profile, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${profile.id}.chiracontrols.json`;
    a.click();
    URL.revokeObjectURL(url);
    setNotice(`Exported ${profile.id}.chiracontrols.json (schemaVersion: ${profile.schemaVersion}).`);
  }

  async function handleFileImport(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const text = await file.text();
      const { profile: imported, format } = importControlProfileJson(text);
      onAddProfile(imported);
      onSelectProfile(imported.id);
      setNotice(
        `Imported "${imported.name}" (${imported.elements.length} controls) from ${
          format === 'pojav' ? 'PojavLauncher' : 'ChiraLaunch'
        } JSON.`
      );
    } catch (err) {
      setNotice(err instanceof Error ? err.message : 'Invalid JSON profile. Fell back safely.');
    } finally {
      e.target.value = '';
    }
  }

  function handleImportPojavSample() {
    const { profile: imported } = importControlProfileJson(POJAV_SAMPLE);
    onAddProfile(imported);
    onSelectProfile(imported.id);
    setNotice(`Imported PojavLauncher sample layout (${imported.elements.length} mapped controls).`);
  }

  function toggleComboKey(code: number) {
    if (!selectedEl) return;
    if (selectedEl.type === 'COMBO') {
      const exists = selectedEl.keys.includes(code);
      const nextKeys = exists
        ? selectedEl.keys.filter((k) => k !== code)
        : [...selectedEl.keys, code].slice(0, 4);
      updateElement(selectedEl.id, { keys: nextKeys, mouseButton: null });
    } else {
      updateElement(selectedEl.id, { keys: [code], mouseButton: null });
    }
  }

  const visibleElements = profile.elements.filter((el) => {
    if (mode === 'edit') return true;
    if (el.visibility === 'ALWAYS') return true;
    return inMenuPreview ? el.visibility === 'IN_MENU' : el.visibility === 'IN_GAME';
  });

  return (
    <div className="space-y-6">
      {/* Header & Profile Selector */}
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
            Custom Controls Studio
          </h1>
          <p className="text-sm text-slate-500 dark:text-slate-400">
            PojavLauncher-compatible touch layout editor · exported JSON bundles into the Android APK ZIP
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <select
            value={profile.id}
            onChange={(e) => {
              onSelectProfile(e.target.value);
              setUndoStack([]);
              setRedoStack([]);
              setSelectedElId(null);
            }}
            aria-label="Active control profile"
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#111720] text-xs font-medium text-slate-900 dark:text-slate-100"
          >
            {profiles.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name} ({p.presetTag})
              </option>
            ))}
          </select>

          <button
            type="button"
            onClick={() => {
              const created: ControlProfile = {
                ...profile,
                id: `custom-${Date.now().toString(36)}`,
                name: `${profile.name} Copy`,
                presetTag: 'Custom',
              };
              onAddProfile(created);
              onSelectProfile(created.id);
              setNotice(`Created custom profile "${created.name}".`);
            }}
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer whitespace-nowrap"
          >
            Duplicate
          </button>

          <input
            ref={fileImportRef}
            type="file"
            accept=".json"
            onChange={handleFileImport}
            className="hidden"
          />
          <button
            type="button"
            onClick={() => fileImportRef.current?.click()}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer whitespace-nowrap"
          >
            <Upload className="w-3.5 h-3.5" />
            Import JSON
          </button>
          <button
            type="button"
            onClick={handleImportPojavSample}
            className="px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer whitespace-nowrap"
          >
            Test Pojav Import
          </button>
          <button
            type="button"
            onClick={handleExportProfile}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
          >
            <Download className="w-3.5 h-3.5" />
            Export JSON
          </button>
        </div>
      </div>

      {/* Studio sub-tabs */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-1 p-1 rounded-lg bg-slate-200/70 dark:bg-[#111720] border border-slate-200 dark:border-slate-800 text-xs">
          <button
            type="button"
            onClick={() => setSubTab('editor')}
            className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium cursor-pointer ${
              subTab === 'editor'
                ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            <Wrench className="w-3.5 h-3.5" />
            Layout Canvas
          </button>
          <button
            type="button"
            onClick={() => setSubTab('global')}
            className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium cursor-pointer ${
              subTab === 'global'
                ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            <Sliders className="w-3.5 h-3.5" />
            Global & Gestures
          </button>
          <button
            type="button"
            onClick={() => setSubTab('gamepad')}
            className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md font-medium cursor-pointer ${
              subTab === 'gamepad'
                ? 'bg-white dark:bg-slate-800 text-slate-900 dark:text-white'
                : 'text-slate-600 dark:text-slate-400'
            }`}
          >
            <Gamepad2 className="w-3.5 h-3.5" />
            Gamepad & HID
          </button>
        </div>

        {subTab === 'editor' && (
          <div className="flex flex-wrap items-center gap-2 text-xs">
            <div className="flex items-center gap-1 p-0.5 rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
              <button
                type="button"
                onClick={() => setMode('edit')}
                className={`px-3 py-1.5 rounded-md font-medium cursor-pointer ${
                  mode === 'edit'
                    ? 'bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-950'
                    : 'text-slate-600 dark:text-slate-400'
                }`}
              >
                Edit Mode
              </button>
              <button
                type="button"
                onClick={() => setMode('test')}
                className={`inline-flex items-center gap-1 px-3 py-1.5 rounded-md font-medium cursor-pointer ${
                  mode === 'test'
                    ? 'bg-emerald-600 text-white'
                    : 'text-slate-600 dark:text-slate-400'
                }`}
              >
                <Play className="w-3 h-3 fill-current" />
                Test Mode
              </button>
            </div>

            {mode === 'test' ? (
              <button
                type="button"
                onClick={() => setInMenuPreview((v) => !v)}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 cursor-pointer"
              >
                <Eye className="w-3.5 h-3.5" />
                {inMenuPreview ? 'State: In-Menu (Cursor)' : 'State: In-Game (Look)'}
              </button>
            ) : (
              <>
                <button
                  type="button"
                  onClick={() => setSnapGrid((v) => !v)}
                  className={`inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border cursor-pointer ${
                    snapGrid
                      ? 'border-emerald-500 text-emerald-600 dark:text-emerald-400'
                      : 'border-slate-300 dark:border-slate-700 text-slate-500'
                  }`}
                >
                  <Grid3X3 className="w-3.5 h-3.5" />
                  Snap
                </button>
                <button
                  type="button"
                  onClick={handleUndo}
                  disabled={undoStack.length === 0}
                  aria-label="Undo"
                  className="p-1.5 rounded-lg border border-slate-300 dark:border-slate-700 disabled:opacity-40 cursor-pointer"
                >
                  <Undo2 className="w-3.5 h-3.5" />
                </button>
                <button
                  type="button"
                  onClick={handleRedo}
                  disabled={redoStack.length === 0}
                  aria-label="Redo"
                  className="p-1.5 rounded-lg border border-slate-300 dark:border-slate-700 disabled:opacity-40 cursor-pointer"
                >
                  <Redo2 className="w-3.5 h-3.5" />
                </button>
              </>
            )}
          </div>
        )}
      </div>

      {notice && (
        <div className="px-4 py-2 rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] text-xs text-slate-700 dark:text-slate-300 flex justify-between items-center">
          <span>{notice}</span>
          <button type="button" onClick={() => setNotice(null)} className="text-slate-400 cursor-pointer">
            Dismiss
          </button>
        </div>
      )}

      {subTab === 'editor' && (
        <div className="grid grid-cols-1 xl:grid-cols-12 gap-5 items-start">
          {/* Interactive Landscape Phone Overlay Canvas */}
          <div className="xl:col-span-8 space-y-3">
            {/* Add element toolbar */}
            {mode === 'edit' && (
              <div className="flex flex-wrap items-center gap-1.5">
                <span className="text-xs text-slate-500 mr-1">Add:</span>
                {ELEMENT_TYPES.map((t) => (
                  <button
                    key={t.type}
                    type="button"
                    onClick={() => addElement(t.type)}
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-md border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] text-[11px] font-medium text-slate-700 dark:text-slate-300 hover:border-emerald-500 cursor-pointer whitespace-nowrap"
                  >
                    <Plus className="w-3 h-3 text-emerald-500" />
                    {t.label}
                  </button>
                ))}
              </div>
            )}

            <div
              ref={canvasRef}
              onPointerMove={handleCanvasPointerMove}
              onPointerUp={handleCanvasPointerUp}
              onPointerLeave={handleCanvasPointerUp}
              onPointerDown={() => mode === 'edit' && setSelectedElId(null)}
              className={`relative w-full aspect-[16/9] rounded-xl border border-slate-300 dark:border-slate-700 overflow-hidden select-none touch-none ${
                snapGrid && mode === 'edit' ? 'controls-grid-bg' : ''
              } bg-[#0F1722]`}
            >
              {/* Atmospheric minimal game-viewport horizon */}
              <div className="pointer-events-none absolute inset-0 bg-gradient-to-b from-[#1A2D42]/75 via-[#142230]/55 to-[#17281F]/80" />
              {/* Safe-area notch guide */}
              <div className="pointer-events-none absolute left-0 top-1/2 -translate-y-1/2 w-2.5 h-20 rounded-r-full bg-black/70 border-r border-slate-700" />
              <div className="pointer-events-none absolute inset-x-4 inset-y-2 border border-dashed border-slate-500/25 rounded-lg" />
              {/* Center crosshair in In-Game mode */}
              {!inMenuPreview && (
                <div className="pointer-events-none absolute left-1/2 top-1/2 -translate-x-1/2 -translate-y-1/2 text-white/60 font-mono text-lg">
                  +
                </div>
              )}

              {/* Virtual cursor in Test + In-Menu mode */}
              {mode === 'test' && inMenuPreview && (
                <div
                  className="pointer-events-none absolute w-3.5 h-3.5 rounded-full border-2 border-emerald-400 bg-white/80 -translate-x-1/2 -translate-y-1/2 z-30"
                  style={{ left: `${virtualCursor.x}%`, top: `${virtualCursor.y}%` }}
                />
              )}

              {/* Collapsible floating quick menu in test mode */}
              {mode === 'test' && quickMenuOpen && (
                <div className="absolute left-3 top-14 z-30 rounded-lg border border-slate-700 bg-[#0B0F14]/95 p-2 text-[11px] text-slate-200 space-y-1 w-40">
                  <button
                    type="button"
                    onClick={() => pushEvent('IME -> Raised Android soft keyboard')}
                    className="w-full text-left px-2 py-1 rounded hover:bg-slate-800 cursor-pointer"
                  >
                    Open keyboard
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setInMenuPreview((v) => !v);
                      setQuickMenuOpen(false);
                    }}
                    className="w-full text-left px-2 py-1 rounded hover:bg-slate-800 cursor-pointer"
                  >
                    Toggle mouse cursor
                  </button>
                  <button
                    type="button"
                    onClick={() => pushEvent('sendKey(glfw=291 [F2], action=PRESS) Screenshot')}
                    className="w-full text-left px-2 py-1 rounded hover:bg-slate-800 cursor-pointer"
                  >
                    Take screenshot
                  </button>
                </div>
              )}

              {/* Render Control Elements */}
              {visibleElements.map((el) => {
                const isSelected = mode === 'edit' && el.id === selectedElId;
                const isActive = pressedIds.has(el.id) || toggledIds.has(el.id);
                const scaleFactor = profile.globalScale * 0.85;
                const wPx = Math.round(el.widthDp * scaleFactor);
                const hPx = Math.round(el.heightDp * scaleFactor);
                const opacity = Math.min(1, Math.max(0.15, el.opacity * profile.globalOpacity));

                return (
                  <div
                    key={el.id}
                    onPointerDown={(e) => handleElementPointerDown(e, el)}
                    style={{
                      left: `${el.xPercent}%`,
                      top: `${el.yPercent}%`,
                      width: `${wPx}px`,
                      height: `${hPx}px`,
                      opacity,
                      borderRadius: el.type === 'JOYSTICK' ? '9999px' : `${el.cornerRadiusDp}px`,
                      backgroundColor: isActive ? el.pressedColorHex : el.normalColorHex,
                      borderColor: isSelected ? '#10B981' : el.borderColorHex,
                    }}
                    className={`absolute -translate-x-1/2 -translate-y-1/2 border flex items-center justify-center text-white font-semibold text-[11px] transition-transform ${
                      mode === 'edit' ? 'cursor-grab active:cursor-grabbing' : 'cursor-pointer'
                    } ${isSelected ? 'ring-2 ring-emerald-400 z-20' : 'z-10'}`}
                  >
                    {el.type === 'JOYSTICK' ? (
                      <div className="relative w-full h-full flex items-center justify-center">
                        <span className="text-[9px] text-white/50 absolute top-1.5">
                          {el.sprintLock ? 'SPRINT' : 'W'}
                        </span>
                        <div
                          className="w-1/3 h-1/3 rounded-full bg-white/75 border border-white transition-transform"
                          style={{
                            transform: `translate(${joyKnob.x * (wPx * 0.28)}px, ${joyKnob.y * (hPx * 0.28)}px)`,
                            backgroundColor: joyState.sprintLocked ? '#10B981' : 'rgba(255,255,255,0.8)',
                          }}
                        />
                      </div>
                    ) : el.type === 'HOTBAR' ? (
                      <div className="grid grid-cols-9 w-full h-full divide-x divide-white/20">
                        {Array.from({ length: 9 }, (_, i) => {
                          const slot = i + 1;
                          return (
                            <button
                              key={slot}
                              type="button"
                              onClick={(ev) => {
                                if (mode !== 'test') return;
                                ev.stopPropagation();
                                setActiveSlot(slot);
                                pushEvent(`sendKey(glfw=${48 + slot} [${slot}], action=PRESS)`);
                              }}
                              className={`text-[10px] font-mono flex items-center justify-center ${
                                activeSlot === slot ? 'bg-emerald-500/40 text-white' : 'text-white/70'
                              }`}
                            >
                              {slot}
                            </button>
                          );
                        })}
                      </div>
                    ) : el.type === 'DPAD' ? (
                      <div className="grid grid-cols-3 grid-rows-3 w-full h-full text-[9px] font-mono">
                        <span />
                        <span className="flex items-center justify-center bg-white/10 rounded-t">W</span>
                        <span />
                        <span className="flex items-center justify-center bg-white/10 rounded-l">A</span>
                        <span className="flex items-center justify-center">·</span>
                        <span className="flex items-center justify-center bg-white/10 rounded-r">D</span>
                        <span />
                        <span className="flex items-center justify-center bg-white/10 rounded-b">S</span>
                        <span />
                      </div>
                    ) : (
                      <span className="truncate px-1 pointer-events-none">{el.label}</span>
                    )}
                  </div>
                );
              })}
            </div>

            {/* Live InputBridge event trace */}
            <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-3.5">
              <div className="flex items-center justify-between text-xs mb-2">
                <span className="font-medium text-slate-700 dark:text-slate-300">
                  InputBridge live output (GLFW events)
                </span>
                <span className="font-mono text-[11px] text-slate-500 tabular-nums">
                  {profile.elements.length} elements · schemaVersion {profile.schemaVersion}
                </span>
              </div>
              <div className="font-mono text-[11px] space-y-1 max-h-24 overflow-y-auto text-slate-600 dark:text-slate-300">
                {recentEvents.map((line, i) => (
                  <div key={`${i}-${line}`} className={i === 0 ? 'text-emerald-600 dark:text-emerald-400' : 'opacity-70'}>
                    {line}
                  </div>
                ))}
              </div>
            </div>
          </div>

          {/* Right Inspector Panel */}
          <aside className="xl:col-span-4 rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-5 space-y-4 text-xs">
            {!selectedEl ? (
              <div className="py-10 text-center space-y-2 text-slate-500">
                <p className="font-medium text-slate-700 dark:text-slate-300">No control selected</p>
                <p>Click any control on the canvas in Edit Mode to customize size, opacity, colors, visibility, and GLFW key bindings.</p>
                {profiles.length > 1 && profile.presetTag === 'Custom' && (
                  <button
                    type="button"
                    onClick={() => onDeleteProfile(profile.id)}
                    className="mt-3 text-red-500 hover:underline cursor-pointer"
                  >
                    Delete this custom profile
                  </button>
                )}
              </div>
            ) : (
              <>
                <div className="flex items-center justify-between pb-3 border-b border-slate-200 dark:border-slate-800">
                  <div>
                    <h2 className="text-sm font-display font-semibold text-slate-900 dark:text-slate-100">
                      {selectedEl.label}
                    </h2>
                    <p className="text-[11px] font-mono text-slate-500">{selectedEl.type}</p>
                  </div>
                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      onClick={duplicateSelected}
                      aria-label="Duplicate control"
                      className="p-1.5 rounded border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                    >
                      <Copy className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={deleteSelected}
                      aria-label="Delete control"
                      className="p-1.5 rounded border border-slate-200 dark:border-slate-700 text-red-500 hover:bg-red-500/10 cursor-pointer"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>

                <div className="grid grid-cols-2 gap-3">
                  <label className="col-span-2 space-y-1">
                    <span className="text-slate-500">Label</span>
                    <input
                      type="text"
                      value={selectedEl.label}
                      onChange={(e) => updateElement(selectedEl.id, { label: e.target.value })}
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">Width (dp)</span>
                    <input
                      type="number"
                      min={24}
                      max={340}
                      value={selectedEl.widthDp}
                      onChange={(e) => updateElement(selectedEl.id, { widthDp: Number(e.target.value) || 48 })}
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent font-mono tabular-nums"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">Height (dp)</span>
                    <input
                      type="number"
                      min={24}
                      max={240}
                      value={selectedEl.heightDp}
                      onChange={(e) => updateElement(selectedEl.id, { heightDp: Number(e.target.value) || 48 })}
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent font-mono tabular-nums"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">X (%)</span>
                    <input
                      type="number"
                      min={0}
                      max={100}
                      step={0.5}
                      value={selectedEl.xPercent}
                      onChange={(e) => updateElement(selectedEl.id, { xPercent: Number(e.target.value) })}
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent font-mono tabular-nums"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">Y (%)</span>
                    <input
                      type="number"
                      min={0}
                      max={100}
                      step={0.5}
                      value={selectedEl.yPercent}
                      onChange={(e) => updateElement(selectedEl.id, { yPercent: Number(e.target.value) })}
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent font-mono tabular-nums"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">Opacity ({Math.round(selectedEl.opacity * 100)}%)</span>
                    <input
                      type="range"
                      min={0.15}
                      max={1}
                      step={0.05}
                      value={selectedEl.opacity}
                      onChange={(e) => updateElement(selectedEl.id, { opacity: Number(e.target.value) })}
                      className="w-full accent-emerald-500"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">Radius (dp)</span>
                    <input
                      type="number"
                      min={0}
                      max={999}
                      value={selectedEl.cornerRadiusDp}
                      onChange={(e) => updateElement(selectedEl.id, { cornerRadiusDp: Number(e.target.value) || 0 })}
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent font-mono tabular-nums"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">Normal color</span>
                    <input
                      type="color"
                      value={selectedEl.normalColorHex}
                      onChange={(e) => updateElement(selectedEl.id, { normalColorHex: e.target.value })}
                      className="w-full h-8 rounded cursor-pointer bg-transparent"
                    />
                  </label>
                  <label className="space-y-1">
                    <span className="text-slate-500">Pressed color</span>
                    <input
                      type="color"
                      value={selectedEl.pressedColorHex}
                      onChange={(e) => updateElement(selectedEl.id, { pressedColorHex: e.target.value })}
                      className="w-full h-8 rounded cursor-pointer bg-transparent"
                    />
                  </label>
                  <label className="col-span-2 space-y-1">
                    <span className="text-slate-500">Visibility rule</span>
                    <select
                      value={selectedEl.visibility}
                      onChange={(e) =>
                        updateElement(selectedEl.id, { visibility: e.target.value as VisibilityRule })
                      }
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B]"
                    >
                      <option value="ALWAYS">Always visible</option>
                      <option value="IN_GAME">In-game only</option>
                      <option value="IN_MENU">In-menu / inventory only</option>
                    </select>
                  </label>
                </div>

                <div className="flex flex-wrap gap-4 pt-1">
                  <label className="inline-flex items-center gap-1.5 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={selectedEl.haptics}
                      onChange={(e) => updateElement(selectedEl.id, { haptics: e.target.checked })}
                      className="accent-emerald-500"
                    />
                    <span>Haptics</span>
                  </label>
                  <label className="inline-flex items-center gap-1.5 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={selectedEl.swipeable}
                      onChange={(e) => updateElement(selectedEl.id, { swipeable: e.target.checked })}
                      className="accent-emerald-500"
                    />
                    <span>Swipeable</span>
                  </label>
                  {selectedEl.type === 'JOYSTICK' && (
                    <label className="inline-flex items-center gap-1.5 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={Boolean(selectedEl.sprintLock)}
                        onChange={(e) => updateElement(selectedEl.id, { sprintLock: e.target.checked })}
                        className="accent-emerald-500"
                      />
                      <span>Top-edge sprint lock</span>
                    </label>
                  )}
                </div>

                {selectedEl.type === 'COMMAND' && (
                  <label className="block space-y-1 pt-2 border-t border-slate-200 dark:border-slate-800">
                    <span className="text-slate-500">Command / chat text</span>
                    <input
                      type="text"
                      value={selectedEl.commandText ?? ''}
                      onChange={(e) => updateElement(selectedEl.id, { commandText: e.target.value })}
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent font-mono"
                    />
                  </label>
                )}

                {(selectedEl.type === 'BUTTON' || selectedEl.type === 'TOGGLE' || selectedEl.type === 'COMBO') && (
                  <div className="space-y-2.5 pt-3 border-t border-slate-200 dark:border-slate-800">
                    <div className="flex items-center justify-between">
                      <span className="font-medium text-slate-700 dark:text-slate-300">
                        {selectedEl.type === 'COMBO' ? 'GLFW Combo Keys (up to 4)' : 'Key / Mouse Binding'}
                      </span>
                      <span className="font-mono text-[11px] text-emerald-600 dark:text-emerald-400">
                        {selectedEl.mouseButton !== null
                          ? `MOUSE_${selectedEl.mouseButton + 1}`
                          : selectedEl.keys.map(keyCodeToName).join('+') || 'Unbound'}
                      </span>
                    </div>

                    {selectedEl.type !== 'COMBO' && (
                      <select
                        value={selectedEl.mouseButton ?? ''}
                        onChange={(e) => {
                          const val = e.target.value;
                          updateElement(selectedEl.id, {
                            mouseButton: val === '' ? null : Number(val),
                            keys: val === '' ? selectedEl.keys : [],
                          });
                        }}
                        className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B]"
                      >
                        <option value="">Keyboard GLFW key (choose below)</option>
                        {MOUSE_BUTTONS.map((mb) => (
                          <option key={mb.code} value={mb.code}>
                            {mb.label}
                          </option>
                        ))}
                      </select>
                    )}

                    <input
                      type="search"
                      value={keySearch}
                      onChange={(e) => setKeySearch(e.target.value)}
                      placeholder="Filter keys (e.g. F5, SHIFT, 340, Q)..."
                      className="w-full px-2.5 py-1.5 rounded-md border border-slate-300 dark:border-slate-700 bg-transparent"
                    />

                    <div className="grid grid-cols-4 gap-1 max-h-36 overflow-y-auto pr-1">
                      {filteredKeys.map((k) => {
                        const bound = selectedEl.mouseButton === null && selectedEl.keys.includes(k.code);
                        return (
                          <button
                            key={k.code}
                            type="button"
                            onClick={() => toggleComboKey(k.code)}
                            title={`GLFW ${k.code}`}
                            className={`py-1 px-1 rounded border text-[10px] font-mono truncate cursor-pointer ${
                              bound
                                ? 'border-emerald-500 bg-emerald-500/15 text-emerald-600 dark:text-emerald-300 font-semibold'
                                : 'border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:border-slate-400'
                            }`}
                          >
                            {k.label}
                          </button>
                        );
                      })}
                    </div>
                  </div>
                )}
              </>
            )}
          </aside>
        </div>
      )}

      {subTab === 'global' && (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
          <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-5 text-xs">
            <h2 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100">
              Global scaling & sensitivity
            </h2>
            <label className="block space-y-1.5">
              <div className="flex justify-between">
                <span>Profile name</span>
              </div>
              <input
                type="text"
                value={profile.name}
                onChange={(e) => mutateProfile({ ...profile, name: e.target.value })}
                className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent text-sm"
              />
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Global button scale</span>
                <span className="font-mono tabular-nums">{Math.round(profile.globalScale * 100)}%</span>
              </div>
              <input
                type="range"
                min={0.5}
                max={2.0}
                step={0.05}
                value={profile.globalScale}
                onChange={(e) => mutateProfile({ ...profile, globalScale: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Global opacity</span>
                <span className="font-mono tabular-nums">{Math.round(profile.globalOpacity * 100)}%</span>
              </div>
              <input
                type="range"
                min={0.2}
                max={1.0}
                step={0.05}
                value={profile.globalOpacity}
                onChange={(e) => mutateProfile({ ...profile, globalOpacity: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Joystick deadzone</span>
                <span className="font-mono tabular-nums">{Math.round(profile.joystickDeadzone * 100)}%</span>
              </div>
              <input
                type="range"
                min={0.05}
                max={0.5}
                step={0.01}
                value={profile.joystickDeadzone}
                onChange={(e) => mutateProfile({ ...profile, joystickDeadzone: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Camera sensitivity</span>
                <span className="font-mono tabular-nums">{profile.cameraSensitivity.toFixed(2)}×</span>
              </div>
              <input
                type="range"
                min={0.3}
                max={3.0}
                step={0.05}
                value={profile.cameraSensitivity}
                onChange={(e) => mutateProfile({ ...profile, cameraSensitivity: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Auto-hide controls after inactivity (0 = off)</span>
                <span className="font-mono tabular-nums">{profile.autoHideSeconds}s</span>
              </div>
              <input
                type="range"
                min={0}
                max={30}
                step={1}
                value={profile.autoHideSeconds}
                onChange={(e) => mutateProfile({ ...profile, autoHideSeconds: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
          </section>

          <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-5 text-xs">
            <h2 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100">
              Touch gestures & sensors
            </h2>
            {(
              [
                ['shortTap', 'Short tap'],
                ['longPress', 'Long press'],
                ['twoFingerTap', 'Two-finger tap'],
              ] as const
            ).map(([key, label]) => (
              <label key={key} className="block space-y-1.5">
                <span className="text-slate-500">{label}</span>
                <select
                  value={profile.gestures[key]}
                  onChange={(e) =>
                    mutateProfile({
                      ...profile,
                      gestures: { ...profile.gestures, [key]: e.target.value },
                    })
                  }
                  className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B]"
                >
                  <option>Use / Place (Mouse 2)</option>
                  <option>Attack / Break (Mouse 1)</option>
                  <option>Open Inventory (E)</option>
                  <option>Pick Block (Mouse 3)</option>
                  <option>Swap Offhand (F)</option>
                  <option>Disabled</option>
                </select>
              </label>
            ))}

            <div className="space-y-3 pt-3 border-t border-slate-200 dark:border-slate-800">
              <label className="flex items-center justify-between cursor-pointer">
                <span>Invert camera Y-axis</span>
                <input
                  type="checkbox"
                  checked={profile.invertY}
                  onChange={(e) => mutateProfile({ ...profile, invertY: e.target.checked })}
                  className="accent-emerald-500"
                />
              </label>
              <label className="flex items-center justify-between cursor-pointer">
                <span>Gyroscope aiming (off by default)</span>
                <input
                  type="checkbox"
                  checked={profile.gyroAiming}
                  onChange={(e) => mutateProfile({ ...profile, gyroAiming: e.target.checked })}
                  className="accent-emerald-500"
                />
              </label>
            </div>
          </section>
        </div>
      )}

      {subTab === 'gamepad' && (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 text-xs">
          <section className="lg:col-span-4 rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-5 space-y-4">
            <h2 className="text-base font-display font-semibold text-slate-900 dark:text-slate-100">
              Controller profile
            </h2>
            <label className="block space-y-1.5">
              <span className="text-slate-500">Controller type</span>
              <select
                value={gamepad.controllerType}
                onChange={(e) =>
                  setGamepad({
                    ...gamepad,
                    controllerType: e.target.value as GamepadMapping['controllerType'],
                  })
                }
                className="w-full px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-[#171F2B]"
              >
                <option value="xbox">Xbox Series / One</option>
                <option value="playstation">PlayStation DualSense / DualShock</option>
                <option value="switch">Nintendo Switch Pro</option>
                <option value="generic">Generic HID / Bluetooth</option>
              </select>
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Left stick deadzone</span>
                <span className="font-mono tabular-nums">{Math.round(gamepad.leftDeadzone * 100)}%</span>
              </div>
              <input
                type="range"
                min={0.05}
                max={0.45}
                step={0.01}
                value={gamepad.leftDeadzone}
                onChange={(e) => setGamepad({ ...gamepad, leftDeadzone: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Right stick sensitivity</span>
                <span className="font-mono tabular-nums">{gamepad.lookSensitivity.toFixed(2)}×</span>
              </div>
              <input
                type="range"
                min={0.4}
                max={3}
                step={0.05}
                value={gamepad.lookSensitivity}
                onChange={(e) => setGamepad({ ...gamepad, lookSensitivity: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
            <label className="flex items-center justify-between cursor-pointer pt-2">
              <span>Virtual cursor in menus</span>
              <input
                type="checkbox"
                checked={gamepad.virtualCursorInMenus}
                onChange={(e) => setGamepad({ ...gamepad, virtualCursorInMenus: e.target.checked })}
                className="accent-emerald-500"
              />
            </label>
            <label className="block space-y-1">
              <div className="flex justify-between">
                <span>Menu cursor speed</span>
                <span className="font-mono tabular-nums">{gamepad.cursorSpeed.toFixed(1)}×</span>
              </div>
              <input
                type="range"
                min={0.5}
                max={3}
                step={0.1}
                value={gamepad.cursorSpeed}
                onChange={(e) => setGamepad({ ...gamepad, cursorSpeed: Number(e.target.value) })}
                className="w-full accent-emerald-500"
              />
            </label>
            <p className="text-[11px] text-slate-500 pt-2 border-t border-slate-200 dark:border-slate-800">
              Hardware keyboard & mouse capture uses Android&apos;s Pointer Capture API on Android 8.0+.
            </p>
          </section>

          <section className="lg:col-span-8 overflow-x-auto rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
            <table className="w-full text-left">
              <thead className="border-b border-slate-200 dark:border-slate-800 text-slate-500">
                <tr>
                  <th className="py-3 px-4 font-medium">Controller Input</th>
                  <th className="py-3 px-4 font-medium">Assigned Minecraft Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                {Object.entries(gamepad.bindings).map(([input, action]) => (
                  <tr key={input}>
                    <td className="py-2.5 px-4 font-medium text-slate-800 dark:text-slate-200">{input}</td>
                    <td className="py-2.5 px-4">
                      <input
                        type="text"
                        value={action}
                        onChange={(e) =>
                          setGamepad({
                            ...gamepad,
                            bindings: { ...gamepad.bindings, [input]: e.target.value },
                          })
                        }
                        className="w-full px-2.5 py-1 rounded border border-transparent hover:border-slate-300 dark:hover:border-slate-700 focus:border-emerald-500 bg-transparent font-mono text-[11px]"
                      />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        </div>
      )}
    </div>
  );
}
