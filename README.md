# VEER-AI-ASSISTANT
My Personal  veer AI Assistant

## Step 19 — Source comparison and review priority

The protected `GET /api/knowledge/quality` report now includes:
- Cross-source groups for matching normalized titles with at least two distinct source URLs.
- Per-group counts of URLs and distinct content versions, with the source records and links.
- A review queue that places unverified records older than 180 days ahead of newer unverified records.
- Explicit policy text explaining that multiple URLs do not prove independent corroboration or truth, and that age is only a review signal.

Open VEER Connections → Knowledge Manager → Check knowledge quality. The report is advisory; it never automatically verifies, rejects, or deletes knowledge. Access still requires the VEER cloud bearer token and configured database.

## Step 20 — Knowledge reliability signals

The Knowledge Manager quality report includes an advisory 0–100 metadata signal for up to 40 recent records. It uses:
- Count of distinct source URLs associated with matching normalized titles.
- Human-reviewed / unverified / rejected status.
- Saved text length.
- Record age and freshness window.

The UI shows the score factors and labels it as a heuristic, not a truth score. Different URLs do not prove independent sources, longer text is not necessarily more accurate, and human review can still be mistaken. VEER does not automatically change a record's verification status based on this score.

## Step 21 — Potential contradiction detection

Knowledge Manager includes a protected contradiction scan. It compares saved records with matching normalized titles and flags only cautious text signals such as differing negation/polarity markers or numeric values in otherwise overlapping text. The UI displays both excerpts, source links, and reasons for review.

These are heuristic flags, not semantic proof. Context, units, dates, populations, and source quality can explain differences. The scan never edits verification status or deletes records. Access requires the VEER cloud bearer token and configured database.


## Step 20 — Knowledge freshness and manual recheck

The knowledge table now tracks `last_checked_at`, `next_check_at`, and `refresh_attempts`. Existing databases receive these columns with safe `ADD COLUMN IF NOT EXISTS` migrations.

In Connections → Knowledge Manager → Check knowledge quality, records older than 180 days show their saved date, last check, and next scheduled check. Use **Recheck sources** to run a fresh web search for that record's title. Up to three sufficiently long, different source snippets can be saved as new records; every new record remains `unverified`.

The original record is never overwritten or auto-approved. A successful refresh schedules the next check 30 days later. Refresh is manual and requires a working web-search connection and configured database; no background scheduler is enabled in this step.

## Step 22 — Source domain diversity

Knowledge source comparison and reliability/review-priority signals count distinct HTTP(S) hostnames rather than treating multiple paths on the same website as separate sources. The Knowledge Manager labels this as distinct domains. This is still only a rough diversity signal: subdomains may share ownership, and different domains may syndicate the same material. It does not prove independent corroboration or factual accuracy. Unit tests cover hostname normalization, `www` handling, invalid protocols, and duplicate paths on one host.

## Step 22 — Knowledge update candidates

The Knowledge Manager can scan for newer unverified records whose normalized titles match older records but whose content differs. It displays both source links, timestamps, and review statuses. The scan is read-only: it never overwrites, auto-approves, or deletes the previous record. The protected endpoint requires the VEER cloud bearer token and configured database. Matching titles are only a review hint; verify context, dates, and source quality manually.

## Step 21 — Automatic background knowledge refresh

A daily GitHub Actions schedule calls the protected `POST /api/knowledge/refresh-due` endpoint. Configure repository Actions secrets:

- `VEER_API_BASE_URL`: deployed VEER server base URL, without a trailing slash.
- `VEER_CLOUD_API_TOKEN`: the same bearer token configured on the VEER server.

The job runs daily at 03:00 UTC and can also be started manually from Actions. Each run leases at most five due records, skips rejected records, and avoids overlapping claims. Failed refreshes receive exponential retry delays capped at 24 hours. New snippets remain `unverified`; no record is automatically approved. The schedule requires the endpoint to be deployed and both secrets to be configured.

