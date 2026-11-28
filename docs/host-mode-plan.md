# Host mode implementation plan

Status: **Stage 2/T1 incomplete; issue #61 disconnected workflow is work in
progress and issue #62 re-authorization is implemented but not fully
validated**. Issues #58–#60 supplied the service, transport and connected
remote-store slices described below. The #61 implementation is not yet a
delivered or fully validated offline workflow. The remaining work expands
[Stage 2](../DraftWorkPlan.md#stage-2--incident-api-and-single-local-host-delivers-t1);
the remaining [Stage 0 decisions](stage-0-decisions.md) still apply.
See the [host API contract](host-api-contract.md) for version 1 DTOs and
semantics.

## Agreed direction

One application instance can run in host mode and authorize one or more other
instances to use its backing service. The service is a separate logical layer,
initially embedded in the host Java application rather than a separate required
installation. Both the host's UI and connected UIs use that service boundary;
the host UI has no direct-write bypass. The first host-mode implementation shares
one selected incident at a time; it does not permanently restrict the service
design to one incident.

```text
Host workstation UI -------+
                           |
Connected workstation UI --+--> Incident service --> Host-owned storage
                           |
Additional workstation UI -+
```

Existing standalone operation remains available without starting a network
listener. Packaging stays Java-based. Network traffic is encrypted; encrypting
incident data at rest is not required at this stage.

### Service contract and lifecycle decisions

Authorized instances can read the shared incident, submit changes against the
record versions they read, and check for updates. A record is the unit of
submission and versioning. The host validates each atomic batch and either
accepts it or reports a clear conflict or failure; newer work must never be
silently overwritten.

For each submitted record, compare the client's base values, current host
values, and proposed values field by field. Accept a client-only change, retain
a host-only change, and report a conflict when both sides changed the same field
to different net values. Equal net values are unchanged, including an
A-to-B-to-A edit cycle. A record's base is identified by its version number.
Keep record-version history and successful operation receipts indefinitely.
Multi-record operations are atomic: the host applies every record in a batch or
none of them. A durable client outbox stores pending operations and their
identities so retry cannot duplicate an accepted batch.

Both host and connected workstations can generate PDFs and export files.
Output is generated and saved locally on the workstation requesting it, not to
an arbitrary path on the host. Input files are likewise selected and read on
the workstation performing an import; whether and how an import may change the
shared incident remains to be specified separately.

The host operator explicitly starts sharing, and connecting instances are
admitted individually. Warn before stopping while others are connected.
Connection loss must be visible on both sides: the affected client shows loss
of contact with the host, and the host shows loss of contact with the client
once detected. Entered work must not be silently discarded.

A deliberate host shutdown must be made clear to reachable clients before
transport closes. If notification cannot be delivered, clients must still
detect loss of contact; they cannot reliably distinguish a network failure from
a host crash. Detection deadlines and shutdown acknowledgment/draining behavior
remain protocol details to specify.

## Proposed first delivery

These are implementation proposals, not additional agreed Stage 0 decisions:

- Offer **Standalone**, **Host an incident** and **Connect to a host** modes.
- Keep the existing file store behind the service initially. Only the service
  accesses the shared incident's managed files; clients never use a network
  filesystem or receive host file paths.
- Use a versioned HTTPS/JSON API with explicit request/response DTOs. Use the
  same HTTP adapter for the host UI over loopback and remote UIs over the LAN,
  exercising identical authorization, validation and conflict behavior.
- Keep application packages in this repository; do not introduce separate
  repositories or Maven modules merely to create the service boundary.
- Begin with record-level submissions through the existing `IncidentStore` seam.
  Use per-record version numbers and three-way net-field comparison; never
  silently use last-write-wins. Retain record-version history and operation
  receipts indefinitely, and commit multi-record batches atomically.
- Include the durable local outbox in Stage 2 so pending operations survive
  client restart and can be retried idempotently. Stage 4 expands this foundation
  into robust offline replay, ordered change cursors, conflict recovery and
  attachment synchronization.

## Implementation sequence

Each phase depends on the preceding foundation unless stated otherwise. These
are implementation slices of one Stage 2 delivery, not separate releases or a
requirement for separate pull requests.

### 1. Specify the service contract and lifecycle

Define incident selection, host identity, supported API/client versions,
request limits, structured errors and the mapping to existing store outcomes.
Initially negotiate compatible client versions explicitly rather than
promising untested cross-version compatibility.

Separate host administration (share, invite, revoke, stop) from incident
read/write operations. Specify which operations connecting devices may invoke;
do not expose the entire local store-management API by default. Local import,
export and PDF generation on either workstation must not become arbitrary
host-filesystem operations.

Specify successful and ambiguous batch outcomes. A request needs an operation
identifier and a host-side durable receipt, committed atomically with its effect,
so retry after a lost response cannot duplicate an accepted batch. Keep receipts
indefinitely. This is distinct from identifying two independently entered
reports of the same event.

Exit evidence: reviewed protocol examples for read, save, conflict, unavailable,
invalid, unauthorized, revoked and incompatible-client responses; restart and
lost-response behavior defined.

### 2. Establish exclusive host ownership and safe lifecycle

Create a service that owns storage access, validation, conditional writes and
shutdown. Reuse file-store revision checks and supported ownership mechanisms
inside that backend, not as requirements on every client or future backend.
Prevent a standalone editor or second host process from bypassing the service
and concurrently writing the shared files. Verify existing file locks cover the
needed paths before relying on them.

Starting host mode must safely flush existing editors and establish exclusive
ownership before admitting clients. Failed startup leaves the existing incident
usable; it must not leave a partially shared session. Stopping must finish or
explicitly fail outstanding operations before releasing storage ownership.
Closing a remote client must not stop the host. Warn before stopping with
connected clients and notify reachable clients that sharing is stopping.
Specify what closing the host window does and the notification/draining
sequence; do not silently terminate other workstations or discard entered work.

Exit evidence: start/stop/restart, port-in-use and storage failures, competing
local processes and client disconnects leave no silent loss or duplicate writer.

### 3. Add encrypted transport and device admission

Persist host identity and present a certificate fingerprint. A connecting
instance pins the host using an invitation delivered by the host operator;
never disable TLS verification or trust a changed certificate silently.

Proposed initial flow: the host operator issues a short-lived, single-use
invitation for the shared incident; the other instance enters connection details
and redeems it for a device-bound credential. Use established cryptographic
libraries/protocols rather than custom cryptography. Choose the concrete
credential mechanism and storage before implementation.

The host UI receives a local credential through trusted local bootstrap, not a
public unauthenticated administrator endpoint. Its incident requests use the same
authorization path as remote requests. Pairing is the narrowly scoped
unauthenticated exception: it permits invitation redemption, never incident
access. Rate-limit redemption and avoid credentials or invitation secrets in logs.

Provide a connected-device list and revocation for the first shared delivery.
Persist revocations across restarts. Proposed remote permission is read/edit of
the invited incident only; host administration stays local. Full operator claims
and the five-role authorization model remain Stage 3 work. This pulls the
minimum invitation expiry/use limit and device revocation forward from Stage 3;
advanced lifecycle management remains there.

Exit evidence: valid pairing succeeds; expired/reused invitations, unadmitted
devices, revoked credentials, wrong incidents and wrong host identity are
rejected. No incident information leaks through failed authorization responses.

### 4. Implement the production remote store and wire both UIs

Implement a production `RemoteIncidentStore`, separate from or clearly
distinguished from the existing test-only class of that name. Map protocol
outcomes into existing store exceptions without collapsing conflicts into
generic failures. Preserve detached snapshots and snapshot-specific tokens.
Keep optional edit locks optional and file-path details out of clients.

Run the shared snapshot/token contract against the real service. Route the
host UI through the loopback remote store; retain the current local store path
for standalone mode. Keep network I/O off Swing's event-dispatch thread.

Exit evidence: host and multiple connected instances can open and save the same
incident, produce local PDFs, and recover from failed saves without losing edits;
standalone workflows remain unchanged.

**Delivered (issue #60).** `persistence/RemoteIncidentStore` (production; the
former test-only class is now `InMemoryServerIncidentStore`) talks to the host
through `RemoteIncidentGateway`; `host/HostGateway` is the HTTPS/mTLS adapter
and `HostSession.loopbackStore()` gives the host window its own loopback store
with the administrator credential, so the host UI has no direct-write bypass
while sharing. Snapshots are rebuilt from records (`RecordDocumentBridge`);
saves diff against the base snapshot with `RecordDiff` and submit records with
base versions and a deterministic operation id, so retrying an identical save
after a failure after commit is idempotent. Tokens are opaque
(`remote/<cursor>/<digest>`). Field conflicts raise `StoreConflictException`
with expected and current tokens and are never retried automatically.
Create, delete and import are host-administrative and throw
`UnsupportedOperationException` remotely; edit locks are absent and `localFile`
is empty.

*Polling and staleness.* `ConnectionMonitor` polls the committed cursor on a
daemon thread (never the EDT). Interval: system property
`icsforms.remote.pollIntervalMillis` (default 5000). The view becomes **stale**
when no poll has succeeded for `icsforms.remote.staleAfterMillis` (default
3 × interval). "Last confirmed" is the local time of the last successful poll;
it is display-only and never compared with host time. A loss of contact is
detected within one interval plus the request timeout (10 s); staleness within
`staleAfter` plus one check period (`maximumStaleDetectionDelay()`). A reply
for a host that announced its stop is shown as **host stopped**; any other
failure is **lost contact**, because a network failure and a host crash cannot
be told apart. A changed cursor calls `AppController.refreshFromRemote()`:
clean views refresh in place; dirty views keep the draft and its *old* token,
so the draft can only conflict, never overwrite newer data. The host dialog's
device table marks active devices that lost contact.

*Connected operation.* *Sharing → Connect to a host…* redeems an invitation or
an in-person confirmation number (issue #74), pins the host, and opens the shared
incident in a new window. A connected window cannot host or connect elsewhere;
*Sharing → Disconnect from host…* confirms and closes it. PDFs and exports
are produced locally. If the host is unreachable, edits stay in the open editors
and unsaved state stays visible (the durable outbox is part 5). Credentials are
session-only; reconnecting after a restart needs a new invitation (persistence
is part 6).

*Incident-wide settings.* Root-level scalars that are not records (IAP phase,
incident mode, time zone and similar) are synchronised as a virtual singleton
`RootSettings` record (`incident-root-settings`) with per-field versions, merge
and conflicts, and are included in `loadSnapshot`, refresh and the file
projection. The host governs the time zone: starting to share pins a "system
time zone" incident to the host's explicit zone, and clients cannot change it.

*Known limits.* Removal is a `REMOVE` operation that retires the record at a new cursor and keeps its versions (see the host API contract); a record changed since the submitter's base version is reported as a conflict instead. If the
host's file projection fails after the durable commit the client sees the
distinct `StoreCommittedException` (`committed_not_projected`, "committed; retry
is safe"), and retrying the same save succeeds without double application.

*Store capabilities.* `IncidentStore` exposes `supportsCreate()`,
`supportsDelete()` and `supportsImport()` (all true by default; the remote store
returns false for each). New, Duplicate and Import in the File menu, and the
incident manager's New, Load JSON and Delete buttons, are enabled from these
capabilities, not from a mode flag, and show a tooltip explaining why an action
is unavailable. Starting to share runs `HostSession.start()` on a background
worker with a visible "Starting" state, so binding ports and the first loopback
read never block the event thread.

*Contract suites against the real service.*
`AbstractSnapshotIncidentStoreContractTest` runs against the real host in
`RealHostIncidentStoreContractTest`. `AbstractIncidentStoreContractTest` is split
by capability hooks (`supportsCreate`, `supportsMultipleIncidents`,
`supportsDelete`, `supportsEditLocks`, `supportsNumericRevisions`,
`supportsImport`, plus `seed`/`persist` hooks), `FileIncidentStoreTest` runs the
full set unchanged, and `RemoteIncidentStoreLegacyContractTest` runs it against
a real host. The incident is seeded in the host's backing store. Skipped for the
remote store, with the reason shown in the test report:

- `multipleIncidentsAreIndependent`, `listSortsMostRecentlyUpdatedFirst`:
  a host shares exactly one incident.
- `deletedIncidentsStayDeleted`: delete is host-administrative.
- `deletionConflictsWithAnEditLock`: the remote store offers no edit locks.
- `exportAndImportCreateIndependentCopies`: import is host-administrative.
  Export is covered directly instead, by importing the exported JSON into a
  standalone store.
- Numeric `AppData` revision assertions inside the remaining tests: tokens are
  opaque and the remote snapshot's revision is not a client concept.

Directly covered on the remote store: detached loads and identity, failed saves
preserving persisted and unsaved data, exactly one concurrent writer winning,
state surviving a host restart with a usable token from a fresh store, `list()`
of the one shared incident, and explicit failure of administrative operations.
`AbstractSnapshotIncidentStoreContractTest.attempt` gives each writer a distinct
name: with record-level three-way merge two identical edits are not a conflict,
so the concurrent writers must change the field to different values. The file
store suites still pass with that change.

*Revision in output.* A remote JSON export currently includes `"revision": 1`,
the default document value, not a host revision or concurrency token. Import
into a standalone store assigns a new local revision. PDF renderers do not
print the numeric `AppData` revision; remote concurrency uses opaque tokens.

### 5. Add cross-instance refresh and explicit conflict recovery

Start with conditional polling of an opaque committed revision, not device-clock
comparisons. Fetch and apply a matching snapshot only when changed. Define
polling interval, last-confirmed semantics and a maximum stale-detection delay
before accepting this phase. A newer remote revision must not advance the token
associated with an older draft and thereby permit it to overwrite newer data.

Apply remote state through existing draft-preserving refresh mechanisms. Clean
views refresh without flicker; dirty views preserve edits and expose conflicts.
Show authority, connection state and last confirmed time, including on the host
UI if its service fails. The host also shows which clients have lost contact.
Clients distinguish a notified host stop from an unexplained loss of contact.
Offer review/reload and recovery export or save-as-new
where appropriate; never resolve conflict by blind resubmission.

Exit evidence: edits propagate between host and clients; concurrent edits cannot
silently overwrite; disconnection, failed projections and reconnection have
visible states; selections, focus and drafts survive refresh.

### 6. Prove operation and recovery

Document host startup, firewall/network requirements, device admission/revocation,
backup, restore, shutdown and troubleshooting without exposing incident contents
or credentials. Agree backup location/frequency and recovery objectives, then
exercise restore and host restart without internet. A backup is not proven until
restored. No automatic host promotion or multiple writable authorities.

Run store/API integration coverage, headless and displayed Swing regressions,
Spotless and Checkstyle. Exercise at least one host UI and two remote instances,
including invalid credentials, disk-full/write failure, interrupted responses,
concurrent saves, host restart and revoked-client reconnect. Review transport and
authorization before release.

Agree representative data sizes, response/refresh thresholds and a bounded
operational exercise with clear acceptance criteria. These measures remain open,
not silently chosen defaults.

## Disconnected entry and duplicate events

The final workflow must let users add information while disconnected and recover
it after restart. Stage 2 owns the durable outbox and stable operation identity;
Stage 4 owns robust offline replay, ordered synchronization, and conflict
recovery. Each pending operation is visibly pending until accepted by the host;
reconnection must not erase or blindly overwrite it.

Treat three cases separately:

- **Retry of one operation:** the host recognizes its operation identity and
  does not apply it twice.
- **Two records describing one event:** distinct operation/record identities do
  not prove distinct real-world events. Define a review and resolution workflow
  for suspected duplicates in the same log; do not automatically discard one
  because its text or time resembles another.
- **Conflicting edits to existing information:** preserve the draft and accepted
  version for explicit resolution. Later per-record versions reduce unnecessary
  conflicts but do not eliminate this requirement.

### Issue #61 work in progress

The implementation under development uses a local journal scoped to the pinned
host authority and incident. It holds an acknowledged base, the local draft and
an ordered queue of pending operations, so the intended recovery path can retain
work across restart. The journal requires exclusive local access, owner-only
file protection, atomic replacement and directory synchronization; unsupported
platforms or filesystems fail closed. The current implementation uses POSIX
permissions on POSIX file systems and an explicit owner-only access control
list (inherited entries replaced) on Windows-style file systems
(`PrivateFiles`); directory synchronization is skipped where the platform does
not allow opening a directory, since the atomic rename is already durable
there. After setting POSIX permissions the journal reads them back and refuses
a volume that ignores them. If a volume cannot be restricted to the owner (for
example FAT or exFAT), `RemoteIncidentStore.connect` fails over to the next
candidate cache location (the configured home, then the user's home, then the
platform state directory) and offline editing continues; a location that
already holds the incident's journal is preferred, and discovery and reopening
search every candidate. Only if no candidate can be protected does the window
continue connected-only, with a status note and dialog. Temporary directories
are deliberately not candidates, because unsynced work must survive a reboot.
The ACL branch is unit-tested but has not been verified on a real Windows host.
The journal is not an authoritative incident store and does not replace host
receipts or backups.

The intended replay order is the stable queue order for each incident, not the
device clock; the host cursor orders accepted changes. Once a batch has been
submitted, its operation ID and payload must remain unchanged, including after
an ambiguous response. Only unsubmitted work can be prepared against an
acknowledged predecessor; conflicts or rejections must stop later replay for
review. A conflict review needs base, local and host values and explicit choices;
it must preserve dependent drafts and recheck changes made since review.

The clue-log duplicate review being developed is separate from operation retry
deduplication: people must review suspected duplicate events, retain provenance
and history, and not automatically delete entries based on similar text or time.
The current candidate rule is exact nonblank location and description after
case and whitespace normalization, limited to the clue log; it is not fuzzy
matching. Confirmation records a reference, timestamp and optional reviewer
attribution and strikes out rather than deletes the duplicate. Linked activity
log entries are not retroactively changed. These are implementation details
under review, not evidence that duplicate detection finds every duplicate.
The previously identified dependent-edit and ambiguous-authorization defects
have targeted fixes in the current implementation:

- `RemoteIncidentStore` reconstructs accepted record versions from host history
  and compares later edits with their original operator-observed base. A
  conflicting unseen host field stops replay for review; resolving an earlier
  conflict retains the later edit's review base. The regression cases
  `unseenMergedFieldInPredecessorRequiresReviewBeforeDependentEdit` and
  `resolvingHeadDoesNotEraseConflictInLaterQueuedEdit` cover these paths in
  `DisconnectedRemoteIncidentStoreTest`.
- An access failure after an ambiguous submission propagates without marking
  the operation rejected; the materialized batch stays pending and cannot be
  discarded. `ambiguousAcceptanceFollowedByAccessFailureCannotBeDiscarded`
  exercises an accepted but lost response followed by access failure. The
  lost-response and lost-history tests separately exercise receipt recovery
  across restart.

The stale-refresh race identified in further review has a targeted fix:
`AppController` binds a read to the incident, revision, edits and save state
at its start and returns `RETRY` if that binding becomes stale or a save was
already in flight. The monitor does not acknowledge the cursor for `RETRY`,
so it offers the change again. `AppControllerRefreshRaceTest` covers a save completing
after the read, an in-flight save, a no-op save, concurrent edits and incident
replacement, as well as retrying the same cursor after an overlapping no-op
save. These targeted regressions do not establish full workflow acceptance.
Pre-submit validation now durably marks an invalid queue head
`REJECTED` with no batch, preserving dependent edits rather than leaving it
pending. `RemoteIncidentStoreRejectionTest` covers record-count and UTF-8 byte
limits, export, restart and dependent drafts. Other limitations remain open:

- Oversized edits can still be queued before preparation. A rejected head
  blocks later replay; retrying unchanged oversized work rejects it again.
  Batches are not split. Removal now exists (`REMOVE`), so the
  rejected-edit replacement can be extended to drop records; an oversized edit
  still has no in-place correction until then; exports retain the draft and dependent edits.
  For other rejections, once the operator has saved a correcting edit,
  `RemoteIncidentStore.replaceRejected` archives the rejected operations
  exactly (an owner-only `.rejected-<id>.json` file beside the journal) and
  replaces the queue with one new operation, with a fresh ID, built from the
  current local draft.
- The UI has cached-incident, re-pair and outbox-review paths, with integration
  tests. Outbox review offers export, conflict refresh and resolution,
  rebased-draft confirmation and replacement of a rejected head; the store's
  `retryRejected` and `discardPending` methods have no UI callers.
  A materialized rejected batch remains exact and cannot be discarded, since
  its submission may have succeeded; the store permits exact retry or export.
- Workspace indicators describe queued changes and add an “accepted” label
  when operations leave the queue with a matching increase in accepted
  receipts while the window is open. The journal still stores only an
  aggregate count, so the label is not persisted across restarts, and an
  uncertain attribution is omitted. “No queued changes” is not proof of
  per-view acceptance.
  Last successful sync uses the cached confirmation time, distinct from the
  monitor's last-contact time.

Complete conflict, duplicate and recovery workflows and their full validation
remain open. Duplicate candidates are limited to the rule above; ordered
synchronization, attachment transfer and closed-period behavior still need
Stage 4 work and evidence.
Stage 4 is not narrowed by this WIP: any future narrowing depends on acceptance
of #61, and its remaining exit criteria still apply.

The acceptance agent reports five displayed `ConnectedWorkflowAcceptanceTest`
cases passing, including two disconnected clients, cache reconstruction, a
create-then-edit dependency and conflict resolution. These reconstruct stores
in the same JVM, not a new process; some edits are model-level and polling is
not exercised. This is partial automated evidence, not full acceptance.

## Operations (issue #59)

**Firewall and ports.** Allow inbound TCP on the data port (default 8443) and
the pairing/status port (default 8444) on the incident network only. Set the
"address clients use" to a name or IP clients can reach. Sharing binds a
wildcard or loopback address only.

**Starting.** Use *Sharing → Host this incident…* with the incident saved in the
local file store. Starting saves open editors, takes exclusive ownership of the
incident files, then opens the listeners. Failures (port in use, storage
failure, unsaved edits) leave the incident usable and nothing shared. While
hosting, a standalone editor or second host process cannot write the files:
the exclusive lock is an operating-system file lock, and a test spawns a
separate JVM that is refused while hosting and succeeds after stopping. Locks
are advisory to processes that do not use the application's store, so other
tools can still modify the files directly.

**Period close.** On start, and every two seconds while hosting, the dialog
reads the incident's operational period end and applies it as the credential
cutoff: new credentials last `min(now + 72h, period end)`, existing device
credentials stop working once the period end has passed (and resume if the end
is moved later), and invitations are refused after it. With no period end the
72-hour default applies. *Open item:* the incident model has no demobilised
indicator, so demobilisation does not yet set a cutoff; until it does, set the
operational period end to demobilise credentials.

**Admitting.** Devices in the same room use *Devices can join* and the typed
confirmation number (see `host-operations.md`). Otherwise, in *Advanced*, press
*Create invitation*; the dialog shows only the `ICSFORMS-INVITE-n:` prefix and
*Copy* puts the full text on the clipboard. Send it to the device operator over a
trusted channel. It works once and expires
quickly. Confirm the fingerprint shown in the dialog when the client pins it.

**Revoking.** Select a device in the list and *Revoke*. Revocation persists
across restarts; a revoked device is told so by the pre-auth status check.

**Stopping.** *Stop sharing* warns when devices are connected, reports
`stopping` to clients for a grace period, finishes or explicitly fails in-flight
requests, then closes. Closing the window stops sharing only after confirmation;
closing a client never stops the host.

**Backup and restore.** *Sharing → Host this incident…* offers *Back up host
data…* and *Restore host data…*. Both first show the sensitivity warning. Restore
is refused while sharing and reloads the open incident afterwards; failures are
reported in a dialog. `HostBackup` writes one archive containing the incident
file, record history, device registry (with revocations) and the CA/server keys,
with per-entry checksums, so versions cannot be mixed. The archive is
sensitive (it can mint device credentials): it is created owner-only and must be
stored accordingly and never logged. Restore only while not sharing; it
verifies everything before writing anything.

**Threats considered.** *Invitation interception*: single-use, short-lived and
incident-scoped; an intercepted-and-used invitation is visible as an unexpected
device, which can be revoked. *Host impersonation*: the client pins the CA
fingerprint and refuses a changed certificate. *Credential compromise / lost
device*: revoke the device; credentials expire after 72 hours regardless.
*Evil-twin hotspot*: without the pinned fingerprint an impostor cannot complete
the handshake, but an attacker who also captures the invitation before use could
pair a rogue host, so deliver the fingerprint together with the invitation out of band (for
example read aloud, printed or in person) rather than over the same
network the clients are joining.

**Known limits.** Host identity rotation is deferred. Host-editor whole-document
saves may report a revision conflict after remote writes because refresh is out
of scope here. The window then says remote devices changed the incident, that
nothing was lost and the edit is still in the window, and advises exporting
unsaved changes; the edit is never discarded.

## Issue #62 — administrator-approved re-authorization

The host registry persists a bounded approval queue and administrator decision
audit alongside devices. An expired, non-revoked device submits a signed
certificate request using the existing public key. An administrator reviews
the queued outbox and approves or denies; approval keeps the device ID and
issues a new certificate only after the registry write succeeds.

A revoked device cannot renew. Its replacement requires a fresh invitation and
key pair, identifies the revoked source device, and is admitted as a new ID only
after administrator approval. The host annotates accepted record provenance
with the authenticated replacement ID and source revoked ID. The old
certificate remains rejected. `MainFrame` retains the disconnected outbox while
waiting, shows the waiting or denial status, and begins replay only after
approval. Denial does not discard local pending work.

Enrollment requests are limited to three per source address and 20 globally
per minute; 64 requests may wait in the host queue. The request body is capped
at 1 MiB and the outbox string at 900,000 characters. Failed authorization
responses are generic. Re-authorization requests and decisions are in the
complete host backup with the CA key, registry and incident.

The requesting client ticket and credentials remain session-memory-only. If
the process closes while a request is pending, the durable outbox remains, but
the client can lose the ticket needed to collect an approved certificate.
This is a release risk; retain the client session until a decision.

See the [operations runbook](host-operations.md), the
[transport and authorization review](host-mode-security-review.md), and the
[validation exercise and proposed thresholds](host-mode-validation.md). The
focused `ReauthorizationTest` covers approval, denial, same-key renewal,
revoked-key rejection, identity attribution, request rate limiting and backup
restore; `ReauthorizationFlowTest` and `HostReleaseExerciseTest` add the client
flow and a multi-instance scenario. Neither replaces the multi-window, real
disk-exhaustion validation still outstanding.

## Issue #72 — closing the disconnected-entry limits

Status audited on `master` after PR #75. #61 (PR #71) and #62 are merged.
The follow-up implementation is in progress; the entries below distinguish
implemented coverage from outstanding acceptance.

| # | Item | Status in this follow-up |
|---|---|---|
| 1 | Correct oversized rejected edits | Done. Rejected heads can be corrected and replaced, or split automatically into bounded edits; the original queue is archived first. Oversized dependent groups are split in dependency order (parents and referenced records first) and replay as a chain. Only a single oversized record or a circular reference inside an oversized group stays intact; those are corrected in the editors, exported, or discarded after the archive. |
| 2 | Rejected-edit controls in the UI | Implemented and tested: retry, archive-before-discard (the queue is rechecked after editor drafts are saved) and split; ambiguous submissions remain protected. |
| 3 | Persist the per-view "accepted" label | Implemented and validated. Receipt-backed attribution is persisted in the disconnected state file (`AcceptedChangesTest`, `DisconnectedStateFileTest`) and the labels survive a restart without marking other workspaces (`MainFrameSyncIndicatorsTest`). |
| 4 | Degraded-storage notice in `HostSharingDialog` | Implemented and validated. The dialog shows and clears the loopback store's notice through refresh and stop (`HostSharingDialogTest`); real fallback and notice creation are covered by `RemoteIncidentStoreRejectionTest`, `CutoffExportFallbackTest` and the platform matrix. |
| 5 | Real-process acceptance tests | Implemented and validated in the headless and displayed lanes (`ChildJvmOfflineAcceptanceTest`). Killed-client restart covers dependent edits, clues, activity logs, T-cards, ICS planning data and a lost response. Two killed clients editing the same clue field also keep the conflict across restart, and choosing the local value after restart updates the host. |
| 6 | Automated platform verification | Done for hosted runners. All eight cases pass (run 46153305646); physical media remain a manual check. |
| 7 | Duplicate review end to end | Implemented and validated. Two clients enter the same clue offline, both replay, review flags the pair, and confirmation strikes one out with provenance while both records are retained (`ConnectedWorkflowAcceptanceTest`, and across killed child JVMs in `ChildJvmOfflineAcceptanceTest`). |
| 8 | T-card merge end to end | Done. Links are repointed (SAR task resources, debriefing supervisor, ICS 214, canine vet personnel, ICS 215 worksheets); the surviving card records a `MergedCard` entry (id, name, who, when); B-only check-in/out events get fresh ids so they survive removal of B on the host. `RecordDocumentBridge` now accepts Java-record children, and `RecordJson` compares epoch seconds and ISO text as the same instant. A two-client offline merge acceptance test covers propagation. Model-only pilot, operator and handler ids are not repointed because nothing sets them. |
| 9 | Demobilisation credential cutoff | In progress. Revocation retains an owner-only outbox export at the journal location before repair and again before replay; edits saved while an approval is pending are held for manual recovery. Done: operations replacing recovered work (conflict resolution, rejected-edit replacement, splitting) carry `derivedFrom` lineage to the host, which records the revoked `originalDeviceId` only when it saw those operations queued on the revoked identity (forged lineage is ignored); a repair request re-made after an interrupted approval lists lineage identifiers in its outbox, so work replaced since the first request keeps its attribution. When a replacement merges recovered and new edits, all of it carries the original identity. |

### Platform verification results (item 6)

The cases are run by an opt-in workflow on GitHub-hosted runners using disk
images (not physical drives). Record each case with date, runner image,
filesystem, whether the journal was created owner-only or failed over (with the
notice shown), and whether offline edits survived a restart. Open a bug for any
failure instead of expanding #72.
Disk images approximate removable drives; physical devices and the Linux
kernel NTFS driver where unavailable remain manual checks.
The first runs found and fixed three defects: host storage could not be
secured on Windows (it now uses an owner-only ACL), and two workflow script
issues. Linux `vfat` rejects `gmask`; the restrictive FAT case instead uses supported
`uid`, `gid`, `dmask` and `fmask` options and checks permission read-back.

| Case | Result | Run and date |
|---|---|---|
| Windows, NTFS (owner-only ACL, inherited entries removed) | Pass: owner-only; offline edit survived reopening (windows-2025, NTFS) | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
| Windows, FAT32/exFAT removable drive as cache location (failover to per-user location) | Pass: notified fallback; offline edit survived reopening (exFAT image, `R:`) | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
| macOS, APFS (owner-only modes) | Pass: owner-only; offline edit survived reopening (macOS 26, arm64) | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
| macOS, FAT32/exFAT volume (failover) | Pass: notified fallback; offline edit survived reopening (exFAT RAM disk) | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
| Linux, FAT32/exFAT mount with default `umask`/`fmask` (read-back detects ignored `chmod`, fails over) | Pass: notified fallback; offline edit survived reopening (vfat) | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
| Linux, FAT32/exFAT mount with explicit `uid`/`gmask` that yields owner-only modes | Pass: notified fallback (vfat reports `rwx------` after `chmod 0600`, still treated as unsecured); offline edit survived reopening | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
| Linux, NTFS via ntfs-3g or the kernel driver | Pass: notified fallback (ntfs-3g without a user mapping ignores `chmod`); offline edit survived reopening | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
| Linux, network mount (NFS/SMB) | Pass: owner-only; offline edit survived reopening (NFSv4 loopback; SMB not covered) | [run 46153305646](https://github.com/sarmanagement/icsforms-client/actions/runs/46153305646), 2026-11-28 |
