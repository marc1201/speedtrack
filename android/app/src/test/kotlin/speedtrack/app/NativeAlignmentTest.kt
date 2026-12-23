package speedtrack.app

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * ci/check-native-alignment.py, which checks the release bundle for phones with 16 KB pages, on
 * small ELF files that the test writes into a zip as a bundle holds them. The tests run in
 * android/app, two levels below the repository's root.
 */
class NativeAlignmentTest {
    @Test
    fun aLibraryAlignedTo16KbPasses() {
        // The alignment of a segment that is not loaded does not count.
        val library = elf64(load = listOf(16_384L, 65_536L), other = listOf(8L))
        assertEquals(0, check("base/lib/arm64-v8a/libmap.so" to library))
    }

    @Test
    fun aLibraryWithASegmentAlignedTo4KbFails() {
        assertEquals(1, check("base/lib/x86_64/libmap.so" to elf64(load = listOf(16_384L, 4_096L))))
        assertEquals(1, check("base/lib/arm64-v8a/a.so" to elf64(listOf(16_384L)), "base/lib/x86_64/b.so" to elf64(listOf(4_096L))))
    }

    /**
     * Play asks it of 64-bit libraries alone, and a bundle with none of them has nothing to check.
     */
    @Test
    fun thirtyTwoBitLibrariesAreLeftOut() {
        val old = elf32()
        assertEquals(0, check("base/lib/armeabi-v7a/libmap.so" to old, "base/lib/arm64-v8a/libmap.so" to elf64(listOf(16_384L))))
        assertEquals(1, check("base/lib/armeabi-v7a/libmap.so" to old))
    }

    /** A library with no LOAD segment cannot be loaded, so it fails and does not pass unchecked. */
    @Test
    fun aLibraryWithNoLoadSegmentFails() {
        assertEquals(1, check("base/lib/arm64-v8a/libmap.so" to elf64(load = emptyList(), other = listOf(16_384L))))
    }

    @Test
    fun aFileThatIsNoElfFileFails() {
        assertEquals(1, check("base/lib/arm64-v8a/libmap.so" to "not an ELF file".toByteArray()))
    }

    /** The script's exit code for a zip of [entries], each a name and its bytes. */
    private fun check(vararg entries: Pair<String, ByteArray>): Int = inTemporaryFolder { folder ->
        val bundle = File(folder, "app.aab")
        ZipOutputStream(bundle.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val script = File("../../ci/check-native-alignment.py").canonicalPath
        ProcessBuilder("python3", "-I", script, bundle.path)
            .redirectErrorStream(true)
            .redirectOutput(File(folder, "output.txt"))
            .start()
            .waitFor()
    }

    /**
     * A 64-bit little-endian ELF file of AArch64 with a LOAD segment for each of [load] and another
     * segment for each of [other], aligned as they say: a header and program headers, nothing else.
     */
    private fun elf64(load: List<Long>, other: List<Long> = emptyList()): ByteArray {
        val headers = load.map { 1 to it } + other.map { 2 to it }
        val elf = ByteBuffer.allocate(64 + 56 * headers.size).order(ByteOrder.LITTLE_ENDIAN)
        elf.put(byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2, 1, 1))
        elf.position(0x10)
        elf.putShort(3).putShort(183).putInt(1)
        elf.position(0x20)
        elf.putLong(64)
        elf.position(0x34)
        elf.putShort(64).putShort(56).putShort(headers.size.toShort())
        for ((index, header) in headers.withIndex()) {
            val start = 64 + 56 * index
            elf.putInt(start, header.first)
            elf.putLong(start + 48, header.second)
        }
        return elf.array()
    }

    /** The header of a 32-bit ELF file, which the script leaves out before reading further. */
    private fun elf32(): ByteArray = ByteArray(64).also {
        byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 1, 1, 1).copyInto(it)
    }
}