## Step 23 — Knowledge duplicate detection

The Knowledge Manager can scan up to the 300 most recently saved records for exact normalized-content matches and high Jaccard token similarity (default threshold 0.90). Candidate pairs include both original source links and review statuses. The scan is read-only: it does not merge, delete, rewrite, or approve records. Similarity is a triage hint, not proof that two records are interchangeable; review source, date, context, and meaning before taking action. The endpoint requires the VEER cloud bearer token.

## Step 23 — Automatic knowledge source monitoring

A protected `POST /api/knowledge/monitor` endpoint claims up to five due records and rechecks their titles against web search. New source snippets are saved as unverified records; existing records are not overwritten or auto-approved. Failed checks receive bounded exponential retry scheduling.

The Knowledge Manager also provides a manual **Run due source checks** action. For daily automation, the repository workflow `.github/workflows/knowledge-source-monitor.yml` runs at 03:17 UTC and can also be started manually from GitHub Actions. Configure these repository Actions secrets:

- `VEER_CLOUD_API_URL`: the deployed VEER server base URL (for example, your HTTPS deployment origin; no trailing slash required).
- `VEER_CLOUD_API_TOKEN`: the same bearer token configured as `VEER_CLOUD_API_TOKEN` on the server.

The workflow does not contain API credentials. Monitoring requires the server deployment, database, web-search availability, and both GitHub secrets. Scheduled workflows can be delayed by GitHub; use the manual run or Knowledge Manager button for an immediate check. Each run checks at most five due records.

## Step 24 — Knowledge monitoring failure alerts

The daily source-monitor workflow now checks the HTTP result and per-record statuses. If the endpoint is unreachable, returns a non-2xx response, or reports any `retry_scheduled` item, the workflow creates one open GitHub issue titled **VEER knowledge source monitoring needs attention** or comments on the existing open issue. The workflow remains failed so the run is visible in Actions. Resolve the issue and close it after fixing the cause.

Required repository Actions secrets remain `VEER_CLOUD_API_URL` (deployed VEER server base URL) and `VEER_CLOUD_API_TOKEN` (server bearer token). The API token is passed only as an Authorization header and is not printed in logs. Only the source-monitor workflow is scheduled; the older duplicate refresh workflow was removed to prevent competing cron runs.

## Step 24 — Smart knowledge ranking

VEER now ranks saved knowledge candidates using query-token overlap (title matches weighted more than body matches), freshness, and human-review status. Rejected records are excluded; verified records receive a modest review-status boost but are never treated as guaranteed truth. Up to 30 database candidates are evaluated and the top 8 are passed into chat context. The displayed relevance bands and numeric scores are retrieval heuristics, not factual-confidence or truth scores. Live web snippets remain separate and are not silently promoted to verified knowledge.


## Step 24 — Knowledge backup and restore

The protected `GET /api/knowledge/backup?offset=0&limit=500` endpoint exports knowledge records in pages of up to 500. The Connections → Knowledge Manager UI downloads all pages into one versioned JSON backup. The file includes source details, creation dates, and the current human-review status; it does not contain provider API keys or server secrets.

Use **Restore from JSON backup** to import a version 1 VEER backup. Restore validates record fields, accepts only HTTP(S) source URLs and the three supported review statuses, and processes at most 500 records per API request. Existing records are never overwritten or deleted; matching content hashes are skipped. Imported review statuses are preserved from the backup, so only restore a file you trust. The backup and restore endpoints require the VEER cloud bearer token and a configured database. Keep backup files private.


## Step 25 — Backup restore hash integrity

Backup restore now uses the same canonical SHA-256 content-hash function as normal knowledge saves. This ensures a record already present in VEER is recognized as a duplicate during restore rather than being inserted again because of a hash-format mismatch. The helper is covered by a unit test for stable hashes and source-URL differences. Restore remains additive; it does not overwrite or delete existing records.


