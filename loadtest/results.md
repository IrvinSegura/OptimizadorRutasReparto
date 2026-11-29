# Resultados de las pruebas de carga

2026-11-13 · backend limitado a 4 CPUs y 6 GB (el tamaño de la VM de producción) · PostgreSQL al lado sin límite ·
Docker Desktop en una máquina Windows de 12 núcleos · k6 1.3.0 en la misma máquina · tiempos de viaje en línea recta.
Cómo funciona cada prueba: [README.md](README.md).

## Un día de trabajo: 200 choferes y 10 despachadores durante 10 minutos

Cinco organizaciones con 40 camiones cada una, cada chofer al ritmo real de la app del chofer: GPS y la ruta cada
15 s, ETAs cada minuto, una entrega con foto de 200 KB y firma cada 2 minutos. Dos despachadores por organización
refrescan Monitoreo cada 10 s.

| | Ritmo real (sincroniza cada 15 s) | Estrés: sincroniza cada 1 s, una parada cada 30 s (15× el tráfico), 5 min |
|---|---:|---:|
| Peticiones | 24 080 (33/s) | 127 364 (305/s) |
| Peticiones fallidas | **0 %** | **0 %** |
| Entregas con foto y firma | 1 000 | 1 811 |
| Acciones rechazadas | 0 | 0 |
| Puntos de GPS guardados | 16 000 | 59 470 |
| p95 `POST /driver/locations:batch` | 26 ms | 108 ms |
| p95 `GET /driver/routes/today` (ruta completa) | 6 ms | 95 ms |
| p95 `POST /driver/actions:batch` (llegar + entregar) | 43 ms | 686 ms |
| p95 `PUT /driver/files` (foto, firma) | 21 ms | 365 ms |
| p95 `GET /routes` (Monitoreo) | 15 ms | 256 ms |
| p95 del ciclo completo de sincronización de un chofer | 69 ms | 274 ms |

Al ritmo real, 200 choferes apenas se notan: cada endpoint responde en decenas de milisegundos. Con quince veces ese
tráfico (el equivalente a 3 000 choferes) nada falla y todos los umbrales se mantienen; lo primero que se dobla es
registrar una entrega (p95 0.7 s, p99 1.4 s), que escribe la prueba de entrega, la parada, los pedidos y los eventos
salientes en una sola transacción. El chofer no lo nota: la app guarda la acción sin conexión al instante y la
sincroniza en segundo plano.

La preparación también es un dato: cinco organizaciones optimizando 400 pedidos y 40 camiones cada una al mismo tiempo
tardaron unos 90 s en publicar, y activar 200 teléfonos (cada uno calculando el hash de un PIN), 12 s.

## Veinte optimizaciones lanzadas en el mismo momento

Veinte organizaciones, cada una con el día de la prueba de aceptación (300 pedidos, 15 camiones, límite de 30 s),
mientras el panel sigue pidiendo listas de pedidos a 10 peticiones por segundo.

| | 2 a la vez (`AUTO`, la mitad de los núcleos) | 4 a la vez |
|---|---:|---:|
| Planes sin reglas rotas | **20 de 20** | **20 de 20** |
| Todos los pedidos asignados | 20 de 20 | 20 de 20 |
| Camiones usados | 14 en cada plan | 14 en cada plan |
| Primer plan encontrado (sin espera) | 2 s | 2 s |
| Plan final, el primero en la fila | 31 s | 31 s |
| Plan final, mediana | 2 min 46 s | 1 min 31 s |
| Plan final, el último en la fila | **5 min 2 s** | **2 min 32 s** |
| p95 `GET /orders` mientras tanto | 9 ms | 28 ms |
| Peticiones fallidas | 0 % | 0 % |

Todos los planes salen bien sin importar lo larga que sea la fila; lo que cuesta la fila es esperar. Con el valor por
defecto (`AUTO`, 2 optimizaciones a la vez en 4 núcleos) la vigésima organización espera cinco minutos por una
optimización de 30 segundos. Cuatro a la vez reduce la espera a la mitad y el panel sigue rápido (p95 28 ms), porque
un solver usa un núcleo y la API necesita poco. Por eso producción corre cuatro a la vez:
`ROUTEPLANNER_PLANNING_PARALLELSOLVERS=4` en `deploy/.env.example`.

Veinte organizaciones optimizando en el mismo minuto está muy por encima de lo que hacen unas cuantas distribuidoras;
si alguna vez pasa, los siguientes pasos son decirle al despachador su lugar en la fila (hoy no ve avance hasta que
le toca) y mover los solvers a su propia máquina.

## Resúmenes crudos

`loadtest/run.sh` deja el resumen de k6 de cada corrida en `loadtest/results/` (no se guarda en git).
