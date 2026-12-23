# Roadmap

What Marc has asked for and is not built yet.

## More of the OpenStreetMap map

Built on 2026-11-11: Settings downloads Japan, South Korea, Portugal and Germany at zoom 12, since
2026-12-01 France and Spain, and since 2026-12-22 the Netherlands, about 2.46 GB in all, from
`maps.1201.de` on the VPS. Open:

- **Hosting:** the VPS is "for now", in Marc's words. Cloudflare R2, with free egress and one
  write-only token in Actions, was the first plan.
- **Size:** Germany is 888 MB, mostly buildings, which the style shows only from zoom 13. Cutting
  them out of the tiles would need a tool that rewrites vector tiles.
- **More countries, fresher data:** each is one more run of `tools/extract-country-map.py` and a new
  dated entry in `App/CountryMaps.json`, which ships with a release. The box's maps verb takes 12
  files and 4 GiB at most, which leaves 5 files and about 1.84 GB.

## Saving a path

Route tracking was built on 2026-12-05, and the same day Marc asked to "add the option to locally
save your tracked journeys" before the next store release: Stop now offers to save the path as a
journey, which stays on the phone (`Journey`, `JourneysView`). Open:

- **iCloud:** Marc asked the same day whether journeys can go to iCloud when the user is signed in.
  Files in the app's container are already part of the iPhone's iCloud Backup when that is on.
  Syncing them between devices needs the iCloud capability, which is his decision. On 2026-12-06
  he answered "backup is fine for now", so there is no sync until he asks for it again.

## Android

On 2026-12-01 Marc asked for a concept of an Android port and for a way to test it without an
Android phone, and on 2026-12-09 he answered its decisions, "full parity" first. `ANDROID.md` holds
the concept, his answers and the work packages, of which 1 to 8 are built: the features of iOS, and
the emulator's test of them in Actions. Open:

- **Polish:** package 9, with landscape, Android 9 to 13, R8, accessibility, iOS's cap on text size
  and Google's map in dark mode.
- **Production:** package 10, with Play's Data safety form, the declarations, the listing, a
  support page that speaks of Android as `SUPPORT.md` does of the iPhone, and the release, in Play
  Console and by his decisions.
