# Hardware, resources, and limits

## Machine

| Component | Value |
|---|---|
| CPU | 12th Gen Intel Core i5-12450H, 8 cores / 12 logical processors, 2.0 GHz base |
| System RAM | 15.73 GB usable |
| GPU | NVIDIA GeForce RTX 3050 Laptop GPU |
| VRAM | 4,096 MiB total |
| NVIDIA driver | 537.70 |
| OS | Windows 11 Home Single Language, build 10.0.26300 |
| Disk | C: 230.58 GB, E: 244.14 GB |

Ollama's Windows documentation lists NVIDIA driver **551.61 or newer**. This
machine has **537.70**, so driver updates were expected to be required. They
were **not** performed, per the Phase 4 constraints.

Despite the older driver, Ollama loaded the model on the GPU. Evidence is
recorded below. This is not a guarantee for other models or future Ollama
versions.

## Model resource profile

| Metric | Observation |
|---|---|
| Loaded model size | 336 MB |
| Processor state | `100% GPU` from `ollama ps` |
| VRAM used, model loaded | 737-747 MiB |
| VRAM free, model loaded | ~3.23 GiB |
| GPU temperature | 41-47 °C |
| GPU utilization | 5-35% idle, 100% during a batch |
| System RAM free before a 10-item run | 2.11 GB |
| System RAM free after the run | 2.08 GB |
| Concurrent models | 1 (`OLLAMA_MAX_LOADED_MODELS=1`) |
| Parallel requests | 1 (`OLLAMA_NUM_PARALLEL=1`) |

## Measured latency

These are local observations, not benchmarks.

| Operation | Observation |
|---|---|
| First embedding after model load | ~10.8 s |
| 10-item batch, model warm | 1,986 ms (2.27 s wall including HTTP) |
| 10-item repeat, all skipped | 58 ms |
| 1 new item, model warm | 213 ms |
| 1 changed item, model warm | 156 ms |
| 1 item after Ollama restart | 3,697 ms |

The first call includes model loading. Repeated runs avoid inference entirely
when the content hash matches.

## GPU versus CPU

- GPU acceleration was **verified**, not assumed: `ollama ps` reported
  `100% GPU` while requests were served, and `nvidia-smi` showed the expected
  VRAM use.
- CPU fallback exists in Ollama and is selected automatically when no supported
  GPU backend is available. It was **not** exercised in Phase 4, so no CPU
  latency numbers are claimed.
- If GPU initialization fails after a driver or Ollama update, embedding still
  works on CPU but will be substantially slower. Reduce `EMBEDDING_BATCH_SIZE`
  and run smaller `limit` values.

## Operating rules for this machine

- Keep only one embedding model loaded.
- Keep batch size at 8 or lower and run limit at 20 or lower for routine work.
- Do not run stress tests or large parallel jobs.
- Watch free RAM; Docker, the JVM, and Ollama together leave roughly 2 GB free.
- Stop if the machine becomes unstable, the GPU temperature rises unusually,
  or C: falls below the 3 GB hard stop.
- No NVIDIA driver or GPU configuration change was made.

## Disk implications

The model is small (~262 MiB) compared with chat models, but Ollama itself is
~2.26 GB extracted plus a retained 1.65 GiB ZIP. All of it is on E:.
C: remains the constraint; see [storage.md](storage.md).
