"""OpenJarvis SDK adapter. Engine is opt-in via VEER_OPENJARVIS_ENABLED=1."""
import os
from typing import Protocol

class Runner(Protocol):
    async def run(self, prompt: str) -> str: ...

class DisabledRunner:
    async def run(self, prompt: str) -> str:
        raise RuntimeError("OpenJarvis disabled. Set VEER_OPENJARVIS_ENABLED=1 and configure a supported engine.")

class SDKRunner:
    def __init__(self):
        self._jarvis = None

    def _instance(self):
        if self._jarvis is None:
            from openjarvis import Jarvis
            config_path = os.environ.get("OPENJARVIS_CONFIG")
            engine_key = os.environ.get("OPENJARVIS_ENGINE") or None
            model = os.environ.get("OPENJARVIS_MODEL") or None
            kwargs = {}
            if config_path: kwargs["config_path"] = config_path
            if engine_key: kwargs["engine_key"] = engine_key
            if model: kwargs["model"] = model
            self._jarvis = Jarvis(**kwargs)
        return self._jarvis

    async def run(self, prompt: str) -> str:
        import asyncio
        if not os.environ.get("VEER_OPENJARVIS_ENABLED") == "1":
            raise RuntimeError("OpenJarvis execution is disabled by configuration.")
        # No OpenJarvis tools are exposed from this bridge yet; plain model query only.
        result = await asyncio.to_thread(self._instance().ask, prompt, context=False)
        if not isinstance(result, str) or not result.strip():
            raise RuntimeError("OpenJarvis returned an empty response.")
        return result.strip()

runner: Runner = SDKRunner()
