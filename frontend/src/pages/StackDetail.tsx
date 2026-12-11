import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ansiLines } from '../ansi';
import { api, errorMessage, formatEnv, parseEnv } from '../api';
import { useLive, useLogStream } from '../live';
import type { StackDetail } from '../types';
import { ContainerStateBadge, StackStatusBadge } from '../components/StatusBadge';
import { Confirm } from '../components/Confirm';
import { Ports } from '../components/Ports';
import { bytes, percent, timestamp, toast } from '../format';

export function StackDetailPage() {
  const { name = '' } = useParams();
  const navigate = useNavigate();
  const live = useLive();
  const view = live.snapshot?.stacks.find((stack) => stack.name === name) ?? null;

  const [detail, setDetail] = useState<StackDetail | null>(null);
  const [yaml, setYaml] = useState('');
  const [envText, setEnvText] = useState('');
  const [service, setService] = useState('');
  const [logOn, setLogOn] = useState(true);
  const [busy, setBusy] = useState<string | null>(null);
  const [confirmRemove, setConfirmRemove] = useState(false);
  const [pending, setPending] = useState<'restart' | 'stop' | null>(null);
  const [saving, setSaving] = useState(false);
  const logsRef = useRef<HTMLPreElement>(null);
  // Follow the tail only while the box is scrolled to the bottom: a reader who
  // scrolled up keeps their place as new lines arrive.
  const followRef = useRef(true);

  const load = useCallback(async () => {
    try {
      const loaded = await api.stack(name);
      setDetail(loaded);
      setYaml(loaded.yaml);
      setEnvText(formatEnv(loaded.env));
    } catch (e) {
      toast(errorMessage(e), 'danger');
    }
  }, [name]);

  useEffect(() => {
    void load();
    setService('');
    setLogOn(true);
  }, [load]);

  const logUrl =
    logOn && detail !== null
      ? `/api/stacks/${encodeURIComponent(name)}/logs${
          service === '' ? '' : `?service=${encodeURIComponent(service)}`
        }`
      : null;
  const { lines, status } = useLogStream(logUrl);
  const rendered = useMemo(() => ansiLines(lines), [lines]);

  useEffect(() => {
    const element = logsRef.current;
    if (element !== null && followRef.current) {
      element.scrollTop = element.scrollHeight;
    }
  }, [lines]);

  const act = async (action: 'up' | 'restart' | 'stop') => {
    setBusy(action);
    try {
      await api.stackAction(name, action);
      toast(`Stack ${name}: ${action} done`, 'success');
      await load();
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
      setPending(null);
    }
  };

  const save = async (thenUp: boolean) => {
    setSaving(true);
    try {
      await api.updateStack(name, { yaml, env: parseEnv(envText) });
      toast('Stack definition saved', 'success');
      await load();
      if (thenUp) {
        await act('up');
      }
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setSaving(false);
    }
  };

  const remove = async () => {
    setBusy('remove');
    try {
      await api.removeStack(name);
      toast(`Stack ${name} removed`, 'success');
      navigate('/stacks');
    } catch (e) {
      toast(errorMessage(e), 'danger');
    } finally {
      setBusy(null);
    }
  };

  if (detail === null) {
    return (
      <div className="loading-block">
        <span className="spinner spinner--lg" /> Loading {name}...
      </div>
    );
  }

  const services = view?.services ?? [];

  return (
    <div className="stack-lg">
      <nav className="crumbs" aria-label="Breadcrumb">
        <Link to="/stacks">stacks</Link>
        <span aria-current="page">{name}</span>
      </nav>

      <div className="page-split">
        <div className="page-split-side stack-lg">
          <div className="card">
            <div className="card-header">
              <span className="card-title">{name}</span>
              {view && <StackStatusBadge status={view.status} />}
            </div>
            <div className="card-body stack">
              <div className="row">
                {view && (
                  <span className="badge">
                    {view.running}/{view.total} up
                  </span>
                )}
                {view?.yamlModified && <span className="badge warning">yaml modified</span>}
                {view?.newImageAvailable && <span className="badge info">new image</span>}
                {!view?.deployed && <span className="badge">not deployed</span>}
              </div>
              <div className="detail-row">
                <span className="detail-key">Project</span>
                <span className="detail-val mono">{view?.project ?? `stacker-${name}`}</span>
              </div>
              <div className="detail-row">
                <span className="detail-key">Created</span>
                <span className="detail-val">{timestamp(detail.createdAt)}</span>
              </div>
              <div className="detail-row">
                <span className="detail-key">Updated</span>
                <span className="detail-val">{timestamp(detail.updatedAt)}</span>
              </div>
              <div className="detail-row">
                <span className="detail-key">Deployed</span>
                <span className="detail-val">{timestamp(detail.deployedAt)}</span>
              </div>
              <div className="detail-row">
                <span className="detail-key">Images</span>
                <span className="detail-val mono">
                  {(view?.imageRefs ?? []).join(', ') || '-'}
                </span>
              </div>
            </div>
          </div>

          <div className="card">
            <div className="card-header">
              <span className="card-title">Actions</span>
            </div>
            <div className="card-body btn-group btn-group--vertical">
              <button
                className="btn btn-primary"
                disabled={busy !== null}
                onClick={() => act('up')}
              >
                <i className="fa-solid fa-play" aria-hidden="true" /> {detail.deployedAt ? 'Update' : 'Start'}
              </button>
              <button
                className="btn"
                disabled={busy !== null || !detail.deployedAt}
                onClick={() => setPending('restart')}
              >
                <i className="fa-solid fa-rotate-right" aria-hidden="true" /> Restart
              </button>
              <button
                className="btn"
                disabled={busy !== null || (view?.running ?? 0) === 0}
                onClick={() => setPending('stop')}
              >
                <i className="fa-solid fa-stop" aria-hidden="true" /> Stop
              </button>
              <button
                className="btn btn-danger"
                disabled={busy !== null}
                onClick={() => setConfirmRemove(true)}
              >
                <i className="fa-solid fa-trash" aria-hidden="true" /> Remove stack
              </button>
            </div>
          </div>
        </div>

        <div className="page-split-main stack-lg">
          <div className="card">
            <div className="card-header">
              <span className="card-title">Containers</span>
              <span className="badge">{view?.containers.length ?? 0}</span>
            </div>
            <div className="card-body">
              {view === null || view.containers.length === 0 ? (
                <span className="faint">No containers. Start the stack to create them.</span>
              ) : (
                <div className="table-responsive">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Container</th>
                        <th>State</th>
                        <th>CPU</th>
                        <th>Memory</th>
                        <th className="data-table-actions">Logs</th>
                      </tr>
                    </thead>
                    <tbody>
                      {[...view.containers]
                        .sort((a, b) => a.name.localeCompare(b.name))
                        .map((container) => (
                        <tr key={container.id}>
                          <td data-label="Container">
                            <span className="mono">{container.name}</span>
                            <div className="faint">{container.image}</div>
                            <div className="faint">
                              <Ports ports={container.ports} />
                            </div>
                          </td>
                          <td data-label="State">
                            <ContainerStateBadge state={container.state} />
                          </td>
                          <td data-label="CPU">{percent(container.cpuPercent)}</td>
                          <td data-label="Memory">
                            {bytes(container.memoryBytes)}
                            <div className="progress-bar progress-bar--thin">
                              <div
                                className="progress-fill"
                                style={{ width: `${Math.min(100, container.memoryPercent)}%` }}
                              />
                            </div>
                          </td>
                          <td data-label="Logs" className="data-table-actions">
                            <button
                              className="btn btn-sm"
                              onClick={() => {
                                setService(container.service ?? '');
                                setLogOn(true);
                                followRef.current = true;
                                logsRef.current?.scrollIntoView({ behavior: 'smooth' });
                              }}
                            >
                              Show
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          </div>

          <div className="card">
            <div className="card-header">
              <span className="card-title">
                Logs <span className={`badge ${status === 'streaming' ? 'success pulse' : ''}`}>{status}</span>
              </span>
              <div className="card-actions">
                <select
                  className="select select--sm"
                  value={service}
                  onChange={(event) => {
                    setService(event.target.value);
                    followRef.current = true;
                  }}
                  aria-label="Service"
                >
                  <option value="">all services</option>
                  {services.map((entry) => (
                    <option key={entry} value={entry}>
                      {entry}
                    </option>
                  ))}
                </select>
                <button
                  className="btn btn-sm"
                  onClick={() => {
                    setLogOn((on) => !on);
                    followRef.current = true;
                  }}
                >
                  {logOn ? 'Pause' : 'Resume'}
                </button>
              </div>
            </div>
            <div className="card-body">
              <pre
                className="pre mono"
                ref={logsRef}
                style={{ maxHeight: '24rem', overflow: 'auto' }}
                onScroll={(event) => {
                  const element = event.currentTarget;
                  followRef.current =
                    element.scrollHeight - element.scrollTop - element.clientHeight < 24;
                }}
              >
                {lines.length === 0
                  ? 'Waiting for log output...'
                  : rendered.map((line, lineIndex) => (
                      <div key={lineIndex}>
                        {line.length === 0
                          ? '\n'
                          : line.map((span, spanIndex) => (
                              <span
                                key={spanIndex}
                                style={{
                                  color: span.color,
                                  fontWeight: span.bold ? 600 : undefined,
                                  fontStyle: span.italic ? 'italic' : undefined,
                                  textDecoration: span.underline ? 'underline' : undefined,
                                  opacity: span.dim ? 0.7 : undefined,
                                }}
                              >
                                {span.text}
                              </span>
                            ))}
                      </div>
                    ))}
              </pre>
            </div>
          </div>

          <div className="card">
            <div className="card-header">
              <span className="card-title">Compose yaml</span>
              <div className="card-actions">
                <button className="btn btn-sm" disabled={saving} onClick={() => save(false)}>
                  Save
                </button>
                <button className="btn btn-sm btn-primary" disabled={saving} onClick={() => save(true)}>
                  {saving ? 'Saving...' : 'Save and update'}
                </button>
              </div>
            </div>
            <div className="card-body stack">
              <div className="field">
                <label className="field-label" htmlFor="detail-yaml">
                  Definition
                </label>
                <textarea
                  className="textarea mono"
                  id="detail-yaml"
                  rows={14}
                  spellCheck={false}
                  value={yaml}
                  onChange={(event) => setYaml(event.target.value)}
                />
                <span className="field-hint">
                  Changes are marked as "yaml modified" until the stack is updated.
                </span>
              </div>
              <div className="field">
                <label className="field-label" htmlFor="detail-env">
                  Environment variables
                </label>
                <textarea
                  className="textarea mono"
                  id="detail-env"
                  rows={5}
                  spellCheck={false}
                  value={envText}
                  onChange={(event) => setEnvText(event.target.value)}
                />
                <span className="field-hint">One KEY=VALUE per line. Global variables are merged in.</span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <Confirm
        open={confirmRemove}
        title={`Remove stack ${name}`}
        busy={busy === 'remove'}
        checkbox={`I understand the ${name} stack definition will be deleted`}
        onConfirm={remove}
        onClose={() => setConfirmRemove(false)}
      >
        This runs <code>docker compose down</code> and deletes the stack definition. Named volumes are
        kept.
      </Confirm>

      <Confirm
        open={pending !== null}
        title={`${pending === 'stop' ? 'Stop' : 'Restart'} stack ${name}`}
        confirmLabel={pending === 'stop' ? 'Stop' : 'Restart'}
        dangerous={false}
        busy={busy === pending}
        onConfirm={() => pending !== null && act(pending)}
        onClose={() => setPending(null)}
      >
        {pending === 'stop'
          ? 'Stops every container of the stack. Containers and volumes are kept.'
          : 'Restarts every container of the stack in place. Nothing is rebuilt and no image is pulled.'}
      </Confirm>
    </div>
  );
}
