package com.skywing.desktop.network

/** The Windows sign-in error table of M4-PREP.md section 3: one entry per code, and the plain message for each kind. */
internal object SmbErrors {
    enum class Kind { NOT_FOUND, WRONG_SIGN_IN, GUEST_BLOCKED, OLD_OR_UNSIGNED, UNREACHABLE, DROPPED, OTHER_SIGN_IN_OPEN, ACCOUNT, CANCELLED, NO_NETWORK }

    data class Code(val value: Int, val name: String, val kind: Kind, val source: String)

    private const val LOW = "Learn: System Error Codes 0-499"
    private const val MID = "Learn: System Error Codes 1000-1299"
    private const val HIGH = "Learn: System Error Codes 1300-1699"

    val codes: List<Code> = listOf(
        Code(53, "ERROR_BAD_NETPATH", Kind.NOT_FOUND, LOW),
        Code(67, "ERROR_BAD_NET_NAME", Kind.NOT_FOUND, LOW),
        Code(1203, "ERROR_NO_NET_OR_BAD_PATH", Kind.NOT_FOUND, MID),
        Code(86, "ERROR_INVALID_PASSWORD", Kind.WRONG_SIGN_IN, LOW),
        Code(1326, "ERROR_LOGON_FAILURE", Kind.WRONG_SIGN_IN, HIGH),
        Code(1244, "ERROR_NOT_AUTHENTICATED", Kind.WRONG_SIGN_IN, MID),
        // Not on Learn's 1000-1299 page; verify on a guest-only share before the dialog trusts it (M4-PREP.md section 3).
        Code(1272, "ERROR_SMB_GUEST_LOGON_BLOCKED", Kind.GUEST_BLOCKED, "Microsoft's Windows 11 24H2 NAS post (0x800704F8), unverified"),
        Code(1231, "ERROR_NETWORK_UNREACHABLE", Kind.UNREACHABLE, MID),
        Code(1232, "ERROR_HOST_UNREACHABLE", Kind.UNREACHABLE, MID),
        Code(64, "ERROR_NETNAME_DELETED", Kind.DROPPED, LOW),
        Code(59, "ERROR_UNEXP_NET_ERR", Kind.DROPPED, LOW),
        Code(240, "ERROR_VC_DISCONNECTED", Kind.DROPPED, LOW),
        Code(1219, "ERROR_SESSION_CREDENTIAL_CONFLICT", Kind.OTHER_SIGN_IN_OPEN, MID),
        Code(5, "ERROR_ACCESS_DENIED", Kind.ACCOUNT, LOW),
        Code(1327, "ERROR_ACCOUNT_RESTRICTION", Kind.ACCOUNT, HIGH),
        Code(1330, "ERROR_PASSWORD_EXPIRED", Kind.ACCOUNT, HIGH),
        Code(1331, "ERROR_ACCOUNT_DISABLED", Kind.ACCOUNT, HIGH),
        Code(1909, "ERROR_ACCOUNT_LOCKED_OUT", Kind.ACCOUNT, "Learn: System Error Codes 1700-3999"),
        Code(1385, "ERROR_LOGON_TYPE_NOT_GRANTED", Kind.ACCOUNT, HIGH),
        Code(1240, "ERROR_LOGIN_WKSTA_RESTRICTION", Kind.ACCOUNT, MID),
        Code(1223, "ERROR_CANCELLED", Kind.CANCELLED, MID),
        Code(1222, "ERROR_NO_NETWORK", Kind.NO_NETWORK, MID),
    )

    private val byValue = codes.associateBy { it.value }

    private val accountReasons = mapOf(
        5 to "it has no access",
        1327 to "its sign-in is restricted",
        1330 to "its password has expired",
        1331 to "it is turned off",
        1909 to "it is locked",
        1385 to "it may not sign in this way",
        1240 to "it may not sign in from this PC",
    )

    /** The kind of [value], or null for a code the table doesn't know (the dialog then shows the code as it is). */
    fun kindOf(value: Int): Kind? = byValue[value]?.kind

    /**
     * The plain message for [value]; null when the user cancelled (nothing to show). 1219 is the message for when
     * the connector's one retry also failed with it.
     */
    fun message(value: Int): String? = when (kindOf(value)) {
        Kind.NOT_FOUND -> "Can't find the drive at this address."
        Kind.WRONG_SIGN_IN -> "The username or password is wrong."
        Kind.GUEST_BLOCKED -> "Windows blocks guest access to this drive."
        Kind.UNREACHABLE -> "The network isn't reachable from this PC."
        Kind.DROPPED -> "The connection dropped."
        Kind.NO_NETWORK -> "This PC isn't on a network."
        Kind.CANCELLED -> null
        Kind.OTHER_SIGN_IN_OPEN -> "Windows is already signed in to this drive's server with another account."
        Kind.ACCOUNT -> "This account can't open the drive: ${accountReasons.getValue(value)}."
        Kind.OLD_OR_UNSIGNED, null -> "Windows couldn't open the drive (error $value)."
    }
}
