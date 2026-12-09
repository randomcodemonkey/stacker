// Turns `docker logs` text into spans: carriage returns, erases and cursor
// moves are applied to a line buffer (so progress output lands as its final
// state) and SGR colours become theme tokens.
// ponytail: only CSI sequences are honoured; OSC titles and other ESC forms are
// dropped. Swap in a real terminal emulator if a log ever needs one.

export interface Span {
  text: string;
  color?: string;
  bold?: boolean;
  dim?: boolean;
  italic?: boolean;
  underline?: boolean;
}

interface Style {
  color?: string;
  bold?: boolean;
  dim?: boolean;
  italic?: boolean;
  underline?: boolean;
}

interface Cell {
  ch: string;
  style: Style;
}

const PALETTE = [
  'var(--c-muted)',
  'var(--c-danger)',
  'var(--c-success)',
  'var(--c-warning)',
  'var(--c-info)',
  'var(--c-accent)',
  'var(--c-info-bright)',
  'var(--c-text)',
  'var(--c-muted)',
  'var(--c-danger-bright)',
  'var(--c-success-bright)',
  'var(--c-warning-bright)',
  'var(--c-info-bright)',
  'var(--c-accent)',
  'var(--c-info-bright)',
  'var(--c-text)',
];

const CSI = /^\u001b\[([0-9;]*)([@-~])/;

/** xterm 256-colour index as a CSS colour. */
function extended(n: number): string {
  if (n < 16) {
    return PALETTE[n];
  }
  if (n < 232) {
    const value = (v: number) => (v === 0 ? 0 : 55 + v * 40);
    const c = n - 16;
    return `rgb(${value(Math.floor(c / 36))},${value(Math.floor(c / 6) % 6)},${value(c % 6)})`;
  }
  const grey = 8 + (n - 232) * 10;
  return `rgb(${grey},${grey},${grey})`;
}

function sgr(style: Style, params: string): Style {
  const codes = params === '' ? [0] : params.split(';').map(Number);
  let next: Style = { ...style };
  for (let i = 0; i < codes.length; i++) {
    const code = codes[i];
    if (code === 0) {
      next = {};
    } else if (code === 1) {
      next.bold = true;
    } else if (code === 2) {
      next.dim = true;
    } else if (code === 3) {
      next.italic = true;
    } else if (code === 4) {
      next.underline = true;
    } else if (code === 22) {
      delete next.bold;
      delete next.dim;
    } else if (code === 23) {
      delete next.italic;
    } else if (code === 24) {
      delete next.underline;
    } else if (code >= 30 && code <= 37) {
      next.color = PALETTE[code - 30];
    } else if (code >= 90 && code <= 97) {
      next.color = PALETTE[code - 90 + 8];
    } else if (code === 39) {
      delete next.color;
    } else if (code === 38 || code === 48) {
      const mode = codes[i + 1];
      let color: string | undefined;
      if (mode === 5) {
        color = extended(codes[i + 2]);
        i += 2;
      } else if (mode === 2) {
        color = `rgb(${codes[i + 2]},${codes[i + 3]},${codes[i + 4]})`;
        i += 4;
      }
      if (code === 38 && color !== undefined) {
        next.color = color;
      }
    }
  }
  return next;
}

function sameStyle(a: Style, b: Style): boolean {
  return (
    a.color === b.color &&
    a.bold === b.bold &&
    a.dim === b.dim &&
    a.italic === b.italic &&
    a.underline === b.underline
  );
}

/** Renders log lines, one span list per line. */
export function ansiLines(lines: string[]): Span[][] {
  const rows: Cell[][] = [[]];
  let row = 0;
  let col = 0;
  let style: Style = {};

  const cells = (index: number): Cell[] => (rows[index] ??= []);
  const put = (ch: string) => {
    const line = cells(row);
    while (line.length < col) {
      line.push({ ch: ' ', style: {} });
    }
    line[col] = { ch, style };
    col += 1;
  };

  const raw = lines.join('\n');
  for (let i = 0; i < raw.length; ) {
    const ch = raw[i];
    if (ch === '\u001b') {
      const match = CSI.exec(raw.slice(i));
      if (match === null) {
        i += raw[i + 1] === ']' ? 2 : 1;
        continue;
      }
      i += match[0].length;
      const count = match[1] === '' ? 1 : Number.parseInt(match[1], 10) || 1;
      const line = cells(row);
      switch (match[2]) {
        case 'm':
          style = sgr(style, match[1]);
          break;
        case 'K':
          if (match[1] === '1') {
            for (let k = 0; k < col; k++) {
              line[k] = { ch: ' ', style: {} };
            }
          } else if (match[1] === '2') {
            line.length = 0;
          } else {
            line.length = Math.min(line.length, col);
          }
          break;
        case 'J':
          if (match[1] === '2') {
            rows.length = 1;
            row = 0;
            col = 0;
          }
          break;
        case 'A':
          row = Math.max(0, row - count);
          break;
        case 'B':
          row += count;
          break;
        case 'C':
          col += count;
          break;
        case 'D':
          col = Math.max(0, col - count);
          break;
        default:
          break;
      }
      continue;
    }
    i += 1;
    if (ch === '\n') {
      row += 1;
      col = 0;
      cells(row);
    } else if (ch === '\r') {
      col = 0;
    } else if (ch === '\b') {
      col = Math.max(0, col - 1);
    } else if (ch >= ' ') {
      put(ch);
    }
  }

  return rows.map((cellsOfRow) => {
    let end = cellsOfRow.length;
    while (end > 0 && cellsOfRow[end - 1].ch === ' ') {
      end -= 1;
    }
    const spans: Span[] = [];
    for (let k = 0; k < end; k++) {
      const cell = cellsOfRow[k];
      const last = spans.at(-1);
      if (last !== undefined && sameStyle(last, cell.style)) {
        last.text += cell.ch;
      } else {
        spans.push({ text: cell.ch, ...cell.style });
      }
    }
    return spans;
  });
}
