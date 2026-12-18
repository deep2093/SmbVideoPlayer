package com.deepak.videolibrary.server

/**
 * The empty Videos screen offers the two ways to set up (Phase 4C): "Use a SkyWing Server" and "Use a drive (SMB)",
 * only while nothing is set up: no drive settings saved, no server attached and no videos. Saved drive settings with no
 * videos yet keep today's screen, so a drive setup before its first scan looks as it always did.
 */
fun firstRunChoice(driveSaved: Boolean, attached: Boolean, videos: Int): Boolean = !driveSaved && !attached && videos == 0

/** Drive settings are saved: an address or a share is filled in. */
fun driveSaved(settings: com.deepak.videolibrary.settings.SmbSettings): Boolean = settings.host.isNotBlank() || settings.share.isNotBlank()
