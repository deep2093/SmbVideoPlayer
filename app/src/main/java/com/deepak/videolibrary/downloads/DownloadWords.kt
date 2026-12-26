package com.deepak.videolibrary.downloads

/**
 * What the app says of films that are to come in. While they may not come in over the network of the moment (the
 * choice "only over Wi-Fi" is on and there is no Wi-Fi, [DownloadPrefs.mayDownload]), it says that they wait, and
 * not that they are being downloaded. While they may, the words are as they always were.
 */
internal object DownloadWords {
    /** The strip of what is going on: its title and its line, for [downloading] films in the queue. */
    fun strip(downloading: Int, mayDownload: Boolean): Pair<String, String> =
        if (mayDownload) "Downloading files" to "$downloading downloading" else "Downloads" to "Waiting for Wi-Fi"

    /** The message after a tap on Download, for [count] films that go to Download/[root]. */
    fun queued(count: Int, root: String, mayDownload: Boolean): String {
        val one = count == 1
        val files = "$count ${if (one) "file" else "files"}"
        return if (mayDownload) "Downloading $files to Download/$root. Tap the download button at the top to see progress."
        else "$files ${if (one) "waits" else "wait"} for Wi-Fi and ${if (one) "is" else "are"} then saved to Download/$root."
    }
}
