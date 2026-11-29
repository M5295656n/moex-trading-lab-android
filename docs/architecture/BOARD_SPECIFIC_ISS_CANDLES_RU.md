# Board-specific MOEX ISS candle requests

MOEX instruments are stored in Room with their market and BOARDID. Candle requests now use the matching board-specific ISS route whenever BOARDID is known:

`/iss/engines/{engine}/markets/{market}/boards/{board}/securities/{security}/candles`

This prevents chart requests from silently switching to a market-wide route while the local instrument identity is keyed by a specific board. If BOARDID is genuinely absent, the repository retains the market-level endpoint as a documented fallback.

The matching `candleBordersEndpoint` builder points to the board's `/candleborders` route. This endpoint reports available candle-history ranges by interval and is the next integration point for per-instrument timeframe availability.

Board identifiers are validated before they are inserted into the path. No URL is assembled from unchecked identifiers.

References:
- MOEX ISS Developer Manual: candle and candleborders resources; board and security identifiers are actual trading-system identifiers.
- MOEX ISS board-specific candleborders route: `/engines/{engine}/markets/{market}/boards/{board}/securities/{security}/candleborders`.
