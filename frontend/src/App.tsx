import { useEffect, useState } from 'react';
import { NavLink, Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import { api } from './api';
import { LiveContext, useSnapshot } from './live';
import type { BuildInfo, UserInfo } from './types';
import { LoginPage } from './pages/Login';
import { StacksPage } from './pages/Stacks';
import { StackDetailPage } from './pages/StackDetail';
import { ContainersPage } from './pages/Containers';
import { ImagesPage } from './pages/Images';
import { VolumesPage } from './pages/Volumes';
import { NetworksPage } from './pages/Networks';
import { SettingsPage } from './pages/Settings';

const THEMES: { value: string; label: string }[] = [
  { value: 'system', label: 'System' },
  { value: 'dawn', label: 'Dawn' },
  { value: 'day', label: 'Day' },
  { value: 'dusk', label: 'Dusk' },
  { value: 'night', label: 'Night' },
];

function ThemeItems() {
  const [theme, setTheme] = useState(
    () => localStorage.getItem('aurora-theme') ?? 'system',
  );
  const apply = (value: string) => {
    setTheme(value);
    localStorage.setItem('aurora-theme', value);
    const root = document.documentElement;
    if (value === 'system') {
      delete root.dataset.theme;
    } else {
      root.dataset.theme = value;
    }
  };

  return (
    <>
      <span className="dropdown-label">Theme</span>
      {THEMES.map((entry) => (
        <button
          key={entry.value}
          className={`dropdown-item ${entry.value === theme ? 'is-active' : ''}`}
          onClick={(event) => {
            apply(entry.value);
            event.currentTarget.closest('.dropdown')?.classList.remove('is-open');
          }}
        >
          {entry.label}
        </button>
      ))}
    </>
  );
}

function pageMeta(pathname: string): { title: string; desc: string } {
  if (pathname.startsWith('/stacks/')) {
    return {
      title: decodeURIComponent(pathname.split('/')[2] ?? ''),
      desc: 'Stack detail, container logs and compose yaml',
    };
  }
  switch (pathname) {
    case '/containers':
      return { title: 'Containers', desc: 'Every docker container on this host' };
    case '/images':
      return { title: 'Images', desc: 'Local images and registry pulls' };
    case '/volumes':
      return { title: 'Volumes', desc: 'Named docker volumes and their size' };
    case '/networks':
      return { title: 'Networks', desc: 'Docker networks, the stacks that use them' };
    case '/settings':
      return { title: 'Settings', desc: 'Global environment variables and API tokens' };
    default:
      return { title: 'Stacks', desc: 'Docker compose stacks managed by stacker' };
  }
}

function Chrome({
  user,
  connected,
  build,
}: {
  user: UserInfo;
  connected: boolean;
  build: BuildInfo | null;
}) {
  const location = useLocation();
  const { title, desc } = pageMeta(location.pathname);

  return (
    <div className="chrome chrome--mobile-header">
      <div className="chrome-top">
        <header className="chrome-header">
          <button
            className="chrome-menu-btn"
            data-chrome-toggle
            aria-label="Open menu"
            aria-expanded="false"
          >
            &#9776;
          </button>
          <a className="chrome-brand" href="/stacks">
            <img className="chrome-logo" src="/logo.svg" alt="" />
            <span className="chrome-brand-text">Stacker</span>
          </a>
          <span className="chrome-bar-title">{title}</span>
          <div className="chrome-actions">
            <span className={`status-badge ${connected ? 'status-connected' : 'status-disconnected'}`}>
              <span className={`connection-dot ${connected ? 'dot-green' : 'dot-red'}`} />
              {connected ? 'live' : 'reconnecting'}
            </span>
            <div className="dropdown">
              <button
                className="chrome-action dropdown-toggle"
                data-dropdown-toggle
                aria-expanded="false"
                aria-haspopup="true"
              >
                {user.name ?? 'account'} <span aria-hidden="true">&#9662;</span>
              </button>
              <div className="dropdown-menu">
                <span className="dropdown-label">Signed in as {user.name}</span>
                <button className="dropdown-item" onClick={() => api.logout()}>
                  Sign out
                </button>
                <div className="dropdown-sep"></div>
                <ThemeItems />
              </div>
            </div>
          </div>
        </header>

        <div className="chrome-nav-region">
          <button className="chrome-drawer-close" data-chrome-close aria-label="Close menu">
            &times;
          </button>
          <div className="chrome-context">
            <div className="chrome-context-main">
              <h1 className="chrome-context-title">{title}</h1>
              <p className="chrome-context-desc">{desc}</p>
            </div>
          </div>
          <nav className="chrome-nav" aria-label="Primary">
            <NavLink
              className={({ isActive }) => `chrome-tab${isActive ? ' is-active' : ''}`}
              to="/stacks"
            >
              Stacks
            </NavLink>
            <NavLink
              className={({ isActive }) => `chrome-tab${isActive ? ' is-active' : ''}`}
              to="/containers"
            >
              Containers
            </NavLink>
            <NavLink
              className={({ isActive }) => `chrome-tab${isActive ? ' is-active' : ''}`}
              to="/images"
            >
              Images
            </NavLink>
            <NavLink
              className={({ isActive }) => `chrome-tab${isActive ? ' is-active' : ''}`}
              to="/volumes"
            >
              Volumes
            </NavLink>
            <NavLink
              className={({ isActive }) => `chrome-tab${isActive ? ' is-active' : ''}`}
              to="/networks"
            >
              Networks
            </NavLink>
            <NavLink
              className={({ isActive }) => `chrome-tab${isActive ? ' is-active' : ''}`}
              to="/settings"
            >
              Settings
            </NavLink>
          </nav>
        </div>
      </div>

      <footer className="chrome-footer">
        <span>Stacker</span>
        <span className="chrome-footer-end mono">
          {build ? `${build.version} ${build.commit}` : ''}
        </span>
      </footer>

      <main className="chrome-main">
        <div className="chrome-content">
          <Outlet />
        </div>
      </main>

      <div className="chrome-scrim" data-chrome-close />
    </div>
  );
}

export function App() {
  const [user, setUser] = useState<UserInfo | null>(null);
  const [build, setBuild] = useState<BuildInfo | null>(null);
  const [checking, setChecking] = useState(true);
  const authenticated = user?.authenticated === true;
  const live = useSnapshot(authenticated);

  useEffect(() => {
    if (user?.authenticated !== true) {
      return;
    }
    api
      .build()
      .then(setBuild)
      .catch(() => setBuild(null));
  }, [user]);

  useEffect(() => {
    api
      .me()
      .then(setUser)
      .catch(() => setUser(null))
      .finally(() => setChecking(false));
    const unauthorized = () => setUser(null);
    window.addEventListener('stacker:unauthorized', unauthorized);
    return () => window.removeEventListener('stacker:unauthorized', unauthorized);
  }, []);

  if (checking) {
    return (
      <div className="loading-block">
        <span className="spinner spinner--lg" /> Loading...
      </div>
    );
  }

  if (!authenticated) {
    return <LoginPage onLogin={setUser} />;
  }

  return (
    <LiveContext.Provider value={live}>
      <Routes>
        <Route element={<Chrome user={user} connected={live.connected} build={build} />}>
          <Route index element={<Navigate to="/stacks" replace />} />
          <Route path="stacks" element={<StacksPage />} />
          <Route path="stacks/:name" element={<StackDetailPage />} />
          <Route path="containers" element={<ContainersPage />} />
          <Route path="images" element={<ImagesPage />} />
          <Route path="volumes" element={<VolumesPage />} />
          <Route path="networks" element={<NetworksPage />} />
          <Route path="settings" element={<SettingsPage />} />
          <Route path="*" element={<Navigate to="/stacks" replace />} />
        </Route>
      </Routes>
    </LiveContext.Provider>
  );
}
