import XCTest
@testable import SpeedTrack

/// The golden vectors of CountryMap, spec/CountryMap.json, which the Kotlin port in android/logic
/// must match: the cases of CountryMapTests, every branch, and the edges of each. VectorSupport.swift
/// says how they are written and checked. A list is the JSON text that `list(from:)` reads as UTF-8,
/// and gives its maps or the kind of error it throws.
final class CountryMapVectorTests: XCTestCase {
    private let digest = String(repeating: "ab", count: 32)

    /// A list as JSON text, of entries that are JSON text.
    private func list(_ entries: String...) -> String {
        #"{"files": ["# + entries.joined(separator: ", ") + "]}"
    }

    /// An entry as JSON text, with a key the app does not read, as CountryMapTests makes it. Each
    /// argument is the JSON text of its value.
    private func entry(
        name: String = #""pt-z12-20261110.pmtiles""#, bytes: String = "90611760",
        sha256: String = #""abababababababababababababababababababababababababababababababab""#,
        title: String = #""Portugal""#
    ) -> String {
        #"{"name": \#(name), "bytes": \#(bytes), "sha256": \#(sha256), "title": \#(title), "note": "ignored"}"#
    }

    /// What `list(from:)` makes of `text`: the maps, or the kind of error it throws.
    private func listed(_ text: String) -> SpecValue {
        do {
            let maps = try CountryMap.list(from: Data(text.utf8))
            return ["maps": .array(maps.map { map -> SpecValue in
                [
                    "name": map.name.spec, "bytes": map.bytes.spec, "sha256": map.sha256.spec, "title": map.title.spec,
                    "id": map.id.spec, "url": map.url.absoluteString.spec,
                ]
            })]
        } catch is CountryMap.FormatError {
            return ["error": "FormatError"]
        } catch is DecodingError {
            return ["error": "DecodingError"]
        } catch {
            return ["error": .string(String(describing: type(of: error)))]
        }
    }

    /// One request of a download, as the server's answer reaches `answer`.
    private struct Request {
        let status: Int
        var contentRange: String?
        var retryAfter: String?
        var offset: Int64 = 0
    }

    private func value(of answer: CountryMap.Answer) -> SpecValue {
        switch answer {
        case .append: return ["case": "append"]
        case .restart: return ["case": "restart"]
        case .complete: return ["case": "complete"]
        case let .paused(until): return ["case": "paused", "until": until.timeIntervalSinceReferenceDate.spec]
        case let .refused(message, discardPart):
            return ["case": "refused", "message": message.spec, "discardPart": discardPart.spec]
        }
    }