## Step 25 — Restore preview and import safety

The Knowledge Manager now previews a selected JSON backup before importing it. The UI validates the backup in batches of 500 records, displays valid/invalid counts and review-status totals, and requires an explicit **Confirm restore** action. Cancelling the preview makes no database changes. Files larger than 10 MB or containing more than 10,000 records are rejected by the UI to avoid oversized mobile imports. The preview checks field shape and safe HTTP(S) URLs; it cannot establish factual accuracy or guarantee that a record is not already present. Restore remains additive and skips existing content hashes without overwriting them.


## Step 26 — Backup checksum integrity

New knowledge backup exports include a SHA-256 checksum calculated over the serialized records. Before restore preview, VEER recalculates and compares the checksum; a mismatch cancels restore. Older version-1 backups without a checksum remain accepted for compatibility. The checksum detects accidental corruption and changes to the file contents, but is not a digital signature and does not prove authenticity.


## Step 27 — Strict checksum format validation

Restore now rejects checksum metadata unless it declares SHA-256 and provides exactly 64 hexadecimal characters before hashing the backup records. This catches malformed checksum fields early; the checksum is still an integrity check, not an authentication signature. Legacy version-1 files without checksum metadata remain supported.

## Step 28 — Checksum validation regression tests

The browser restore flow now uses a shared checksum-metadata validator, with automated tests for valid SHA-256 digests, uppercase hexadecimal, wrong algorithms, missing or non-object metadata, invalid characters, and digest lengths other than 64 characters. This keeps the format gate independently testable and prevents accidental weakening during future restore changes. The checksum remains an integrity check, not proof of backup authenticity.


## Step 28 — Case-insensitive checksum comparison

Checksum metadata validation accepts hexadecimal digests in either letter case. Restore now compares the computed SHA-256 digest case-insensitively, so a valid uppercase digest is not incorrectly rejected. Unit tests cover lowercase and uppercase matches, mismatches, invalid algorithms, malformed lengths, and invalid metadata types.


## Step 26 — Explicit duplicate relationship management

The Knowledge Manager can now explicitly mark one record as a duplicate of another after comparing both original sources. The database stores this relationship in `duplicate_of`; both records remain stored and no merge or deletion occurs. Records marked as duplicates are excluded from saved-knowledge retrieval and from future duplicate-candidate scans. The action requires the VEER cloud bearer token and a deliberate user click; the chosen canonical record must exist and must not itself be marked as a duplicate. Similarity suggestions never create relationships automatically.


## Step 29 — Server-side backup integrity gate

Before a restore preview can begin, the Knowledge Manager now sends the complete checksum-bearing backup to the authenticated server verification endpoint. The server independently recalculates SHA-256, uses a timing-safe digest comparison, and reports the item count plus field-validity totals. A missing or mismatched checksum blocks the restore flow; a checksum is an integrity check, not proof of authorship or factual accuracy. Legacy files without checksums must be re-exported before restoring through the current UI.

## Step 29 — Server-side backup integrity verification tests

Added server regression tests for valid SHA-256 verification, valid/invalid record counts, corrupted content, missing checksum metadata, unsupported algorithms, malformed digests, non-array input, and the 10,000-record verification limit. The authenticated verification endpoint checks the checksum before the restore preview; checksum validation is an integrity check, not a signature or proof of source authenticity.


## Step 27 — Knowledge backup preserves duplicate relationships

New exports use backup version 2 and include each record's optional `duplicate_of` relationship. Version 1 backups remain accepted. Restore first adds records using the same deterministic content hash as normal knowledge saves, then applies duplicate relationships in a separate pass so canonical records can appear on later backup pages. Only existing, unlinked duplicate records can be linked to existing canonical records that are not themselves duplicates. Self-links, malformed IDs, missing targets, and already-linked records are skipped; records are never merged, overwritten, or deleted. The UI reports how many links were restored or skipped. The backup checksum continues to cover the complete serialized item list, including relationship fields. The checksum detects accidental changes but is not an authenticity signature.


