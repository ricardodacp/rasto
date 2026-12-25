# 4. Estimate turbulence from the forecast wind

- Status: accepted
- Date: 2026-12-25

## Context

People want to know whether their flight will be bumpy. The official turbulence charts are
published as images for crews or cover only some regions, and no open service offers a forecast
along a route.

## Decision

`Turbulence` computes an estimate on the phone. It takes the wind, temperature and height that
Open-Meteo forecasts for several pressure levels along the great circle, and combines the vertical
wind shear with the stability of the air (the Richardson number). Near the airports it looks at
gusts and at the energy available for thunderstorms. Active official warnings (SIGMET) that touch
the route are shown next to it.

## Consequences

- It works without a key for any route, up to 15 days ahead, which is what the model covers.
- It is an indicator: it does not see mountain waves or storms that form later, and the real
  route may differ from the great circle. The screen says that it is not operational information.
- The thresholds are constants in `Turbulence.kt`, covered by tests.
