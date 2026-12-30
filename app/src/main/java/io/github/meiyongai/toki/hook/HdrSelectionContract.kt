package io.github.meiyongai.toki.subtitle.hook

import android.content.Context
import java.lang.reflect.Modifier
import java.security.MessageDigest
import java.util.zip.ZipFile

/** The obfuscated outer gate/selector are admitted only for the inspected original player DEX. */
internal class HdrSelectionContract(loader: ClassLoader) {
    private val request = Class.forName("X.06yB", false, loader)
    private val model = Class.forName("com.ss.android.ugc.playerkit.simapicommon.model.SimVideoUrlModel", false, loader)
    private val bitrate = Class.forName("com.ss.android.ugc.playerkit.simapicommon.model.SimBitRate", false, loader)
    val select = Class.forName("X.070B", false, loader).getDeclaredMethod("LJFF", request).apply {
        check(!Modifier.isStatic(modifiers) && returnType.name == "X.070U"); isAccessible = true
    }
    val gate = Class.forName("X.03CW", false, loader).getDeclaredMethod("LJJJJJ").apply {
        check(Modifier.isStatic(modifiers) && returnType == Boolean::class.javaPrimitiveType && parameterCount == 0)
        isAccessible = true
    }
    private val video = request.getDeclaredField("LIZ").apply {
        check(type == model && !Modifier.isStatic(modifiers)); isAccessible = true
    }
    val rates = model.getMethod("getBitRate").apply {
        check(returnType == List::class.java && !Modifier.isStatic(modifiers))
    }
    fun source(value: Any?): Any? = if (request.isInstance(value)) video.get(value) else null
    fun hdrType(entry: Any?): Int? = if (bitrate.isInstance(entry)) hdr.invoke(entry) as Int else null
    private val hdr = bitrate.getMethod("getHdrType").apply { check(returnType == Int::class.javaPrimitiveType) }
    data class Counts(val sdr: Int, val hdr: Int, val unknown: Int)
    fun counts(value: Any?): Counts {
        val source = source(value) ?: return Counts(0, 0, 0)
        val list = rates.invoke(source) as? List<*> ?: return Counts(0, 0, 0)
        var sdr = 0; var high = 0; var unknown = 0
        for (entry in list) {
            if (entry == null || !bitrate.isInstance(entry)) { unknown++; continue }
            val kind = hdr.invoke(entry) as Int
            if (kind == 0) sdr++ else if (kind > 0) high++ else unknown++
        }
        return Counts(sdr, high, unknown)
    }

    fun dashRates() = model.getDeclaredMethod("getDashBitRate").apply {
        check(returnType == List::class.java && !Modifier.isStatic(modifiers))
        isAccessible = true
    }

    fun dashSelectors(loader: ClassLoader): List<java.lang.reflect.Method> {
        val flag = Boolean::class.javaPrimitiveType!!
        val number = Int::class.javaPrimitiveType!!
        val callback = loader.loadClass("X.0IAj")
        fun selector(type: String, name: String, result: String, vararg params: Class<*>) =
            loader.loadClass(type).getDeclaredMethod(name, model, *params).apply {
                check(!Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && returnType.name == result)
                isAccessible = true
            }
        return listOf("X.0AHj", "X.1V2E", "X.1V2F").map {
            selector(it, "getProperBitrateForDash", "X.0IAn", callback, flag, number)
        } + listOf("X.0AHz" to "LIZLLL", "X.1V2C" to "LIZJ", "X.1V2D" to "LIZJ").map { (type, method) ->
            selector(type, method, "X.0AxW", flag, number, flag)
        }
    }

    companion object {
        private val dashCode = mapOf(
            "classes6.dex" to "98b4a71a732ac816310537df8e3642839213ca0f5c4806972159e48dfedc2688",
            "classes44.dex" to "9d73e5e72947ca9f41f848b50291a5d6e2f83d7a114e5526aaa9f2d180bb2206")
        fun verifyDash(context: Context): Boolean = verifyPaths(listOf(context.applicationInfo.sourceDir) +
            context.applicationInfo.splitSourceDirs.orEmpty(), dashCode)

        private val expected = mapOf(
            "classes2.dex" to "ae46f96919190b1a2d99757ef2b72fd32bcfafc016ce7ff06f1101784dbb5dd1",
            "classes4.dex" to "2757ca393a37b513c91d4cbea971b9933e6bee17985a6cbb4d9f31c9b2f60c10")
        fun verify(context: Context): Boolean = verifyPaths(listOf(context.applicationInfo.sourceDir) +
            context.applicationInfo.splitSourceDirs.orEmpty(), expected)
        internal fun verifyPaths(paths: List<String>, hashes: Map<String, String>): Boolean {
            if (hashes.isEmpty()) return false
            return try {
                val matched = mutableSetOf<String>()
                for (path in paths) ZipFile(path).use { zip ->
                    for ((name, expectedHash) in hashes) {
                        val entry = zip.getEntry(name) ?: continue
                        if (name in matched || entry.size !in 1..32L * 1024 * 1024) return false
                        val digest = MessageDigest.getInstance("SHA-256")
                        zip.getInputStream(entry).use { input ->
                            var total = 0L; val buffer = ByteArray(128 * 1024)
                            while (true) {
                                if (Thread.currentThread().isInterrupted) return false
                                val n = input.read(buffer); if (n < 0) break
                                total += n; if (total > 32L * 1024 * 1024) return false
                                digest.update(buffer, 0, n)
                            }
                        }
                        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                        if (actual != expectedHash) return false
                        matched.add(name)
                    }
                }
                matched == hashes.keys
            } catch (_: Exception) { false }
        }
    }
}
