# Host-mode operations runbook

This pilot runbook assumes one trusted operator controls the host application
and its files. Host mode is intended for an isolated incident network and does
not require internet access.

## Start and network

1. Save and close any other editor using the incident. Open the incident in the
   host application and use **Sharing → Host this incident…**.
2. Set an address that remote workstations can reach. Allow inbound TCP only
   from the incident network to the data port (default `8443`) and enrollment
   and status port (default `8444`). Do not port-forward either listener to the
   public internet. The host binds a wildcard or loopback address; the firewall
   is the network boundary.
3. Use **Start sharing**. A failed editor flush, file lock, port bind or storage
   check means the incident was not shared. Keep the host awake and connected
   to reliable power. Remote workstations connect to this host, not to the
   incident files.

## Host window, sharing roles and time zone

- **Roles.** A window is standalone (local file only), a host (sharing), or a
  client (connected to another device's host). The **Sharing** menu enables
  only what applies: a client cannot host or connect elsewhere and instead has
  **Disconnect from host…** (with confirmation; unsent changes stay in the
  outbox) and **Re-pair**; a standalone or host window can host and connect.
- **Joining.** While devices can join, the host window shows "Devices can join
  this Host: address:port until hh:mm" and the waiting-device guidance; when
  the window expires the **Devices can join** button returns. The pairing QR
  code and the long invitation are in **Advanced**. The QR carries only the
  address, ports and fingerprint (no secret) and is for a future phone app. The
  invitation is single-use and secret, so only its `ICSFORMS-INVITE-n:` prefix
  is shown; **Copy** places the whole text on the clipboard.
- **Devices.** **Details…** (button or context menu) shows a device's row
  information plus the address it last contacted the host from. Setup lists
  each network interface with wired or wireless where it can be determined.
- **Communications footer.** The Communications role panel (Plan and Console)
  shows, when hosting: listening interfaces and IPv4 addresses, whether devices
  can join, connected, paired and revoked counts, active devices and the host
  fingerprint. On a client it shows the host address and fingerprint, this
  device's own addresses and the host-set zone. A **Host this incident…** /
  **Show host window…** button appears when this device can host.
- **Time zone.** The host's time zone governs the incident. Starting to share
  pins a "system time zone" incident to the host's explicit zone, which clients
  receive in the synchronized settings. A client's Date/Time Zone menu is
  disabled. A host already sharing keeps the old zone until sharing is stopped
  and restarted.

## Admission and revocation

1. From the host's **Sharing** dialog, either add a device in person or create
   an invitation.
   For a device beside you, choose **Start adding a device**. The device
   chooses **Connect to a host** and enters the address shown (or uses **Find
   hosts on this network**, or scans the QR code, which carries the host
   fingerprint but no secret). The device then displays a 6-character number
   such as `4821-KH`. When the host shows the device's name, type the number
   shown on the device into the host and choose **Confirm number**. The window
   admits one device, expires, and is burned after three wrong numbers.
   The long invitation is the advanced alternative. An invitation is single-use,
   short-lived and scoped to the current incident. Send the invitation and its
   displayed host fingerprint through a trusted channel; verify the fingerprint
   out of band.
2. The device operator pairs the workstation. Confirm the new device appears
   in the host's paired-device list before treating it as admitted.
3. If a device is demobilised, lost or compromised, select it and choose
   **Revoke / demobilise selected device**. This immediately and persistently
   revokes its credential, not other devices or the incident. Ask the device
   operator to export its outbox via **Review outbox…** before release, and
   retain the device's private cache until its work has been reconciled. The
   host cannot see or export work that remains offline on the device. Never
   attempt to make a revoked key valid again.

## Re-authorization

Re-authorization is not automatic: the host administrator reviews and decides
each request. While waiting, the client's status says **Waiting for
administrator approval**; the durable local outbox remains unchanged and is
not replayed. Keep the client open until it reports the decision.

- **Expired credential:** the client requests renewal with the same device ID
  and key pair, proving key possession with a signed certificate request. The
  host checks that the identity is not revoked. In **Review
  re-authorization requests**, inspect the complete pending outbox before
  approving or denying.
- **Revoked credential:** do not reuse its key. Issue a new invitation. The
  client creates a new key and queues a repair request that identifies the
  revoked device and includes its pending outbox for review. Approval admits a
  new identity; replay occurs only after approval. Accepted record provenance
  identifies both the submitting device and the revoked device on which the
  work was queued.
- Before requesting repair and again before approved replay, the client exports
  any pending work to a uniquely named owner-only `.cutoff-` file beside the
  journal in its actual protected cache location, including a fallback cache.
  The files remain after replay and contain incident data; protect them,
  transfer them only through trusted channels and manage deletion explicitly.
  They share the journal's storage and are not an independent backup: export
  another copy via **Review outbox…** before releasing or clearing the device.
  If a protected export cannot be written, repair or replay stops and the outbox
  stays on the device. Resolve the storage problem and retry. A failed replay
  after approval may require a new invitation and approval.
- A denial does not delete the client's outbox. The operator can export it from
  **Review outbox…** for recovery. Resolve the cause and submit a new request
  only after the pending request has been decided.
- When a client detects expiry or revocation with queued work, it offers an
  outbox export. Cancelling the export leaves the work in its protected
  journal. Edits saved while an approval is pending are held for manual
  recovery rather than replayed as if the administrator had reviewed them.

Accepted work from a repaired device carries both the replacement and revoked
device IDs only for operations the administrator saw queued in the approved
request; later work names only the new device. Operation IDs are asserted by the
client, so the administrator's review of the queued operations bounds this
attribution, and a rejected edit the operator replaces after the request is a
new operation that is not attributed to the old device.

Enrollment and re-authorization do not require a device certificate. They are
rate-limited to three submissions per source address and 20 total per minute;
the durable approval queue holds at most 64 pending requests. Re-authorization
bodies are limited to 1 MiB and pending outboxes to 900,000 characters. These
The client sends a bounded description of its outbox (record content, then record
identities, then only operation IDs and counts as the size grows), so a large
outbox still produces a request the host accepts. These are abuse controls, not
a way to increase incident capacity. A rejected or
oversized request leaves the client's local outbox in place.

## Backup, restore and shutdown

Use **Back up host data…** regularly and after device changes. A host backup is
one integrity-checked archive containing the incident, record history, CA
private key, server key and device registry, including revocations and
re-authorization decisions. Approval requests can also contain pending
incident contents. Treat the archive as a high-sensitivity credential: keep it
owner-only on trusted storage, limit copies, never attach it to a support
ticket, and never log or email it.

To restore, stop sharing and close other editors first. Select
**Restore host data…** and verify the host reports success before admitting
devices. Restore the complete archive; never restore a CA key, registry and
incident from different backup generations. A restore must retain device
admissions and revocations from that archive. Perform a restore drill on an
isolated test copy before field use.

Use **Stop sharing** before shutting down or moving the incident. The host warns
about connected devices, reports the stopping state, drains in-flight
operations and then closes both listeners. Do not terminate the process or
remove host files during this drain.

## Diagnostics

**Sharing > Diagnostics...** (client and host) shows what this device believes:
build, system and display time zone, connection state, loaded cursor and
revision, the last remote-refresh result with the reason a newer host snapshot
was held back (for example "uncommitted formatted text in tab ICS 204"),
durability, outbox counts and the last error. **Copy** puts the text on the
clipboard for a support message. The host window adds one entry per device with
its last contact, reported cursor, how far it is behind the host and a STUCK
flag for a device that is behind and deferring.
Revoked devices are hidden by default (a count is shown); tick **Show revoked
devices** to list them.

A refresh is held back only by a modal unit-edit dialog (for example the T-card
add/edit dialog) or by uncommitted typed input. Open role-panel windows and
activity-log windows observe: they never delay a refresh and follow the
refreshed data.

Clients send a compact summary (`X-ICS-Client-State`) with each change poll and
post a full report to `/v1/incidents/{id}/diagnostics` when the refresh result
changes and about once a minute. Reports hold metadata only, never incident
content; the host keeps the latest per device in memory and discards it on
stop. Older clients simply show "no state reported yet".

Both ends log refresh results that are not "unchanged", once per change, to the
console and to a rolling file in `~/.icsforms/logs/icsforms-N.log` (2 MB, five
files).

## Troubleshooting without exposing incident contents

- **Host unreachable:** check host power, address, incident Wi-Fi and both
  firewall rules. A host stop or network interruption does not imply a save
  succeeded; the client outbox and last-confirmed status are the recovery
  source.
- **Client shows "Another device is pairing with the host":** the host was
  reached and the network is fine. Only one device pairs at a time; wait a
  minute, or ask the host operator whether another device is waiting for its
  number. In the connect dialog **Troubleshoot…** repeats the last failure with
  this explanation and then checks name resolution, ping, and the pairing and
  data ports (a typed address has no known data port, so that check is skipped).
- **Host identity changed:** stop and verify the host and backup generation
  with the operator. Do not bypass the fingerprint warning.
- **Expired credential:** submit renewal and wait for an administrator
  decision; do not delete the outbox.
- **Revoked credential:** ask the administrator for a new invitation and submit
  a repair request; the old identity remains revoked. A device that is offline
  cannot learn of the cutoff until it reconnects. An offline cache opened
  without the original device session cannot request repair; export its outbox
  for manual recovery and preserve the cache.
- **Waiting or denied:** ask an available administrator to inspect the queue.
  A denial leaves the local outbox available for export; do not send its
  contents through an untrusted channel.
- **Host storage or disk failure:** stop sharing if safe, preserve the complete
  backup and local client outboxes, and restore only to a verified writable
  location. Do not reset the registry or delete files to make the host start.

Share only the displayed error category, host version, time and non-sensitive
network facts when seeking help. Never send invitation text, status tokens,
private keys, backup archives, incident records, or raw request/response
bodies. Host errors intentionally avoid returning incident contents.

Host identity rotation remains out of scope and requires field experience
before a safe procedure can be specified.
