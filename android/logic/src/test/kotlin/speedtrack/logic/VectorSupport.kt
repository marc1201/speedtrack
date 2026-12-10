package speedtrack.logic

import java.io.File
import java.util.Locale
import kotlin.test.fail

/**
 * A file of golden vectors in spec/, which the Swift tests write with Tests/VectorSupport.swift: the
 * cases of one Swift file, each with what to call, its input and the output Swift gave. PORTING.md
 * describes the files.
 */
class Spec private constructor(private val file: File, val cases: List<Case>) {
    class Case(
        val name: String,
        val call: String,
        val input: Map<String, Any?>,
        val output: Map<String, Any?>,
        /** How far a double of the output may be off, times its size and at least 1. */
        val tolerance: Double,
    )

    /**
     * Runs every case through [run], which returns the port's output in the shape of the case's
     * output, and fails with every difference. A double must have the same bits as Swift's, unless
     * the case has a tolerance; NaN and the infinities stand in the files as "nan", "inf" and "-inf".
     * A call that [run] does not know should throw, which counts as a difference.
     */
    fun check(run: (Case) -> Map<String, Any?>) {
        val failures = mutableListOf<String>()
        for (case in cases) {
            val actual = try {
                run(case)
            } catch (error: Exception) {
                failures += "\"${case.name}\": $error"
                continue
            }
            compare(case.output, actual, case.tolerance, "\"${case.name}\": output", failures)
        }
        if (failures.isNotEmpty()) {
            fail("${file.path} differs in ${failures.size} place(s):\n" + failures.joinToString("\n"))
        }
    }

    companion object {
        /** spec/<name>.json, from the directory that Gradle passes as the system property speedtrack.spec. */
        fun load(name: String): Spec {
            val file = File(specDirectory(), "$name.json")
            if (!file.isFile) fail("${file.path} is missing: WRITE_SPEC=1 ci/local-check.sh writes it")
            val root = Json.asObject(Json.parse(file.readText())) ?: fail("${file.path} holds no object")
            val cases = (Json.asArray(root["cases"]) ?: fail("${file.path} has no cases")).map { element ->
                val case = Json.asObject(element) ?: fail("${file.path}: a case is not an object")
                Case(
                    name = case.string("name"),
                    call = case.string("call"),
                    input = case.obj("input"),
                    output = case.obj("output"),
                    tolerance = if ("tolerance" in case) case.double("tolerance") else 0.0,
                )
            }
            if (cases.isEmpty()) fail("${file.path} has no cases")
            if (cases.map { it.name }.toSet().size != cases.size) fail("${file.path} names a case twice")
            return Spec(file, cases)
        }

        private fun compare(expected: Any?, actual: Any?, tolerance: Double, path: String, failures: MutableList<String>) {
            val difference = "$path is ${show(actual)}, Swift gave ${show(expected)}"
            when {
                expected is Map<*, *> -> {
                    if (actual !is Map<*, *> || actual.keys != expected.keys) {
                        failures += difference
                        return
                    }
                    for (key in expected.keys) compare(expected[key], actual[key], tolerance, "$path.$key", failures)
                }
                expected is List<*> -> {
                    if (actual !is List<*> || actual.size != expected.size) {
                        failures += difference
                        return
                    }
                    expected.indices.forEach { compare(expected[it], actual[it], tolerance, "$path[$it]", failures) }
                }
                expected is Long && (actual is Long || actual is Int) -> if (expected != (actual as Number).toLong()) failures += difference
                expected is Long || expected is Double || (expected is String && expected in nonFinite && actual is Double) -> {
                    val wanted = specDouble(expected, path)
                    val got = (actual as? Number)?.toDouble()
                    if (got == null || !sameDouble(wanted, got, tolerance)) failures += difference
                }
                else -> if (expected != actual) failures += difference
            }
        }

        private fun sameDouble(expected: Double, actual: Double, tolerance: Double): Boolean {
            if (expected.isNaN() || actual.isNaN()) return expected.isNaN() && actual.isNaN()
            if (expected.isInfinite() || tolerance == 0.0) return expected.toRawBits() == actual.toRawBits()
            return kotlin.math.abs(expected - actual) <= tolerance * maxOf(1.0, kotlin.math.abs(expected))
        }

        private fun show(value: Any?): String = when (value) {
            null -> "null"
            is String -> "\"$value\""
            is Double -> if (value.isFinite()) value.toString() else "$value"
            is Map<*, *>, is List<*> -> Json.write(value.toFiniteJson())
            else -> value.toString()
        }

        private fun Any?.toFiniteJson(): Any? = when (this) {
            is Double -> if (isFinite()) this else toString()
            is Map<*, *> -> entries.associate { it.key.toString() to it.value.toFiniteJson() }
            is List<*> -> map { it.toFiniteJson() }
            else -> this
        }
    }
}

/** spec/, the directory that Gradle passes as the system property speedtrack.spec. */
fun specDirectory(): File = File(
    System.getProperty("speedtrack.spec") ?: fail("no spec directory: run the tests through Gradle, which names it"),
)

/** A file of the repository, which holds spec/: App/ is beside it. */
fun repositoryFile(path: String): File = specDirectory().canonicalFile.parentFile.resolve(path)

private val nonFinite = setOf("nan", "inf", "-inf")

/** A double of a spec file, where NaN and the infinities are "nan", "inf" and "-inf". */
fun specDouble(value: Any?, what: String): Double = when (value) {
    is Long -> value.toDouble()
    is Double -> value
    "nan" -> Double.NaN
    "inf" -> Double.POSITIVE_INFINITY
    "-inf" -> Double.NEGATIVE_INFINITY
    else -> fail("$what is ${value ?: "null"}, not a number")
}

fun Map<String, Any?>.double(key: String): Double = specDouble(this[key], key)

/** A double that may be null, as Swift's Double?. */
fun Map<String, Any?>.doubleOrNull(key: String): Double? = this[key]?.let { specDouble(it, key) }

fun Map<String, Any?>.doubles(key: String): List<Double> = list(key).map { specDouble(it, key) }

fun Map<String, Any?>.long(key: String): Long = this[key] as? Long ?: fail("$key is ${this[key]}, not a whole number")

fun Map<String, Any?>.bool(key: String): Boolean = this[key] as? Boolean ?: fail("$key is ${this[key]}, not a boolean")

fun Map<String, Any?>.string(key: String): String = this[key] as? String ?: fail("$key is ${this[key]}, not a string")

fun Map<String, Any?>.list(key: String): List<Any?> = Json.asArray(this[key]) ?: fail("$key is ${this[key]}, not an array")

fun Map<String, Any?>.obj(key: String): Map<String, Any?> = Json.asObject(this[key]) ?: fail("$key is ${this[key]}, not an object")

/** An element of an array that holds objects. */
fun Any?.obj(): Map<String, Any?> = Json.asObject(this) ?: fail("$this is not an object")

/** A locale named as Swift names it, such as en_US. */
fun Map<String, Any?>.locale(key: String): Locale = Locale.forLanguageTag(string(key).replace('_', '-'))

/**
 * A label formatted for a locale, with its no-break and narrow no-break spaces as plain spaces: the
 * platforms' locale data differ in which of them they use, and the vector tests on both sides
 * compare such labels this way.
 */
fun normalizedSpaces(text: String): String = text.replace('\u00A0', ' ').replace('\u202F', ' ')
