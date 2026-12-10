"""What the PC can run. Reads the GPU and RAM and suggests Ollama models that fit, so the local brain is fast instead of swapping.

The table is the same as the phone app's LocalRules.recommend (test_veer_hw.py checks the rows).
"""
from __future__ import annotations

import os
import shutil
import subprocess

# (min VRAM GB, fast model, reasoning model, embeddings). The first row that fits is used.
TABLE = (
    (24, "qwen2.5:7b", "qwen2.5:32b", "nomic-embed-text"),
    (10, "qwen2.5:3b", "qwen2.5:14b", "nomic-embed-text"),
    (6, "qwen2.5:1.5b", "qwen2.5:7b", "nomic-embed-text"),
    (0, "qwen2.5:0.5b", "qwen2.5:3b", "nomic-embed-text"),
)


def recommend(vram_gb: int) -> tuple[str, str, str]:
    for need, fast, reason, embed in TABLE:
        if vram_gb >= need:
            return fast, reason, embed
    return TABLE[-1][1:]


def parse_nvidia_smi(output: str) -> list[tuple[str, int]]:
    """Lines like 'NVIDIA GeForce RTX 3060, 12288' (name, MiB) from nvidia-smi --query-gpu=name,memory.total --format=csv,noheader,nounits."""
    gpus = []
    for line in output.splitlines():
        name, _, mem = line.rpartition(",")
        if not name or not mem.strip().isdigit():
            continue
        gpus.append((name.strip(), int(mem.strip())))
    return gpus


def detect_gpus() -> list[tuple[str, int]]:
    exe = shutil.which("nvidia-smi")
    if not exe:
        return []
    try:
        out = subprocess.run([exe, "--query-gpu=name,memory.total", "--format=csv,noheader,nounits"], capture_output=True, text=True, timeout=8).stdout
    except (OSError, subprocess.SubprocessError):
        return []
    return parse_nvidia_smi(out)


def report(gpus: list[tuple[str, int]] | None = None, cores: int | None = None) -> str:
    gpus = detect_gpus() if gpus is None else gpus
    cores = cores or os.cpu_count() or 1
    if not gpus:
        return (f"No NVIDIA GPU found ({cores} CPU cores). Models run on the CPU, which is slow: use a small model, e.g. {recommend(0)[0]} for quick answers. "
                "(AMD or Intel GPUs are not detected here.)")
    name, mib = max(gpus, key=lambda g: g[1])
    gb = mib // 1024
    fast, reason, embed = recommend(gb)
    return (f"GPU: {name}, {gb} GB. Suggested for speed: quick answers {fast}, reasoning {reason}, embeddings {embed}. "
            f"On the server: ollama pull {fast}; ollama pull {reason}. A model that is bigger than the GPU memory spills to the CPU and gets several times slower.")
