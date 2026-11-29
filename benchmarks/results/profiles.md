# Perfiles de pesos: Equilibrado contra Menos vehículos

Los dos perfiles resolvieron todas las instancias en la misma sesión (2026-11-14, 4 a la vez, 20 s por instancia en
Solomon y 60 s en Gehring & Homberger), así que se comparan entre sí; los números absolutos dependen de cuánto CPU le
toca a cada solver y quedan por debajo de las corridas secuenciales y más tranquilas de [solomon.md](solomon.md) y
[homberger.md](homberger.md).

Menos vehículos triplica el costo fijo y enciende el empuje a vaciar rutas cortas (restricción 10b en
`docs/optimization.md`). Quita camiones a cambio de kilómetros: hay que leerlo como un intercambio, no como un plan
mejor.

## Solomon (56 instancias, 100 clientes)

| Familia | Vehículos de más, Equilibrado | Vehículos de más, Menos vehículos | Brecha de distancia, Equilibrado | Brecha de distancia, Menos vehículos |
|---|---:|---:|---:|---:|
| C1 | 1.00 | 0.11 | +32 % | +68 % |
| C2 | 1.00 | 1.00 | +59 % | +118 % |
| R1 | 4.58 | 3.42 | +33 % | +55 % |
| R2 | 1.73 | 1.00 | +42 % | +96 % |
| RC1 | 3.75 | 2.62 | +22 % | +37 % |
| RC2 | 1.25 | 1.00 | +36 % | +96 % |
| **Todas** | **2.34** | **1.61** | **+37 %** | **+77 %** |

Factibles: 56 y 56 de 56. Igualan la cantidad de vehículos de la mejor conocida: 1 y 9. Tabla completa de Menos
vehículos: [solomon-fewer-vehicles.md](solomon-fewer-vehicles.md).

## Gehring & Homberger (60 instancias, 200 clientes)

| Familia | Vehículos de más, Equilibrado | Vehículos de más, Menos vehículos | Brecha de distancia, Equilibrado | Brecha de distancia, Menos vehículos |
|---|---:|---:|---:|---:|
| C1 | 9.60 | 6.90 | +90 % | +143 % |
| C2 | 2.80 | 2.90 | +155 % | +243 % |
| R1 | 3.80 | 2.30 | +49 % | +86 % |
| R2 | 1.80 | 1.50 | +81 % | +162 % |
| RC1 | 5.80 | 2.30 | +56 % | +90 % |
| RC2 | 3.30 | 2.90 | +71 % | +170 % |
| **Todas** | **4.52** | **3.13** | **+84 %** | **+149 %** |

Factibles: 60 y 60 de 60. Igualan la cantidad de vehículos de la mejor conocida: 1 y 2. Tabla completa de Menos
vehículos: [homberger-fewer-vehicles.md](homberger-fewer-vehicles.md).
