"""Authenticated VEER OpenJarvis bridge API (plain text, no tools)."""
import os
import secrets
from fastapi import FastAPI, HTTPException, Header
from pydantic import BaseModel, Field
from runner import runner

app = FastAPI(title="VEER OpenJarvis Bridge", version="0.2.0")

class RunRequest(BaseModel):
    prompt: str = Field(min_length=1, max_length=8000)

def require_token(authorization: str | None):
    configured = os.environ.get("VEER_BRIDGE_TOKEN", "")
    if len(configured) < 32:
        raise HTTPException(status_code=503, detail="Bridge authentication is not configured.")
    supplied = authorization[7:].strip() if authorization and authorization.startswith("Bearer ") else ""
    if not supplied or not secrets.compare_digest(supplied, configured):
        raise HTTPException(status_code=401, detail="Unauthorized.")

@app.get("/health")
def health():
    return {"status": "ok", "runtime": "openjarvis", "api_version": "0.2.0"}

@app.post("/run")
async def run_agent(request: RunRequest, authorization: str | None = Header(default=None)):
    require_token(authorization)
    prompt = request.prompt.strip()
    if not prompt:
        raise HTTPException(status_code=400, detail="Prompt cannot be blank.")
    try:
        result = await runner.run(prompt)
    except Exception as exc:
        raise HTTPException(status_code=503, detail="OpenJarvis runner is unavailable.") from exc
    return {"result": result}
