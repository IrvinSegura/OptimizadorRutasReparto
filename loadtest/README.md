# Pruebas de carga

Scripts de k6 que usan la API como la usan las apps, contra un stack propio: `loadtest/compose.yml` agrega al archivo
de compose de desarrollo un proyecto aparte (`route-planner-loadtest`) con su propia base de datos y almacenamiento, y
el backend construido desde este checkout con **4 CPUs y 6 GB**, el tamaño de la VM de producción (Oracle Ampere A1).
Si Docker tiene menos de 4 CPUs (los runners de GitHub tienen 2), el backend usa todos los que haya; la variable
`LOADTEST_BACKEND_CPUS` fija otro límite. La base de datos corre al lado sin límite. Los tiempos de viaje son líneas rectas (sin OSRM), así que lo que se mide es
el optimizador y la API. Resultados: [results.md](results.md).

```sh
loadtest/run.sh drivers           # 200 choferes y 10 despachadores durante 10 minutos
loadtest/run.sh optimizations     # 20 optimizaciones lanzadas en el mismo momento
loadtest/run.sh down              # detiene el stack y borra sus datos
```

Solo se necesita Docker: k6 corre en un contenedor (`grafana/k6`) dentro de la red del stack. Cada corrida deja su
resumen en `loadtest/results/<prueba>-<hora>.json` (no se guarda en git).

Cada noche el CI ([nightly.yml](../.github/workflows/nightly.yml)) corre una versión corta de las dos con los mismos
umbrales (40 choferes durante 3 minutos y 5 optimizaciones de 150 pedidos) y las pruebas de seguridad, y sube los
resúmenes como artefacto. El mismo stack sirve a las pruebas de punta a punta ([e2e/](../e2e)).

## `drivers.js`: un día de trabajo

Cinco distribuidoras con 40 camiones cada una (`ORGS`, `DRIVERS_PER_ORG`). La preparación arma el día a través de la
API: flota, clientes, 10 pedidos por camión, un plan por organización optimizado y publicado, y un teléfono activado con
PIN para cada chofer. Después cada chofer repite el ciclo de sincronización de la app del chofer
(`driver-app/src/offline/sync.ts`) cada 15 s (`SYNC_SECONDS`):

| Cada | Petición | Como en la app |
|---|---|---|
| 15 s | `POST /driver/locations:batch` con los puntos desde el ciclo anterior (uno cada 10 s) | `sendPings` |
| 15 s | `GET /driver/routes/today`, la ruta completa otra vez | `refreshDay` |
| 60 s | `GET /driver/routes/{id}/etas` | `route/etas.ts` |
| 2 min (`STOP_MINUTES`) | una foto de 200 KB y una firma de 12 KB, después `ARRIVE` + `DELIVER` en un solo lote | una entrega |

Dos despachadores por organización refrescan Monitoreo cada 10 s: rutas, posiciones de los camiones y alertas.
`SYNC_SECONDS=3` mete cinco veces el tráfico en los mismos 200 choferes, para encontrar dónde se dobla.

Umbrales: menos de 1 % de peticiones fallidas, ninguna acción rechazada, y p95 debajo de 300 ms para el GPS, 500 ms
para la ruta, 800 ms para las acciones y las rutas de los despachadores, y 1 s para las subidas.

## `optimizations.js`: veinte optimizaciones a la vez

Veinte distribuidoras, cada una con el día de la prueba de aceptación (300 pedidos, 15 camiones; `ORGS`, `ORDERS`,
`TRUCKS`), presionan «Optimizar» en el mismo momento con un límite de 30 s (`TIME_LIMIT`). Mientras tanto el panel sigue
pidiendo listas de pedidos a 10 peticiones por segundo. Mide la espera hasta el primer plan y hasta el final, si cada
plan queda sin reglas rotas y con todos los pedidos asignados, y la latencia de la API mientras los solvers ocupan el
CPU.

Las optimizaciones corren una por organización a la vez y, entre organizaciones, tantas al mismo tiempo como permita
`routeplanner.planning.parallel-solvers` (`AUTO`: la mitad de los núcleos); las demás esperan en fila.
`LOADTEST_PARALLEL_SOLVERS=4 loadtest/run.sh optimizations` prueba otro valor.

## Por qué el limitador de peticiones está apagado

Todas las peticiones salen de la única dirección de k6. El límite por IP del inicio de sesión (20 por minuto)
frenaría las 200 activaciones de teléfonos de la preparación, no al sistema que se prueba; cada chofer manda unas 10
peticiones por minuto, muy por debajo del límite de 300 por usuario. `LOADTEST_RATE_LIMIT=true` lo vuelve a encender;
las pruebas de seguridad ([security/checks.mjs](../security/checks.mjs)) corren así.
