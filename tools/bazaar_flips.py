#!/usr/bin/env python3
"""Rank Hypixel SkyBlock bazaar flips. Read-only: it never touches the game.

History data (used by the price filter) comes from SkyCofl: https://sky.coflnet.com/data
"""
import argparse
import json
import math
import statistics
import time
import urllib.parse
import urllib.request

BAZAAR_URL = "https://api.hypixel.net/v2/skyblock/bazaar"
HISTORY_URL = "https://sky.coflnet.com/api/bazaar/{}/history/week"
MAX_ORDER = 71_680  # stackable items; unstackable ones are capped at 256


def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": "flipside/1.0"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.load(r)


def analyse(pid, product, a):
    # Hypixel's names are reversed: sell_summary = buy orders, buy_summary = sell offers
    bids, asks = product.get("sell_summary"), product.get("buy_summary")
    if not bids or not asks:
        return None
    bid = max(o["pricePerUnit"] for o in bids)
    ask = min(o["pricePerUnit"] for o in asks)
    q = product["quick_status"]
    instant_sells = q["sellMovingWeek"] / 168  # per hour, fills your buy order
    instant_buys = q["buyMovingWeek"] / 168    # per hour, fills your sell offer
    if min(instant_sells, instant_buys) < a.min_hourly:
        return None

    buy_at, sell_at = bid + 0.1, ask - 0.1
    profit = sell_at * (1 - a.tax) - buy_at
    if profit <= 0:
        return None

    hours_per_item = 1 / (a.share * instant_sells) + 1 / (a.share * instant_buys)
    qty = int(min(a.coins / a.slots / buy_at, MAX_ORDER, a.max_hours / hours_per_item))
    if qty < 1:
        return None
    hours = qty * hours_per_item
    return {
        "id": pid, "bid": bid, "ask": ask, "buy_at": buy_at, "sell_at": sell_at,
        "profit": profit, "roi": profit / buy_at, "qty": qty, "hours": hours,
        # an order can't realistically be cycled faster than a few minutes
        "per_hour": profit * qty / max(hours, 0.1),
    }


def add_history(flip, history, a):
    """Add z-score of today's sell offer and a risk-adjusted score."""
    points = sorted(
        (h for h in history if h.get("buy") and h.get("sell")),
        key=lambda h: h["timestamp"],
    )
    if len(points) < 24:
        return False
    asks = [h["buy"] for h in points]  # SkyCofl "buy" = instant-buy price
    median = statistics.median(asks)
    mad = statistics.median(abs(x - median) for x in asks)
    # floor the spread so a flat history doesn't divide by zero
    flip["z"] = (flip["ask"] - median) / max(1.4826 * mad, 0.01 * median)
    returns = [math.log(y / x) for x, y in zip(asks, asks[1:])]
    sigma = statistics.pstdev(returns) / math.sqrt(2)  # 2 h samples -> hourly
    penalty = a.risk * sigma * flip["buy_at"] * math.sqrt(flip["hours"])
    flip["score"] = (flip["profit"] - penalty) * flip["qty"] / max(flip["hours"], 0.1)
    return True


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--coins", type=float, default=10_000_000, help="total budget")
    p.add_argument("--slots", type=int, default=14, help="order slots to split it over")
    p.add_argument("--tax", type=float, default=0.0125, help="0.01 if maxed, x4 under Derpy")
    p.add_argument("--share", type=float, default=0.1, help="fraction of market flow you get")
    p.add_argument("--max-hours", type=float, default=2, help="max time for a full flip")
    p.add_argument("--min-hourly", type=float, default=100, help="min items traded per hour, each side")
    p.add_argument("--risk", type=float, default=1.0, help="volatility penalty (k)")
    p.add_argument("--max-z", type=float, default=3.0, help="reject prices this far above normal")
    p.add_argument("--top", type=int, default=15)
    p.add_argument("--no-history", action="store_true", help="skip the SkyCofl filter")
    p.add_argument("--input", help="read a saved bazaar JSON instead of the live API")
    a = p.parse_args()
    if a.coins <= 0 or a.slots < 1 or a.share <= 0 or a.max_hours <= 0:
        p.error("--coins, --slots, --share and --max-hours must be positive")

    if a.input:
        with open(a.input, encoding="utf-8") as f:
            data = json.load(f)
    else:
        data = fetch(BAZAAR_URL)

    flips = [f for pid, prod in data["products"].items() if (f := analyse(pid, prod, a))]
    flips.sort(key=lambda f: f["per_hour"], reverse=True)

    if not a.no_history:
        checked = []
        for f in flips[: a.top * 3]:
            try:
                hist = fetch(HISTORY_URL.format(urllib.parse.quote(f["id"], safe="")))
                if add_history(f, hist, a) and f["z"] <= a.max_z and f["score"] > 0:
                    checked.append(f)
            except (OSError, ValueError) as e:
                print(f"history failed for {f['id']}: {e}")
            time.sleep(1.1)  # stay under SkyCofl's rate limit
        flips = sorted(checked, key=lambda f: f["score"], reverse=True)

    if not flips:
        print("No flips passed the filters.")
        return
    print(f"{'item':32}{'buy at':>12}{'sell at':>12}{'ROI':>8}{'qty':>8}{'hours':>7}{'coins/h':>12}{'z':>6}")
    for f in flips[: a.top]:
        z = f"{f['z']:.1f}" if "z" in f else "-"
        print(f"{f['id'][:31]:32}{f['buy_at']:12,.1f}{f['sell_at']:12,.1f}{f['roi']:8.1%}"
              f"{f['qty']:8,}{f['hours']:7.2f}{f.get('score', f['per_hour']):12,.0f}{z:>6}")


if __name__ == "__main__":
    main()