## Step 30 — Restore duplicate and conflict safety

Restore preparation now validates a chunk and removes repeated canonical content hashes before any database insert, reporting those in-file duplicates as skipped. Database inserts use untargeted `ON CONFLICT DO NOTHING`, so either a content-hash conflict or a primary-key collision is skipped instead of aborting the import. Restore remains additive: it never overwrites or deletes existing rows. Automated tests cover repeated records, formatting-normalized duplicates, distinct source URLs, invalid records, and the 500-record request cap. Each 500-record request is still a separate restore unit; the complete multi-request file is not an all-or-nothing transaction.


## Step 28 — Safe duplicate relationship unlink

The Knowledge Manager now lets an administrator explicitly unlink a marked duplicate from its canonical record. The protected `POST /api/knowledge/duplicates/unlink` endpoint requires both IDs and clears the relationship only when the stored pair exactly matches the request. This prevents a stale UI action from clearing a different relationship. The knowledge record is never deleted; after unlinking, it becomes eligible for chat retrieval and duplicate scanning again. Unlinking does not alter verification status or source content.


## Step 31 — Persistent restore audit and recovery history

VEER now creates a persistent `veer_knowledge_restore_audits` table when the knowledge schema is initialized. After a restore completes, the client submits the verified backup SHA-256 digest and aggregate item/link outcomes to a protected audit endpoint. The server validates non-negative safe counters and requires inserted + skipped + invalid to equal the imported item count before writing an audit row. A protected history endpoint returns up to 50 recent audit records; the Knowledge Manager can display the latest 10 with timestamp, audit ID, checksum, and item/link totals. If audit persistence fails after import, the UI explicitly warns that restore completed but its audit was not saved. The audit is an operational record, not a transactional guarantee: if a network interruption occurs during multi-batch restore, some earlier batches may already have been committed.


## Step 32 — Web CI regression fixes

Fixed the hostname normalizer so the `www.` prefix is removed using a literal-dot match, matching the source-diversity test. Also added the existing duplicate-unlink validator to the server test imports so the unlink regression test can execute instead of failing with an undefined identifier. This step addresses the two failures found in the Web CI test log; rerun status is tracked separately and is not assumed to pass.


## Step 33 — Duplicate relationship restore preview

The Knowledge Manager restore preview now counts duplicate relationships in the selected backup before import: structurally valid links, malformed or self-links, and links whose canonical target is absent from the backup file. These are file-level checks only. During restore the server still checks database state and may skip links whose records already exist, are already linked, or whose target is not a canonical record. No relationship is changed during preview.


## Step 34 — Resumable backup restore batches

The Knowledge Manager now shows progress while restoring 500-record batches and duplicate-link batches. If a request fails after earlier batches were committed, the selected backup and preview remain available and the UI explains how to retry. Restore is idempotent at the record level: stable content-derived IDs and conflict-safe inserts cause records from already-completed batches to be skipped on retry rather than duplicated or overwritten. Duplicate-link updates only fill an empty relationship, so retrying completed link batches does not replace existing links. This is a safe retry workflow, not a transactional all-or-nothing restore; audit counts describe the successful retry attempt and may count previously inserted rows as skipped.

## Step 35 — Defensive duplicate-link restore filtering

Duplicate relationships are now collected by a shared, independently tested client helper before restore requests are sent. It rejects malformed record IDs, missing canonical IDs, non-record values, and self-links even when the same ID differs only by letter case. Valid relationships retain their original IDs and are still checked against database state by the protected server endpoint. This avoids sending structurally invalid link rows while keeping restore additive and retry-safe.


## Step 35 — Backup export manifest and pagination integrity

