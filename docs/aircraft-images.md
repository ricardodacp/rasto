# Aircraft images

Rasto draws each airliner as its own model in the livery of the airline that flies it: from the side in the aircraft card, and from above on the map. The images are bundled in `app/src/main/assets/liveries/`, so no image service is called at runtime.

| Path | Content |
| --- | --- |
| `side/MODEL-LIVERY.webp` | Side view, 1,000 pixels wide |
| `top/MODEL-LIVERY.webp` | Map texture, 192 pixels square, nose up |
| `index.tsv` | One line per pair: the model, the livery and the ICAO codes of the airlines that wear it |

There are 48 models. Each has a `neutral` livery in white.

## How an image is chosen

1. **Type**: the ICAO type that the aircraft transmits or, for a saved flight, the one registered for its registration. Until an aircraft is assigned, the type that the airline announced or that was chosen by hand.
2. **Airline**: the one in the callsign, then the registered operator and then the one that sold the flight. A regional airline that flies for several brands has no livery of its own, so the last step finds the right one.
3. **Model**: `domain/Airframe.kt` lists the model of each type and its closest relatives. The livery is looked up in that order, and the card says when the drawing is not of the exact type.

The A320neo family, the 737 MAX, the A330neo, the A350-1000 and the 787-10, among others, have no model of their own and use the closest one. An aircraft without a known livery is drawn in neutral white, and the card says so.

OpenSky sends no aircraft type. Over large areas an aircraft shows its livery only if it was seen up close or opened before; the others use the generic textures below, as do types without a model, such as light aircraft and business jets.

A livery shows how the airline paints its fleet, not one particular aircraft: the registration painted on it, special schemes and recent changes of brand may differ from the real one.

## Source and licence

The images are rendered from the models and textures of [FlightGear](https://www.flightgear.org/)'s AI traffic, in `AI/Aircraft` of [fgdata](https://gitlab.com/flightgear/fgdata) at commit `ce3e2488fc2bbf32314c49a7f763f2543cd1f35c`. Their files credit Brett Harrison, Ian (Yves) Tolosa, Innis Cunningham, Erik Hofman and Camil Valiquette, among others.

Rasto uses them under the GNU General Public License, version 3 or later, like the rest of the app. fgdata's [README](https://gitlab.com/flightgear/fgdata/-/blob/ce3e2488fc2bbf32314c49a7f763f2543cd1f35c/README.md) places it under the GNU GPL without naming a version, and includes the text of [version 2](../LICENSES/flightgear-GPL-2.0.txt). Section 9 of that text allows any published version when none is specified. [Debian](https://metadata.ftp-master.debian.org/changelogs/main/f/flightgear-data/unstable_copyright) also lists these files as version 2 or later.

FlightGear's [policy](https://www.flightgear.org/about/policy) asks for GPL-compatible contributions and encourages, but does not require, allowing later versions. The aircraft files carry no licence notes of their own, so check for one when adding a model.

Airline names, logos and liveries are trademarks of their owners. They only identify who flies each aircraft.

## Building the images

`tools/build_liveries.py` needs Python with NumPy and Pillow, and a checkout of fgdata:

```sh
python3 -I tools/build_liveries.py /path/to/fgdata
```

It draws only what is missing, so delete the images that must change first. Its tables say which file each model uses and which airlines wear each livery. Liveries of airlines that closed or changed their brand are left out. `DataTest` checks that the index and the images agree.

## Generic map textures

The built-in Imagegen tool generated these four, in `app/src/main/res/drawable-nodpi/`, from this prompt:

> Use case: product-mockup. Make one square photographic aircraft sprite atlas on a truly TRANSPARENT background (RGBA), for a flight tracker app. Ultra-realistic commercial airliner product photographs isolated as clean cutouts, sharp focus, soft daylight illuminating pearl white fuselages, reflective silver metallic wings with panel details, small dark passenger windows, dark glossy cockpit glass, and tasteful unbranded deep midnight navy tails with a single swept amber stripe and amber winglets. Gear fully retracted in cruise. No floor, no shadows outside the planes, no text, no airline names, no registration numbers, logos or borders. Preserve empty transparent gaps, keep every aircraft completely within frame. Exact 2 by 2 square grid. Four different aircraft viewed from DIRECTLY VERTICALLY OVERHEAD at 90 degrees, perfectly orthographic dorsal plan view. Every single nose points vertically UP to twelve o'clock, tails at bottom, wings symmetrical left and right. Each plane fills about 88% of its own quadrant, completely isolated. Top left Airbus A320neo, top right Boeing 747 four-engine jumbo jet, bottom left ATR 72 twin turboprop, bottom right a small Cessna 172 single propeller light aircraft. No separator lines or frames.
