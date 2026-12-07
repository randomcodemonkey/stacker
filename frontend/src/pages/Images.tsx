import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { api, errorMessage } from '../api';
import { useLive } from '../live';
import type { ImageInfo } from '../types';
import { Confirm } from '../components/Confirm';
import { timestamp, toast } from '../format';

export function ImagesPage() {
  const { snapshot } = useLive();
  const images = [...(snapshot?.images ?? [])].sort((a, b) => a.ref.localeCompare(b.ref));
  const [ref, setRef] = useState('');
  const [pulling, setPulling] = useState(false);
  const [removing, setRemoving] = useState<ImageInfo | null>(null);
  const [busy, setBusy] = useState(false);

  const pull = async (event: FormEvent) => {
    event.preventDefault();
    if (ref.trim() === '') {
      return;
    }
    setPulling(true);
    try {
      await api.pullImage(ref.trim());
      toast(`Pulled ${ref.trim()}`, 'success');
      setRef('');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setPulling(false);
    }
  };

  const remove = async () => {
    if (removing === null) {
      return;
    }
    setBusy(true);
    try {
      await api.removeImage(removing.id);
      toast(`Removed ${removing.ref}`, 'success');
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
          {images.length} local image{images.length === 1 ? '' : 's'}
        </span>
      </div>

      <div className="card">
        <div className="card-body">
          <form className="row row--fields" onSubmit={pull}>
            <label className="field grow">
              <span className="field-label">Pull an image</span>
              <input
                className="input mono"
                placeholder="nginx:1.27"
                value={ref}
                onChange={(event) => setRef(event.target.value)}
              />
            </label>
            <button className="btn btn-primary" disabled={pulling || ref.trim() === ''}>
              {pulling ? 'Pulling...' : 'Pull'}
            </button>
          </form>
        </div>
      </div>

      {snapshot === null ? (
        <div className="loading-block">
          <span className="spinner spinner--lg" /> Loading images...
        </div>
      ) : images.length === 0 ? (
        <div className="empty">No images. Pull one to get started.</div>
      ) : (
        <div className="card card--flush">
          <div className="table-responsive">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Image</th>
                  <th>Stacks</th>
                  <th>Id</th>
                  <th>Size</th>
                  <th>Created</th>
                  <th className="data-table-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {images.map((image) => (
                  <tr key={`${image.id}-${image.ref}`}>
                    <td data-label="Image" className="mono">
                      {image.ref}
                    </td>
                    <td data-label="Stacks">
                      {image.stacks.length === 0 ? (
                        <span className="faint">-</span>
                      ) : (
                        image.stacks.map((stack) => (
                          <Link key={stack} to={`/stacks/${encodeURIComponent(stack)}`}>
                            {stack}{' '}
                          </Link>
                        ))
                      )}
                    </td>
                    <td data-label="Id" className="mono faint">
                      {image.id}
                    </td>
                    <td data-label="Size">{image.size}</td>
                    <td data-label="Created">{timestamp(image.createdAt)}</td>
                    <td data-label="Actions" className="data-table-actions">
                      <button
                        className="btn btn-sm btn-danger"
                        disabled={busy}
                        onClick={() => setRemoving(image)}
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
        title={`Remove image ${removing?.ref ?? ''}`}
        busy={busy}
        onConfirm={remove}
        onClose={() => setRemoving(null)}
      >
        Docker refuses to remove an image that a container still uses. Stop or remove the container
        first.
      </Confirm>
    </div>
  );
}
