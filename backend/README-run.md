```shell
docker compose up
```

The in-container watcher is off by default. On Linux, restart the app container after code changes, or run `DEV_WATCH=true docker compose up` to enable automatic restarts.

On Windows/WSL, use Compose Watch to sync source files and restart the app:

```shell
docker compose -f docker-compose-windows.yml watch
```
