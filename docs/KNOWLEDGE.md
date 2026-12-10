# VEER knowledge and research system

VEER keeps its own **library** on the phone: web pages, search answers, papers and documents, saved as text, so they can be searched, compared and checked **with no internet**. Only saving from the web and refreshing need a connection.

| Need | How |
|---|---|
| Internet research | `library_add from=search` (web search answer) or `from=url` (a page), plus the existing `web_search`, `deep_research`, `read_page` |
| Document reading | `library_add from=document` (txt/md in Documents/VEER), `from=text` for pasted text |
| Paper analysis | `library_paper`: sections, sample sizes, p-values, preprint, missing limitations/funding, strong words |
| Source comparison | `library_compare`: pairs up sentences about the same thing and says where their numbers agree or conflict |
| Fact verification | `library_check` (offline): supported only when **2 separate sources** agree; one source is "only one"; also contradicted, mixed, not found. `verify_fact` still does the live web check |
| Knowledge graph | `library_graph`: names and terms that appear together, which sources mention them, the chain between two |
| Versioning | saving the same link again keeps a new version and tells what changed (the newest 2 keep full text, up to 8 versions are listed) |
| Stale detection | `library_manage stale`: by kind of fact (prices 1 day, news 14, rules and fees 180, general 365, documents 2 years, papers 3 years), by the page's own published date, and a page that says "latest" but only knows old years |
| Offline | everything except `from=url`, `from=search` and `refresh` works with no connection |

## Trust
Each source gets a 0–100 trust number from where it came from (government and journals high, preprints and Wikipedia middle, blogs lower, social media lowest). It says how careful to be, not whether the page is right. Search ranks higher-trust sources slightly higher.

## Storage and privacy
One encrypted file per source in the app's private folder (same key vault as the rest). It is not synced and not in the backup (it can be large and can be fetched again). Up to 200 sources, 40 000 characters each. Pages that look like they hold a password or card number are not saved. Saved text is treated as untrusted: after reading it, VEER needs your approval before writing memory.

## Honest limits
- Comparison, fact check and graph work by words, numbers and capital letters. They find clear conflicts and support; they cannot understand a paraphrase or judge a argument. The graph works best for Latin-script names.
- A "supported" verdict means two saved sources say the same, not that they are true. Both could be copies of one report.
- PDFs can't be read yet (no text extraction on the phone); use pages, text or txt/md.
- Pages that need a login or JavaScript give no text.
- Stale detection is a rule of thumb on the kind of fact; it doesn't look at the world. Refreshing shows what changed.
- Not tested on a real phone or with real pages; tested with unit tests on the rules and the store.
