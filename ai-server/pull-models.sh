#!/usr/bin/env bash
# RTX 3060 12GB: fast + reasoning + embeddings. Run on the GPU server.
set -e
docker compose exec ollama ollama pull qwen2.5:3b
docker compose exec ollama ollama pull qwen2.5:14b
docker compose exec ollama ollama pull qwen2.5-coder:7b
docker compose exec ollama ollama pull nomic-embed-text
docker compose exec ollama ollama list
