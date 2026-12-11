import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, errorMessage, parseEnv } from '../api';
import { useLive } from '../live';
import type { StackView } from '../types';
import { ContainerRow } from '../components/ContainerRow';
import { StackStatusBadge } from '../components/StatusBadge';
import { Modal } from '../components/Modal';
import { Confirm } from '../components/Confirm';
import { toast } from '../format';

const SAMPLE = `services:
  web:
    image: nginx:1.27
    ports:
      - "8080:80"
`;

function StackCard({
  stack,
  busy,
  onAction,
  onRemove,
}: {
  stack: StackView;
  busy: boolean;
  onAction: (name: string, action: 'up' | 'restart' | 'stop') => void;
  onRemove: (name: string) => void;
}) {
  return (
    <div className={`card ${stack.status === 'degraded' ? 'card-warning' : ''}`}>
      <div className="card-header">
        <span className="card-title">
          <Link to={`/stacks/${encodeURIComponent(stack.name)}`} className="mono">
            {stack.name}
          </Link>
        </span>
        <div className="card-actions">
          <StackStatusBadge status={stack.status} />
        </div>
      </div>
      <div className="card-body stack">
        <div className="row">
          <span className="badge">
            {stack.running}/{stack.total} up
          </span>
          {stack.yamlModified && <span className="badge warning">yaml modified</span>}
          {stack.newImageAvailable && <span className="badge info">new image available</span>}
          {!stack.deployed && <span className="badge">not deployed</span>}
        </div>

        {stack.containers.length > 0 ? (
          <ul className="list">
            {stack.containers.map((container) => (
              <ContainerRow key={container.id} container={container} />
            ))}
          </ul>
        ) : (
          <span className="faint">No containers running.</span>
        )}
      </div>
      <div className="card-footer">
        <div className="btn-group grow">
          <button
            className="btn btn-primary btn-sm"
            disabled={busy}
            onClick={() => onAction(stack.name, 'up')}
          >
            <i className="fa-solid fa-play" aria-hidden="true" />{' '}
            {stack.deployed ? 'Update' : 'Start'}
          </button>
          <button
            className="btn btn-sm"
            disabled={busy || !stack.deployed}
            onClick={() => onAction(stack.name, 'restart')}
          >
            <i className="fa-solid fa-rotate-right" aria-hidden="true" /> Restart
          </button>
          <button
            className="btn btn-sm"
            disabled={busy || stack.running === 0}
            onClick={() => onAction(stack.name, 'stop')}
          >
            <i className="fa-solid fa-stop" aria-hidden="true" /> Stop
          </button>
          <button
            className="btn btn-danger btn-sm row-end"
            disabled={busy}
            onClick={() => onRemove(stack.name)}
          >
            <i className="fa-solid fa-trash" aria-hidden="true" /> Remove
          </button>
        </div>
      </div>
    </div>
  );
}

function CreateStackModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [name, setName] = useState('');
  const [yaml, setYaml] = useState(SAMPLE);
  const [envText, setEnvText] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const reset = () => {
    setName('');
    setYaml(SAMPLE);
    setEnvText('');
    setError(null);
  };

  const close = () => {
    reset();
    onClose();
  };

  const create = async () => {
    setBusy(true);
    setError(null);
    try {
      await api.createStack(name.trim(), yaml, parseEnv(envText));
      toast(`Stack ${name.trim()} created`, 'success');
      reset();
      onClose();
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      open={open}
      title="New stack"
      onClose={close}
      size="modal-lg"
      footer={
        <>
          <button className="btn" onClick={close}>
            Cancel
          </button>
          <button className="btn btn-primary" disabled={busy || name.trim() === ''} onClick={create}>
            {busy ? 'Creating...' : 'Create stack'}
          </button>
        </>
      }
    >
      <div className="stack">
        {error !== null && <div className="alert danger">{error}</div>}
        <div className="field">
          <label className="field-label" htmlFor="stack-name">
            Name
          </label>
          <input
            className="input mono"
            id="stack-name"
            placeholder="my-stack"
            value={name}
            onChange={(event) => setName(event.target.value)}
          />
          <span className="field-hint">
            Lowercase letters, digits, '-' or '_'. Used as the compose project name.
          </span>
        </div>
        <div className="field">
          <label className="field-label" htmlFor="stack-yaml">
            Compose yaml
          </label>
          <textarea
            className="textarea mono"
            id="stack-yaml"
            rows={10}
            spellCheck={false}
            value={yaml}
            onChange={(event) => setYaml(event.target.value)}
          />
        </div>
        <div className="field">
          <label className="field-label" htmlFor="stack-env">
            Environment variables (optional)
          </label>
          <textarea
            className="textarea mono"
            id="stack-env"
            rows={3}
            spellCheck={false}
            placeholder={'TAG=1.27\nTZ=Europe/Helsinki'}
            value={envText}
            onChange={(event) => setEnvText(event.target.value)}
          />
          <span className="field-hint">One KEY=VALUE per line. Global variables are merged in.</span>
        </div>
      </div>
    </Modal>
  );
}

