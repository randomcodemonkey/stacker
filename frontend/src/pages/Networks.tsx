import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { api, errorMessage } from '../api';
import { useLive } from '../live';
import type { NetworkInfo } from '../types';
import { Modal } from '../components/Modal';
import { toast } from '../format';

/** Docker's own networks: a stack cannot declare them as external networks. */
const BUILT_IN = new Set(['bridge', 'host', 'none']);

export function NetworksPage() {
  const { snapshot } = useLive();
  const networks = [...(snapshot?.networks ?? [])].sort((a, b) => a.name.localeCompare(b.name));
  const stacks = [...(snapshot?.stacks ?? [])].map((stack) => stack.name).sort();
  const [name, setName] = useState('');
  const [creating, setCreating] = useState(false);
  const [attaching, setAttaching] = useState<NetworkInfo | null>(null);
  const [target, setTarget] = useState('');
  const [busy, setBusy] = useState(false);

  const create = async (event: FormEvent) => {
    event.preventDefault();
    if (name.trim() === '') {
      return;
    }
    setCreating(true);
    try {
      await api.createNetwork(name.trim());
      toast(`Network ${name.trim()} created`, 'success');
      setName('');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setCreating(false);
    }
  };

  const attach = async () => {
    if (attaching === null || target === '') {
      return;
    }
    setBusy(true);
    try {
      await api.addNetworkToStack(attaching.name, target);
      toast(`Network ${attaching.name} added to ${target}`, 'success');
      setAttaching(null);
      setTarget('');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="stack-lg">
      <div className="header-row">
        <span className="muted">
          {networks.length} network{networks.length === 1 ? '' : 's'}
        </span>
      </div>

      <div className="card">
        <div className="card-body">
          <form className="row row--fields" onSubmit={create}>
            <label className="field grow">
              <span className="field-label">Create a network</span>
              <input
                className="input mono"
                placeholder="my-network"
                value={name}
                onChange={(event) => setName(event.target.value)}
              />
            </label>
            <button className="btn btn-primary" disabled={creating || name.trim() === ''}>
              {creating ? 'Creating...' : 'Create'}
            </button>
          </form>
        </div>
      </div>

      {snapshot === null ? (
        <div className="loading-block">
          <span className="spinner spinner--lg" /> Loading networks...
        </div>
      ) : networks.length === 0 ? (
        <div className="empty">No networks.</div>
      ) : (
        <div className="card card--flush">
          <div className="table-responsive">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Driver</th>
                  <th>Scope</th>
                  <th>Subnet</th>
                  <th>Stacks</th>
                  <th>Containers</th>
                  <th className="data-table-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {networks.map((network) => (
                  <tr key={network.id}>
                    <td data-label="Name" className="mono">
                      {network.name}
                      {network.internal && <span className="badge warning">internal</span>}
                    </td>
                    <td data-label="Driver">
                      {network.driver || <span className="faint">-</span>}
                    </td>
                    <td data-label="Scope">{network.scope}</td>
                    <td data-label="Subnet" className="mono">
                      {network.subnet || <span className="faint">-</span>}
                    </td>
                    <td data-label="Stacks">
                      {network.stacks.length === 0 ? (
                        <span className="faint">-</span>
                      ) : (
                        network.stacks.map((stack, index) => (
                          <span key={stack}>
                            {index > 0 && ', '}
                            <Link to={`/stacks/${encodeURIComponent(stack)}`}>{stack}</Link>
                          </span>
                        ))
                      )}
                    </td>
                    <td data-label="Containers" title={network.containers.join(', ')}>
                      {network.containers.length}
                    </td>
                    <td data-label="Actions" className="data-table-actions">
                      {BUILT_IN.has(network.name) ? (
                        <span className="faint">built in</span>
                      ) : (
                        <button
                          className="btn btn-sm"
                          onClick={() => {
                            setTarget(stacks[0] ?? '');
                            setAttaching(network);
                          }}
                        >
                          Add to stack
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      <Modal
        open={attaching !== null}
        title={`Add ${attaching?.name ?? ''} to a stack`}
        onClose={() => setAttaching(null)}
        footer={
          <>
            <button className="btn" onClick={() => setAttaching(null)}>
              Cancel
            </button>
            <button
              className="btn btn-primary"
              disabled={busy || target === ''}
              onClick={attach}
            >
              {busy ? 'Adding...' : 'Add'}
            </button>
          </>
        }
      >
        <div className="stack">
          <label className="field">
            <span className="field-label">Stack</span>
            <select
              className="select"
              value={target}
              onChange={(event) => setTarget(event.target.value)}
            >
              {stacks.map((stack) => (
                <option key={stack} value={stack}>
                  {stack}
                </option>
              ))}
            </select>
          </label>
          <span className="muted">
            The network is declared as external and every service of the stack joins it. The stack
            then shows as modified; press Update there to apply it.
          </span>
        </div>
      </Modal>
    </div>
  );
}
