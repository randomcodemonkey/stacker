import { Fragment } from 'react';

/** A host binding docker prints as "0.0.0.0:4545->8090/tcp". */
const BOUND = /^(0\.0\.0\.0):(\d+)(.*)$/;

/** One port entry; a 0.0.0.0 binding links to that port on the host serving stacker. */
export function PortLink({ port }: { port: string }) {
  const bound = BOUND.exec(port);
  if (bound === null) {
    return <span className="mono">{port}</span>;
  }
  return (
    <span className="mono">
      <a href={`http://${window.location.hostname}:${bound[2]}`} target="_blank" rel="noreferrer">
        {bound[1]}:{bound[2]}
      </a>
      {bound[3]}
    </span>
  );
}

/** A docker ports string as a comma separated list of links. */
export function Ports({ ports }: { ports: string | null }) {
  const entries = (ports ?? '')
    .split(',')
    .map((entry) => entry.trim())
    .filter(Boolean);
  if (entries.length === 0) {
    return <span className="faint">no published ports</span>;
  }
  return (
    <>
      {entries.map((entry, index) => (
        <Fragment key={`${entry}-${index}`}>
          {index > 0 && ', '}
          <PortLink port={entry} />
        </Fragment>
      ))}
    </>
  );
}
