# 3. Use open data, and the user's own keys for the rest

- Status: accepted
- Date: 2026-12-25

## Context

Live positions, weather and airport delays are available from open services without an account.
Schedules, gates and fares are not: every provider asks for a key, and a key shipped inside an
app can be extracted, exhausted and billed by anyone. A server that hides the key would cost
money, hold people's travel plans and have to be kept running.

## Decision

- Everything that an open service offers works without an account: positions, routes, aircraft,
  observed weather, turbulence, delays in the United States and rain.
- Schedules, gates and punctuality come from AeroDataBox, and fares from Duffel, each with a key
  that the user creates and types in **Data sources**. The keys are encrypted with the Android
  Keystore and only sent to their own service.
- There is no Rasto server. Sharing a flight puts all of it in a link, without the booking code,
  seat and notes.

## Consequences

- The app is useful at once, but shows gates and prices only to those who create a key.
- A screen that needs a key says so and links to **Data sources**; it never fails silently.
- Requests that spend the user's quota run on request and say how many units they cost.
- Each service has its own terms. AeroDataBox's free plan is for personal use, and OpenSky,
  Open-Meteo and RainViewer set their own conditions, so check them before any commercial use.
