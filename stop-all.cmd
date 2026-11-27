@echo off
echo Oprire containere IAPC...
docker compose -f "%~dp0docker-compose.yml" down
echo Toate containerele au fost oprite.
pause
