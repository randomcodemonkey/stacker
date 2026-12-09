// node src/ansi.check.mjs
import { ansiLines } from './ansi.ts';

const text = (raw) => ansiLines([raw]).map((l) => l.map((s) => s.text).join('')).join('\n');
const spans = (raw) =>
  JSON.stringify(
    ansiLines([raw])[0].map((s) => ({
      t: s.text,
      c: s.color,
      b: s.bold,
      d: s.dim,
      i: s.italic,
      u: s.underline,
    })),
  );

const checks = [
  ['plain', text('hello'), 'hello'],
  ['carriage return overwrites', text('abcdef\rXY'), 'XYcdef'],
  ['erase line', text('\u001b[Kaurora-1 up'), 'aurora-1 up'],
  ['progress settles on the last frame', text('10%\r 90%\r100%'), '100%'],
  ['erase from cursor', text('12345\u001b[2K'), ''],
  ['several lines', text('a\nb\nc'), 'a\nb\nc'],
  ['colour', spans('\u001b[31mred\u001b[0m plain'), JSON.stringify([
    { t: 'red', c: 'var(--c-danger)' },
    { t: ' plain' },
  ])],
  ['intensity reset keeps colour', spans('\u001b[1;32mok\u001b[22m!'), JSON.stringify([
    { t: 'ok', c: 'var(--c-success)', b: true },
    { t: '!', c: 'var(--c-success)' },
  ])],
  ['256 colour', spans('\u001b[38;5;196mx'), JSON.stringify([{ t: 'x', c: 'rgb(255,0,0)' }])],
];
for (const [name, got, want] of checks) {
  if (JSON.stringify(got) !== JSON.stringify(want)) {
    throw new Error(`${name}: got ${JSON.stringify(got)} want ${JSON.stringify(want)}`);
  }
}
console.log(`ansi ok (${checks.length} checks)`);
