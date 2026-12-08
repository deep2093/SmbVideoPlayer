package com.deepak.videolibrary.server

import com.deepak.videolibrary.scan.GroupingRule
import com.skywing.client.skywing.PathMapping
import java.text.Normalizer
import java.util.Locale

/** How two paths are compared: Unicode composed form (NFC), then lower case, so "Films" and "films" are one folder. */
fun pathKey(path: String): String = Normalizer.normalize(path, Normalizer.Form.NFC).lowercase(Locale.ROOT)

/**
 * Which server items belong to this library (D-081): a share path mapped to the app with [mapping] and lying under one
 * of [roots] (the folders the library's own scan starts from; "" covers everything), by whole segments in any case.
 */
class ServerScope(private val mapping: PathMapping, roots: List<String>, val groupingRule: GroupingRule) {
    /** Each root as typed with its key, the outermost first: the library's scan spells paths below it that way. */
    private val roots: List<Pair<String, String>> = roots.map { it to pathKey(it) }.distinctBy { it.second }.sortedBy { it.second.length }
    private val rootKeys: List<String> = this.roots.map { it.second }.sorted()

    /** Changes when the mapping, the roots or the naming rule change: the next library sync is then a resync. */
    val key: String = (listOf(mapping.appPrefix, mapping.serverPrefix, groupingRule.name) + rootKeys).joinToString("\u0000")

    /**
     * The app's path of a server share path, or null when this library does not cover it. The part that is the root is
     * spelled as the root was typed (as the library's own scan writes it); the rest as the server has it.
     */
    fun appPathOf(sharePath: String): String? {
        val mapped = mapping.toApp(sharePath) ?: return null
        val key = pathKey(mapped)
        val (root, rootKey) = roots.firstOrNull { (_, root) -> root.isEmpty() || key == root || key.startsWith("$root/") } ?: return null
        if (rootKey.isEmpty()) return mapped
        return (listOf(root) + mapped.split('/').drop(root.split('/').size)).joinToString("/")
    }

    /** The server's share path of an app path, or null when this library does not cover it. */
    fun sharePathOf(appPath: String): String? = if (covered(appPath)) mapping.toServer(appPath) else null

    private fun covered(appPath: String): Boolean {
        val path = pathKey(appPath)
        return rootKeys.any { root -> root.isEmpty() || path == root || path.startsWith("$root/") }
    }
}
