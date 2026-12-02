# M4 preparation: "Add network drive"

Prepared before M4 starts (owner, 25 November: "after completing m3 you can start prepaing for m4"). This file and the
checks in `src/test/kotlin/com/skywing/desktop/automation/M4Checks.kt` are the only things it adds. **No app code is
changed and nothing is built for M4 yet**: the dialog, `SmbConnector` and the migration wait for the owner's go-ahead
and for M4 itself (prompt `prompts/04-M4-network-drive.md`, plan section 7).

## 1. What the code does today

| Part | File | Today |
|---|---|---|
| Reading a share | `WindowsShareBrowser.kt` | `\\host\share` through Java file calls, with the **current Windows sign-in only** (B2). No credentials anywhere. |
| Saved shares | `WindowsShareProfileStore.kt` | Java preferences node `smb-share-profiles`: name, primary address, alternate addresses; at most 20. M4 migrates these and keeps library paths the same. |
| Other addresses | `ShareHosts.kt` | `parse`, `hostOf`, `withHost`, `order`, `register`, `reachable`, `canonical`, `resolve`; "answers" means TCP 445 within 2500 ms. M4 keeps it for reconnecting. |
| The form | `FilesScreen.kt` (about lines 171-296) | Three unlabelled fields in one row, "Open share" and "Save" (B3). M4 replaces it with the dialog. |
| Drive letters | `LocalFolderLibrary.kt` | `GetDriveTypeW` and `WNetGetConnectionW` already through JNA (B29). The new JNA calls follow its pattern. |

No code calls `WNetAddConnection2W`, `NetShareEnum`, `CredReadW`, `CredWriteW` or `NetUseEnum` yet. There are no Windows SDK
headers on the build PC, so every structure layout below comes from the Microsoft Learn pages and is pinned by a test.

## 2. Names the dialog must give screen readers

The M4 runner finds controls by their Java Access Bridge names (see `M3-RUNNER.md` for how names map). These are the
names from the board `design/png/AddDrive.png`, as the contract for the M4 code and its runner:

- Dialog: "Add network drive". Steps: "Where", "Sign in", "Choose share".
- Step 1: "Drive address", "Find drives", "Other addresses".
- Step 2: "Guest (no password)", "Username and password" (a two-choice row), "Username", "Password", "Show password",
  "Remember password", "Domain or workgroup" (under Advanced).
- Buttons: "Back", "Check connection", "Sign in and continue", then "Copy report" on the check's result.
- Saved drive rows: "Open", "Edit", "Remove".
- Found on this PC (added 25 November, plan 7.2): the group "Found on this PC", each row named by its letter and share
  ("Y: on \\server\share"), and its button "Add Y:".

The board's sample username is a person's name: tests and screenshots use `test-user` instead.

## 3. Error codes, checked against Microsoft's pages

`M4Errors` in `M4Checks.kt` holds this table; `M4ChecksTest` checks that every code the plan names is in it once. The
M4 code should map `WNetAddConnection2W` results through the same table (prompt item 6).

| Code | Name | What the dialog says (plan 7.3) | Source |
|---|---|---|---|
| 53, 67, 1203 | ERROR_BAD_NETPATH, ERROR_BAD_NET_NAME, ERROR_NO_NET_OR_BAD_PATH | Can't find the drive at this address | Learn: System Error Codes 0-499, 1000-1299 |
| 86, 1326, 1244 | ERROR_INVALID_PASSWORD, ERROR_LOGON_FAILURE, ERROR_NOT_AUTHENTICATED | The username or password is wrong | Learn: 0-499, 1300-1699, 1000-1299 |
| 1272 | (guest sign-in blocked) | Windows blocks guest access to this drive | Microsoft's Windows 11 24H2 NAS post lists 0x800704F8, which is 1272 as an HRESULT. **Not** on Learn's 1000-1299 page; other listings call it ERROR_SMB_GUEST_LOGON_BLOCKED. Verify on a guest-only share. |
| 1231, 1232 | ERROR_NETWORK_UNREACHABLE, ERROR_HOST_UNREACHABLE | The network isn't reachable from this PC | Learn: 1000-1299 |
| 64, 59, 240 | ERROR_NETNAME_DELETED, ERROR_UNEXP_NET_ERR, ERROR_VC_DISCONNECTED | The connection dropped | Learn: 0-499 |
| 1219 | ERROR_SESSION_CREDENTIAL_CONFLICT | (none: cancel the old connection and retry once) | Learn: 1000-1299 |
| 5, 1327, 1330, 1331, 1909, 1385, 1240 | ACCESS_DENIED, ACCOUNT_RESTRICTION, PASSWORD_EXPIRED, ACCOUNT_DISABLED, ACCOUNT_LOCKED_OUT, LOGON_TYPE_NOT_GRANTED, LOGIN_WKSTA_RESTRICTION | This account can't open the drive (with the reason) | Learn: 0-499, 1300-1699, 1700-3999, 1000-1299 |
| 1223 | ERROR_CANCELLED | (nothing: the user cancelled) | Learn: 1000-1299 |
| 1222 | ERROR_NO_NETWORK | This PC isn't on a network | Learn: 1000-1299 |

