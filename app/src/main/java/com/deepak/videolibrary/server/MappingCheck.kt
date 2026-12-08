package com.deepak.videolibrary.server

import com.deepak.videolibrary.ui.PHONE_URI_PREFIX
import com.skywing.api.ResolveReply
import com.skywing.api.ResolveSample
import com.skywing.client.skywing.MappingProposal
import com.skywing.client.skywing.PathMapping
import com.skywing.client.skywing.PathMappingFinder

/**
 * Samples of the library's videos for the server's `/resolve` (doc 06 section 3.1): (path, size) sorted by path, files
 * on this phone left out, evenly spread from the first to the last, at most [max].
 */
fun spreadSamples(videos: List<Pair<String, Long>>, max: Int = PathMappingFinder.MAX_SAMPLES): List<ResolveSample> {
    val drive = videos.filterNot { it.first.startsWith(PHONE_URI_PREFIX) }.sortedBy { it.first }
    val picked = if (drive.size <= max || max < 2) {
        drive.take(max)
    } else {
        (0 until max).map { i -> drive[(i.toLong() * (drive.size - 1) / (max - 1)).toInt()] }
    }
    return picked.map { (path, size) -> ResolveSample(path, size) }
}

/** The line the owner confirms, e.g. "Your library's ‘USB’ is the server's top level". */
fun mappingLine(p: MappingProposal.Confirm): String {
    val app = p.mapping.appPrefix.let { if (it.isEmpty()) "Your whole library" else "Your library's ‘$it’" }
    val server = p.mapping.serverPrefix.let { if (it.isEmpty()) "the server's top level" else "the server's ‘$it’" }
    return "$app is $server"
}

/** Samples the server matched with exactly one file, at the path [mapping] gives (any case). */
fun mappingCheck(mapping: PathMapping, samples: List<ResolveSample>, reply: ResolveReply): Int =
    reply.matches.count { match ->
        val candidate = match.candidates.singleOrNull() ?: return@count false
        val sample = samples.getOrNull(match.index) ?: return@count false
        val expected = mapping.toServer(sample.path) ?: return@count false
        pathKey(candidate.sharePath) == pathKey(expected)
    }

/** Samples the server matched with exactly one file. */
fun matchedSamples(samples: List<ResolveSample>, reply: ResolveReply): Int =
    reply.matches.count { it.candidates.size == 1 && it.index in samples.indices }
