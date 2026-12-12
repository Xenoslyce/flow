package io.github.aedev.flow.data.recommendation.eval

import io.github.aedev.flow.data.recommendation.FlowNeuroEngine
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): bytecode size of the biggest methods in the
 * recommendation engine, read from the compiled classes. HotSpot never compiles a method of more than
 * 8000 bytes of bytecode (DontCompileHugeMethods), so a method that grows past it runs interpreted
 * on the JVM, and the JVM rank cost can double with no change in the work it does. That is a JVM
 * effect, so a rank cost change that comes with a method crossing the line says nothing about a
 * phone until it is measured there. Writes app/build/reports/ultra-benchmark/engine-method-cost.txt.
 */
class UltraEngineMethodSizeBenchmarkTest {
    private val packagePath = "io/github/aedev/flow/data/recommendation/"

    @Test
    fun `engine method sizes - report`() {
        val sizes = classFiles().flatMap { (name, bytes) -> methodSizes(bytes).map { (method, size) -> "$name $method" to size } }
        val biggest = sizes.sortedByDescending { it.second }.take(TOP)
        val report =
            buildString {
                append("ENGINE METHOD SIZE (bytecode bytes; HotSpot compiles no method over $HUGE)\n")
                append("  largest method = ${biggest.firstOrNull()?.second ?: 0} B\n")
                append("  methods over the limit = ${sizes.count { it.second > HUGE }}\n")
                biggest.forEach { (method, size) -> append("  $method = $size B\n") }
            }
        println(report)
        val out = File("build/reports/ultra-benchmark").apply { mkdirs() }
        File(out, "engine-method-cost.txt").writeText(report)
    }

    /** Every compiled class of the engine's package and the classes nested in them, by short name. */
    private fun classFiles(): List<Pair<String, ByteArray>> {
        val root =
            File(
                FlowNeuroEngine::class.java.protectionDomain.codeSource.location
                    .toURI(),
            )
        if (root.isFile) {
            ZipFile(root).use { zip ->
                return zip
                    .entries()
                    .asSequence()
                    .filter { it.name.startsWith(packagePath) && it.name.endsWith(".class") && '/' !in it.name.removePrefix(packagePath) }
                    .map { it.name.removePrefix(packagePath).removeSuffix(".class") to zip.getInputStream(it).readBytes() }
                    .toList()
            }
        }
        val dir = File(root, packagePath)
        return dir
            .listFiles { file -> file.isFile && file.extension == "class" }
            .orEmpty()
            .map { it.nameWithoutExtension to it.readBytes() }
    }

    /** The name and code length of each method with code, read from a class file (JVMS chapter 4). */
    private fun methodSizes(bytes: ByteArray): List<Pair<String, Int>> {
        val data = DataInputStream(ByteArrayInputStream(bytes))
        data.skipFully(8) // magic, minor and major version
        val count = data.readUnsignedShort()
        val utf8 = arrayOfNulls<String>(count)
        var index = 1
        while (index < count) {
            when (val tag = data.readUnsignedByte()) {
                1 -> utf8[index] = data.readUTF()

                3, 4 -> data.skipFully(4)

                5, 6 -> data.skipFully(8).also { index++ }

                // a long or double takes two entries
                7, 8, 16, 19, 20 -> data.skipFully(2)

                9, 10, 11, 12, 17, 18 -> data.skipFully(4)

                15 -> data.skipFully(3)

                else -> error("Unknown constant pool tag $tag")
            }
            index++
        }
        data.skipFully(6) // access flags, this class, super class
        data.skipFully(2 * data.readUnsignedShort()) // interfaces
        repeat(data.readUnsignedShort()) {
            data.skipFully(6)
            repeat(data.readUnsignedShort()) {
                data.skipFully(2) // attribute name
                data.skipFully(data.readInt())
            }
        }
        return (0 until data.readUnsignedShort()).mapNotNull {
            data.skipFully(2)
            val name = utf8[data.readUnsignedShort()]
            data.skipFully(2)
            var size: Int? = null
            repeat(data.readUnsignedShort()) {
                val attribute = utf8[data.readUnsignedShort()]
                val length = data.readInt()
                if (attribute == "Code") {
                    data.skipFully(4) // max stack, max locals
                    size = data.readInt()
                    data.skipFully(length - 8)
                } else {
                    data.skipFully(length)
                }
            }
            size?.let { name.orEmpty() to it }
        }
    }

    private fun DataInputStream.skipFully(bytes: Int) {
        readFully(ByteArray(bytes))
    }

    private companion object {
        const val HUGE = 8000
        const val TOP = 8
    }
}
