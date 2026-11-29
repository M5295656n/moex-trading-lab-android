# MOEX ISS candleborders discovery

The candleborders reader requests the exact instrument/board route:
`/iss/engines/{engine}/markets/{market}/boards/{board}/securities/{security}/candleborders`.

It decodes the ISS `borders` table into interval-specific `begin` and `end` ranges. Supported intervals are not inferred from chart labels; the values are taken from the source response.

The result distinguishes three successful-response states:

- `AVAILABLE`: at least one valid interval row was returned.
- `EMPTY`: ISS returned a valid but empty `borders` table.
- `INVALID_RESPONSE`: rows were returned, but none contained a valid positive interval.

HTTP, transport, and JSON/table-decoding errors propagate as errors. They are never converted into `EMPTY`. Invalid rows are counted, duplicate ranges are removed, and null bounds remain null.

This layer only discovers source-reported ranges. It does not claim that every candle inside a range exists, that the instrument traded on every date, or that locally stored history is complete. Those are separate validations. This change does not alter the Room schema or chart rendering; durable per-instrument availability and UI integration are subsequent work.

## Version

1.0.9 / versionCode 10.
