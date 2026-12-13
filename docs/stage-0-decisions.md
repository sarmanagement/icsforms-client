# Stage 0 decision record

Status: **closed**, 2026-12-13.
This record maps the Stage 0 exit criteria to recorded decisions and evidence.
The targets in
[`DraftWorkPlan.md`, Part III](../DraftWorkPlan.md#part-iii--target-architecture-and-deployment-topologies)
are not by themselves evidence that operational choices have been agreed.
Stage 2 was largely implemented before Stage 0 closed; Stage 0's decisions
define Stage 2 acceptance and the planned T1 pilot. The
[assessment](#assessment-of-the-stage-0-items-2026-12-13) shows what is
settled, what is open and what is deferred.

## Recorded decisions

The following decisions were provided on 2026-11-17:

- **Devices and packaging:** support devices able to run Java; package the
  application as Java applications. Exact runtime and platform requirements
  remain to be specified.
- **Host architecture:** one application can run in host mode and authorize
  other instances to connect to its backing service. Embed the logically
  separate service initially; both its own UI and connected UIs use the service
  boundary without a direct-write bypass. The first implementation shares one
  selected incident at a time. Standalone mode remains available.
  The [host mode implementation plan](host-mode-plan.md) records the proposed
  delivery sequence and distinguishes agreed decisions from remaining proposals.
- **Service operations:** authorized instances can read, submit changes against
  their observed version, and check for updates. The host validates submissions
  and explicitly accepts or reports conflicts/failures, without silent overwrite.
- **Workstation-local files:** both host and connected workstations can generate
  PDFs and export files locally. File selection and reading for imports are
  local too; permission and semantics for importing into shared data remain open.
- **Sharing lifecycle:** the host operator explicitly starts sharing; connecting
  instances are admitted individually. Warn before stopping with clients
  connected and make a deliberate stop clear to reachable clients. Connection
  loss is visible on both sides once detected; entered work is not silently
  discarded. An unexplained disconnect cannot establish whether the host
  stopped or the network failed.
- **Encryption and threat:** encrypt data in transit against an attacker
  monitoring network traffic. Data-at-rest encryption is not required at this
  stage. Other threats and credential protection remain to be considered.
- **Disconnected work:** users can add information while disconnected. A
  deduplication and conflict-resolution process is needed; a likely case is the
  same event being logged twice in the same log. The process and the stage in
  which disconnected entry becomes available remain to be specified.
- **Record identity and changes (issues #57 and #58):** persisted records, nested rows,
  history events and singleton forms have immutable stable IDs serialized as
  `id`; legacy names are read as aliases. Stored legacy data receives missing
  IDs once during load migration, which is persisted before returning the
  document. Copies that become new records receive new IDs, and copied internal
  references are remapped. History is retained rather than physically deleting
  or striking-out records. Record-level submissions use per-record versions,
  three-way comparison of net field values, atomic multi-record batches,
  indefinitely retained version history and operation receipts, and a durable
  client outbox.   Issue #58 now adds an in-process service contract, retained per-record
  versions, ordered cursors, field-level merge results, atomic batches, and
  durable receipts over managed incident files. Its
  [API contract](host-api-contract.md) defines DTOs and error mappings. This
  does not implement transport, credentials, the remote store, UI, or outbox;
  Stage 0's deployment, threat, recovery, and success-measure decisions remain
  open.

## Pilot decisions (2026-12-13)

Recorded on 2026-12-13 to close the items the T1 pilot depends on:

- **Pilot data:** the T1 pilot holds synthetic or training-exercise data
  only: no real personal, patient or operational incident information.
  Record-owner, retention, deletion and archive rules are deferred until
  before any use with real data, and must be decided before then.
- **Client credential recovery:** the client's device credential and any
  pending re-authorization ticket must survive an application restart, so
  queued work can still be sent afterwards. This is a **Stage 2 blocker**,
  not an accepted pilot limitation. Store them owner-only beside the outbox
  journal (`DeviceCredential.save` already writes an owner-only keystore);
  OS-protected key storage remains out of scope.
- **Success measures:** the proposed measures in
  [host-mode validation](host-mode-validation.md#proposed-acceptance-measures-not-yet-agreed)
  are agreed as the T1 pilot thresholds: a 200-record, 5 MiB representative
  incident; p95 initial read and one-record save under 2 s on the isolated
  LAN; visible refresh within 4 s; replay starting within 4 s of an
  administrator decision; restore drill within 5 minutes with no admitted-device
  loss and no re-admission of a revoked identity; and no pending operation
  discarded on timeout, denial, host restart or interrupted response. They
  are to be revised after the pilot.
- **Host loss:** recover by restoring the complete host backup onto the same
  or a replacement laptop. The archive carries the CA key, so clients' pinned
  fingerprints still match; clients reconnect and replay their outboxes. Work
  the host accepted after the last backup and that is no longer in any client
  outbox can be lost. Planned authority transfer between hosts is deferred to
  Stage 5.
- **Versions:** every pilot device runs the same release. The host's minimum
  client version equals its own release, so older clients receive
  `426 incompatible_client`. Upgrades happen between incidents; rolling
  upgrades and cross-release compatibility are deferred to Stage 5.
- **Backup routine and acceptable loss:** the host operator backs up when
  sharing starts, hourly, at each operational-period change, and after
  admitting or revoking a device. Acceptable loss is up to one hour of
  host-accepted work not still held in a client outbox; the recovery target
  is 15 minutes from the decision to restore.
- **Pilot plan (a future event; no pilot has been run):** the pilot will use
  one host and two to four client laptops, on an isolated incident Wi-Fi
  network with no internet, during a training exercise of one or two
  operational periods, using synthetic data. It will be stopped if any queued
  work is lost or a silent overwrite is seen. It may be scheduled only after
  the Stage 2 blockers are closed, including client credential recovery and
  the operator restore drill. Its results are the evidence for Stage 2
  acceptance against the success measures above.
- **Pilot decision owner:** the development team. It approves this pilot plan
  and will set participants and dates when it schedules the pilot.

### Threat assumptions for the pilot

[Host-mode security review](host-mode-security-review.md) is adopted as the
pilot threat model, with these assumptions:

- The incident network is isolated and not exposed to the internet.
- The command post is physically controlled.
- The host operator is trusted for the pilot.
- A network attacker can monitor, and inject, traffic on the incident network.

The adversaries to plan for are:

1. **External parties seeking information about the incident**, such as the
   press or threat actors, by accessing the system or monitoring traffic.
   *Addressed:* mutual TLS with a pinned host authority and admitted-device
   certificates; nothing beyond pre-authentication status reaches a
   non-admitted device; mDNS advertises only the host name and port.
   *Residual:* metadata such as the host's presence, traffic volume and timing
   is visible on the network. A copied invitation is readable by anyone with
   clipboard access. Backups and the host's storage are equivalent to host
   credentials and are not encrypted at rest.
2. **External parties seeking to interfere with the response**, including
   threat actors trying to shape it, by accessing the system or injecting
   traffic. *Addressed:* no write path without an admitted-device credential;
   host identity pinning against evil-twin hosts; in-person pairing with a
   typed confirmation number; single-use, short-lived invitations; individual
   revocation; rate limits on unauthenticated surfaces. *Residual:* denial
   of service on the Wi-Fi, or by burning pairing windows or filling the
   64-slot approval queue; a lost or stolen admitted device can write until it
   is revoked; there has been no independent penetration test.
3. **Internal actors seeking to change the record of the incident after the
   fact without leaving a modification trail.** *Addressed for changes made
   through the service:* every accepted change creates a new record version
   with retained history (records are not physically deleted), and the host
   stamps the device identity and acceptance time it verified. *Not
   addressed:* anyone with file access to the host store (including the host
   operator), or to a standalone incident file, can edit or replace history
   without a trace. Restoring an older backup silently rewinds the record.
   The backup manifest's SHA-256 hashes detect corruption, not deliberate
   tampering, because they are not keyed or signed. The administrator decision
   audit keeps only the most recent 500 entries. Records carry no operator
   identity until Stage 3's operator claim. Tamper-evident history (for
   example a hash-chained or signed history, with an off-host copy of its head)
   is a requirement for Stage 3's attributable audit and must be met before
   any use with real data. For the synthetic-data pilot this is an accepted,
   recorded residual risk.

## Assessment of the Stage 0 items (2026-12-13)

Stage 2 was largely built before Stage 0 closed, with decisions recorded issue
by issue. This table shows what that later work settled (with evidence), what
the pilot decisions above settled, and what remains.

| Area | Settled, with evidence | Open | Deferred to |
| --- | --- | --- | --- |
| Incident authority and transfer | One authority per shared incident: the host owns the store, a second writer is refused (`HostSessionTest.secondWriterCannotUseSharedIncidentWhileHosting`), and the client journal is per authority. Host loss: restore the full backup (pilot decisions). | — | Planned transfer, who authorizes it, client redirection, host identity rotation: Stage 5 |
| Data classification and retention | Encryption in transit; no encryption at rest; backups treated as credentials; diagnostics are metadata-only ([host operations](host-operations.md#diagnostics)). Pilot holds synthetic data only. | — | Classification, record owner, retention, deletion and archive: before any real-data use |
| Offline edits and conflicts | Durable journal, ordered replay, exact retry, conflict and clue-duplicate review, rejected-work archive and replacement, splitting, cutoff export (#61, #72; [host mode plan](host-mode-plan.md#issue-72--closing-the-disconnected-entry-limits)). | Acceptance of #61/#72 with Stage 2 | Closed-period behavior, attachments, duplicate-event review beyond clues: Stage 4 |
| Current information | Polling of the committed cursor (2 s default, configurable); "last confirmed" is the last successful poll; a notified stop is distinguished from lost contact; refresh defers while a draft is uncommitted (#60). Refresh threshold agreed (4 s). | The display-zone defect in "last confirmed" (open follow-up) | — |
| Devices and networks | Java 17 runtime; Windows, macOS and Linux journal storage verified on hosted runners; incident Wi-Fi with no internet; discovery by mDNS and invitation address; no client database access. Pilot size: 1 host and 2–4 clients; 200-record, 5 MiB incident. | Minimum hardware; behavior when the host's address changes mid-incident | Larger client counts: Stage 3 |
| Admission, roles and recovery | Mutual TLS with a host CA, invitations, in-person pairing, 72-hour credentials, revocation, administrator-approved renewal and replacement (#59, #62, #74). No roles in the pilot; roles and operator claim are Stage 3. | **Client credential and ticket persistence (Stage 2 blocker)** | Key custody beyond owner-only files: before real-data use |
| Host operations and recovery | Runbook for start, sharing, admission, backup, restore, shutdown and diagnostics ([host operations](host-operations.md)). Backup routine, acceptable loss (≤ 1 h) and recovery target (15 min) agreed. | Restore drill not yet performed; responsible operator for the pilot | Field-host packaging, upgrade and rollback: Stage 5 |
| Versions and technology | File store behind the service, JDK HTTPS, Jackson, Bouncy Castle FIPS; API version 1 with `426 incompatible_client`; same release on all pilot devices. | — | Database choice: Stages 4–6. Rolling upgrades: Stage 5 |
| Threat assumptions | Pilot threat model, assumptions and residual risks (above). | — | Tamper-evident history: Stage 3; independent penetration test: before real-data use |
| First API/domain boundary | [Host API contract](host-api-contract.md) version 1, implemented and tested against the real host (#58–#60). | — | — |
| Success measures and pilot | Measures and pilot plan agreed; the development team owns the pilot decision (above). | Participants and dates, set when the pilot is scheduled | — |

## Exit checklist

- [x] Record and agree the operational decisions and constraints above,
      including first deployment target (T1) and technology selection.
- [x] Record threat and recovery assumptions, including residual risks.
- [x] Specify the first API/domain boundary.
- [x] Agree measurable success criteria and how evidence will be collected
      ([host-mode validation](host-mode-validation.md)).
- [x] Agree a deliberately limited T1 pilot plan and its approval to proceed:
      the development team owns and approves the plan; the pilot will be held
      once the Stage 2 blockers are closed.

Stage 0 is closed. The remaining open items in the table (credential persistence, the restore
drill, minimum hardware, the host-address-change behavior and the display-zone
defect) are Stage 2 acceptance work, not Stage 0 decisions.

The Stage 1 substitute-store evidence was accepted separately; it does not
demonstrate a network-backed store. See the
[Stage 1 exit assessment](completed-work.md#stage-1--local-persistence-foundation-prerequisite-for-any-remote-store).

## Credential and admission decisions (issue #59)

- Mutual TLS with a host-run CA; the device generates its key pair and the host signs its certificate. The JDK TLS/HTTP server and Jackson are used. The Bouncy Castle FIPS module (`bc-fips`/`bcpkix-fips`) is added because the JDK has no public API to build X.509 certificates or parse PKCS#10 requests, and for the in-person pairing exchange (#74); no custom cryptography is written. The module checks its own jar, so it is embedded unmodified in the application jar and extracted by `Launcher` at first start.
- Invitations are short-lived, single-use, scoped to the shared incident, and carry host address plus the CA fingerprint so the client pins the host.
- Credentials last 72 hours by default and also expire at period close/demobilisation when a cutoff is set. They are individually revocable and revocations persist across restarts.
- Pilot permissions: connect, read, write, update, delete at incident granularity only. No roles or operator claim.
- The host application is the pilot administrator, using an in-memory per-start credential over loopback; remote devices are never administrators.
- The CA key, device registry and revocations live in host-owned storage (`host/` beside the incident store, owner-only) and are included in the host backup. Device credentials and approval tickets remain in memory for the session; durable ticket/key recovery is an open release risk. `DeviceCredential.save` can write an owner-only keystore but the current connection flow does not persist it.
- Host identity rotation is **deferred** (open item). A changed host certificate is never trusted silently.

## Re-authorization decisions (issue #62)

- Renewal uses the same device identity and key pair, requires a signed proof of
  key possession, and is queued for explicit host-administrator approval.
- A revoked credential can never renew. Replacement requires a new invitation,
  a new key and a new device identity. The approval request carries the
  revoked identity and pending outbox for operator review; accepted provenance
  records both source and replacement device IDs.
- While approval is pending or denied, local pending work remains available and
  replay does not run. The unauthenticated request/status surfaces have
  per-address and global limits, a 64-request queue cap and bounded bodies.
- Host backups include the CA key, device registry, revocations and approval
  queue/audit together with incident data. The full archive is highly
  sensitive, including when it contains queued outbox contents.
- Host identity rotation remains open pending real-world use. Proposed
  response/refresh and data-size measures are recorded in
  [host-mode validation](host-mode-validation.md); Stage 0 is still open until
  a pilot owner accepts the thresholds and deployment assumptions.

## Remote store and connected operation decisions (issue #60)

- The host UI uses a loopback `RemoteIncidentStore` with its administrator credential while sharing; standalone keeps `FileIncidentStore`. Stopping sharing switches the window back to the local store (unsaved work must be saved first).
- Production `RemoteIncidentStore` is distinct from the test double `InMemoryServerIncidentStore`. Tokens are snapshot-specific and opaque; edit locks are not offered; file paths never reach clients.
- Refresh is conditional polling of the committed cursor. Interval and stale threshold are configurable (`icsforms.remote.pollIntervalMillis`, `icsforms.remote.staleAfterMillis`); "last confirmed" is the local time of the last successful poll, with no device-clock comparison with the host.
- A notified host stop is shown differently from an unexplained loss of contact.
- Newer remote revisions never advance the token of an older draft.
- UI actions that a store cannot perform (create, delete, import) are disabled from the store's capabilities (`supportsCreate/Delete/Import`), not from a mode flag.
- Create, delete and import remain host-administrative. Issue #62 adds
  administrator-approved re-authorization, but the client credential and
  request ticket are still session-only. Credential recovery across process
  restart remains open. The part 5 outbox is work in progress, not delivered; its journal uses
  owner-only permissions (POSIX) or ACLs (Windows-style) and fails closed
  otherwise.
