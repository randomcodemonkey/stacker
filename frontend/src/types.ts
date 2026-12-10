export type StackStatus =
  | 'not-deployed'
  | 'modified'
  | 'update-available'
  | 'stopped'
  | 'degraded'
  | 'up-to-date';

export interface ContainerInfo {
  id: string;
  name: string;
  image: string;
  imageId: string | null;
  state: string;
  status: string;
  createdAt: string;
  ports: string;
  project: string | null;
  service: string | null;
  cpuPercent: number;
  memoryBytes: number;
  memoryLimitBytes: number;
  memoryPercent: number;
}

export interface StackView {
  name: string;
  project: string;
  status: StackStatus;
  deployed: boolean;
  yamlModified: boolean;
  newImageAvailable: boolean;
  running: number;
  total: number;
  services: string[];
  imageRefs: string[];
  env: Record<string, string>;
  containers: ContainerInfo[];
  createdAt: string;
  updatedAt: string;
  deployedAt: string | null;
  error: string | null;
}

export interface Stack {
  name: string;
  yaml: string;
  env: Record<string, string>;
  createdAt: string;
  updatedAt: string;
  deployedAt: string | null;
  deployedDigest: string | null;
}

export interface StackDetail extends Stack {
  view: StackView | null;
}

export interface ImageInfo {
  id: string;
  repository: string;
  tag: string;
  ref: string;
  size: string;
  createdAt: string;
  stacks: string[];
}

export interface VolumeInfo {
  name: string;
  driver: string;
  size: string;
  mountpoint: string;
  project: string | null;
  stack: string | null;
  links: number;
}

export interface NetworkInfo {
  id: string;
  name: string;
  driver: string;
  scope: string;
  subnet: string;
  internal: boolean;
  stacks: string[];
  containers: string[];
}

export interface Snapshot {
  at: string;
  error: string | null;
  stacks: StackView[];
  containers: ContainerInfo[];
  images: ImageInfo[];
  volumes: VolumeInfo[];
  networks: NetworkInfo[];
}

export interface ApiToken {
  id: string;
  name: string;
  prefix: string;
  createdAt: string;
  lastUsedAt: string | null;
}

export interface CreatedToken {
  token: string;
  details: ApiToken;
}

export interface UserInfo {
  authenticated: boolean;
  name: string | null;
  roles?: string[];
}

export interface BuildInfo {
  version: string;
  commit: string;
}

export interface Settings {
  autoStart: boolean;
}
