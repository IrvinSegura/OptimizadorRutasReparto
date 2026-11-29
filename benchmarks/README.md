# Benchmarks

Instancias clásicas de VRPTW resueltas con el solver y las reglas del propio producto
(`backend/src/test/java/.../planning/benchmark/VrptwBenchmarkTest.java`). Cada instancia se vuelve un día con un
almacén, vehículos idénticos y una sola dimensión de capacidad; el objetivo es el mismo que usan las mejores soluciones
conocidas: primero la menor cantidad de vehículos y después la menor distancia. Los resultados se miden otra vez en
unidades euclidianas exactas.

| Conjunto | Instancias | Resultados |
|---|---|---|
| `solomon` | 56 con 100 clientes (C1, C2, R1, R2, RC1, RC2) | [results/solomon.md](results/solomon.md) |
| `homberger` | 60 instancias de Gehring & Homberger con 200 clientes | [results/homberger.md](results/homberger.md) |
| Ambos, por perfil de pesos | Equilibrado contra Menos vehículos, en una sola sesión | [results/profiles.md](results/profiles.md) |

```sh
benchmarks/solomon/download.sh                     # una vez: las instancias de SINTEF en benchmarks/solomon/instances
benchmarks/homberger/download.sh                   # una vez: las instancias de Gehring & Homberger de 200 clientes
cd backend
./mvnw test -Pbenchmark -Dtest=VrptwBenchmarkTest  # todas las instancias de Solomon, 60 s cada una
./mvnw test -Pbenchmark -Dtest=VrptwBenchmarkTest -Dbenchmark.seconds=30 -Dbenchmark.instances=C1,R101
./mvnw test -Pbenchmark -Dtest=VrptwBenchmarkTest -Dbenchmark.set=homberger -Dbenchmark.seconds=60 -Dbenchmark.parallel=4
```

`benchmark.parallel` resuelve esa cantidad de instancias a la vez. Cada solver usa un hilo, así que conviene dejarlo en
los núcleos libres o menos; si no, las instancias reciben menos CPU de lo que dice su límite de tiempo.
`-Dbenchmark.profile=FEWER_VEHICLES` resuelve con otro perfil de pesos del producto y escribe
`<conjunto>-fewer-vehicles.md`.

La búsqueda se detiene por tiempo, así que los resultados dependen de cuántos movimientos evalúa, y eso depende de la
máquina. En una laptop de 6 núcleos, cuatro instancias a la vez evalúan unos 40,000 movimientos por segundo cada una,
contra 65,000 de una en una, y un navegador o Docker corriendo al mismo tiempo lo bajan todavía más: el mismo código dio
rutas 20 % más largas en un día con la máquina más ocupada. Solo compara corridas de la misma sesión, con la máquina
conectada a la corriente y sin otra carga; el solver registra su velocidad (`move evaluation speed`) en cada instancia.

Cada tabla queda en `benchmarks/results/<conjunto>.md`, junto a las mejores soluciones conocidas en
`<conjunto>/best-known.csv` (fuente: SINTEF TOP, [100 clientes](https://www.sintef.no/projectweb/top/vrptw/100-customers/)
y [200 clientes](https://www.sintef.no/projectweb/top/vrptw/200-customers/)).

## ETA con factores de tráfico aprendidos

`EtaStudyTest` (`backend/src/test/java/.../analytics/benchmark/`) simula 8 semanas de entregas en las que el tráfico
real se conoce, corre el mismo backtest que la pantalla de Resultados del panel (aprende de 6 semanas y repite las
últimas 2 con y sin los factores) y escribe [results/eta.md](results/eta.md). Tarda un segundo:

```sh
./mvnw test -Pbenchmark -Dtest=EtaStudyTest
```

Muestra si el método encuentra un patrón que existe y si deja la ETA en paz cuando no lo hay; el antes y después de una
ciudad real todavía necesita operación real.

## Pronóstico de demanda

`ForecastStudyTest` (`backend/src/test/java/.../analytics/benchmark/`) simula 16 semanas de pedidos de tiendas con días
fijos, tiendas quincenales, irregulares y al azar, pronostica cada día de las últimas 4 semanas a partir de las 12
anteriores, como lo hace el recuadro de precisión del panel, y compara el error con repetir la semana pasada. Escribe
[results/forecast.md](results/forecast.md) en unos segundos:

```sh
./mvnw test -Pbenchmark -Dtest=ForecastStudyTest
```

## Territorio de ventas

`TerritoryStudyTest` (`backend/src/test/java/.../sales/benchmark/`) arma ciudades sintéticas de 150, 400 y 800 tiendas
con 3, 6 y 10 vendedores, resuelve el territorio y lo compara con un barrido por ángulo alrededor del almacén: qué tan
lejos queda cada tienda del centro de su día, qué tan disparejos quedan los días de los vendedores y cuántas tiendas se
mueven cuando se agrega 10 % más. Escribe [results/territory.md](results/territory.md); cada resolución tarda
`benchmark.seconds` (30 por defecto):

```sh
./mvnw test -Pbenchmark -Dtest=TerritoryStudyTest -Dbenchmark.seconds=30
```

Solo datos sintéticos: muestra que el modelo agrupa y balancea, no cómo lo tomaría un equipo de ventas real.
