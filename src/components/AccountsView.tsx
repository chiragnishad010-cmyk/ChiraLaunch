import { useState } from 'react';
import { Check, KeyRound, ShieldCheck, Trash2, UserPlus } from 'lucide-react';
import type { LauncherAccount } from '../types';
import { computeOfflineUuid, isValidMinecraftUsername } from '../lib/minecraft';

interface AccountsViewProps {
  accounts: LauncherAccount[];
  azureClientId: string;
  onAddOffline: (username: string) => void;
  onSwitch: (uuid: string) => void;
  onRemove: (uuid: string) => void;
}

export function AccountsView({
  accounts,
  azureClientId,
  onAddOffline,
  onSwitch,
  onRemove,
}: AccountsViewProps) {
  const [username, setUsername] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [showMsSteps, setShowMsSteps] = useState(false);

  const previewUuid =
    username.trim().length >= 3 && isValidMinecraftUsername(username)
      ? computeOfflineUuid(username)
      : null;

  function handleOfflineSubmit(e: React.FormEvent) {
    e.preventDefault();
    const clean = username.trim();
    if (!isValidMinecraftUsername(clean)) {
      setError('Username must be 3–16 characters (letters, numbers, underscores only).');
      return;
    }
    setError(null);
    onAddOffline(clean);
    setUsername('');
  }

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-display font-bold text-slate-900 dark:text-slate-50">
          Accounts
        </h1>
        <p className="text-sm text-slate-500 dark:text-slate-400">
          Manage Microsoft (OAuth device-code) and offline accounts. Tokens are encrypted via Android Keystore and never logged.
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Offline Account Form */}
        <form
          onSubmit={handleOfflineSubmit}
          className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-4"
        >
          <div className="flex items-center gap-2 text-sm font-display font-semibold text-slate-900 dark:text-slate-100">
            <UserPlus className="w-4 h-4 text-emerald-500" />
            Add Offline Account
          </div>
          <p className="text-xs text-slate-500 dark:text-slate-400 leading-relaxed">
            Computes the standard Minecraft offline UUID v3 (<code className="font-mono">OfflinePlayer:&lt;name&gt;</code>). Strictly for singleplayer worlds and offline-mode servers.
          </p>
          <div className="flex gap-2">
            <input
              type="text"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              maxLength={16}
              placeholder="e.g. ChiraBuilder"
              className="flex-1 px-3 py-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-transparent text-sm focus:outline-none focus:border-emerald-500"
            />
            <button
              type="submit"
              className="px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold cursor-pointer whitespace-nowrap"
            >
              Add Account
            </button>
          </div>
          {previewUuid && (
            <p className="text-xs text-slate-500 dark:text-slate-400">
              Computed UUID v3:{' '}
              <span className="font-mono text-slate-800 dark:text-slate-200">{previewUuid}</span>
            </p>
          )}
          {error && <p className="text-xs text-red-600 dark:text-red-400">{error}</p>}
        </form>

        {/* Microsoft OAuth Device-Code Flow */}
        <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720] p-6 space-y-4">
          <div className="flex items-center gap-2 text-sm font-display font-semibold text-slate-900 dark:text-slate-100">
            <ShieldCheck className="w-4 h-4 text-emerald-500" />
            Microsoft Account (Device-Code OAuth)
          </div>
          <p className="text-xs text-slate-500 dark:text-slate-400 leading-relaxed">
            In the Android APK, ChiraLaunch executes the full chain:{' '}
            <span className="font-mono">devicecode → Xbox Live → XSTS → login_with_xbox → /entitlements/mcstore → /minecraft/profile</span>.
          </p>
          <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
            <span className="text-xs text-slate-600 dark:text-slate-300">
              Client ID:{' '}
              <span className="font-mono">
                {azureClientId ? `${azureClientId.slice(0, 8)}…` : 'Not configured'}
              </span>
            </span>
            <button
              type="button"
              onClick={() => setShowMsSteps((v) => !v)}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-xs font-medium hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              <KeyRound className="w-3.5 h-3.5" />
              {showMsSteps ? 'Hide Auth & XErr Guide' : 'View Auth & XErr Guide'}
            </button>
          </div>
          {showMsSteps && (
            <dl className="pt-3 border-t border-slate-200 dark:border-slate-800 space-y-1.5 text-xs">
              <div className="flex justify-between gap-4">
                <dt className="font-mono text-amber-600 dark:text-amber-400">XErr 2148916233</dt>
                <dd className="text-slate-600 dark:text-slate-400 text-right">No Xbox profile — sign in once at xbox.com</dd>
              </div>
              <div className="flex justify-between gap-4">
                <dt className="font-mono text-amber-600 dark:text-amber-400">XErr 2148916238</dt>
                <dd className="text-slate-600 dark:text-slate-400 text-right">Child account — add to Microsoft Family group</dd>
              </div>
              <div className="flex justify-between gap-4">
                <dt className="font-mono text-amber-600 dark:text-amber-400">HTTP 403</dt>
                <dd className="text-slate-600 dark:text-slate-400 text-right">Azure app not yet approved for Minecraft API</dd>
              </div>
              <div className="flex justify-between gap-4">
                <dt className="font-mono text-amber-600 dark:text-amber-400">Empty mcstore</dt>
                <dd className="text-slate-600 dark:text-slate-400 text-right">No Minecraft Java Edition license owned</dd>
              </div>
            </dl>
          )}
        </section>
      </div>

      {/* Saved accounts list */}
      <div className="overflow-x-auto rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-[#111720]">
        <table className="w-full text-left text-xs">
          <thead className="border-b border-slate-200 dark:border-slate-800 text-slate-500">
            <tr>
              <th className="py-3 px-4 font-medium">Username</th>
              <th className="py-3 px-4 font-medium">Type</th>
              <th className="py-3 px-4 font-medium">UUID</th>
              <th className="py-3 px-4 font-medium text-right">Actions</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
            {accounts.map((acc) => (
              <tr key={acc.uuid}>
                <td className="py-3 px-4 font-medium text-slate-900 dark:text-slate-100">
                  {acc.username}
                  {acc.isActive && (
                    <span className="ml-2 text-emerald-600 dark:text-emerald-400 font-normal">
                      · Active
                    </span>
                  )}
                </td>
                <td className="py-3 px-4 capitalize text-slate-600 dark:text-slate-300">
                  {acc.type} {acc.type === 'offline' ? '(singleplayer)' : '(verified)'}
                </td>
                <td className="py-3 px-4 font-mono tabular-nums text-slate-500">{acc.uuid}</td>
                <td className="py-3 px-4 text-right whitespace-nowrap space-x-3">
                  {!acc.isActive ? (
                    <button
                      type="button"
                      onClick={() => onSwitch(acc.uuid)}
                      className="text-emerald-600 dark:text-emerald-400 font-semibold hover:underline cursor-pointer"
                    >
                      Set active
                    </button>
                  ) : (
                    <span className="inline-flex items-center gap-1 text-emerald-600 dark:text-emerald-400">
                      <Check className="w-3.5 h-3.5" />
                      Selected
                    </span>
                  )}
                  {accounts.length > 1 && (
                    <button
                      type="button"
                      onClick={() => onRemove(acc.uuid)}
                      aria-label={`Remove ${acc.username}`}
                      className="text-slate-400 hover:text-red-500 cursor-pointer align-middle"
                    >
                      <Trash2 className="w-3.5 h-3.5 inline" />
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}
