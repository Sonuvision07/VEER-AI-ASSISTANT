"""Minimal bridge API skeleton. Execution intentionally disabled until a reviewed runner is configured."""
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
from runner import runner

app = FastAPI(title="VEER OpenJarvis Bridge", version="0.1.0")

class RunRequest(BaseModel):
    prompt: str = Field(min_length=1, max_length=8000)

@app.get("/health")
def health():
    return {"status": "ok", "runtime": "openjarvis", "execution_enabled": False}

@app.post("/run")
async def run_agent(request: RunRequest):
    try:
        result = await runner.run(request.prompt.strip())
    except Exception as exc:
        # Do not leak secrets or stack traces through the API.
        raise HTTPException(status_code=503, detail="OpenJarvis runner is not configured or unavailable.") from exc
    return {"result": result}
