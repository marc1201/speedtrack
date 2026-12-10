import Foundation
import XCTest

/// Golden vectors: the cases of one Swift logic file in spec/<name>.json, each with what it calls,
/// its input and the output the Swift code gives. The Kotlin port in android/logic reads the same
/// file and must give the same outputs; android/logic/PORTING.md describes the files.
///
/// A vector test checks by default: its outputs must equal the committed file, so a change of
/// behaviour fails until the file is written again. With WRITE_SPEC=1 in the environment it writes
/// the file instead, as `WRITE_SPEC=1 ci/local-check.sh` does. The files are in $SPEC_DIR, which
/// ci/local-check.sh sets because it tests a copy of Tests/, or else in spec/ beside Tests/, as in
/// Xcode, whose simulator reads the checkout.
struct Spec {
    let name: String
    let about: String
    private var cases: [SpecValue] = []

    init(_ name: String, about: String? = nil) {
        self.name = name
        self.about = about ?? "Golden vectors of App/\(name).swift, written by Tests/\(name)VectorTests.swift"
            + " and checked by it and by android/logic. Not to be edited: WRITE_SPEC=1 ci/local-check.sh"
            + " writes them again."
    }

    /// One case. A double of the output may be off by `tolerance` times its size, at least 1: only
    /// results of cos, log2 and the like need it, whose last bits differ between platforms.
    mutating func add(_ name: String, call: String, input: SpecValue, output: SpecValue, tolerance: Double = 0) {
        var fields: [(String, SpecValue)] = [
            ("name", .string(name)), ("call", .string(call)), ("input", input), ("output", output),
        ]
        if tolerance != 0 {
            fields.append(("tolerance", .number(tolerance)))
        }
        cases.append(.object(fields))
    }

    /// Writes spec/<name>.json, or checks the cases against it.
    func finish(file: StaticString = #filePath, line: UInt = #line) throws {
        let names = cases.compactMap { $0["name"]?.string }
        XCTAssertEqual(Set(names).count, names.count, "a case name comes twice", file: file, line: line)
        let url = Self.directory.appendingPathComponent("\(name).json")
        let document = SpecValue.object([("about", .string(about)), ("cases", .array(cases))])
        if ProcessInfo.processInfo.environment["WRITE_SPEC"] == "1" {
            try FileManager.default.createDirectory(at: Self.directory, withIntermediateDirectories: true)
            try Data((document.text() + "\n").utf8).write(to: url, options: .atomic)
            print("Wrote \(url.path) with \(cases.count) cases")
            return
        }
        guard let data = FileManager.default.contents(atPath: url.path) else {
            XCTFail("\(url.path) is missing: WRITE_SPEC=1 ci/local-check.sh writes it", file: file, line: line)
            return
        }
        let written = try JSONDecoder().decode(SpecValue.self, from: data)
        let differences = Self.differences(written: written, now: document)
        for difference in differences.prefix(20) {
            XCTFail("spec/\(name).json: \(difference)", file: file, line: line)
        }
        if !differences.isEmpty {
            XCTFail(
                "spec/\(name).json no longer matches the Swift code. If the change is meant, write the file"
                    + " again with WRITE_SPEC=1 ci/local-check.sh and port the change to android/logic.",
                file: file, line: line
            )
        }
    }

    static var directory: URL {
        if let path = ProcessInfo.processInfo.environment["SPEC_DIR"], !path.isEmpty {
            return URL(fileURLWithPath: path, isDirectory: true)
        }
        return URL(fileURLWithPath: "\(#filePath)").deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("spec", isDirectory: true)
    }

