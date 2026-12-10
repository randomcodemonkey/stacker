import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, errorMessage } from '../api';
import { useLive } from '../live';
import type { ContainerInfo, StackView } from '../types';
import { ContainerStateBadge } from '../components/StatusBadge';
import { Confirm } from '../components/Confirm';
import { Modal } from '../components/Modal';
import { PortLink } from '../components/Ports';
import { bytes, percent, timestamp, toast } from '../format';

export function ContainersPage() {
  const { snapshot } = useLive();
  const containers = [...(snapshot?.containers ?? [])].sort((a, b) =>
    a.name.localeCompare(b.name),
  );
  const stacks = snapshot?.stacks ?? [];
  const navigate = useNavigate();
  const [busy, setBusy] = useState<string | null>(null);
  const [removing, setRemoving] = useState<ContainerInfo | null>(null);
  const [adopting, setAdopting] = useState<ContainerInfo | null>(null);
  const [adoptName, setAdoptName] = useState('');
  const [adoptTarget, setAdoptTarget] = useState('');
  const [details, setDetails] = useState<ContainerInfo | null>(null);

  const stackFor = (project: string | null): StackView | undefined =>
    stacks.find((stack) => stack.project === project);

  const stop = async (id: string) => {
    setBusy(id);
    try {
      await api.stopContainer(id);
      toast('Container stopped', 'success');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };

  const suggestName = (name: string) =>
    name
      .toLowerCase()
      .replace(/[^a-z0-9_.-]+/g, '-')
      .replace(/^-+|-+$/g, '')
      .slice(0, 32) || 'adopted';

  const openAdopt = (container: ContainerInfo) => {
    setAdopting(container);
    setAdoptTarget('');
    setAdoptName(suggestName(container.name));
  };

  const adopt = async () => {
    if (adopting === null) {
      return;
    }
    setBusy(adopting.id);
    const existing = adoptTarget !== '';
    try {
      const stack = existing
        ? await api.addContainerToStack(adopting.id, adoptTarget)
        : await api.createStackFromContainer(adopting.id, adoptName.trim());
      toast(
        existing
          ? `Added ${adopting.name} to ${stack.name}`
          : `Stack ${stack.name} created from ${adopting.name}`,
        'success',
      );
      setAdopting(null);
      navigate(`/stacks/${encodeURIComponent(stack.name)}`);
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };

  const remove = async () => {
    if (removing === null) {
      return;
    }
    setBusy(removing.id);
    try {
      await api.removeContainer(removing.id);
      toast('Container removed', 'success');
      setRemoving(null);
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };

  return (
    <div className="stack-lg">
      <div className="header-row">
        <span className="muted">
          {containers.length} container{containers.length === 1 ? '' : 's'} on this host
        </span>
      </div>

      {snapshot === null ? (
        <div className="loading-block">
          <span className="spinner spinner--lg" /> Loading containers...
        </div>
      ) : containers.length === 0 ? (
        <div className="empty">No containers found.</div>
      ) : (
        <div className="card card--flush">
          <div className="table-responsive">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Stack</th>
                  <th>Image</th>
                  <th>State</th>
                  <th>CPU</th>
                  <th>Memory</th>
                  <th className="data-table-actions">Actions</th>
                </tr>
              </thead>
              <tbody>
                {containers.map((container) => {
                  const stack = stackFor(container.project);
                  const running = container.state === 'running';
                  return (
                    <tr key={container.id}>
                      <td data-label="Name">
                        <span className="mono">{container.name}</span>
                        <div className="faint">{portCount(container.ports)}</div>
                      </td>
                      <td data-label="Stack">
                        {stack ? (
                          <Link to={`/stacks/${encodeURIComponent(stack.name)}`}>{stack.name}</Link>
                        ) : (
                          <span className="faint">-</span>
                        )}
                      </td>
                      <td data-label="Image" className="mono">
                        {container.image}
                      </td>
                      <td data-label="State">
                        <ContainerStateBadge state={container.state} />
                      </td>
                      <td data-label="CPU">{running ? percent(container.cpuPercent) : '-'}</td>
                      <td data-label="Memory">
                        {running ? bytes(container.memoryBytes) : '-'}
                      </td>
                      <td data-label="Actions" className="data-table-actions">
                        <button className="btn btn-sm" onClick={() => setDetails(container)}>
                          Details
                        </button>
                        <button
                          className="btn btn-sm"
                          disabled={!running || busy === container.id}
                          onClick={() => stop(container.id)}
                        >
                          Stop
                        </button>
                        {stack === undefined && (
                          <button
                            className="btn btn-sm"
                            disabled={busy === container.id}
                            onClick={() => openAdopt(container)}
                          >
                            Create stack
                          </button>
                        )}
                        <button
                          className="btn btn-sm btn-danger"
                          disabled={busy === container.id}
                          onClick={() => setRemoving(container)}
                        >
                          Remove
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      <Confirm
        open={removing !== null}
        title={`Remove container ${removing?.name ?? ''}`}
        busy={busy === removing?.id}
        onConfirm={remove}
        onClose={() => setRemoving(null)}
      >
        The container is force removed. Its stack definition is untouched, so a stack update can
        recreate it.
      </Confirm>

      <Modal
        open={details !== null}
        title={details?.name ?? ''}
        onClose={() => setDetails(null)}
        footer={
          <button className="btn" onClick={() => setDetails(null)}>
            Close
          </button>
        }
      >
        {details && (
          <div className="stack">
            <div className="detail-row">
              <span className="detail-key">Image</span>
              <span className="detail-val mono">{details.image}</span>
            </div>
            {details.imageId && (
              <div className="detail-row">
                <span className="detail-key">Image id</span>
                <span className="detail-val mono faint">{details.imageId.replace('sha256:', '')}</span>
              </div>
            )}
            <div className="detail-row">
              <span className="detail-key">State</span>
              <span className="detail-val">
                <ContainerStateBadge state={details.state} />
              </span>
            </div>
            <div className="detail-row">
              <span className="detail-key">Stack</span>
              <span className="detail-val">
                {stackFor(details.project) ? (
                  <Link to={`/stacks/${encodeURIComponent(stackFor(details.project)!.name)}`}>
                    {stackFor(details.project)!.name}
                  </Link>
                ) : (
                  <span className="faint">-</span>
                )}
              </span>
            </div>
            <div className="detail-row">
              <span className="detail-key">Created</span>
              <span className="detail-val">{timestamp(details.createdAt)}</span>
            </div>
            <div className="detail-row">
              <span className="detail-key">CPU</span>
              <span className="detail-val">
                {details.state === 'running' ? percent(details.cpuPercent) : '-'}
              </span>
            </div>
            <div className="detail-row">
              <span className="detail-key">Memory</span>
              <span className="detail-val">
                {details.state === 'running'
                  ? `${bytes(details.memoryBytes)} of ${bytes(details.memoryLimitBytes)}`
                  : '-'}
              </span>
            </div>
            <div className="detail-row">
              <span className="detail-key">Ports</span>
              <span className="detail-val">
                {portList(details.ports).length === 0 ? (
                  <span className="faint">-</span>
                ) : (
                  <span className="stack">
                    {portList(details.ports).map((port) => (
                      <PortLink key={port} port={port} />
                    ))}
                  </span>
                )}
              </span>
            </div>
            <div className="detail-row">
              <span className="detail-key">ID</span>
              <span className="detail-val mono">{details.id}</span>
            </div>
          </div>
        )}
      </Modal>

      <Modal
        open={adopting !== null}
        title={
          adoptTarget === ''
            ? `Create stack from ${adopting?.name ?? ''}`
            : `Add ${adopting?.name ?? ''} to ${adoptTarget}`
        }
        onClose={() => setAdopting(null)}
        footer={
          <>
            <button className="btn" onClick={() => setAdopting(null)}>
              Cancel
            </button>
            <button
              className="btn btn-primary"
              disabled={busy !== null || (adoptTarget === '' && adoptName.trim() === '')}
              onClick={adopt}
            >
              {busy === adopting?.id
                ? 'Working...'
                : adoptTarget === ''
                  ? 'Create stack'
                  : 'Add to stack'}
            </button>
          </>
        }
      >
        <div className="stack">
          <p>
            Stacker reads the image, environment, published ports and mounts from the running
            container and writes them into a compose stack.
          </p>
          <label className="field">
            <span className="field-label">Add to</span>
            <select
              className="select"
              value={adoptTarget}
              onChange={(event) => setAdoptTarget(event.target.value)}
            >
              <option value="">New stack</option>
              {stacks.map((stack) => (
                <option key={stack.name} value={stack.name}>
                  {stack.name}
                </option>
              ))}
            </select>
          </label>
          {adoptTarget === '' ? (
            <label className="field">
              <span className="field-label">Stack name</span>
              <input
                className="input mono"
                value={adoptName}
                onChange={(event) => setAdoptName(event.target.value)}
              />
            </label>
          ) : (
            <p className="field-hint">
              The container becomes the service <span className="mono">{suggestName(adopting?.name ?? '')}</span> in{' '}
              <span className="mono">{adoptTarget}</span>. Start the stack afterwards to apply it.
            </p>
          )}
          <p className="muted">
            The container keeps running, so stop it before starting the stack - otherwise its ports
            and container name stay taken. If it belongs to another compose project, stop that
            project first.
          </p>
        </div>
      </Modal>
    </div>
  );
}

const portList = (ports: string | null): string[] =>
  (ports ?? '')
    .split(',')
    .map((port) => port.trim())
    .filter(Boolean);

const portCount = (ports: string | null): string => {
  const count = portList(ports).length;
  if (count === 0) {
    return '-';
  }
  return count === 1 ? '1 port' : `${count} ports`;
};
