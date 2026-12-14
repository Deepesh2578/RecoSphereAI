# Storage

## Policy

All project files, caches, build outputs, datasets, models, and reports live on
**E:**. C: is critically constrained and is treated as read-only for project
data.

C: usage cannot be eliminated: Windows, Docker Desktop binaries, Git, the
existing JDKs, page files, and some Docker Desktop app data stay there. The goal
is to prevent new large project writes, not to claim zero C: activity.

## Layout

| Path | Contents | Git |
|---|---|---|
| `E:\RecoSphereAI\backend\target` | Maven build output | ignored |
| `E:\RecoSphereAI\frontend\node_modules` | npm dependencies | ignored |
| `E:\RecoSphereAI\frontend\dist` | Vite production build | ignored |
| `E:\RecoSphereAI\.cache\maven` | Maven local repository | ignored |
| `E:\RecoSphereAI\.cache\maven-user` | Maven user home | ignored |
| `E:\RecoSphereAI\.cache\npm` | npm cache | ignored |
| `E:\RecoSphereAI\.cache\temp` | TEMP/TMP for project builds | ignored |
| `E:\RecoSphereAI\.cache\logs` | Local backend logs | ignored |
| `E:\RecoSphereAI\.tools` | Project-local Maven + portable Ollama | ignored |
| `E:\RecoSphereAI\.cache\downloads` | Ollama ZIP retained on E: | ignored |
| `E:\RecoSphereAI\datasets` | Downloaded datasets | ignored (README kept) |
| `E:\RecoSphereAI\models` | Ollama model store (`nomic-embed-text:v1.5`) | ignored |
| `E:\RecoSphereAI\infrastructure\data` | Backups and exports | ignored |

## Docker storage

Docker Desktop is configured with:

- `CustomWslDistroDir = E:\docker\wsl\DockerDesktopWSL`
- Data VHDX: `E:\docker\wsl\DockerDesktopWSL\disk\docker_data.vhdx`
- Ubuntu WSL VHDX: `E:\WSL\Ubuntu\ext4.vhdx`

Phase 3 proof:

1. Docker Desktop was started with its existing settings; no global setting was
   changed.
2. `docker info` reported `/var/lib/docker` on the Docker Desktop VM.
3. The only docker-desktop disk is the E: VHDX. It grew from **23.684 GB** to
   **24.246 GB** while images and containers were created, and its timestamp
   updated.
4. `recosphere-postgres-data` is a named volume at
   `/var/lib/docker/volumes/recosphere-postgres-data/_data`, therefore inside
   the E:-backed VHDX.
5. A PostgreSQL container restart retained all catalog rows.

No bind mounts are used for database files. Bind mounts remain reserved for
datasets and models.

No prune, delete, reset, migration, or Docker storage-setting change was
performed.

## Byte-level verification caveat

The storage proof is at the Docker/WSL layer: Docker Desktop runs inside the
`docker-desktop` WSL distribution, and that distribution's only disk is the E:
VHDX path above. The project did not attempt to map individual files from
inside `/var/lib/docker` back to host VHDX offsets.

## Ollama storage (Phase 4)

The portable Ollama release is on E::

| Item | Path | Size |
|---|---|---|
| Binary extraction | `E:\RecoSphereAI\.tools\ollama\v0.40.22` | ~2.26 GB |
| Download ZIP (retained) | `E:\RecoSphereAI\.cache\downloads\ollama-windows-amd64-v0.40.22.zip` | 1.65 GiB |
| Model store | `E:\RecoSphereAI\models` | ~0.255 GB |
| Server log | `E:\RecoSphereAI\.cache\logs\ollama-serve.log` | small |

Effective model directory was confirmed by `OLLAMA_MODELS`, the presence of
`models\blobs`, the reported tag/digest, and `ollama ps`. Ollama creates a small
home directory at `C:\Users\shrut\.ollama` for its SSH identity and a
recommendation cache; it measured **2,535 bytes**, not model data.

No installer was run. The Windows installer and its temporary extraction would
have required several GB on C:, which was not safe. See [ollama.md](ollama.md).

## Redis

Redis is intentionally **ephemeral**:

```text
redis-server --save "" --appendonly no
```

It has no named volume. The application does not store cacheable data in Phase 4,
and making a future cache durable would add write load without a justified
requirement. Persistence can be revisited when a phase actually uses Redis and
when the storage policy is re-confirmed.

## Cache pinning

Two committed configuration files keep caches on E: even when the environment
script is not loaded:

- `backend/.mvn/maven.config` -> `-Dmaven.repo.local=E:\RecoSphereAI\.cache\maven`
- `frontend/.npmrc` -> `cache=../.cache/npm`

The absolute path in `maven.config` is intentional for this E:-only project.
If the repository moves, update that file.

## Guard

`infrastructure/scripts/verify-storage.ps1`:

- Warns when C: free space is below **5 GB**.
- Fails when C: free space is below **3 GB**.
- Fails if the project root is not on E:.
- Verifies required project directories exist.

`build.ps1` and `test.ps1` call the guard first.

## Phase 3 disk observation

| Point | C: free | E: free |
|---|---|---|
| Before Docker start | 9.27 GB | 157.06 GB |
| After Phase 3 verification | 3.66 GB | 156.41 GB |

The E: Docker VHDX grew by about 0.56 GB. The C: drop occurred while Docker
Desktop, its WSL VM, and existing SecureAuth containers were running; no project
build output is written to C:. The project did **not** delete anything to
reclaim space.

## Phase 4 disk observation

| Point | C: free | E: free |
|---|---|---|
| Phase 4 preflight | 3.63 GB | 156.41 GB |
| After Ollama ZIP download | 3.62 GB | 154.76 GB |
| After extraction + model pull | 3.61 GB | 152.25 GB |
| After verification | see [verification/phase-4.md](verification/phase-4.md) | same |

E: consumed roughly 4.2 GB total: a 1.65 GiB retained ZIP, 2.26 GB extracted
Ollama, and 0.255 GB of model data. C: did not receive the download or model.
It remains below the 5 GB warning threshold but above the 3 GB hard stop.

C: must be reviewed before further large Docker or model work. No cleanup,
cache deletion, model deletion, or Docker prune was performed without approval.

## Phase 2 evidence (retained)

Phase 2 write/read/delete probe on E::

- Write: `[System.IO.File]::WriteAllText` succeeded.
- Read: content matched exactly.
- Size: 60 bytes.
- Delete: succeeded.
- C: free space before/after: 9.25 GB -> 9.25 GB.
- E: free space before/after: 157.56 GB -> 157.55 GB.

An earlier `Set-Content`/`Get-Content -Raw` probe returned an empty read; the
.NET API and `cmd` probes both succeeded, so the issue was isolated to that
PowerShell 5.1 read pattern, not to E: permissions.
