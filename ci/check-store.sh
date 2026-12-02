#!/usr/bin/env bash
# Runs the store job's two jq programs, exactly as its workflow file holds them, against
# store/listing.json and against listings they must refuse, and tests the job's other fixed rules:
# its store/submit pattern, its copyright line, its one release type, which build it picks, and
# what it logs about a build and about Xcode Cloud's list of a run's builds. The store job cannot
# be tested by a push, because a fix to it is a workflow file that only Marc commits; this catches
# a bad listing or a bad program in the ordinary compile run first.
# Needs jq, which the macOS runner has.
set -euo pipefail
cd "$(dirname "$0")/.."

# While store/store.yml holds the draft of the workflow's next version, the checks below test that
# draft, which Marc commits next. The listing must also pass the committed file, which the job runs
# until then.
committed=.github/workflows/store.yml
workflow=$committed
[ -f store/store.yml ] && workflow=store/store.yml

# The text of the heredoc that starts with <<'MARKER' and ends at a line holding only MARKER, in
# the file given second, or in the workflow tested.
extract() {
  awk -v m="$1" -v q="'" '
    index($0, "<<" q m q) { on = 1; next }
    on && NF == 1 && $1 == m { exit }
    on { print }' "${2:-$workflow}"
}
# The listing links files of this repository on main, which the job names as fixed URLs. A renamed
# file would leave the store page's link dead.
pages="$(grep -ohE 'blob/main/[A-Za-z0-9._/-]+' "$workflow" | sed 's|^blob/main/||' | sort -u)"
test -n "$pages"
for page in $pages; do
  test -f "$page" || { echo "The store job links $page, which is not in the repository" >&2; exit 1; }
done

dup="$(extract DUP)"
prog="$(extract LISTING)"
sub="$(extract SUBMIT | sed 's/^ *//')"
test -n "$dup"
test -n "$prog"
test -n "$sub"
jq --version

passes() {
  jq -en --stream "$dup" < "$1" > /dev/null 2>&1 &&
    jq -er --arg part meta "$prog" < "$1" > /dev/null 2>&1
}

t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT

# The listing itself passes, and each part comes out as the job sends it.
passes store/listing.json || { echo "store/listing.json fails the store job's checks" >&2; exit 1; }
if [ "$workflow" != "$committed" ] && [ -f "$committed" ]; then
  cdup="$(extract DUP "$committed")"
  cprog="$(extract LISTING "$committed")"
  { [ -n "$cdup" ] && [ -n "$cprog" ] &&
      jq -en --stream "$cdup" < store/listing.json > /dev/null 2>&1 &&
      jq -er --arg part meta "$cprog" < store/listing.json > /dev/null 2>&1; } ||
    { echo "store/listing.json fails the committed store job's checks" >&2; exit 1; }
fi
jq -er --arg part meta "$prog" < store/listing.json | grep -Eq '^(off|check|write) [0-9]+[.][0-9]+[.][0-9]+$'
# The copyright reaches Apple as one raw line, which the job tests against its own pattern, read
# here from the workflow so that the two cannot drift.
cpat="$(sed -n "s/^ *cpat='\(.*\)'$/\1/p" "$workflow")"
[ -n "$cpat" ] || { echo "the store job's copyright pattern is missing" >&2; exit 1; }
jq -er --arg part copyright "$prog" < store/listing.json > "$t/copyright"
IFS= read -r copyright < "$t/copyright" || true
{ [[ $copyright =~ $cpat ]] && printf '%s\n' "$copyright" | cmp -s - "$t/copyright"; } ||
  { echo "store/listing.json's copyright fails the store job's line check" >&2; exit 1; }
for part in vloc iloc review; do
  jq -ec --arg part "$part" "$prog" < store/listing.json > "$t/$part"
done
jq -e 'keys - ["whatsNew"] == ["description", "keywords", "marketingUrl", "promotionalText", "supportUrl"]
  and .supportUrl == "https://github.com/marc1201/speedtrack/blob/main/SUPPORT.md"' "$t/vloc" > /dev/null
jq -e 'keys == ["name", "privacyPolicyUrl", "subtitle"]
  and .privacyPolicyUrl == "https://github.com/marc1201/speedtrack/blob/main/PRIVACY.md"' "$t/iloc" > /dev/null
jq -e 'keys == ["notes"]' "$t/review" > /dev/null