    private static func differences(written: SpecValue, now: SpecValue) -> [String] {
        var differences: [String] = []
        compare(written["about"], now["about"], tolerance: 0, path: "about", into: &differences)
        let writtenCases = written["cases"]?.array ?? []
        let nowCases = now["cases"]?.array ?? []
        let writtenNames = writtenCases.map { $0["name"]?.string ?? "" }
        let nowNames = nowCases.map { $0["name"]?.string ?? "" }
        guard writtenNames == nowNames else {
            return differences + ["the cases are now \(nowNames), the file has \(writtenNames)"]
        }
        for (writtenCase, nowCase) in zip(writtenCases, nowCases) {
            let name = nowCase["name"]?.string ?? ""
            let tolerance = nowCase["tolerance"]?.number ?? 0
            compare(writtenCase["call"], nowCase["call"], tolerance: 0, path: "\"\(name)\": call", into: &differences)
            compare(writtenCase["input"], nowCase["input"], tolerance: 0, path: "\"\(name)\": input", into: &differences)
            compare(writtenCase["tolerance"], nowCase["tolerance"], tolerance: 0, path: "\"\(name)\": tolerance",
                    into: &differences)
            compare(writtenCase["output"], nowCase["output"], tolerance: tolerance, path: "\"\(name)\": output",
                    into: &differences)
        }
        return differences
    }

    /// Numbers by their bits, or within the tolerance; objects whatever the order of their keys.
    private static func compare(
        _ written: SpecValue?, _ now: SpecValue?, tolerance: Double, path: String, into differences: inout [String]
    ) {
        let difference = "\(path) is \(now?.inline ?? "missing") now, \(written?.inline ?? "missing") in the file"
        switch (written, now) {
        case (nil, nil):
            return
        case let (.object(writtenFields)?, .object(nowFields)?):
            let writtenKeys = writtenFields.map(\.0).sorted()
            guard writtenKeys == nowFields.map(\.0).sorted() else {
                differences.append(difference)
                return
            }
            for key in writtenKeys {
                compare(written?[key], now?[key], tolerance: tolerance, path: "\(path).\(key)", into: &differences)
            }
        case let (.array(writtenValues)?, .array(nowValues)?):
            guard writtenValues.count == nowValues.count else {
                differences.append(difference)
                return
            }
            for (index, (writtenValue, nowValue)) in zip(writtenValues, nowValues).enumerated() {
                compare(writtenValue, nowValue, tolerance: tolerance, path: "\(path)[\(index)]", into: &differences)
            }
        default:
            if let writtenNumber = written?.number, let nowNumber = now?.number {
                let same = tolerance == 0
                    ? writtenNumber.bitPattern == nowNumber.bitPattern
                    : abs(writtenNumber - nowNumber) <= tolerance * max(1, abs(writtenNumber))
                if !same {
                    differences.append(difference)
                }
            } else if written?.inline != now?.inline {
                differences.append(difference)
            }
        }
    }
}

/// A value of a vector file: JSON whose objects keep the order their keys were given in. A double is
/// written as Swift prints it, which reads back to the same bits; NaN and the infinities, which JSON
/// lacks, are the strings "nan", "inf" and "-inf".
indirect enum SpecValue {
    case null
    case bool(Bool)
    case int(Int)
    case number(Double)
    case string(String)
    case array([SpecValue])
    case object([(String, SpecValue)])

    subscript(key: String) -> SpecValue? {
        guard case let .object(fields) = self else { return nil }
        return fields.first { $0.0 == key }?.1
    }

    var string: String? {
        guard case let .string(value) = self else { return nil }
        return value
    }

    var array: [SpecValue]? {
        guard case let .array(values) = self else { return nil }
        return values
    }

    /// Either kind of number as a Double.
    var number: Double? {
        switch self {
        case let .int(value): return Double(value)
        case let .number(value): return value
        default: return nil
        }
    }

    /// The value on one line.
    var inline: String {
        switch self {
        case .null: return "null"
        case let .bool(value): return value ? "true" : "false"
        case let .int(value): return String(value)
        case let .number(value): return value.description
        case let .string(value): return Self.quoted(value)
        case let .array(values): return "[" + values.map(\.inline).joined(separator: ", ") + "]"
        case let .object(fields):
            return "{" + fields.map { Self.quoted($0.0) + ": " + $0.1.inline }.joined(separator: ", ") + "}"
        }
    }

    /// The value as a vector file holds it: an array or object on one line when it fits in 100
    /// columns, and otherwise one element a line, indented by two spaces.
    func text(indent: Int = 0, column: Int = 0) -> String {
        let line = inline
        guard column + line.count > 100 else { return line }
        let inner = String(repeating: " ", count: indent + 2)
        let outer = String(repeating: " ", count: indent)
        switch self {
        case let .array(values) where !values.isEmpty:
            let lines = values.map { inner + $0.text(indent: indent + 2, column: indent + 2) }
            return "[\n" + lines.joined(separator: ",\n") + "\n" + outer + "]"
        case let .object(fields) where !fields.isEmpty:
            let lines = fields.map { field -> String in
                let start = inner + Self.quoted(field.0) + ": "
                return start + field.1.text(indent: indent + 2, column: start.count)
            }
            return "{\n" + lines.joined(separator: ",\n") + "\n" + outer + "}"
        default:
            return line
        }
    }

    private static func quoted(_ text: String) -> String {
        var result = "\""
        for scalar in text.unicodeScalars {
            switch scalar {
            case "\"": result += "\\\""
            case "\\": result += "\\\\"
            case "\n": result += "\\n"
            case "\r": result += "\\r"
            case "\t": result += "\\t"
            case _ where scalar.value < 0x20:
                let hex = String(scalar.value, radix: 16)
                result += "\\u" + String(repeating: "0", count: 4 - hex.count) + hex
            default: result.unicodeScalars.append(scalar)
            }
        }
        return result + "\""
    }
}