    func testVectors() throws {
        var spec = Spec("CountryMap")
        spec.add("the constants", call: "constants", input: [:],
                 output: ["server": CountryMap.server.absoluteString.spec])

        func lists(_ name: String, _ texts: [String]) {
            spec.add(name, call: "list", input: ["texts": texts.spec],
                     output: ["lists": .array(texts.map { listed($0) })])
        }

        lists("reads the list and passes over keys it does not know", [list(entry())])
        lists("reads the maps in their order, each with its id and URL", [
            list(
                entry(name: #""jp-z12-20261110.pmtiles""#, bytes: "269221607", title: #""Japan""#),
                entry(name: #""kr-z12-20261110.pmtiles""#, bytes: "99260295", title: #""South Korea""#), entry()
            ),
        ])
        lists("an empty list offers no maps", [#"{"files": []}"#, #" {"files":[], "version": 2} "#])
        lists("reads the hash of a download", [
            list(#"""
                {"name": "test-z0-00000000.pmtiles", "bytes": 3, "title": "Test",
                 "sha256": "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"}
                """#),
        ])

        // Names, each the JSON text of a string.
        lists("refuses a name that could leave the maps directory", [
            #""../pt.pmtiles""#, #""maps/pt.pmtiles""#, #""pt.zip""#, #""-pt.pmtiles""#, #""PT.pmtiles""#,
            #"".pmtiles""#,
        ].map { list(entry(name: $0)) })
        lists("a name is a lowercase letter or digit, then letters, digits or dashes, then .pmtiles", [
            #""0.pmtiles""#, #""a-.pmtiles""#, #""a--b.pmtiles""#, #""test-z0-00000000.pmtiles""#, #""""#,
            #""a.PMTILES""#, #""a.pmtile""#, #""a.pmtilesx""#, #""a.b.pmtiles""#, #""a_b.pmtiles""#,
            #""a b.pmtiles""#, #""é.pmtiles""#, #""pt.pmtiles ""#, #""\npt.pmtiles""#, #""pt.pmtiles\t""#,
            #""pt.pmtiles\u0000""#,
        ].map { list(entry(name: $0)) })
        // Swift's regular expression is ICU's, whose $ also matches before one line terminator at the end.
        lists("a name may end in one line break", [
            #""pt.pmtiles\n""#, #""pt.pmtiles\r""#, #""pt.pmtiles\r\n""#, #""pt.pmtiles\u000b""#,
            #""pt.pmtiles\u000c""#, #""pt.pmtiles\u0085""#, #""pt.pmtiles\u2028""#, #""pt.pmtiles\u2029""#,
            #""pt.pmtiles\n\n""#, #""pt.pmtiles\n\r""#, #""pt.pmtiles\r\r""#,
        ].map { list(entry(name: $0)) })
        lists("escapes are read before the checks", [
            list(entry(name: #""pt\u002dz12.pmtiles""#)), list(entry(name: #""pt\u002Epmtiles""#)),
            list(entry(name: #""pt\/x.pmtiles""#)), #"{"fil\u0065s": []}"#,
            list(entry(title: #""\ud83d\ude00""#)),
        ])

        // Sizes, each the JSON text of a number.
        lists("reads a size beyond 32 bits", ["2147483648", "5000000000", "9223372036854775807"].map {
            list(entry(bytes: $0))
        })
        lists("refuses a size of zero or below", [
            "0", "-0", "-1", "0.0", "-0.0", "1e-400", "-9223372036854775808",
        ].map { list(entry(bytes: $0)) })
        lists("reads a whole size written with a fraction or an exponent", [
            "1.0", "1e3", "1E+2", "100e-2", "0.5e1", "1e18", "9.2e18", "9007199254740992.0",
        ].map { list(entry(bytes: $0)) })
        lists("cannot decode a size that is not whole or beyond 64 bits", [
            "1.5", "0.1", "4.9e-324", "9223372036854775808", "-9223372036854775809", "123456789012345678901234567890",
            "9.3e18", "9223372036854775807.0", "-9223372036854775808.0", "1e400", "-1e400",
        ].map { list(entry(bytes: $0)) })
        lists("cannot decode a size that is not a number", [#""5""#, "true", "null", "[]", "{}"].map {
            list(entry(bytes: $0))
        } + [list(#"{"name": "pt.pmtiles", "sha256": "\#(digest)", "title": "Portugal"}"#)])
        lists("cannot decode a size that is not JSON", [
            "01", "+1", ".5", "1.", "-", "1e", "NaN", "Infinity", "0x10",
        ].map { list(entry(bytes: $0)) })

        // Hashes, each the JSON text of a string.
        lists("refuses a hash that cannot be right", [
            "\"\(digest.dropLast())\"", "\"\(digest.uppercased())\"", "\"\(digest)a\"", "\"g\(digest.dropFirst())\"",
            #""""#, "\" \(digest)\"", "\"\(digest) \"", "\"\(digest.prefix(32)) \(digest.dropFirst(33))\"",
        ].map { list(entry(sha256: $0)) })
        lists("reads a hash of 64 lowercase hex digits", [
            "\"\(digest)\"", "\"\(String(repeating: "0123456789abcdef", count: 4))\"",
        ].map { list(entry(sha256: $0)) })
        lists("a hash may end in one line break", [
            #""\#(digest)\n""#, #""\#(digest)\r\n""#, #""\#(digest)\u2029""#, #""\#(digest)\n\n""#,
        ].map { list(entry(sha256: $0)) })

        // Titles, each the JSON text of a string.
        lists("refuses an empty title", [list(entry(title: #""""#))])
        lists("reads any other title as it is", [#"" ""#, #""\u0000""#, #""França 😀 e\u0301""#].map {
            list(entry(title: $0))
        })

        lists("cannot decode a value of the wrong type", [
            list(entry(name: "5")), list(entry(sha256: "null")), list(entry(title: "[]")), list(entry(title: "null")),
            list(#"{"name": "pt.pmtiles", "bytes": 1, "sha256": "\#(digest)"}"#),
        ])
        lists("refuses a name that comes twice", [
            list(entry(), entry()), list(entry(), entry(bytes: "1", title: #""Elsewhere""#)),
        ])
        lists("names that differ in a final line break are two maps", [
            list(entry(), entry(name: #""pt-z12-20261110.pmtiles\n""#)),
        ])
        lists("one wrong entry refuses the whole list", [list(entry(), entry(name: #""x.zip""#))])
        lists("every entry is decoded before any is checked", [
            list(entry(name: #""PT.pmtiles""#), entry(bytes: #""x""#)), list(entry(), entry(), "5"),
        ])
        lists("cannot decode what is not a list of objects", [
            "{}", #"{"files": null}"#, #"{"files": {}}"#, #"{"files": "x"}"#, "[]", "5", "null", #""files""#,
            #"{"files": [null]}"#, #"{"files": [5]}"#, #"{"files": [[]]}"#,
        ])
        lists("cannot decode text that is not JSON", [
            "", " ", #"{"files": []} x"#, #"{"files": [], "x": NaN}"#, "{\"files\": []}\u{0}",
            "{'files': []}", list(entry(title: "\"a\u{1}b\"")), list(entry(title: #""\ud800""#)),
            list(entry(title: #""\x""#)),
        ])
        lists("only JSON's whitespace is passed over", [
            " \t\n\r{\"files\": []}\r\n", "\u{A0}{\"files\": []}", "{\u{B}\"files\": []}", "{\u{C}\"files\": []}",
        ])
        lists("a byte order mark is passed over only at the start", [
            "\u{FEFF}" + list(entry()), "{\u{FEFF}\"files\": []}", "\u{FEFF}\u{FEFF}" + list(entry()), "\u{FEFF}",
        ])

        // App/ stays the one source of the list: both sides read the file in place.
        let bundled = Spec.directory.deletingLastPathComponent().appendingPathComponent("App/CountryMaps.json")
        let data = try Data(contentsOf: bundled)
        spec.add("the list in App/ is accepted", call: "bundled", input: ["file": "App/CountryMaps.json"],
                 output: ["accepted": ((try? CountryMap.list(from: data)) != nil).spec])

        /// The answers of a map of `bytes` to `requests`, at `now`.
        func answers(_ name: String, bytes: Int64 = 90_611_760, now: Date = Date(timeIntervalSince1970: 1_000),
                     _ requests: [Request]) {
            let map = CountryMap(name: "pt-z12-20261110.pmtiles", bytes: bytes, sha256: digest, title: "Portugal")
            let input = requests.map { request -> SpecValue in
                [
                    "status": request.status.spec, "contentRange": request.contentRange.spec,
                    "retryAfter": request.retryAfter.spec, "offset": request.offset.spec,
                ]
            }
            let output = requests.map {
                value(of: map.answer(status: $0.status, contentRange: $0.contentRange, retryAfter: $0.retryAfter,
                                     offset: $0.offset, now: now))
            }
            spec.add(name, call: "answer",
                     input: [
                         "bytes": bytes.spec, "now": now.timeIntervalSinceReferenceDate.spec,
                         "requests": .array(input),
                     ],
                     output: ["answers": .array(output)])
        }

        answers("the server's answer decides what happens to the partial file", [
            Request(status: 200), Request(status: 200, offset: 500),
            Request(status: 206, contentRange: "bytes 500-90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes 0-90611759/90611760", offset: 500),
            Request(status: 416, offset: 90_611_760), Request(status: 416, offset: 90_611_761),
            Request(status: 503, retryAfter: "60"), Request(status: 503), Request(status: 404),
            Request(status: 500, offset: 500),
        ])
        answers("a part is appended only from the offset asked for", [
            Request(status: 206, contentRange: "bytes 0-90611759/90611760"),
            Request(status: 206, offset: 500), Request(status: 206, contentRange: "", offset: 500),
            Request(status: 206, contentRange: "bytes 500-", offset: 500),
            Request(status: 206, contentRange: "bytes 500-499/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes 5000-90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes 500-90611759/90611760", offset: 50),
            Request(status: 206, contentRange: "Bytes 500-90611759/90611760", offset: 500),
            Request(status: 206, contentRange: " bytes 500-90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes  500-90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes\u{A0}500-90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes -5-", offset: -5),
            Request(status: 206, contentRange: "bytes 500-\r\n", offset: 500),
        ])
        // Swift's hasPrefix compares characters, and a mark joins the character before it.
        answers("a mark that joins the dash makes the part another", [
            Request(status: 206, contentRange: "bytes 500-\u{301}90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes 500-\u{200D}90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes 500-\u{903}90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes 500\u{301}-90611759/90611760", offset: 500),
            Request(status: 206, contentRange: "bytes 500-\u{600}90611759/90611760", offset: 500),
        ])
        answers("a 416 means a whole file only at the map's size", [
            Request(status: 416), Request(status: 416, offset: 90_611_759), Request(status: 416, offset: 90_611_760),
            Request(status: 416, offset: 90_611_761),
        ])
        answers("sizes beyond 32 bits", bytes: 9_000_000_000, [
            Request(status: 206, contentRange: "bytes 5000000000-8999999999/9000000000", offset: 5_000_000_000),
            Request(status: 206, contentRange: "bytes 705032704-8999999999/9000000000", offset: 5_000_000_000),
            Request(status: 416, offset: 9_000_000_000), Request(status: 416, offset: 410_065_408),
        ])
        answers("a 503 pauses only until a time the server gives", [
            Request(status: 503, retryAfter: "60"), Request(status: 503, retryAfter: " 30 "),
            Request(status: 503, retryAfter: "0"), Request(status: 503, retryAfter: "-5"),
            Request(status: 503, retryAfter: "Wed, 12 Nov 2026 00:00:00 GMT"), Request(status: 503, retryAfter: ""),
        ])
        answers("any other status is refused with its number", [
            0, -1, 100, 201, 204, 301, 302, 304, 400, 403, 410, 429, 500, 502, 504, 999, 2_147_483_647, -2_147_483_648,
        ].map { Request(status: $0, offset: 500) })

        func resumptions(_ name: String, now: Date = Date(timeIntervalSince1970: 1_000), _ retryAfters: [String?]) {
            let dates = retryAfters.map {
                CountryMap.resumption(retryAfter: $0, now: now)?.timeIntervalSinceReferenceDate
            }
            spec.add(name, call: "resumption",
                     input: ["now": now.timeIntervalSinceReferenceDate.spec, "retryAfters": retryAfters.spec],
                     output: ["dates": dates.spec])
        }

        resumptions("a paused server says in how many seconds it resumes", [
            "3600", " 30 ", nil, "Wed, 12 Nov 2026 00:00:00 GMT", "-5",
        ])
        resumptions("seconds may have a plus or leading zeros, and a minus only on zero", [
            "+30", "030", "00", "0", "+0", "-0", "-1",
        ])
        // CharacterSet.whitespaces is CoreFoundation's: tab and Unicode's Zs, with U+200B.
        resumptions("Swift's whitespace is trimmed at either end", [
            "\t30\t", "\u{A0}30\u{3000}", "\u{1680}30", "\u{2000}30\u{200A}", "\u{200B}30", "30\u{202F}", "\u{205F}30",
        ])
        resumptions("line breaks and other spaces stay", [
            "30\n", "\n30", "\r30", "\u{B}30", "\u{C}30", "\u{1C}30", "\u{85}30", "\u{2028}30", "\u{FEFF}30",
            "\u{180E}30", " \u{301}30", "30\u{A0}\u{301}", " ",
        ])
        resumptions("only ASCII digits are seconds", [
            "1.5", "1e3", "3 0", "30s", "", "+", "-", "++30", "+-30", "0x10", "3_0", "\u{663}\u{660}",
            "\u{FF13}\u{FF10}",
        ])
        let in2026 = Date(timeIntervalSinceReferenceDate: 818_000_000.25)
        resumptions("the limits of 64 bits, added to a time in 2026", now: in2026, [
            "1", "86400", "9223372036854775807", "9223372036854775808", "-9223372036854775808",
        ])
        resumptions("at the end of time", now: .distantFuture, ["1"])
        try spec.finish()
    }
}
