#!/usr/bin/env python3
"""How have bazaar prices moved around SkyBlock events and mayors, and is that pattern predictive?

Price and mayor history: SkyCofl, https://sky.coflnet.com/data
Usage: python bazaar_predict.py ENCHANTED_COAL GREEN_CANDY --years 40 --terms 12
"""
import argparse
import datetime as dt
import json
import statistics
import time
import urllib.parse
import urllib.request
from pathlib import Path

EPOCH = 1_560_275_700          # SkyBlock year 1, Early Spring 1 (unix seconds)
DAY, YEAR = 1200, 446_400      # real seconds
CACHE = Path("bazaar_cache")
# month index (0 = Early Spring), first day, number of days
EVENTS = {
    "Spooky Festival": [(7, 29, 3)],
    "Traveling Zoo": [(3, 1, 3), (9, 1, 3)],
    "Season of Jerry": [(11, 24, 3)],
    "New Year": [(11, 29, 3)],
}
# liquid everyday items used to subtract market-wide movement
BASKET = ["ENCHANTED_COAL", "ENCHANTED_IRON", "ENCHANTED_DIAMOND", "ENCHANTED_SUGAR", "ENCHANTED_COBBLESTONE"]


def fetch(url, keep=True):
    CACHE.mkdir(exist_ok=True)
    file = CACHE / (urllib.parse.quote(url, safe="")[-180:] + ".json")
    if keep and file.exists():
        return json.loads(file.read_text(encoding="utf-8"))
    time.sleep(1.1)  # SkyCofl rate limit
    req = urllib.request.Request(url, headers={"User-Agent": "bazaar-predict/1.0"})
    with urllib.request.urlopen(req, timeout=30) as r:
        data = json.load(r)
    if keep:
        file.write_text(json.dumps(data), encoding="utf-8")
    return data


def iso(t):
    return dt.datetime.fromtimestamp(t, dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def stamp(text):
    d = dt.datetime.fromisoformat(text.replace("Z", "+00:00"))
    return (d if d.tzinfo else d.replace(tzinfo=dt.timezone.utc)).timestamp()


def prices(item, start, end):
    query = urllib.parse.urlencode({"start": iso(start), "end": iso(end)})
    url = f"https://sky.coflnet.com/api/bazaar/{urllib.parse.quote(item, safe='')}/history?{query}"
    try:
        rows = fetch(url, keep=end < time.time())
    except (OSError, ValueError) as e:
        print(f"  (no data for {item} {iso(start)}: {e})")
        return []
    return [(stamp(r["timestamp"]), (r["buy"] + r["sell"]) / 2) for r in rows if r.get("buy") and r.get("sell")]


def change(item, before, after):
    """Median price in the 'after' window relative to the 'before' window."""
    rows = prices(item, before[0], after[1])
    a = [p for t, p in rows if before[0] <= t < before[1]]
    b = [p for t, p in rows if after[0] <= t <= after[1]]
    return statistics.median(b) / statistics.median(a) - 1 if len(a) >= 3 and len(b) >= 2 else None


def adjusted(item, before, after):
    own = change(item, before, after)
    if own is None:
        return None
    market = [c for other in BASKET if other != item and (c := change(other, before, after)) is not None]
    return own - statistics.median(market) if market else own


def summarise(changes, min_cases=8):
    """changes are oldest first. Walk forward: predict each case from the earlier ones only."""
    if not changes:
        return "no data"
    ordered = sorted(changes)
    q = lambda f: ordered[round(f * (len(ordered) - 1))]
    text = f"typical {q(0.5):+.1%}  (middle half {q(0.25):+.1%} to {q(0.75):+.1%}, {len(changes)} cases)"
    tests = [(statistics.median(changes[:i]), changes[i]) for i in range(4, len(changes))]
    naive = sum(abs(actual) for _, actual in tests)
    if len(changes) < min_cases:
        return text + "  -> too few cases to trust"
    if naive < 1e-9:
        return text + "  -> no movement to predict"
    skill = 1 - sum(abs(guess - actual) for guess, actual in tests) / naive
    verdict = "worth watching" if skill > 0.05 else "no better than guessing 'no change'"
    return text + f"  -> skill {skill:+.0%}: {verdict}"


def event_changes(item, slots, years):
    now = time.time()
    current = int((now - EPOCH) // YEAR) + 1
    found = []
    for year in range(current - years, current + 1):
        for month, day, length in slots:
            start = EPOCH + (year - 1) * YEAR + (month * 31 + day - 1) * DAY
            end = start + length * DAY
            if end + 4 * 3600 > now:
                continue
            c = adjusted(item, (start - 24 * 3600, start), (start, end + 4 * 3600))
            if c is not None:
                found.append(c)
    return found


def next_start(slots):
    now = time.time()
    year = int((now - EPOCH) // YEAR)
    return min(t for y in (year, year + 1) for month, day, _ in slots
               if (t := EPOCH + y * YEAR + (month * 31 + day - 1) * DAY) > now)


def leader():
    data = fetch("https://api.hypixel.net/v2/resources/skyblock/election", keep=False)
    candidates = (data.get("current") or {}).get("candidates") or []
    if not candidates:
        return None
    total = sum(c.get("votes", 0) for c in candidates) or 1
    best = max(candidates, key=lambda c: c.get("votes", 0))
    return best["name"], {p["name"] for p in best.get("perks", [])}, best.get("votes", 0) / total


def mayor_terms(name, perks, count):
    now = time.time()
    periods = fetch("https://sky.coflnet.com/api/mayor?" + urllib.parse.urlencode(
        {"from": iso(EPOCH), "to": iso(now)}), keep=False)
    terms = []
    for p in sorted(periods, key=lambda p: p["year"]):
        winner = p.get("winner") or {}
        had = {x["name"] for x in winner.get("perks") or []}
        # election year N takes office on Late Spring 27 of SkyBlock year N+1
        start = EPOCH + p["year"] * YEAR + 88 * DAY
        if winner.get("name") == name and (not perks or had & perks) and start + YEAR < now:
            terms.append(start)
    return terms[-count:]


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("items", nargs="+", help="bazaar product ids, e.g. ENCHANTED_COAL")
    ap.add_argument("--years", type=int, default=40, help="past SkyBlock years to check per event")
    ap.add_argument("--terms", type=int, default=12, help="past terms of the leading candidate")
    ap.add_argument("--mayor", help="analyse this mayor instead of the current vote leader")
    a = ap.parse_args()

    perks = set()
    name = a.mayor
    if not name:
        try:
            found = leader()
            if found:
                name, perks, share = found
                print(f"Vote leader: {name} ({share:.0%} of votes so far). Perks: {', '.join(sorted(perks))}")
            else:
                print("No election is open right now; use --mayor NAME.")
        except (OSError, ValueError) as e:
            print(f"Election data unavailable: {e}")
    terms = []
    if name:
        try:
            terms = mayor_terms(name, perks, a.terms)
        except (OSError, ValueError, KeyError) as e:
            print(f"Mayor history unavailable: {e}")

    print("First run is slow (one request per second); results are cached.\n")
    for item in a.items:
        print(item)
        if name:
            # during the term vs the term before it
            cases = [c for t in terms if (c := adjusted(item, (t - YEAR, t), (t, t + YEAR))) is not None]
            print(f"  Mayor {name}: {summarise(cases)}")
        for event, slots in sorted(EVENTS.items(), key=lambda kv: next_start(kv[1])):
            hours = (next_start(slots) - time.time()) / 3600
            print(f"  {event} (in {hours:.0f} h): {summarise(event_changes(item, slots, a.years))}")
        print()


if __name__ == "__main__":
    main()
