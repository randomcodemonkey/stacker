import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { api, errorMessage } from '../api';
import type { ApiToken } from '../types';
import { Confirm } from '../components/Confirm';
import { timestamp, toast } from '../format';

const SECTIONS = [
  { id: 'env', label: 'Environment' },
  { id: 'tokens', label: 'API tokens' },
  { id: 'mcp', label: 'MCP' },
  { id: 'startup', label: 'Startup' },
];

function EnvironmentSection() {
  const [saved, setSaved] = useState<Record<string, string>>({});
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [newKey, setNewKey] = useState('');
  const [newValue, setNewValue] = useState('');
  const [busy, setBusy] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      const loaded = await api.env();
      setSaved(loaded);
      setDrafts(loaded);
    } catch (e) {
      toast(errorMessage(e), 'danger');
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const save = async (key: string) => {
    setBusy(key);
    try {
      const next = await api.setEnv(key, drafts[key] ?? '');
      setSaved(next);
      setDrafts(next);
      toast(`${key} saved`, 'success');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };

  const remove = async (key: string) => {
    setBusy(key);
    try {
      const next = await api.removeEnv(key);
      setSaved(next);
      setDrafts(next);
      toast(`${key} removed`, 'success');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };

  const add = async (event: FormEvent) => {
    event.preventDefault();
    if (newKey.trim() === '') {
      return;
    }
    setBusy(newKey);
    try {
      const next = await api.setEnv(newKey.trim(), newValue);
      setSaved(next);
      setDrafts(next);
      setNewKey('');
      setNewValue('');
      toast(`${newKey.trim()} added`, 'success');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };

  const keys = Object.keys(saved).sort();

  return (
    <div className="card">
      <div className="card-header">
        <span className="card-title">Global environment</span>
        <span className="badge">{keys.length}</span>
      </div>
      <div className="card-body stack">
        <p className="muted">
          These variables are passed to every stack. A stack's own variables override them.
        </p>
        {keys.length === 0 ? (
          <span className="empty">No global variables.</span>
        ) : (
          <div className="table-responsive">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Value</th>
                  <th className="data-table-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {keys.map((key) => (
                  <tr key={key}>
                    <td data-label="Name" className="mono">
                      {key}
                    </td>
                    <td data-label="Value">
                      <input
                        className="input mono"
                        aria-label={`Value of ${key}`}
                        value={drafts[key] ?? ''}
                        onChange={(event) =>
                          setDrafts((current) => ({ ...current, [key]: event.target.value }))
                        }
                      />
                    </td>
                    <td data-label="Actions" className="data-table-actions">
                      <button
                        className="btn btn-sm"
                        disabled={busy === key || drafts[key] === saved[key]}
                        onClick={() => save(key)}
                      >
                        Save
                      </button>
                      <button
                        className="btn btn-sm btn-danger"
                        disabled={busy === key}
                        onClick={() => remove(key)}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        <form className="row row--fields" onSubmit={add}>
          <label className="field">
            <span className="field-label">Name</span>
            <input
              className="input mono"
              placeholder="TZ"
              value={newKey}
              onChange={(event) => setNewKey(event.target.value)}
            />
          </label>
          <label className="field grow">
            <span className="field-label">Value</span>
            <input
              className="input mono"
              placeholder="Europe/Helsinki"
              value={newValue}
              onChange={(event) => setNewValue(event.target.value)}
            />
          </label>
          <button className="btn btn-primary" disabled={busy !== null || newKey.trim() === ''}>
            Add
          </button>
        </form>
      </div>
    </div>
  );
}

function TokensSection() {
  const [tokens, setTokens] = useState<ApiToken[]>([]);
  const [name, setName] = useState('');
  const [created, setCreated] = useState<string | null>(null);
  const [removing, setRemoving] = useState<ApiToken | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      setTokens(await api.tokens());
    } catch (e) {
      toast(errorMessage(e), 'danger');
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const create = async (event: FormEvent) => {
    event.preventDefault();
    if (name.trim() === '') {
      return;
    }
    setBusy(true);
    try {
      const result = await api.createToken(name.trim());
      setCreated(result.token);
      setName('');
      await load();
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    if (removing === null) {
      return;
    }
    setBusy(true);
    try {
      await api.removeToken(removing.id);
      toast(`Token ${removing.name} removed`, 'success');
      setRemoving(null);
      await load();
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="card">
      <div className="card-header">
        <span className="card-title">API tokens</span>
        <span className="badge">{tokens.length}</span>
      </div>
      <div className="card-body stack">
        <p className="muted">
          Bearer tokens for the REST API and MCP.
        </p>

        {created !== null && (
          <div className="alert success">
            <span className="alert-icon" data-icon="success" aria-hidden="true" />
            <div className="alert-body">
              <span className="alert-title">New token</span>
              <code>{created}</code>{' '}
              <button className="btn btn-sm" data-copy={created}>
                Copy
              </button>
              <div className="faint">Store it now, it cannot be shown again.</div>
            </div>
          </div>
        )}

        {tokens.length > 0 && (
          <div className="table-responsive">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Prefix</th>
                  <th>Created</th>
                  <th>Last used</th>
                  <th className="data-table-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {tokens.map((token) => (
                  <tr key={token.id}>
                    <td data-label="Name">{token.name}</td>
                    <td data-label="Prefix" className="mono">
                      {token.prefix}...
                    </td>
                    <td data-label="Created">{timestamp(token.createdAt)}</td>
                    <td data-label="Last used">{timestamp(token.lastUsedAt)}</td>
                    <td data-label="Actions" className="data-table-actions">
                      <button
                        className="btn btn-sm btn-danger"
                        disabled={busy}
                        onClick={() => setRemoving(token)}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        <form className="row row--fields" onSubmit={create}>
          <label className="field grow">
            <span className="field-label">New token name</span>
            <input
              className="input"
              placeholder="claude-desktop"
              value={name}
              onChange={(event) => setName(event.target.value)}
            />
          </label>
          <button className="btn btn-primary" disabled={busy || name.trim() === ''}>
            Create token
          </button>
        </form>
      </div>

      <Confirm
        open={removing !== null}
        title={`Remove token ${removing?.name ?? ''}`}
        busy={busy}
        onConfirm={remove}
        onClose={() => setRemoving(null)}
      >
        Clients using this token lose access immediately.
      </Confirm>
    </div>
  );
}

function McpSection() {
  const endpoint = `${window.location.origin}/mcp`;
  const example = `curl -s ${endpoint} \\
  -H "Authorization: Bearer stk_..." \\
  -H "Content-Type: application/json" \\
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'`;

  return (
    <div className="card">
      <div className="card-header">
        <span className="card-title">MCP endpoint</span>
        <span className="badge info">streamable http</span>
      </div>
      <div className="card-body stack">
        <div className="detail-row">
          <span className="detail-key">Endpoint</span>
          <span className="detail-val mono">{endpoint}</span>
        </div>
        <p className="muted">
          Every stack, container, image, volume and environment operation is exposed as an MCP tool.
          Create a token in the API tokens section and send it as a bearer token.
        </p>
        <div className="field">
          <span className="field-label">Client configuration</span>
          <pre className="pre mono">{`{
  "mcpServers": {
    "stacker": {
      "type": "http",
      "url": "${endpoint}",
      "headers": { "Authorization": "Bearer stk_..." }
    }
  }
}`}</pre>
        </div>
        <div className="field">
          <span className="field-label">Try it</span>
          <pre className="pre mono">{example}</pre>
        </div>
      </div>
    </div>
  );
}

function StartupSection() {
  const [autoStart, setAutoStart] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api
      .getSettings()
      .then((settings) => setAutoStart(settings.autoStart))
      .catch((e) => toast(errorMessage(e), 'danger'));
  }, []);

  const toggle = async (value: boolean) => {
    setBusy(true);
    try {
      const settings = await api.setSettings({ autoStart: value });
      setAutoStart(settings.autoStart);
      toast(`Auto-start ${settings.autoStart ? 'enabled' : 'disabled'}`, 'success');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="card">
      <div className="card-header">
        <span className="card-title">Startup</span>
      </div>
      <div className="card-body stack">
        <label className="checkbox-row">
          <span className="toggle">
            <input
              type="checkbox"
              disabled={busy || autoStart === null}
              checked={autoStart === true}
              onChange={(event) => toggle(event.target.checked)}
            />
            <span className="toggle-slider" />
          </span>
          Start stopped stacks when stacker starts
        </label>
        <p className="field-hint">
          Stacks that are already running are left alone and nothing is pulled. Takes effect the
          next time stacker starts.
        </p>
      </div>
    </div>
  );
}

export function SettingsPage() {
  const [section, setSection] = useState(() => {
    const hash = window.location.hash.replace('#', '');
    return SECTIONS.some((entry) => entry.id === hash) ? hash : 'env';
  });

  const open = (id: string) => {
    setSection(id);
    window.history.replaceState(null, '', `#${id}`);
  };

  return (
    <div className="stack-lg">
      <div className="tabs" role="tablist" aria-label="Settings sections">
        {SECTIONS.map((entry) => (
          <button
            key={entry.id}
            type="button"
            role="tab"
            aria-selected={section === entry.id}
            className={`tab${section === entry.id ? ' is-active' : ''}`}
            onClick={() => open(entry.id)}
          >
            {entry.label}
          </button>
        ))}
      </div>
      {section === 'env' && <EnvironmentSection />}
      {section === 'tokens' && <TokensSection />}
      {section === 'mcp' && <McpSection />}
      {section === 'startup' && <StartupSection />}
    </div>
  );
}
