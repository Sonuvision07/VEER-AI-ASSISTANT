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