extension SpecValue: Decodable {
    /// Reads every number as a Double, which holds each number the vector files have exactly.
    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            self = .null
        } else if let value = try? container.decode(Bool.self) {
            self = .bool(value)
        } else if let value = try? container.decode(Double.self) {
            self = .number(value)
        } else if let value = try? container.decode(String.self) {
            self = .string(value)
        } else if let values = try? container.decode([SpecValue].self) {
            self = .array(values)
        } else {
            let fields = try container.decode([String: SpecValue].self)
            self = .object(fields.sorted { $0.key < $1.key }.map { ($0.key, $0.value) })
        }
    }
}

extension SpecValue: ExpressibleByDictionaryLiteral, ExpressibleByArrayLiteral, ExpressibleByStringLiteral,
    ExpressibleByBooleanLiteral {
    init(dictionaryLiteral elements: (String, SpecValue)...) { self = .object(elements) }
    init(arrayLiteral elements: SpecValue...) { self = .array(elements) }
    init(stringLiteral value: String) { self = .string(value) }
    init(booleanLiteral value: Bool) { self = .bool(value) }
}

/// What a vector file can hold: `x.spec` is the value of `x`.
protocol SpecConvertible {
    var spec: SpecValue { get }
}

extension SpecValue: SpecConvertible {
    var spec: SpecValue { self }
}

extension Double: SpecConvertible {
    var spec: SpecValue {
        if isNaN { return "nan" }
        if isInfinite { return self > 0 ? "inf" : "-inf" }
        return .number(self)
    }
}

extension Int: SpecConvertible {
    var spec: SpecValue { .int(self) }
}

extension Int64: SpecConvertible {
    var spec: SpecValue { .int(Int(self)) }
}

extension Bool: SpecConvertible {
    var spec: SpecValue { .bool(self) }
}

extension String: SpecConvertible {
    var spec: SpecValue { .string(self) }
}

extension Optional: SpecConvertible where Wrapped: SpecConvertible {
    var spec: SpecValue { map(\.spec) ?? .null }
}

extension Array: SpecConvertible where Element: SpecConvertible {
    var spec: SpecValue { .array(map(\.spec)) }
}

/// A label formatted for a locale, with its no-break and narrow no-break spaces as plain spaces:
/// the platforms' locale data differ in which of them they use, and the vector tests on both sides
/// compare such labels this way.
func normalizedSpaces(_ text: String) -> String {
    text.replacingOccurrences(of: "\u{00A0}", with: " ").replacingOccurrences(of: "\u{202F}", with: " ")
}
