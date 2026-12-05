# Support

Speedtrack is an iPhone app that shows how fast you are moving and where you are on a map.

## Common questions

- **The speed shows "--".** The speed comes from GPS, and only while you move. Indoors or standing
  still there is often none yet, and the line under the number says why. Outdoors and moving, it
  shows within seconds. In min/km and min/mi, standing still always shows "--", because there is
  no pace. Once a speed has been measured, the last one stays on screen in grey until a new one
  arrives.
- **Where is the unit?** In the app's Settings, which choose km/h, m/s, mph, min/km or min/mi.
  Until you choose, it is mph where the iPhone measures in miles, as in the US and the UK, and
  km/h elsewhere.
- **The compass or the altitude shows "--".** The row under the speed shows a compass, the
  altitude and their trends, all from GPS. The compass needs you to move at about 4 km/h or more,
  and the trends need ten seconds of GPS. In a plane GPS works best at a window, and it keeps
  working in the iPhone's Airplane Mode. Versions up to 1.0.4 show this row only in the app's
  airplane mode, which Settings switch on or off.
- **Tracking a route.** Start tracking, at the bottom of the map, draws the path you take on the
  map. Pause stops it, and Resume goes on with a new line. The round stop button at the map's left
  edge asks whether to save the journey or remove the path. While it tracks, the app keeps using GPS
  when the iPhone is locked or another app is open, so the path has no gaps, the top speed counts,
  and GPS keeps its signal, which on a plane takes long to find again. That uses more battery, and
  iOS shows that the app uses your location. Tracking needs Precise Location, and it starts with
  version 1.0.5.
- **Saved journeys.** From version 1.0.7 on, the Journeys tab lists the journeys you saved, newest
  first, with their distance and top speed. A tap shows one on the map chosen in Settings. Delete,
  at the top or by swiping a journey to the left, asks first. Journeys stay on your iPhone and in
  its backup, and the app sends them nowhere.
- **"Turn on Precise Location in Settings."** The speed needs precise location. In the iPhone's
  Settings, open Privacy & Security, then Location Services, then Speedtrack, and turn on Precise
  Location.
- **Which map?** Settings in the app chooses it. Apple Maps needs the internet. The outlines are
  built into the app. OpenStreetMap shows the countries you have downloaded, and they work without
  internet.
- **A download stopped.** Tap Download again, and it continues where it stopped. Downloads do not
  run while Low Data Mode is on.

## Contact

- To report a problem or suggest a change, open an issue at
  https://github.com/marc1201/speedtrack/issues.
- For anything else, use the form at https://1201.de/#contact.

Speedtrack is open source under the MIT License. Its [privacy policy](PRIVACY.md) explains what it
does with data.
