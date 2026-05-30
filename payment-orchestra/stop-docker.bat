@echo off
echo [INFO] Shutting down Docker container services...
docker-compose down 2>nul || docker compose down
echo [SUCCESS] Containers successfully stopped and cleaned up!
pause
