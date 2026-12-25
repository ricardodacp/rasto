# User guide

The bottom bar keeps **Trips**, **Explore**, **Logbook** and **Search** available while you browse the map or view details. Tap a tab to open its panel above the bar, and tap it again to go back to the start of its page. Drag the panel up to read more. Tap the handle at the top or drag down to hide the panel. Tap the small handle at the top of the bar or swipe up from the bar to resume the same page. Selecting an aircraft or airport also opens its details.

With the phone on its side, and on tablets, the tabs move to the left edge and the panel stands beside the map.

[Map with the panel closed](screenshots/map-only.png) · [Flight details above the tabs](screenshots/map.png) · [Aircraft profile](screenshots/aircraft.png)

The app follows the phone's language and is available in English and European Portuguese. On Android 13 and later you can choose another one in **Android Settings › Apps › Rasto › Language**.

- [The map](#the-map)
- [Search for a trip](#search-for-a-trip)
- [Trips](#trips)
- [The page of a flight](#the-page-of-a-flight)
- [Explore](#explore)
- [Logbook](#logbook)
- [Data sources and keys](#data-sources-and-keys)
- [Alerts](#alerts)
- [Data and privacy](#data-and-privacy)

## The map

Move and zoom the map to see the aircraft flying there. The app opens it again where you left it. Zoomed in, positions refresh every few seconds and each aircraft keeps moving between updates; over large areas they refresh about every minute and a half.

When an update fails, the map says why. It dims the last positions and tells you how old they are, then removes them after two and a half minutes. If the source for large areas has reached its limit, **Zoom in to see aircraft** moves to a closer view, which has other sources.

- Tap an aircraft for its page: altitude, speed, heading, climb, the route it is flying, its altitude since takeoff and the aircraft itself. **Save to Trips** keeps that flight.
- Tap an airport for its page: local time, observed weather, FAA notices in the United States, the flight board (with a key) and the direct destinations known from there.
- The buttons on the map turn on the **rain radar**, the **turbulence warnings** in force, the **night** shading and the **radar filters**. Hold a button to read its name.
- Callsigns and trails are coloured by altitude, from red near the ground to blue above 38,000 ft. The key is in **Radar filters** and under the altitude chart of each aircraft. Airport dots are red when an airport is halted, closed or in bad weather, yellow when delays are possible and green when it is normal; **Explore** has that key.
- When a flight or a search shows a route, the map fits both airports in the space the panel and the buttons leave free.

**Radar filters** hide aircraft by altitude, airline, type or being on the ground. The screen says how many aircraft match.

Zoomed in, each airliner is drawn as its own model in the livery of its airline. The aircraft page shows it from the side, and says when it had to use the closest model or neutral colours. Over large areas the source does not send the aircraft type, so most aircraft look the same until you zoom in. The liveries are illustrations: a special scheme or a recent change of brand may not appear.

## Search for a trip

Tap **Search** on the bottom bar. Choose where from and where to, by city, airport or code; a city includes all its airports. The last six places you chose are listed under the search field. Then choose the dates, the number of adults, the cabin and whether you only want direct flights. The results have up to four parts:

| Part | What it shows | Needs a key |
| --- | --- | --- |
| Prices | Seats on sale on those dates, by price, duration or departure time | Duffel |
| Direct flights on the date | The departure boards of that day | AeroDataBox |
| Who flies this route | Airlines and their known flight numbers for each pair of airports, without dates. Choose a number to save that flight | No |
| With one stop | Plausible connections and whether one airline flies both legs | No |

Parts that need a key you have not added are left out, and **More with a key** at the end says what they would show. Without a Duffel key, **Open Google Flights** there opens the same search in the browser. Only airport codes and dates are sent.

Known routes come from an open database, so a route may have ended or may not fly on your date. Check the times before you buy.

## Trips

Each saved flight is a ticket with its cities, times and a countdown. Add one from the search, from an aircraft on the map, or with **Add by number**: type the number, like BA 430, and the date. The message after saving has **Undo**. A flight you already have on that date is not saved twice: the app offers to open it.

With an AeroDataBox key the times arrive with the flight. Without one, the app finds the route and you can type the times yourself in **Ticket details**.

## The page of a flight

The page shows only the parts that have something to say. **Still to come** lists what will appear closer to the flight, and **More with a key** what an AeroDataBox key would add.

- **In flight**: once the aircraft is seen flying your flight, the ticket says so, with the distance and time to go, and **Find the aircraft** moves to the top.
- **Status**: times, terminal, gate, baggage belt and delays, with the weather at both airports.
- **Ticket details**: booking code, seat, aircraft and times. Fill in what you know.
- **Turbulence**: an estimate along the route, from 15 days before the flight. The bar shows where the bumps may be. It is computed from the forecast wind and is not operational information ([how it works](adr/0004-estimate-turbulence-from-the-forecast-wind.md)).
- **Seats**: the typical cabin of that aircraft, with your seat marked and exit rows in blue. The airline may use another layout.
- **Find the aircraft**: where the aircraft is, from the day before the flight, and its earlier flights that day.
- **Arrival punctuality**: how late the flight usually arrives. It needs a key and spends 6 units.
- **Flight times**: scheduled and actual times at the gate, takeoff and landing.
- **Notes**: anything you want to remember.

## Explore

- **Find in the air** looks for an aircraft flying now by flight number, callsign or registration.
- **Airports now** lists airports with delays or bad weather, worst first. On the page of an airport, **Show raw reports** adds the METAR and TAF as they were sent. Times in FAA notices are on the clocks of the airport.
- **Airlines in the air** counts the aircraft flying now by airline.
- **Data sources**, at the end of the page, opens the same page as the button on the map.
- **Emergency codes in the air** appears when an aircraft is sending 7700, 7600 or 7500. A code can be set by mistake or during training.

## Logbook

Flights move here after landing, with your totals: flights, distance, time in the air, airports, countries, and the airlines and routes you fly the most. Add past flights in **Trips** by choosing their date.

## Data sources and keys

Tap the button at the top right of the map, or the last row of **Explore**, to open **Data sources**, see every source and add your keys. The app works without any.

| Service | What it adds | How to get the key |
| --- | --- | --- |
| [AeroDataBox](https://rapid.aerodatabox.com/) | Times, gates, assigned aircraft, airport boards and punctuality | Subscribe to a plan on RapidAPI. The free one has 400 units a month, for personal use |
| [Duffel](https://duffel.com/) | Prices and seats on sale | A test key returns made-up flights; a live key needs a verified account and may cost money |

Buttons that spend many units say how many. The page shows about how many you used this month on this phone.

## Alerts

Alerts need an AeroDataBox key; without one the switch stays off. With the key, turn on **Tell me about changes the day before and on the day of the flight** in **Data sources**. The app checks each flight up to four times (24, 6, 3 and 1 hours before departure) and notifies you of cancellations, delays, gates and terminals. Android may delay these checks to save battery, so keep an eye on the airport's screens.

## Data and privacy

- Flights, notes, settings, the last map position and your recent places stay on the phone. Android's backup does not copy them, and uninstalling the app deletes them.
- Keys are encrypted with the Android Keystore and only sent to their own service.
- There is no account, no analytics and no advertising. The services on the list receive what they need to answer: the area of the map, the flight number and date, or the airports you look up.
