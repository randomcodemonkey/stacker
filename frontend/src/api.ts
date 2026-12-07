import type {
  ApiToken,
  BuildInfo,
  ContainerInfo,
  CreatedToken,
  ImageInfo,
  NetworkInfo,
  Snapshot,
  Stack,
  Settings,
  StackDetail,
  UserInfo,
  VolumeInfo,
} from './types';

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (init.body !== undefined && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  const response = await fetch(path, { ...init, headers, credentials: 'same-origin' });

  if (response.status === 401) {
    window.dispatchEvent(new Event('stacker:unauthorized'));
    throw new ApiError(401, 'Not signed in');
  }
  if (!response.ok) {
    let message = response.statusText || `Request failed (${response.status})`;
    try {
      const body = (await response.json()) as { message?: string };
      message = body.message ?? message;
    } catch {
      // non JSON error body
    }
    throw new ApiError(response.status, message);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

export function errorMessage(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}

export const api = {
  me: () => request<UserInfo>('/api/v1/user'),
  getSettings: () => request<Settings>('/api/settings'),
  setSettings: (settings: Settings) =>
    request<Settings>('/api/settings', { method: 'PUT', body: JSON.stringify(settings) }),
  login: async (username: string, password: string) => {
    const body = new URLSearchParams({ username, password });
    const response = await fetch('/login', {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString(),
    });
    if (!response.ok) {
      throw new ApiError(response.status, 'Invalid username or password');
    }
    return (await response.json()) as UserInfo;
  },
  logout: () => {
    window.location.href = '/logout';
  },

  snapshot: () => request<Snapshot>('/api/snapshot'),

  build: () => request<BuildInfo>('/api/version'),

  stack: (name: string) => request<StackDetail>(`/api/stacks/${encodeURIComponent(name)}`),
  createStack: (name: string, yaml: string, env: Record<string, string>) =>
    request<Stack>('/api/stacks', { method: 'POST', body: JSON.stringify({ name, yaml, env }) }),
  updateStack: (name: string, patch: { yaml?: string; env?: Record<string, string> }) =>
    request<Stack>(`/api/stacks/${encodeURIComponent(name)}`, {
      method: 'PUT',
      body: JSON.stringify(patch),
    }),
  removeStack: (name: string) =>
    request<void>(`/api/stacks/${encodeURIComponent(name)}`, { method: 'DELETE' }),
  stackAction: (name: string, action: 'up' | 'restart' | 'stop') =>
    request<{ ok: boolean }>(`/api/stacks/${encodeURIComponent(name)}/${action}`, {
      method: 'POST',
    }),

  containers: () => request<ContainerInfo[]>('/api/containers'),
  stopContainer: (id: string) =>
    request<void>(`/api/containers/${encodeURIComponent(id)}/stop`, { method: 'POST' }),
  createStackFromContainer: (id: string, name: string) =>
    request<Stack>(
      `/api/containers/${encodeURIComponent(id)}/stack?name=${encodeURIComponent(name)}`,
      { method: 'POST' },
    ),
  addContainerToStack: (id: string, stack: string) =>
    request<Stack>(
      `/api/containers/${encodeURIComponent(id)}/stack?stack=${encodeURIComponent(stack)}`,
      { method: 'POST' },
    ),
  removeContainer: (id: string) =>
    request<void>(`/api/containers/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  images: () => request<ImageInfo[]>('/api/images'),
  pullImage: (ref: string) =>
    request<void>('/api/images/pull', { method: 'POST', body: JSON.stringify({ ref }) }),
  removeImage: (id: string) =>
    request<void>(`/api/images/${encodeURIComponent(id)}`, { method: 'DELETE' }),

  volumes: () => request<VolumeInfo[]>('/api/volumes'),
  createVolume: (name: string) =>
    request<void>('/api/volumes', { method: 'POST', body: JSON.stringify({ name }) }),
  removeVolume: (name: string) =>
    request<void>(`/api/volumes/${encodeURIComponent(name)}`, { method: 'DELETE' }),

  networks: () => request<NetworkInfo[]>('/api/networks'),
  createNetwork: (name: string) =>
    request<void>('/api/networks', { method: 'POST', body: JSON.stringify({ name }) }),
  addNetworkToStack: (name: string, stack: string) =>
    request<Stack>(
      `/api/networks/${encodeURIComponent(name)}/stacks/${encodeURIComponent(stack)}`,
      { method: 'POST' },
    ),

  env: () => request<Record<string, string>>('/api/env'),
  setEnv: (key: string, value: string) =>
    request<Record<string, string>>('/api/env', {
      method: 'PUT',
      body: JSON.stringify({ key, value }),
    }),
  removeEnv: (key: string) =>
    request<Record<string, string>>(`/api/env/${encodeURIComponent(key)}`, { method: 'DELETE' }),

  tokens: () => request<ApiToken[]>('/api/tokens'),
  createToken: (name: string) =>
    request<CreatedToken>('/api/tokens', { method: 'POST', body: JSON.stringify({ name }) }),
  removeToken: (id: string) =>
    request<void>(`/api/tokens/${encodeURIComponent(id)}`, { method: 'DELETE' }),
};

export function parseEnv(text: string): Record<string, string> {
  const result: Record<string, string> = {};
  for (const raw of text.split('\n')) {
    const line = raw.trim();
    if (line === '' || line.startsWith('#')) {
      continue;
    }
    const separator = line.indexOf('=');
    if (separator <= 0) {
      throw new Error(`Invalid line (expected KEY=VALUE): ${line}`);
    }
    const key = line.slice(0, separator).trim();
    if (!/^[A-Za-z_][A-Za-z0-9_]*$/.test(key)) {
      throw new Error(`Invalid variable name: ${key}`);
    }
    result[key] = line.slice(separator + 1);
  }
  return result;
}

export function formatEnv(env: Record<string, string>): string {
  return Object.entries(env)
    .map(([key, value]) => `${key}=${value}`)
    .join('\n');
}