export function StacksPage() {
  const { snapshot } = useLive();
  const stacks = [...(snapshot?.stacks ?? [])].sort((a, b) => a.name.localeCompare(b.name));
  const [creating, setCreating] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [removing, setRemoving] = useState<string | null>(null);
  const [pending, setPending] = useState<{ name: string; action: 'restart' | 'stop' } | null>(null);
  const [removeBusy, setRemoveBusy] = useState(false);

  const act = async (name: string, action: 'up' | 'restart' | 'stop') => {
    setBusy(name);
    try {
      await api.stackAction(name, action);
      toast(`Stack ${name}: ${action} done`, 'success');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
      setPending(null);
    }
  };

  const request = (name: string, action: 'up' | 'restart' | 'stop') => {
    if (action === 'up') {
      void act(name, action);
    } else {
      setPending({ name, action });
    }
  };

  const remove = async () => {
    if (removing === null) {
      return;
    }
    setRemoveBusy(true);
    try {
      await api.removeStack(removing);
      toast(`Stack ${removing} removed`, 'success');
      setRemoving(null);
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setRemoveBusy(false);
    }
  };

  const modified = stacks.filter((stack) => stack.yamlModified).length;
  const outdated = stacks.filter((stack) => stack.newImageAvailable).length;

  return (
    <div className="stack-lg">
      <div className="header-row">
        <span className="muted">
          {stacks.length} compose project{stacks.length === 1 ? '' : 's'}
        </span>
        {modified > 0 && <span className="badge warning">{modified} modified</span>}
        {outdated > 0 && (
          <span className="badge info">{outdated} new image available</span>
        )}
        <div className="header-actions">
          <button className="btn btn-primary" onClick={() => setCreating(true)}>
            <i className="fa-solid fa-plus" aria-hidden="true" /> New stack
          </button>
        </div>
      </div>

      {snapshot?.error && (
        <div className="alert warning">
          <span className="alert-icon" data-icon="warning" aria-hidden="true" />
          <div className="alert-body">
            <span className="alert-title">Docker reported a problem</span>
            {snapshot.error}
          </div>
        </div>
      )}

      {snapshot === null ? (
        <div className="loading-block">
          <span className="spinner spinner--lg" /> Loading stacks...
        </div>
      ) : stacks.length === 0 ? (
        <div className="empty">No stacks yet. Create one to get started.</div>
      ) : (
        <div className="grid-auto grid-auto--wide">
          {stacks.map((stack) => (
            <StackCard
              key={stack.name}
              stack={stack}
              busy={busy === stack.name}
              onAction={request}
              onRemove={setRemoving}
            />
          ))}
        </div>
      )}

      <CreateStackModal open={creating} onClose={() => setCreating(false)} />

      <Confirm
        open={removing !== null}
        title={`Remove stack ${removing ?? ''}`}
        busy={removeBusy}
        checkbox={`I understand the ${removing ?? ''} stack definition will be deleted`}
        onConfirm={remove}
        onClose={() => setRemoving(null)}
      >
        This runs <code>docker compose down</code> and deletes the stack definition. Named volumes are
        kept. Environment variables are not affected.
      </Confirm>

      <Confirm
        open={pending !== null}
        title={`${pending?.action === 'stop' ? 'Stop' : 'Restart'} stack ${pending?.name ?? ''}`}
        confirmLabel={pending?.action === 'stop' ? 'Stop' : 'Restart'}
        dangerous={false}
        busy={busy !== null}
        onConfirm={() => pending !== null && act(pending.name, pending.action)}
        onClose={() => setPending(null)}
      >
        {pending?.action === 'stop'
          ? 'Stops every container of the stack. Containers and volumes are kept.'
          : 'Restarts every container of the stack in place. Nothing is rebuilt and no image is pulled.'}
      </Confirm>
    </div>
  );
}