# A What's New is sent only when it has text, because Apple refuses one on a first version.
jq '.whatsNew = "Fixes."' store/listing.json > "$t/new.json"
jq -ec --arg part vloc "$prog" < "$t/new.json" | jq -e '.whatsNew == "Fixes."' > /dev/null

n=0
refused() {
  passes "$t/neg.json" && { echo "the store job's checks accept a listing with $1" >&2; exit 1; }
  n=$((n + 1))
}
while IFS='|' read -r what change; do
  jq "$change" store/listing.json > "$t/neg.json"
  refused "$what"
done <<'CASES'
a name over 30 characters|.name = ("x" * 31)
promotional text over 170 characters|.promotionalText = ("x" * 171)
keywords over 100 bytes|.keywords = ("ab," * 33 + "ab")
a space in the keywords|.keywords = "gps, mph"
an unknown key|. + {extra: "x"}
a missing key|del(.notes)
a number|.name = 1
a nested object|.notes = {a: "b"}
a line feed in the name|.name = "a\nb"
a line separator|.subtitle = "a\u2028b"
a zero-width space|.description += "\u200b"
a line feed after the version|.version = "1.0.1\n"
a two-part version|.version = "1.0"
an unknown mode|.mode = "yes"
another domain|.notes += " See evil.com."
a lookalike repository|.description += " github.com/marc12O1/speedtrack"
a domain after the repository's name|.description += " github.com/marc1201/speedtrack.com"
a domain ending in the repository's host|.description += " evilgithub.com/marc1201/speedtrack"
a domain ending in the map server's name|.notes += " evilmaps.1201.de"
an IP address|.notes += " 192.0.2.1"
a URL scheme|.description += " https://example"
a www address|.promotionalText = "www.speedtrack"
a path that leaves the repository|.description += " github.com/marc1201/speedtrack/../other"
another copyright holder|.copyright = "2026 Someone Else"
CASES

printf '{"name": "x",' > "$t/neg.json"
tail -c +2 store/listing.json >> "$t/neg.json"
refused "a duplicate key"
cat store/listing.json store/listing.json > "$t/neg.json"
refused "two objects"
: > "$t/neg.json"
refused "no content"
echo "store/listing.json passes the store job's checks, which refuse $n bad listings"

# An approved version waits for Marc's own release: the job's one release type is MANUAL, by his
# decision of 2026-12-02 ("I will click"), and another value needs a later dated word of his.
[ "$(grep -cE '^[[:space:]]*RELEASE_TYPE:' "$workflow")" = 1 ] && grep -Eq '^  RELEASE_TYPE: MANUAL$' "$workflow" \
  && ! grep -q 'RELEASE_TYPE=' "$workflow" \
  || { echo "the store job's RELEASE_TYPE is not MANUAL alone" >&2; exit 1; }

# store/submit, the command to submit, is one line as the job reads it: a version, the release
# commit whose build goes to App Review, and the commit main pointed to before the push that carries
# it. The job submits only in that push, and checks the rest against Apple.
subok() {
  local line=""
  IFS= read -r line < "$1" || true
  [[ $line =~ $sub ]] && printf '%s\n' "$line" | cmp -s - "$1"
}
c=0123456789abcdef0123456789abcdef01234567
printf '1.0.4 %s %s\n' "$c" "$c" > "$t/submit"
subok "$t/submit" || { echo "the store job's pattern refuses a good store/submit" >&2; exit 1; }
if [ -e store/submit ]; then
  subok store/submit || { echo "store/submit fails the store job's pattern" >&2; exit 1; }
fi
n=0
while IFS='|' read -r what text; do
  printf "$text" "$c" "$c" > "$t/submit"
  subok "$t/submit" && { echo "the store job's pattern accepts a store/submit with $what" >&2; exit 1; }
  n=$((n + 1))
done <<'CASES'
no commit|1.0.4\n
one commit only|1.0.4 %s\n%.0s
a short commit|1.0.4 %.39s %s\n
a commit in capitals|1.0.4 ABCDEF%.34s %s\n
a two-part version|1.0 %s %s\n
a version with a letter|1.0.4a %s %s\n
no line feed|1.0.4 %s %s
a carriage return|1.0.4 %s %s\r\n
a second line|1.0.4 %s %s\n1.0.5\n
a leading space| 1.0.4 %s %s\n
a trailing space|1.0.4 %s %s \n
two spaces|1.0.4  %s %s\n
a tab|1.0.4\t%s %s\n
a fourth field|1.0.4 %s %s now\n
CASES
echo "the store job's pattern refuses $n bad commands in store/submit"

