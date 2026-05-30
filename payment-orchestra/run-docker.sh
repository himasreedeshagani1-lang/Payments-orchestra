#!/bin/bash
echo "[INFO] Booting Docker Containers (Postgres, pgAdmin, Redis, Redis Commander)..."
docker-compose up -d || docker compose up -d
echo "--------------------------------------------------"
echo "[SUCCESS] Containers successfully booted!"
echo "  - PostgreSQL Server Port: 5432"
echo "  - pgAdmin Web Viewer URL: http://localhost:8082 (admin@user.com / admin_password)"
echo "  - Redis Cache Port: 6379"
echo "  - Redis Commander Web Viewer URL: http://localhost:8081"
echo "--------------------------------------------------"
