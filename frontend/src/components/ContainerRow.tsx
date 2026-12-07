import type { ContainerInfo } from '../types';
import { bytes, percent } from '../format';

/** One container row with live cpu and memory usage. */
export function ContainerRow({ container }: { container: ContainerInfo }) {
  const running = container.state === 'running';
  return (
    <li className="list-item">
      <span
        className={`connection-dot ${
          running ? 'dot-green' : container.state === 'exited' ? 'dot-red' : 'dot-gray'
        }`}
      />
      <div className="list-item-main">
        <span className="list-item-title">{container.service ?? container.name}</span>
        {container.service && container.service !== container.name && (
          <span className="list-item-meta">{container.name}</span>
        )}
        <span className="list-item-meta">
          {running
            ? `cpu ${percent(container.cpuPercent)} - mem ${bytes(container.memoryBytes)} (${percent(
                container.memoryPercent,
              )})`
            : container.status}
        </span>
        {running && (
          <div className="progress-bar progress-bar--thin">
            <div
              className="progress-fill"
              style={{ width: `${Math.min(100, container.memoryPercent)}%` }}
            />
          </div>
        )}
      </div>
    </li>
  );
}