Still open for M4, on purpose left out of the table:
- **SMB signing and SMB1 refusals.** The plan's "old, insecure connection" message has no verified code. Microsoft's 24H2
  post shows 0x80070035 (53 as an HRESULT) and "System error 3227320323" (0xC05D0003) for these drives, and the signing
  failure itself is STATUS_INVALID_SIGNATURE (0xC000A000). Which number `WNetAddConnection2W` returns must be seen on a
  router USB share, not guessed. Proposal: until then such a drive gets the general message with its code.
- **1208 ERROR_EXTENDED_ERROR**: read the provider's own code with `WNetGetLastErrorW` and report it as is.
- **58 ERROR_BAD_NET_RESP** ("The specified server cannot perform the requested operation"): a candidate for the
  refusals above, not seen here; map it only after a real drive returns it.

## 4. The checks prepared for the M4 runner

All of these are in `M4Checks.kt` and only look; nothing writes to Credential Manager, a network drive or a share.

| Check | Guards | How |
|---|---|---|
| `SecretScan` | "never store the password anywhere else" (7.3) | After a test signs in with a made-up password, scan the test app's own folders for it as UTF-8, UTF-16 (both byte orders) and Base64. Refuses a secret shorter than 8 characters; reports a file it can't read instead of skipping it; never prints the secret. |
| `M4Errors` | prompt item 6 | The table in section 3, one entry per code. |
| `M4Addresses` | step 1 accepts the four forms (7.2) | Address cases on the TEST-NET range 192.0.2.x (never the owner's addresses), each with what the field should make of it, and cases it must refuse. |
| `LongPathFixture` | prompt item 7 | Copies a clip into folders deep enough for a path of 300+ characters, gives the same path on the read-only loopback share `\\localhost\C$`, and deletes the folders again (only under the temp folder). |
| `CredentialProbe` | "Remember password" and "Forget" | `CredReadW` and `CredFree` only, for a target the test names; reads type, persistence, target and user name, never the password itself. x64 CREDENTIALW offsets: Flags 0, Type 4, TargetName 8, Comment 16, LastWritten 24, CredentialBlobSize 32, CredentialBlob 40, Persist 48, AttributeCount 52, Attributes 56, TargetAlias 64, UserName 72 (80 bytes). |
| `NetUses` | the connection is temporary and goes away | `NetUseEnum` level 0 (USE_INFO_0: local name, remote name, 16 bytes on x64), freed with `NetApiBufferFree`. Only counts are ever printed: the remote names are the owner's own drives. |

Long paths, to verify in M4 at each layer (plan 7.3): the JDK adds the `\\?\` and `\\?\UNC\` prefixes itself for long
paths, but mpv, the thumbnail worker and the library index each need their own check with the fixture above.

## 5. Needs the owner's yes before M4 runs these

1. **Writing to Credential Manager in tests.** Only a test-only target (for example `skywing-m4-test.invalid`), deleted
   afterwards, checked with `CredentialProbe` before and after. Never the owner's drive, never real credentials.
2. **A failed sign-in to this PC** (`\\localhost\IPC$` with the user `test-user` and a made-up password) to get 1326
   without a network drive. It writes a failed-logon event to the Security log and touches no real account.
3. **A guest sign-in to this PC**, to see what 24H2 returns when guest access is refused locally.
4. Whether the M4 runner may disconnect the temporary connections it made itself (`WNetCancelConnection2W` on exactly
   the names it connected, never one listed by `NetUses` before the test).

## 6. By hand, on the target machines

- **Laptop over Wi-Fi** (the test target): add the drive with username and password, restart SkyWing, and it opens
  without asking again. Then Check connection, and Copy report, on Wi-Fi and on Ethernet.
- **MSI Claw 8**: the same over its Wi-Fi (it stands in for both handhelds).
- A router USB share with guest only, if one is at hand, for the 1272 note and the SMB signing code.
