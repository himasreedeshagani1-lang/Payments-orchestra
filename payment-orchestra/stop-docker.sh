#!/bin/bash
echo "[INFO] Shutting down Docker container services..."
docker-compose down || docker compose down
echo "[SUCCESS] Containers successfully stopped and cleaned up!"