# What the store job logs about each build of a release commit: the jq program that picks the
# values, run on an answer of the shape Apple documents, on one without the included list, and on
# one whose values must not reach the log as they are. The job then checks each value again.
seen="$(extract SEEN)"
test -n "$seen"
build='{"type":"builds","id":"b1","attributes":{"version":"7","processingState":"VALID","expired":false,"buildAudienceType":"APP_STORE_ELIGIBLE"},"relationships":{"preReleaseVersion":{"data":{"type":"preReleaseVersions","id":"p1"}}}}'
pre='{"type":"preReleaseVersions","id":"p1","attributes":{"version":"1.0.4","platform":"IOS"}}'
odd='{"attributes":{"processingState":"VALID; rm","expired":"no","buildAudienceType":null}}'
# Runs one of the job's jq programs on an answer and compares what it prints, line by line.
reads() {
  local out
  out="$(printf '%s' "$2" | jq -r "$1")"
  [ "$out" = "$3" ] || { echo "the store job's $4 reads $5 wrongly: $out" >&2; exit 1; }
}
reads "$seen" "{\"data\":[$build],\"included\":[$pre]}" 'VALID false APP_STORE_ELIGIBLE 1.0.4 IOS' "build log" "a whole answer"
reads "$seen" "{\"data\":[$build]}" 'VALID false APP_STORE_ELIGIBLE ? ?' "build log" "an answer without included"
reads "$seen" "{\"data\":[$odd],\"included\":[$pre]}" '? no ? ? ?' "build log" "unexpected values"
reads "$seen" '{"data":[{"attributes":{"processingState":"VALID\n","expired":false}}]}' '? false ? ? ?' "build log" "a value ending in a line feed"
echo "the store job's build log reads four answers as it should"

# What it logs about each entry of Xcode Cloud's list of a run's builds, and the ids it takes from
# that list to read the builds by: run on a whole build, on an entry with an id alone, on a null
# entry, and on entries whose id is a number or not of the form the job accepts.
shape="$(extract SHAPE)"
idsof="$(extract IDS)"
test -n "$shape"
test -n "$idsof"
bare='{"type":"builds","id":"b-2"}'
reads "$shape" "{\"data\":[$build]}" 'object true 4 1' "list log" "a whole build"
reads "$shape" "{\"data\":[$bare]}" 'object true none none' "list log" "an entry with an id alone"
reads "$shape" '{"data":[null]}' 'null false none none' "list log" "a null entry"
reads "$shape" '{"data":[{"id":7,"attributes":[]}]}' 'object false none none' "list log" "an entry with a number for an id"
reads "$idsof" "{\"data\":[$build,$bare]}" $'b1\nb-2' "id list" "two builds"
reads "$idsof" '{"data":[null,{"id":7},{"id":"a\nb"},{"id":"a b"},{"id":"x;y"},{"id":""}]}' '' "id list" "entries without a usable id"
echo "the store job's list log and id list read six lists as they should"

# Which build it may attach: the jq program that picks valid, unexpired builds eligible for the App
# Store, of the listing's version for iOS, run on a whole answer, on two builds of which one is
# good, and on answers that each fail one of those tests.
pick="$(extract PICK)"
test -n "$pick"
pick104="\"1.0.4\" as \$v | $pick"
whole="{\"data\":[$build],\"included\":[$pre]}"
reads "$pick104" "$whole" 'b1 7' "build pick" "a whole answer"
reads "$pick104" "$(printf '%s' "$whole" | jq -c '.data = [(.data[0] | .id = "b0" | .attributes.processingState = "INVALID"), .data[0]]')" \
  'b1 7' "build pick" "two builds, one of them good"
n=0
while IFS='|' read -r what change; do
  reads "$pick104" "$(printf '%s' "$whole" | jq -c "$change")" '' "build pick" "an answer with $what"
  n=$((n + 1))
done <<'CASES'
no included list|del(.included)
another version|.included[0].attributes.version = "1.0.5"
another platform|.included[0].attributes.platform = "MAC_OS"
an internal build|.data[0].attributes.buildAudienceType = "INTERNAL_ONLY"
an expired build|.data[0].attributes.expired = true
a build still processing|.data[0].attributes.processingState = "PROCESSING"
another pre-release version|.data[0].relationships.preReleaseVersion.data.id = "p2"
CASES
echo "the store job picks the good build and refuses $n answers without one"
