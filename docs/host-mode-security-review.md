# Host-mode transport and authorization review

**Status:** implementation review for the #62 slice; not an independent
penetration test or a Stage 2 release approval.

## Controls verified in code

- Data operations use TLS with a pinned host authority and an admitted device
  client certificate. Device and incident scope are checked before record
  access. Administrator endpoints additionally require the host's local
  administrator credential and a loopback connection.
- Enrollment and re-authorization use a separate TLS surface. Renewal validates
  the old certificate fingerprint, its device identity, expiry and a signed
  request made by the same public key. Repair requires a valid invitation,
  identifies a revoked source device and uses a newly generated key. Approval
  is an explicit host-administrator action; pending work is not replayed by
  either endpoint.
- Pending requests and administrator decisions are persisted with the host
  registry and included in the integrity-checked host backup. Renewal retains
  the device ID. Repair creates a different ID and stores the revoked source
  identity; the host writes these verified IDs into record provenance on
  accepted submissions.
- Re-authorization requests are limited to three per source address and 20
  globally per minute. At most 64 may be pending. Request bodies are capped at
  1 MiB; outbox strings at 900,000 characters. The client describes its outbox in at most 600,000 characters, dropping record content, then record detail, before it would exceed the cap; operation IDs are always kept. Failed authorization responses
  do not include incident data. Request tokens are random, only their hashes
  are persisted, and diagnostic string forms redact tokens, keys and queued
  contents.
- The admin review endpoint exposes pending outbox contents only on the
  administrator-authorized loopback API. The client keeps its durable outbox
  through waiting and denial. Polling returns a certificate only to the
  request's bearer-token holder over the pinned TLS connection.
- Backup restore validates a single archive containing the incident,
  authority keys and registry before replacing state. The backup is owner-only
  and must be treated as a credential capable of issuing device certificates.

## Findings and residual risks

### In-person pairing (#74)

* The number carries about 22.5 bits (10,000 x 24 x 24). The device commits to
  its key share first, so an interposed attacker cannot search for a matching
  share; each attempt succeeds with probability about 1 in 5.76 million. The
  window is burned after 3 failures, expires after the invitation lifetime, is
  closed by a successful pairing, and the existing per-address and global
  pairing rate limits apply. Retyping a number gives no extra guess.
* Because the operator types the number, the check cannot be reduced to
  clicking approve. The exchange assumes the two people are together.
* A network attacker can deliberately burn the window or occupy the single
  awaiting slot (denial of service); the operator opens a new window. This is
  accepted, because the alternative is to let guesses accumulate.
* Without a QR the device has no fingerprint. TLS validates against the chain's
  own authority, and the number binds the fingerprint the device saw, so an
  interposed authority yields a number that does not match.
* Cryptography is the Bouncy Castle FIPS module (ECDH, SHA-256, HMAC, HKDF,
  AES-GCM); none is hand-written. The module runs in its default (general)
  mode, not approved-only mode, and mutual TLS still uses the JDK stack, so
  this is not a claim of FIPS-validated operation end to end. Discovery (mDNS)
  advertises only the host name and port.
* The long invitation contains a single-use secret, so the host window shows
  only its prefix and masks the rest; **Copy** writes it to the system
  clipboard. The QR text contains no secret. Anyone with clipboard access can
  read a copied invitation, so it should be pasted promptly and the window
  closed.
* The host remembers the address each device last contacted it from, in memory
  only, to show in the device **Details**; it is cleared with the contact
  state and never persisted.
* **Troubleshoot…** on the client only resolves, pings and opens TCP
  connections to the host the operator named or pasted, and sends no incident
  data. It reports TCP reachability, not identity; the fingerprint pin is still
  enforced when connecting.
* A host 409 `busy` is reported as a retry message; other 409 reasons are shown
  as text from the host and contain no incident contents.

1. **Client credentials and approval tickets are session-memory-only.** The
   existing connection flow does not persist credentials across application
   restarts, and a pending re-authorization ticket holds its status token and
   new private key in memory. Closing the client does not delete its durable
   outbox, but it can lose the ability to poll a pending request or use a
   replacement key issued later. Keep the requesting client open until a
   decision. Durable ticket/key recovery is a release blocker if operators
   require restart-safe approval recovery; OS-protected key storage remains
   out of scope. **Decided 2026-12-13:** this is a Stage 2 blocker; the
   credential and ticket must be persisted owner-only.
2. **Approval queue and audit are bounded.** Pending requests cap at 64; the
   registry retains at most 500 administrator decisions. This bounds abuse and
   local storage but is not a permanent audit archive. Export/retention policy
   for longer incidents remains an operational decision.
3. **Backups carry both authority material and queued incident content.**
   Registry/backup file access is therefore equivalent to host credential
   access. The pilot depends on trusted owner-only storage and controlled
   physical access; encryption at rest and key rotation are not provided.
4. **Host identity rotation remains unresolved.** A changed pin is rejected,
   not silently accepted. Recovery needs a field-tested authority-transfer
   procedure.
5. **No independent network penetration test has been performed.** Rate limits
   are in-memory and source-address based; a distributed attacker can still
   consume the global request budget or occupy the 64 pending slots using
   otherwise valid requests. Operators must review and decide requests
   promptly. The host must not be exposed to untrusted networks.

The pilot threat assumptions, named adversaries and accepted residual risks,
including the lack of tamper-evident history against people with host file
access, are recorded in the
[Stage 0 decision record](stage-0-decisions.md#threat-assumptions-for-the-pilot).

No credentials, outbox contents or backup data should be included in logs,
issue reports or support bundles. This review records implementation checks
and open risks; it does not claim that the system is ready for production.
