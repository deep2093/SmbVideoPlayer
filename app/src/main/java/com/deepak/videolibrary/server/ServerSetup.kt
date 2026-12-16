package com.deepak.videolibrary.server

import com.skywing.api.KeyTestResult
import com.skywing.client.connect.ApiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the guided artwork setup does outside its own page (Build 2, design 5.3): a pretend one in the tests. */
interface SetupActions {
    /** Reads the server's settings again; null when they are not known and it does not answer. */
    suspend fun start(): SetupChoices?

    /** Whether the server holds a key for [provider] (`stashdb` or `tpdb`), as last read. */
    fun keySaved(provider: String): Boolean

    /** Step 1: online look-ups allowed, written at once. The server tests a key only while they are. */
    suspend fun allow(): SettingsWrite

    suspend fun saveKey(provider: String, key: String): ApiResult<*>

    suspend fun testKey(provider: String): ApiResult<KeyTestResult>

    /** Step 4: [choices] into the settings as they are now, in one write. */
    suspend fun finish(choices: SetupChoices): SettingsWrite
}

class ServerSetup(private val server: ServerServices, private val attached: AttachedSettings) : SetupActions {
    override suspend fun start(): SetupChoices? = withContext(Dispatchers.IO) {
        server.refreshServerSettings()
        attached.setupStart()?.choices
    }

    override fun keySaved(provider: String): Boolean {
        val keys = server.savedServerSettings()?.keys ?: return false
        return if (provider == "stashdb") keys.stashdb else keys.tpdb
    }

    override suspend fun allow(): SettingsWrite = withContext(Dispatchers.IO) {
        val start = attached.setupStart() ?: return@withContext SettingsWrite.Failed(NEEDS_SERVER)
        val (art, scenes) = allowLookUps(start)
        attached.applySetup(art, scenes)
    }

    override suspend fun saveKey(provider: String, key: String): ApiResult<*> = withContext(Dispatchers.IO) {
        val result = server.admin.saveKey(provider, key)
        if (wantsUnlock(result)) server.gate.close()
        if (result is ApiResult.Ok) server.refreshServerSettings()
        result
    }

    override suspend fun testKey(provider: String): ApiResult<KeyTestResult> =
        withContext(Dispatchers.IO) { server.admin.testKey(provider) }

    override suspend fun finish(choices: SetupChoices): SettingsWrite = withContext(Dispatchers.IO) {
        val start = attached.setupStart() ?: return@withContext SettingsWrite.Failed(NEEDS_SERVER)
        val (art, scenes) = applySetupChoices(start.art, start.scenes, choices)
        attached.applySetup(art, scenes)
    }
}

/** The server wants the admin password again: its unlock has run out. */
fun wantsUnlock(result: ApiResult<*>): Boolean =
    result == ApiResult.UnlockRequired || (result as? ApiResult.Refused)?.code == "unlock_required"
