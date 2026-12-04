# Persistent MOEX ISS candle availability

The application can request `/candleborders` for the exact SECID/BOARDID pair and store the response in Room table `candle_borders` (database schema v5).

Each row stores:
- local instrument identity (market + BOARDID + SECID);
- ISS interval code and source-reported `begin` / `end` boundaries;
- source, endpoint and fetch timestamp;
- response status and count of skipped malformed rows.

A successful empty response is stored as a sentinel row with interval 0 and status `EMPTY`; this preserves the fact that the request succeeded without inventing a date range. Invalid and empty responses are distinct. On a network/HTTP/decoder failure, no new snapshot is committed and the previous successful snapshot remains available. A successful new snapshot replaces the previous snapshot atomically so obsolete interval rows cannot remain.

## Mapping to chart timeframes

| Chart timeframe | ISS interval queried |
|---|---:|
| 1M | 31 |
| 1W | 7 |
| 1D | 24 |
| 4h | 60 (source candles aggregated) |
| 1h | 60 |
| 30m | 10 (source candles aggregated) |

The 30m and 4h rows are derived only from complete, contiguous source candles. The availability display explicitly labels 10m and 1h as source intervals for derived series.

Candleborders only describes the source's advertised data range. It does not prove that every candle inside that range exists, that the instrument traded on every date, or that locally downloaded history is complete. Those remain separate checks in the candle loader and quality/freshness pipeline.

Migration 4→5 is additive; existing instruments, candles, coverage and session-listing snapshots are preserved. No destructive migration is used.
