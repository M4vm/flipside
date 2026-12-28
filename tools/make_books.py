"""Rebuilds src/main/resources/books.json: up to which level two equal enchanted books can be combined into the next one,
and the names of the enchantments whose id says something else, like REITERATE for Duplex.

The levels are facts from the sentence "can be combined on an Anvil up to ..." on https://hypixelskyblock.minecraft.wiki.
Enchantments without that sentence are left out, also those that "could be" combined: they are gone from the game. Run it when new enchantments come to the bazaar.

It also checks the list with live prices: a step that is possible never shows a profit from buying and selling at once,
since players would take it. A step the wiki rules out nearly always does. If a step that should be possible shows one, it is printed.
"""
import json
import re
import urllib.parse
import urllib.request
from pathlib import Path

WIKI = "https://hypixelskyblock.minecraft.wiki/api.php?"
BAZAAR = "https://api.hypixel.net/v2/skyblock/bazaar"
OUT = Path(__file__).parent.parent / "src/main/resources/books.json"
ROMAN = {"I": 1, "II": 2, "III": 3, "IV": 4, "V": 5, "VI": 6, "VII": 7, "VIII": 8, "IX": 9, "X": 10}


def get(url):
    request = urllib.request.Request(url, headers={"User-Agent": "flipside-tools"})
    with urllib.request.urlopen(request, timeout=30) as reply:
        return json.load(reply)


def pages():
    for category in ("Enchantments", "Ultimate Enchantments"):
        more = {}
        while more is not None:
            reply = get(WIKI + urllib.parse.urlencode({
                "action": "query", "generator": "categorymembers", "gcmtitle": "Category:" + category, "gcmlimit": 50,
                "prop": "revisions", "rvprop": "content", "rvslots": "main", "format": "json", **more}))
            for page in reply.get("query", {}).get("pages", {}).values():
                if "revisions" in page:
                    yield page["title"], page["revisions"][0]["slots"]["main"]["*"]
            more = reply.get("continue")


def guess(name):
    """The same as Flips.guessName."""
    return " ".join(w.capitalize() for w in name[12:].removeprefix("ULTIMATE_").split("_"))


def base(name):
    return re.sub(r"_\d+$", "", name.upper())


def main():
    products = get(BAZAAR)["products"]
    traded = {m[1] for m in (re.match(r"(ENCHANTMENT_.+)_\d+$", p) for p in products) if m}
    books, names = {}, {}
    for title, text in pages():
        for stats in re.findall(r"EnchantmentBazaarStats\|([^}]*)\}\}", text):
            fields = {k.strip(): v.strip() for k, _, v in (f.partition("=") for f in stats.split("|"))}
            names[base(fields.get("id", ""))] = fields.get("name", title)
        for name in re.findall(r"\|\s*id\s*=\s*(ENCHANTMENT_\w+)", text):
            names.setdefault(base(name), re.sub(r" \(.*", "", title))
        rule = re.search(r"can be combined [oi]n an[^\n]*?Anvil[^\n]*?up to \{\{Ench\|[^}|]*? ([IVX]+)[|}]", text)
        if not rule:
            continue
        ids = re.findall(r"\|\s*id\s*=\s*(ENCHANTMENT_\w+)", text) # the page's own, and one per crop for the turbo books
        for name in map(base, ids):
            if name in traded:
                books[name] = ROMAN[rule[1]]
    for name, highest in books.items():
        for level in range(1, highest):
            low, high = products.get(f"{name}_{level}"), products.get(f"{name}_{level + 1}")
            if not low or not high or not low["buy_summary"] or not high["sell_summary"]:
                continue
            gain = high["sell_summary"][0]["pricePerUnit"] / (2 * low["buy_summary"][0]["pricePerUnit"])
            if gain > 1.02:
                print(f"check {name} {level} to {level + 1}: sells at once for {gain:.2f} times its cost")
    # both kinds of Looting have the same name, and a name can only belong to one item
    other = {n: names[n] for n in sorted(traded & names.keys()) if names[n] != guess(n) and n != "ENCHANTMENT_LOOTING_NEW"}
    OUT.write_text(json.dumps({"combine": dict(sorted(books.items())), "names": other}, indent=1) + "\n")
    print(len(books), "enchantments, left out:", ", ".join(sorted(n[12:] for n in traded - books.keys())))


if __name__ == "__main__":
    main()
