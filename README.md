# VEER-AI-ASSISTANT
My Personal  veer AI Assistant

## Step 19 — Source comparison and review priority

The protected `GET /api/knowledge/quality` report now includes:
- Cross-source groups for matching normalized titles with at least two distinct source URLs.
- Per-group counts of URLs and distinct content versions, with the source records and links.
- A review queue that places unverified records older than 180 days ahead of newer unverified records.
- Explicit policy text explaining that multiple URLs do not prove independent corroboration or truth, and that age is only a review signal.

Open VEER Connections → Knowledge Manager → Check knowledge quality. The report is advisory; it never automatically verifies, rejects, or deletes knowledge. Access still requires the VEER cloud bearer token and configured database.