New version-2 exports include a manifest with the item count, duplicate-link count, and declared SHA-256 algorithm. The checksum continues to cover the complete serialized item array, including duplicate relationship fields. During export, the client checks each page's format, version, offset, total, page size, and continuation flag; it also verifies the final record count and rejects malformed or repeated record IDs before creating a file. During restore verification, the server independently checks the checksum and, when present, validates manifest counts against the actual items and duplicate-link fields. Older version-2 backups without a manifest remain accepted. These checks detect common truncation, pagination, and metadata errors; they do not provide a database snapshot transaction, prove backup authenticity, or guarantee factual accuracy.

### Step 29 — Duplicate relationship safety

- Duplicate records that already act as canonical parents cannot themselves be marked as duplicates, preventing relationship chains and cycles.
- Both manual marking and backup relationship restore enforce this rule in the database update, not only in the UI.
- Knowledge Manager can explicitly reload the saved duplicate relationship list after reopening the panel.
- Unlinking remains conditional on the exact duplicate/canonical pair; it clears only that relationship and keeps the record.
- The transition rule has a regression test. Database-backed behavior still requires a configured Neon database and runtime verification.


## Step 37 — Resumable restore batch checkpoints

Restore now stores a checkpoint after each successfully imported 500-record item batch and each duplicate-link batch. Checkpoints are keyed by the complete backup SHA-256, batch type, and batch index. If the app is interrupted, selecting the same backup again loads those checkpoints and skips completed batches while continuing the remaining work. A batch is only marked complete after its database operation and checkpoint write both succeed; if checkpoint writing fails after import, retrying is safe because record insertion and duplicate linking are idempotent. This is resumability at batch boundaries, not a single all-or-nothing transaction. Checkpoint history is tied to the exact backup checksum; changing the file creates a separate restore run.

## Step 36 — Knowledge backup manifest

New knowledge backup exports include a manifest with the total item count, duplicate-link count, and checksum algorithm alongside the SHA-256 checksum. The manifest makes backup contents easier to inspect and supports completeness checks.

## Step 37 — Server-side manifest verification

The authenticated backup verification endpoint now validates manifest metadata against the actual item list and checksum before allowing restore preview. The server independently verifies the exported record count and duplicate-link count rather than trusting client-supplied totals.

## Step 38 — Complete backup pagination and manifest regression tests

Backup export validates that every expected page is retrieved and that exported record IDs are complete before creating the file. Regression tests cover manifest count mismatches and integrity validation so incomplete pagination or altered metadata cannot silently produce a trusted backup.

## Step 39 — Persistent per-batch restore checkpoints

Restore batches can now be recorded persistently by backup checksum, batch type, and batch index, with aggregate inserted/skipped/invalid/linked counters. The database uniqueness key prevents duplicate checkpoint rows for the same backup batch and supports recovery inspection after interrupted multi-batch restores.

## Step 40 — Protected restore checkpoint APIs

Added authenticated endpoints to save an individual restore checkpoint and retrieve checkpoints for a validated SHA-256 backup checksum. Both endpoints require the VEER cloud bearer token; malformed checksums and unauthenticated requests are rejected.

## Step 41 — Restore checkpoint validation and idempotency hardening

Protected restore checkpoint writes now validate unknown request bodies as objects, normalize SHA-256 checksums, constrain batch indexes, and require all counters to be non-negative safe integers. Item and link checkpoint counters are checked against their respective allowed fields. Repeating an identical checkpoint is idempotent; attempting to reuse the same checksum/kind/batch identity with different counts now fails explicitly instead of silently returning a conflicting prior record. Automated tests cover malformed identities, invalid counter values, incompatible totals, and checksum normalization.


## Step 36 — Server-enforced restore batch integrity

