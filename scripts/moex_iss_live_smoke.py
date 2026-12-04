#!/usr/bin/env python3
"""Informational live smoke test for public MOEX ISS candle endpoints.

This probe never supplies fixture data to the app and never blocks CI: it records
what the public ISS endpoints return for one share, one listed futures contract,
and the IMOEX index. HTTP/API failures remain visible in the Actions log.
"""
from __future__ import annotations

import json
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import date, timedelta

BASE = "https://iss.moex.com/iss/"
HEADERS = {
    "Accept": "application/json",
    "User-Agent": "MOEX-Trading-Lab-ISS-Smoke/1.0",
}
INTERVALS = (31, 7, 24, 60, 10)


def request_json(endpoint: str, params: dict[str, str] | None = None):
    query = {"iss.meta": "off", "iss.json": "extended"}
    if params:
        query.update(params)
    url = BASE + endpoint.lstrip("/") + ".json?" + urllib.parse.urlencode(query)
    req = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(req, timeout=25) as response:
        return json.loads(response.read().decode("utf-8"))


def table_rows(payload, table_name: str):
    candidates = []
    if isinstance(payload, list):
        candidates = [item for item in payload if isinstance(item, dict)]
    elif isinstance(payload, dict):
        candidates = [payload]
        if isinstance(payload.get("iss"), dict):
            candidates.insert(0, payload["iss"])
    for candidate in candidates:
        table = candidate.get(table_name)
        if isinstance(table, list):
            return [row for row in table if isinstance(row, dict)]
        if isinstance(table, dict):
            columns = table.get("columns", [])
            data = table.get("data", [])
            return [
                dict(zip(columns, values))
                for values in data
                if isinstance(values, list) and len(values) == len(columns)
            ]
    raise ValueError(f"response has no decodable '{table_name}' table")


def probe_instrument(label: str, engine: str, market: str, board: str, secid: str):
    print(f"\n## {label}: {secid} ({board})")
    base = f"engines/{engine}/markets/{market}/boards/{board}/securities/{secid}"
    outcomes = []
    try:
        borders = table_rows(request_json(base + "/candleborders"), "borders")
        ranges = []
        for row in borders:
            interval = row.get("interval")
            if interval is not None:
                ranges.append(f"{interval}:{row.get('begin')}..{row.get('end')}")
        print("candleborders: " + (", ".join(ranges) if ranges else "HTTP 200, пустая таблица"))
        outcomes.append(("candleborders", bool(borders)))
    except Exception as exc:
        print(f"candleborders: ERROR {type(exc).__name__}: {exc}")
        outcomes.append(("candleborders", False))

    from_date = (date.today() - timedelta(days=90)).isoformat()
    for interval in INTERVALS:
        try:
            rows = table_rows(
                request_json(
                    base + "/candles",
                    {"interval": str(interval), "from": from_date, "limit": "5"},
                ),
                "candles",
            )
            print(f"candles interval={interval}: HTTP 200, rows={len(rows)}")
            outcomes.append((str(interval), True))
        except Exception as exc:
            print(f"candles interval={interval}: ERROR {type(exc).__name__}: {exc}")
            outcomes.append((str(interval), False))
    return outcomes


def discover_instruments(endpoint: str):
    return table_rows(request_json(endpoint), "securities")


def main():
    all_results = []
    all_results += probe_instrument("Акции", "stock", "shares", "TQBR", "SBER")

    try:
        futures = discover_instruments("engines/futures/markets/forts/securities")
        candidates = [
            row for row in futures
            if str(row.get("BOARDID", "")).upper() == "RFUD" and row.get("SECID")
        ]
        candidates.sort(
            key=lambda row: str(row.get("LASTTRADEDATE") or ""),
            reverse=True,
        )
        if candidates:
            row = candidates[0]
            all_results += probe_instrument(
                "Фьючерсы", "futures", "forts", "RFUD", str(row["SECID"])
            )
        else:
            print("\n## Фьючерсы: не найден контракт BOARDID=RFUD в публичном каталоге")
            all_results.append(("futures-discovery", False))
    except Exception as exc:
        print(f"\n## Фьючерсы: discovery ERROR {type(exc).__name__}: {exc}")
        all_results.append(("futures-discovery", False))

    try:
        indices = discover_instruments("engines/stock/markets/index/securities")
        matches = [
            row for row in indices
            if str(row.get("SECID", "")).upper() == "IMOEX" and row.get("BOARDID")
        ]
        if matches:
            row = matches[0]
            board = str(row["BOARDID"])
            all_results += probe_instrument(
                "Индекс МосБиржи", "stock", "index", board, "IMOEX"
            )
        else:
            print("\n## Индексы: IMOEX с BOARDID не найден в публичном каталоге")
            all_results.append(("index-discovery", False))
    except Exception as exc:
        print(f"\n## Индексы: discovery ERROR {type(exc).__name__}: {exc}")
        all_results.append(("index-discovery", False))

    failed = sum(1 for _, ok in all_results if not ok)
    print(f"\nИТОГ: проверок={len(all_results)}, проблем={failed}.")
    print("Важно: HTTP 200 с пустыми строками означает отсутствие данных в этом ответе, а не доказательство отсутствия истории вообще.")
    return 0 if failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
