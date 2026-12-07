export function bytes(value: number): string {
  if (!value || value <= 0) {
    return '0 B';
  }
  const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB'];
  let index = 0;
  let size = value;
  while (size >= 1024 && index < units.length - 1) {
    size /= 1024;
    index += 1;
  }
  return `${size.toFixed(size >= 10 || index === 0 ? 0 : 1)} ${units[index]}`;
}

export function percent(value: number): string {
  return `${value.toFixed(value >= 10 ? 0 : 1)}%`;
}

export function timestamp(value: string | null | undefined): string {
  if (!value) {
    return '-';
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString();
}

export function toast(
  message: string,
  variant?: 'success' | 'danger' | 'warning' | 'info',
  title?: string,
): void {
  window.aurora?.toast(message, { variant, title });
}
