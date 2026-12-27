"""Rebuilds src/main/resources/flipside-icons.json: the look of bazaar items that Hypixel's item list leaves out.

Each is a head texture, or a vanilla item like minecraft:obsidian.
They come from NotEnoughUpdates-REPO (MIT, see recipes-LICENSE.txt). Run it when new shards show up without an icon.
"""
import base64
import json
import re
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

NEU = "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/"
HYPIXEL = "https://api.hypixel.net/v2/"
OUT = Path(__file__).parent.parent / "src/main/resources/flipside-icons.json"


def get(url):
    with urllib.request.urlopen(url, timeout=30) as reply:
        return json.load(reply)


def icon(neu_id):
    """The hash of a head's texture, the name of a vanilla item, or None."""
    try:
        item = get(NEU + "items/" + urllib.parse.quote(neu_id) + ".json")
    except OSError:
        return None
    value = re.search(r'Value:\\?"([A-Za-z0-9+/=]+)', item.get("nbttag", ""))
    if not value:
        model = re.search(r'ItemModel:\\?"(minecraft:[a-z_]+)', item.get("nbttag", ""))
        return model and model.group(1)
    text = base64.b64decode(value.group(1) + "===").decode("utf-8", "replace")
    found = re.search(r"textures\.minecraft\.net/texture/([0-9a-f]+)", text)
    return found and found.group(1)


def main():
    listed = {i["id"] for i in get(HYPIXEL + "resources/skyblock/items")["items"]}
    names = {s["stock"]: s["id"] for s in get(NEU + "constants/bazaarstocks.json")}
    missing = sorted(i for i in get(HYPIXEL + "skyblock/bazaar")["products"]
                     if i not in listed and not i.startswith("ENCHANTMENT_"))
    with ThreadPoolExecutor(12) as pool:
        found = dict(zip(missing, pool.map(lambda i: icon(names.get(i, i)), missing)))
    icons = {i: t for i, t in found.items() if t}
    OUT.write_text(json.dumps(icons, indent=0) + "\n")
    print(len(icons), "icons, without one:", [i for i, t in found.items() if not t])


if __name__ == "__main__":
    main()
