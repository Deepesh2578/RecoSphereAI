# Ollama and model storage

## Status

Ollama v0.40.22 is installed **portably** under
`E:\RecoSphereAI\.tools\ollama\v0.40.22`. It is not registered as a Windows
service and no machine-wide environment variable was changed.

The only model installed is `nomic-embed-text:v1.5`.

## Why portable instead of the Windows installer

At preflight C: had about **3.63 GB** free. The Windows installer and its
temporary extraction would have written several gigabytes to C: before any
model was downloaded. The official GitHub release also publishes a portable
ZIP, so the project used that and put every byte on E:.

| Item | Value |
|---|---|
| Release | `v0.40.22` |
| Asset | `ollama-windows-amd64.zip` |
| Asset size | 1,770,695,005 bytes (~1.65 GiB) |
| SHA-256 | `8c07d3b7cdc20d8d5a5e129b44f2001e1bd55a06623c448ddcfa91673103f0a8` |
| Downloaded to | `E:\RecoSphereAI\.cache\downloads\` |
| Extracted to | `E:\RecoSphereAI\.tools\ollama\v0.40.22\` |
| Extracted size | ~2.26 GB |
| Binary | `E:\RecoSphereAI\.tools\ollama\v0.40.22\ollama.exe` |

The release asset was verified against the SHA-256 published by the official
GitHub release before extraction. The ZIP is retained; it was not deleted.

## Effective paths

| Data | Effective path |
|---|---|
| Model blobs and manifests | `E:\RecoSphereAI\models` (`blobs\`, `manifests\`) |
| Server log | `E:\RecoSphereAI\.cache\logs\ollama-serve.log` |
| Download ZIP | `E:\RecoSphereAI\.cache\downloads\ollama-windows-amd64-v0.40.22.zip` |
| Small Ollama home files | `C:\Users\shrut\.ollama` (2,535 bytes) |

`OLLAMA_MODELS` redirects model data. Ollama still creates a small home
directory on C: for its SSH identity and a model-recommendation cache. That
directory measured **2.5 KB**, not a model store.

## Model identity

| Field | Value |
|---|---|
| Ollama name | `nomic-embed-text:v1.5` |
| Digest | `0a109f422b47e3a30ba2b10eca18548e944e8a23073ee3f3e947efcf3c45e59f` |
| Reported size | 274,302,450 bytes (~261.6 MiB) |
| On-disk model directory | ~0.255 GB (includes manifests) |
| Parameters | 137M, F16 |
| Embedding dimensions | 768 |
| Context reported by Ollama | 2048 tokens |
| Capability | `embedding` |
| Endpoint | `POST /api/embed` |

The upstream model card advertises a larger context, but Ollama's loaded model
metadata reports **2048**. The application follows the smaller, observed limit
and additionally caps input at 6,000 characters (~1,500 English tokens).

Only this model was pulled. No chat model, reranker, or second embedding model
was downloaded.

## Start and stop

Start (idempotent; refuses to interfere with a different process on port
11434):

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\start-ollama.ps1
```

Stop only the project-local server:

```powershell
powershell -ExecutionPolicy Bypass -File .\infrastructure\scripts\stop-ollama.ps1
```

The start script sets these values **for the process only**:

```text
OLLAMA_MODELS=E:\RecoSphereAI\models
OLLAMA_HOST=127.0.0.1:11434
OLLAMA_KEEP_ALIVE=5m
OLLAMA_NUM_PARALLEL=1
OLLAMA_MAX_LOADED_MODELS=1
TEMP/TMP=E:\RecoSphereAI\.cache\temp
```

Ollama is reachable only on `127.0.0.1:11434`. Do not change the host to
`0.0.0.0`; there is no authentication in front of it.

## Verify

```powershell
Invoke-RestMethod http://127.0.0.1:11434/api/version
Invoke-RestMethod http://127.0.0.1:11434/api/tags |
  Select-Object -ExpandProperty models |
  Select-Object name, size, digest
& .\.tools\ollama\v0.40.22\ollama.exe ps
```

Expected process state during use:

```text
nomic-embed-text:v1.5  ...  336 MB  100% GPU  2048  llamacpp  ...
```

Generate a test embedding:

```powershell
$body = @{
  model = 'nomic-embed-text:v1.5'
  input = 'A test sentence for RecoSphereAI'
} | ConvertTo-Json
$response = Invoke-RestMethod -Method Post `
  -Uri http://127.0.0.1:11434/api/embed `
  -ContentType 'application/json' -Body $body
$response.embeddings[0].Count   # 768
```

## Updating or adding models

- Do not pull additional models speculatively.
- A new embedding model gets a new `model`/`model_version` pair. Existing rows
  remain valid and are not overwritten.
- After changing the model, update `EMBEDDING_MODEL`, `EMBEDDING_MODEL_VERSION`,
  and `EMBEDDING_DIMENSIONS`, then run the embedding job again.
- Pull only after confirming the effective directory is still
  `E:\RecoSphereAI\models`.

## Disk footprint

| Component | Approx. size |
|---|---|
| Portable Ollama extraction | 2.26 GB |
| Downloaded ZIP (retained) | 1.65 GiB |
| `nomic-embed-text:v1.5` model | 0.255 GB |

No model files or downloads were deleted after verification.
