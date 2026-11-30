"""Safe adapter seam for the OpenJarvis framework; execution remains disabled by default."""
from typing import Protocol

class Runner(Protocol):
    async def run(self, prompt: str) -> str: ...

class DisabledRunner:
    async def run(self, prompt: str) -> str:
        raise RuntimeError(
            "OpenJarvis runner is not configured. Install/configure OpenJarvis and "
            "implement a verified Runner adapter before enabling execution."
        )

# The bridge uses this placeholder until an adapter is reviewed and wired.
runner: Runner = DisabledRunner()