Each knowledge-record batch and duplicate-link batch now carries its own SHA-256 checksum. The protected server restore endpoints verify the checksum before calling database restore functions, so direct API callers cannot bypass the client-side preview/integrity checks by posting unchecked batches. The client computes checksums over the exact serialized batch payload. This detects accidental or in-transit payload changes; it is not a digital signature or proof of backup origin, and it does not replace the whole-file checksum and manifest verification performed before restore.

## Step 42 — Restore resume progress summary

The protected restore progress endpoint combines the saved checkpoints with the expected item and duplicate-link batch counts from the selected backup. It reports completed and remaining batches plus checkpointed insert/skip/link totals. Out-of-range, duplicate, malformed, or incomplete checkpoint rows are ignored in the summary; the restore flow still uses exact checksum and batch identities and safely reprocesses any batch without a valid checkpoint. This is an operational progress estimate, not proof that the database is a full snapshot of the backup.


## Step 43 — Restore checkpoints bound to exact batch content

Persistent restore checkpoints now store a SHA-256 checksum for each item or duplicate-link batch, in addition to the whole-backup checksum and batch index. The resume flow recomputes each batch digest and skips a batch only when its saved digest matches the exact current payload. The server requires the digest when saving a checkpoint and rejects reuse of an existing batch identity with a different digest or counters. Older checkpoints without a batch digest are not trusted for skipping: the batch is safely reprocessed, then its legacy checkpoint is upgraded with the digest. This prevents a stale or mismatched checkpoint from being treated as proof that different batch content was restored.


## Step 44 — Restore progress checkpoint integrity

The restore progress summary now counts a saved batch only when its per-batch SHA-256 digest is present and well-formed, its counters are actual non-negative safe integers, and its counters match the batch type. Item checkpoints cannot include link counts; link checkpoints cannot include item-only counts. Invalid or legacy-incomplete rows remain visible in checkpoint storage but are excluded from the progress estimate. The restore UI independently compares each saved digest with the exact current batch before skipping it. This keeps the progress display consistent with the stricter resume decision; it does not prove that the database contains a complete snapshot.


## Step 45 — Restore audit reconciled with completed checkpoints

The server no longer accepts a restore audit solely because client-submitted item totals add up. Before writing the audit, it loads the saved checkpoints for that backup and verifies that every expected item and duplicate-link batch has a valid content checksum and compatible counters. The aggregate inserted, skipped, invalid, and linked totals must match the audit payload. The client now supplies expected batch counts so an incomplete restore cannot be recorded as a completed audit. This is checkpoint reconciliation, not a database-wide snapshot or proof that external database state has not changed.


## Step 46 — Accurate duplicate-link restore audit counts

Backup preview now classifies duplicate relationships with one shared helper, separating malformed/self links from relationships whose canonical target is missing. Restore audit records include both categories in the invalid-link total instead of always reporting zero. Automated client-library tests cover valid, malformed, self-referential, missing-target, and empty inputs.

## Step 47 — Restore audit history verification

Restore audit rows now retain the expected item and duplicate-link batch counts used during checkpoint reconciliation. Loading audit history rechecks each saved audit against the exact checksum's persisted content-verified checkpoints and labels it Verified or Mismatch. Audits created before the batch-count columns existed are shown as Legacy · unverified rather than being incorrectly treated as valid or corrupt. The Knowledge Manager displays the verification result and reason. This checks audit/checkpoint consistency; it does not prove that the live database is a complete backup snapshot or that restored knowledge is factually correct.
## Step 48 — Restore audit integrity fingerprints
New restore audit records store a SHA-256 integrity fingerprint over the audit ID, backup checksum, all item/link counters, and expected batch counts. Audit history recomputes the fingerprint before checkpoint comparison and reports tampered records separately; pre-existing records without fingerprints remain legacy-unverified. This is tamper-evident for accidental or unsophisticated field edits, not a cryptographic trust boundary: an actor with direct database write access could alter both fields and the unkeyed digest. A keyed HMAC with a separately managed server secret is required for protection against a privileged database writer.
