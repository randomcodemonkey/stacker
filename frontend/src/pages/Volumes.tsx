import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { api, errorMessage } from '../api';
import { useLive } from '../live';
import type { VolumeInfo } from '../types';
import { Confirm } from '../components/Confirm';
import { toast } from '../format';

export function VolumesPage() {
  const { snapshot } = useLive();
  const volumes = [...(snapshot?.volumes ?? [])].sort((a, b) =>
    a.name.localeCompare(b.name),
  );
  const [name, setName] = useState('');
  const [creating, setCreating] = useState(false);
  const [removing, setRemoving] = useState<VolumeInfo | null>(null);
  const [busy, setBusy] = useState(false);

  const create = async (event: FormEvent) => {
    event.preventDefault();
    if (name.trim() === '') {
      return;
    }
    setCreating(true);
    try {
      await api.createVolume(name.trim());
      toast(`Volume ${name.trim()} created`, 'success');
      setName('');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setCreating(false);
    }
  };

  const remove = async () => {
    if (removing === null) {
      return;
    }
    setBusy(true);
    try {
      await api.removeVolume(removing.name);
      toast(`Volume ${removing.name} removed`, 'success');
      setRemoving(null);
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
          {volumes.length} named volume{volumes.length === 1 ? '' : 's'}
        </span>
      </div>

      <div className="card">
        <div className="card-body">
          <form className="row row--fields" onSubmit={create}>
            <label className="field grow">
              <span className="field-label">Create a volume</span>
              <input
                className="input mono"
                placeholder="my-data"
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
          <span className="spinner spinner--lg" /> Loading volumes...
        </div>
      ) : volumes.length === 0 ? (
        <div className="empty">No named volumes.</div>
      ) : (
        <div className="card card--flush">
          <div className="table-responsive">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Stack</th>
                  <th>Driver</th>
                  <th>Size</th>
                  <th>In use</th>
                  <th className="data-table-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {volumes.map((volume) => (
                  <tr key={volume.name}>
                    <td data-label="Name" className="mono">
                      {volume.name}
                      <div className="faint">{volume.mountpoint}</div>
                    </td>
                    <td data-label="Stack">
                      {volume.stack ? (
                        <Link to={`/stacks/${encodeURIComponent(volume.stack)}`}>{volume.stack}</Link>
                      ) : (
                        <span className="faint">-</span>
                      )}
                    </td>
                    <td data-label="Driver">{volume.driver}</td>
                    <td data-label="Size">{volume.size}</td>
                    <td data-label="In use">{volume.links}</td>
                    <td data-label="Actions" className="data-table-actions">
                      <button
                        className="btn btn-sm btn-danger"
                        disabled={busy}
                        onClick={() => setRemoving(volume)}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      <Confirm
        open={removing !== null}
        title={`Remove volume ${removing?.name ?? ''}`}
        busy={busy}
        onConfirm={remove}
        onClose={() => setRemoving(null)}
      >
        This deletes the volume and everything stored in it. Docker refuses when a container still
        uses it.
      </Confirm>
    </div>
  );
}
