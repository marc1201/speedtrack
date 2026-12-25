# App Store

The listing text lives in `store/listing.json`, and the store job sets it on the store version
being prepared (`CLAUDE.md`, "The store listing"). The answers below live in App Store Connect, out
of the push token's reach, so this file is their record: change it whenever the console changes.
Marc's decisions of 2026-11-12 are marked as his. The listing leads with train and plane travel,
which Marc named as the app's main use on 2026-11-12.

The store job has set the listing since 2026-11-18 (store run 44329499449). Marc committed its
workflow as ba7a8c7, then as 2d0eb8e, which allows his key's 12-character ID, and the 1201-assistant
session matched both to the text it reviewed. Marc raised the key's user from Marketing to App
Manager on 2026-12-02 ("checked, it's App Manager only"), and the same key went on working: Apple
answered the store job's first call with 200 that day (store run 46847972423). On 2026-12-25 Marc
committed the workflow's third revision as a80b35f, which reads each build of the release run by its
id, and its hash matched the text that the 1201-assistant session had accepted on 2026-12-03.

## Listing, English (U.S.)

What the texts in `store/listing.json` rest on:

- **Name:** Marc's choice. It starts with the Home Screen name, "Speedtrack", because guideline
  2.3.8 rejects names that don't match.
- **Keywords:** at most 100 bytes. The name and subtitle already give "speed", "train", "plane" and
  "speedometer", and the store searches all three fields, so the keywords don't repeat them.
- **Description:** it keeps the warning against use while driving, as Settings in the app do.
- **URLs:** the store job sets three and no others: the repository as the marketing URL, its
  `SUPPORT.md` as the support URL and its `PRIVACY.md` as the privacy policy URL.
- **Copyright:** the year and Eins-zwei-null-eins Portugal Unipessoal, Lda. The job accepts no other
  holder.
- **Category:** Navigation, and Utilities second, set by the store job.

## Screenshots

Marc takes them on his iPhone, by his choice. He needs at least one and may upload up to ten, as
PNG or JPEG without transparency, showing the app in use. App Store Connect requires the class
"iPhone with Dynamic Island (medium display)": 1206 x 2622 or 1179 x 2556 in portrait, the size of
an iPhone 14 Pro to 17 Pro. A Pro Max shot is 1320 x 2868, which fits the large class, and resized it
fits the required one too. If App Store Connect also asks for the large class, upload the same shots
resized to 1320 x 2868. Show nothing that suggests use while driving, so no road under a high
speed. A train ride as a passenger, the main use, shows it best, with the railway on the map; a walk
works too. The map shows where the phone is, so take them away from home. Marc's screenshots show
the speed on a flight, and he sends no screen recording. His iPhone saves 1320 x 2868 screenshots
as 16-bit PNG. On 2026-11-18 App Store Connect refused those for the iPhone slot ("File dimensions
are invalid") and took them converted to 1206 x 2622, 8-bit with the Display P3 profile kept. They
come from an earlier build, before the map got half the screen; new ones from 1.0.2 would match the
app exactly.

## App Review information

- **Sign-in required:** no.
- **Contact:** Marc, entered in the console only, with the phone number in international format.
- **Notes:** in `store/listing.json`. The store job writes only the notes, never the contact.

## Answers in App Store Connect

- **App Privacy:** "Data Not Collected", entered by Marc on 2026-11-18, as the 1201-assistant
  session recommended. The facts: the app's own downloads leave no line on the map server. Only a
  malformed request, which the app never sends, or a fault inside the web server itself could leave
  an error line with an IP address, kept until the system log rotates (see `PRIVACY.md`).
  `App/PrivacyInfo.xcprivacy` lists no collected data either. The other answer put to Marc on
  2026-11-12 was Diagnostics, Other Diagnostic Data, not linked to the user, not used for tracking,
  for App Functionality, which covers the possible fault line; the privacy manifest would then need
  the same entry, and so a new build.

  MapKit's data is Apple's to disclose, not the developer's.
- **Age rating:** 4+. Every capability is No: parental controls, age assurance, unrestricted web
  access (links open Safari), user-generated content, social media, messaging, advertising,
  gambling, loot boxes, shared location, and dating and relationships. Every content question is
  None. Not "Made for Kids". The store job sets these answers, except shared location and dating
  and relationships, which Apple asks from 2026-11-16: they stay Marc's by his decision, and the job
  neither reads nor sets them, although Apple's API now names them `sharedLocation` and
  `datingAndRelationships`. The job set the others on 2026-11-18, and Marc answered both No that day.
- **Content rights:** the app shows third-party content (OpenStreetMap, Natural Earth, Apple Maps)
  and has the rights to it.
- **Export compliance:** answered by `ITSAppUsesNonExemptEncryption` = NO in `App/Info.plist`: the
  app's only encryption is the system's HTTPS.
- **Price:** free.
- **Availability:** every country and region except China mainland, where a map app needs a filing
  number and licences the company does not hold. Not on Apple silicon Macs or Apple Vision Pro.
- **EU Digital Services Act:** non-trader, by Marc's decision. Apple publishes no contact details
  for the app. EU product pages say the provider has not declared itself a trader, so EU consumer
  rights do not apply.
- **Version number:** a store version carries the `MARKETING_VERSION` of the build it ships, 1.0.2
  for the first. App Store Connect named the app's first version 1.0.0 itself, and Marc changed it
  to 1.0.2 on 2026-11-18, because the Build list offers only builds of the same number.
- **Version release:** 1.0.2 had Apple's default and was released as soon as App Review approved
  it. Versions the store job creates, from 1.0.4 on, are set to manual release, by Marc's decision
  of 2026-12-02 ("I will click"), so he taps "Release this version" after the approval.
- **Submitting:** Marc submitted 1.0.2 (12) by hand on 2026-11-18, and App Review approved it at
  21:43 UTC the same day. Asked on 2026-12-01 whether the store job should create store versions,
  Marc said: "yes, talk to the assistant, when a window is open and on explicit command you should
  be able to push to the store". On 2026-12-02 he confirmed to the 1201-assistant session that it
  creates them and submits them on his command, with the key's role widened from Marketing to App
  Manager, and that App Review's mail to the key's user reaches him. To the speedtrack session he
  confirmed the same day: "confirmed: create and submit on my command with App Manager, I release by
  my own click." See `CLAUDE.md`. The job created 1.0.4 that day (store run 46865980951) and wrote
  its listing, but both runs of his command to submit it stopped before any write, because Apple's
  list of the release run's builds came without their values (store runs 46866249187 and
  46917469015). He then submitted 1.0.4 by hand, as he reported on 2026-12-03. On 2026-12-25 he
  asked for the next version in the App Store and named it: "Release it as 1.2", which is 1.2.0,
  because the job takes a version of three numbers. The job created 1.2.0 that day and wrote its
  listing (store run 51775473500), and on his command it submitted build 1.2.0 (19), made from the
  release commit 2adf991, for App Review (store run 51781149447).
