import type { StackStatus } from '../types';

const STACK_STATUS: Record<StackStatus, { label: string; variant: string }> = {
  'not-deployed': { label: 'not deployed', variant: '' },
  'up-to-date': { label: 'up to date', variant: 'success' },
  modified: { label: 'yaml modified', variant: 'warning' },
  'update-available': { label: 'new image available', variant: 'info' },
  stopped: { label: 'stopped', variant: '' },
  degraded: { label: 'degraded', variant: 'warning' },
};

export function StackStatusBadge({ status }: { status: StackStatus }) {
  const style = STACK_STATUS[status] ?? { label: status, variant: '' };
  return <span className={`badge ${style.variant}`}>{style.label}</span>;
}

export function ContainerStateBadge({ state }: { state: string }) {
  const variant =
    state === 'running' ? 'success' : state === 'exited' || state === 'dead' ? 'danger' : 'warning';
  return <span className={`badge ${variant}`}>{state}</span>;
}
