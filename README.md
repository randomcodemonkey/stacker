# Stacker

A small service that manages docker compose stacks, containers, images and
volumes on one docker host: create a stack from a compose file, start, update,
restart, stop and remove it, follow container logs live, and do all of it from a
web UI or from an MCP client.

Java 21 / Spring Boot 4 on top of [genus](../genus), React frontend styled with
[aurora](../aurora) (no custom CSS).

## Features

- **Stacks** - compose yaml + environment variables, status (up to date, new
  image available, yaml modified, stopped, degraded), per-container cpu/memory,
  start/update, restart, stop, remove, live log streaming, yaml editor.
- **Containers** - every container on the host, stop and force remove, live
  cpu/memory, links to the owning stack.
- **Images** - pull and remove, size, links to the stacks that use them.
- **Volumes** - named (non-anonymous) volumes with size, create and remove,
  links to the owning stack.
- **Networks** - driver, scope, subnet, the stacks that declare or use each
  network and how many containers sit on it; create a network and attach it to
  an existing stack (declared external, every service joins it).
- **Settings** - global environment variables passed to every stack, and API
  tokens used as bearer auth for the REST API and MCP.
- **Live updates** - the server polls docker and pushes one inventory snapshot
  over `/api/events` (SSE); logs stream over SSE as well.
- **MCP** - every operation is a tool on `POST /mcp` (streamable HTTP).

## Requirements

- Java 21 and Maven (or use the Dockerfile)
- Node 22 (only to build the frontend)
- docker CLI **with the compose plugin** (`docker compose version` must work)
- optional: `docker buildx` for the "new image available" check. Without it
  that flag simply stays `false`.

## Build and run

```sh
cd frontend && npm install && npm run build && cd ..
mvn package
STACKER_DATA_DIR=./data java -jar target/stacker-0.1.0-SNAPSHOT.jar
```

Open http://localhost:8090 and sign in with `admin` / `admin` (change with
`STACKER_USER` / `STACKER_PASSWORD`).

Frontend development: `npm run dev` in `frontend/` (Vite on :5173, proxies
`/api`, `/mcp`, `/login`, `/logout` to :8090).

Tests: `mvn test` (no docker or network required; the CLI is stubbed).

### Docker

`build.sh` builds the image; the tag and platform default to `latest` and the
host architecture.

```sh
./build.sh              # stacker:latest for this host
./build.sh 1.2.0        # stacker:1.2.0
./build.sh 1.2.0 linux/arm64

STACKER_PASSWORD=change-me docker compose up -d
```

Tagging a commit `v1.2.3` and pushing it publishes the image for amd64 and
arm64 as `ghcr.io/randomcodemonkey/stacker:1.2.3` (and `:latest`); every other
push just builds the frontend and runs the tests. To run the published image:

```sh
STACKER_IMAGE=ghcr.io/randomcodemonkey/stacker:latest \
STACKER_PASSWORD=change-me docker compose up -d
```

`docker-compose.yml` runs stacker on `0.0.0.0:4400`, mounts the host docker
socket and keeps `/data` on the named `stacker-data` volume. The container ships
the docker CLI and compose plugin, so it drives the host daemon through that
socket; bind mount paths in a stack's compose file are resolved on the host, so
use absolute host paths.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `STACKER_PORT` | `8090` | HTTP port |
| `STACKER_MANAGEMENT_PORT` | `8091` | actuator port (`/actuator/health`, prometheus) |
| `STACKER_USER` | `admin` | local login user |
| `STACKER_PASSWORD` | `admin` | local login password |
| `STACKER_DATA_DIR` | `./data` | state file and generated compose files |
| `STACKER_DOCKER_COMMAND` | `docker` | docker CLI to run (may be a wrapper script) |
| `SESSION_COOKIE_SECURE` | `false` | set `true` behind https |
| `STACKER_SESSION_BACKUP_SECONDS` | `30` | idle time before a session is written to disk |

`stacker.data-dir` holds:

- `state.json` - stacks, global env, API token hashes (plaintext tokens are only
  returned once and never stored)
- `run/<stack>/compose.yaml` - the compose file handed to `docker compose`
- `sessions/` - login sessions, written a few seconds after they go idle, so a
  restart or upgrade of the container keeps users signed in for up to 30 days

Every service in a stack gets `host.docker.internal:host-gateway` in
`extra_hosts`, so it can reach services on the docker host by that name. A
service that defines its own `extra_hosts` keeps them.

Stacks run as compose project `stacker-<name>`, so managed containers, volumes
and networks never collide with hand-written compose projects. Compose resolves
relative paths (`./data`, `env_file`) against `data/run/<stack>/`; use absolute
host paths in a stack's volumes for anything outside the data directory.

## Status semantics

- `not deployed` - the stack was never started.
- `yaml modified` - the definition changed since the last successful start.
- `new image available` - the registry digest of a service image differs from
  the digest pulled locally (checked every 5 minutes, cached).
- `stopped` / `degraded` - no container running / only some running.
- `up to date` - deployed, unmodified and all containers running.

"Start" and "Update" are the same action: `docker compose pull` followed by
`docker compose up -d --remove-orphans`.

## MCP and REST

Create a token in **Settings -> API tokens**, then send it as
`Authorization: Bearer stk_...` to `/mcp` or `/api/**`.

```json
{
  "mcpServers": {
    "stacker": {
      "type": "http",
      "url": "http://localhost:8090/mcp",
      "headers": { "Authorization": "Bearer stk_..." }
    }
  }
}
```

Tools: `list_stacks`, `get_stack`, `create_stack`, `update_stack`,
`start_stack`, `restart_stack`, `stop_stack`, `remove_stack`,
`get_stack_logs`, `list_containers`, `stop_container`, `remove_container`,
`list_images`, `pull_image`, `remove_image`, `list_volumes`, `create_volume`,
`remove_volume`, `list_networks`, `create_network`, `add_network_to_stack`,
`list_env`, `set_env`, `remove_env`.

REST endpoints mirror the UI: `/api/snapshot`, `/api/events`, `/api/version`,
`/api/stacks[/{name}[/up|restart|stop|logs]]`, `/api/containers`,
`/api/images`, `/api/volumes`, `/api/networks`, `/api/env`, `/api/tokens`. OpenAPI docs at
`/swagger-ui.html`.

## Security

Single-user tool: any authenticated session or API token has full control of
the docker host. Bind the service to localhost or put it behind an
authenticating reverse proxy; treat tokens like root credentials.

## License

MIT, see [LICENSE](LICENSE).
