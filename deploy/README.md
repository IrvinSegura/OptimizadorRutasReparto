# Despliegue en producción

Una VM (Oracle Cloud Ampere A1, arm64) corre todo con Docker Compose: Caddy (TLS y las tres aplicaciones web), el
backend, PostgreSQL con PostGIS y, con perfiles, OSRM y el stack de observabilidad. Las imágenes las construye
[`release.yml`](../.github/workflows/release.yml) con cada tag `v*` y se descargan de GHCR; en la VM no se construye
nada.

```
Internet ─▶ Caddy :443 ─┬─ panel.<dominio>         panel + /api
                        ├─ chofer.<dominio>        app del chofer + /api
                        └─ seguimiento.<dominio>   página de seguimiento + solo /api/v1/public y /api/v1/webhooks
                                 │
                              backend :8080 ── db (sin puerto publicado)
                              backend :8081 actuator, al que solo llega Prometheus dentro de la red de compose
```

## La primera vez en la VM

1. Docker con el plugin de compose, `age` para los respaldos y, para sacarlos de la VM, `rclone`. Abrir los puertos 80
   y 443 (TCP) y 443 (UDP, HTTP/3) en la security list de la VM; nada más.
2. DNS: registros A/AAAA de los tres hosts apuntando a la VM. Caddy obtiene los certificados en el primer arranque.
3. El repositorio en `/opt/route-planner` (el job de release corre ahí `git checkout <tag>`, así que los archivos de
   compose y los scripts siempre corresponden a las imágenes):
   ```sh
   sudo git clone https://github.com/<owner>/<repo>.git /opt/route-planner
   cd /opt/route-planner/deploy && cp .env.example .env && chmod 600 .env
   ```
4. Llenar `.env`: hosts, contraseñas de la base de datos (`openssl rand -base64 30`), `SECRETS_ENCRYPTION_KEY`
   (`openssl rand -base64 32`, que ya no se cambia después), llaves de Object Storage, SMTP y llaves VAPID.
5. El par de llaves JWT, legible solo por el usuario del backend (uid 10001):
   ```sh
   mkdir -p secrets
   openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out secrets/jwt-private.pem
   openssl pkey -in secrets/jwt-private.pem -pubout -out secrets/jwt-public.pem
   sudo chown -R 10001 secrets && chmod 400 secrets/*.pem
   ```
6. Respaldos: generar el par de llaves **en otra máquina** con `age-keygen -o backup.key`, poner su llave pública
   (`age1…`) en `BACKUP_AGE_RECIPIENT` y guardar `backup.key` fuera de la VM. Después, un cron cada noche:
   `15 3 * * * cd /opt/route-planner/deploy && scripts/backup.sh >> backups/backup.log 2>&1`.
7. Calles (opcional): `routing/prepare-region.sh <bbox>` y `ROUTING_ENGINE=osrm`; arrancar con `--profile routing`.
8. Primer despliegue: `scripts/deploy.sh v1.0.0`. De ahí en adelante, subir un tag lo despliega (secretos del
   repositorio `DEPLOY_HOST`, `DEPLOY_USER`, `DEPLOY_SSH_KEY` y la variable `DRIVER_APP_URL`).

## El día a día

| Tarea | Comando (desde `deploy/`) |
|---|---|
| Desplegar una versión | `scripts/deploy.sh v1.2.0`: respaldo, pull, arranque y smoke test; si falla, regresa solo |
| Regresar | `scripts/rollback.sh` (la versión anterior) o `scripts/rollback.sh v1.1.0` |
| Revisar la versión que corre | `scripts/smoke-test.sh`: solo lectura, a través de Caddy y TLS |
| Respaldar ahora | `scripts/backup.sh` |
| Prueba mensual de restauración | `scripts/restore.sh backups/<archivo>.dump.age backup.key`: restaura en una base de prueba y la borra |
| Restaurar de verdad | `scripts/restore.sh backups/<archivo>.dump.age backup.key --replace` |
| Métricas y trazas | Con `GRAFANA_ADMIN_PASSWORD` en `.env` (sin ella Grafana no arranca), `docker compose --profile observability up -d`, después `ssh -L 3000:localhost:3000 vm` y Grafana en <http://localhost:3000> |
| Contraseña de Grafana | Solo se aplica la primera vez que arranca. Para cambiarla, o si Grafana ya arrancó sin ella (quedó `admin`/`admin`): `grep '^GRAFANA_ADMIN_PASSWORD=' .env \| cut -d= -f2- \| docker compose --profile observability exec -T grafana grafana cli admin reset-admin-password --password-from-stdin` |

Las migraciones corren cuando arranca el backend nuevo, así que cada migración debe dejar funcionando la versión
anterior (agregar columnas y tablas; borrarlas una versión después). Eso es lo que hace seguro el rollback automático;
cuando una versión rompe esa regla, hay que restaurar el respaldo que `deploy.sh` tomó antes del cambio.

## Pasar de PostgreSQL 17 a 18

PostgreSQL 18 no lee los archivos de la 17, así que usa un volumen nuevo (`db-data-18`) y arranca vacío; el de la 17
(`db-data`) queda intacto. Los datos pasan con un respaldo, en la VM y **antes de publicar el tag** de esa versión:
publicarlo sin esto desplegaría el backend sobre una base vacía.

1. `scripts/backup.sh`, con la 17 todavía corriendo.
2. `git -C /opt/route-planner fetch && git -C /opt/route-planner checkout <commit con PostgreSQL 18>`, y
   `docker compose up -d --wait db`: arranca la 18, vacía, con el usuario de la aplicación.
3. `scripts/restore.sh backups/<respaldo del paso 1>.dump.age backup.key --replace`.
4. Publicar el tag: el job de release despliega sobre la base ya restaurada.

Para volver a la 17: `git checkout <tag anterior>` y `scripts/rollback.sh <tag anterior>`, que vuelve a leer
`db-data` (lo escrito en la 18 se pierde). Unos días después, sin rollback a la vista:
`docker volume rm route-planner-prod_db-data`.
