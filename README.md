<div align="center">

<h1><img src="docs/images/banner.png" alt="Flipside: a trading terminal for the Hypixel SkyBlock bazaar" width="900"></h1>

Finds good flips, shows the graphs behind them and keeps an eye on your orders.

[![Release](https://img.shields.io/github/v/release/M4vm/flipside?color=5EE6C1&label=release)](https://github.com/M4vm/flipside/releases/latest)
![Minecraft 26.2 and 26.3](https://img.shields.io/badge/Minecraft-26.2%20%7C%2026.3-5EE6C1)
![Fabric](https://img.shields.io/badge/loader-Fabric-FFCC66)
![Java 25](https://img.shields.io/badge/Java-25-A996FF)

[Download](https://github.com/M4vm/flipside/releases/latest) · [Install](#install) · [How to use](#how-to-use) · [Settings](#settings) · [Report a problem](https://github.com/M4vm/flipside/issues)

<img src="docs/images/terminal.png" alt="The Flipside terminal: ranked flips on the left, the price graph and the plan of the open item on the right" width="900">

</div>

> [!IMPORTANT]
> Flipside never places, claims or cancels orders, never clicks in menus and never fills in prices. It can copy a number when you click a button, pasting it is up to you. One click of yours sends at most one command.
> Hypixel does not approve mods, so **you use it at your own risk**.

## Features

**Find flips**
- Ranks bazaar flips by coins per hour, using live prices, real trade volume, tax and how risky the price is
- Tabs for bazaar, NPC and craft flips, a search for every bazaar item, and favorites
- Craft flips include combining enchanted books, and crafting an ingredient yourself when that is cheaper
- Works out the quantity, fill time and profit from your purse
- Shows the competition for each flip: how often the best price gets beaten
- Warns about prices that look inflated and margins that are unusually wide

**Understand the price**
- Graphs of the sell offer and buy order price for 1 hour, 1 day, 1 week and 1 month, and one for the margin after tax
- An 80% price range for the next hour or the next 24 hours, fitted and tested on past prices of over 100 items
- Shows how an item usually moves under the current mayor, when past terms show a clear pattern

**Place orders faster**
- A panel next to an item's bazaar menu shows the prices for a new order, the profit and the usual price
- Next to a bazaar search it lists your last 5 searches, one click searches again
- Your favorite items stand right of the bazaar's menus, with prices when you point at one. Add an item with the star in the panel or the terminal
- Copy buttons for the price and the amount. You paste them into the sign yourself with Ctrl+V
- Next to an order's options it shows how many items are still missing and the new price, for when you place the order again. For a filled buy order it shows the sell price and the profit
- A shopping list for craft flips next to the bazaar search: every ingredient with its amount, one click searches for it, and what you ordered is ticked off

**Follow your orders**
- Shows how much of each order has traded, read from the bazaar's public order book
- Tells you with a sound when you are outbid, and whether it is better to wait or to move the order: how long waiting takes and what moving costs
- Plays another sound when an order is filled
- Price alerts: tells you with a sound and a chat line when an item's sell offer or buy order reaches your price
- Shows your orders on screen while you play
- Tracks your real profit after tax, per day and per item
- Keeps orders, stock and profit apart for each of your SkyBlock profiles, and changes by itself when you switch
- Lists what you bought and still have: what you paid, what it is worth now, and what is not on sale yet
- Learns how fast your own orders fill and uses that for its estimates

**Make it yours**
- A settings menu for flip filters, hidden items, alert sounds, accent colors, the window size and more
- Three looks for the bazaar's own menus: `Terminal`, `Cards` and `Glass`. Buttons stay where they are, favorites get a star, and your orders show how much has traded. You can keep Minecraft's own look too

**Cleaner chat**
- Replaces the bazaar messages with one short line each. Point at a line for the details, click it for the graph

<div align="center">
<img src="docs/images/chat.png" alt="Bazaar chat lines with item icons" width="620">
<img src="docs/images/hover.png" alt="Details shown when pointing at a chat line" width="190">
<br><br>
<img src="docs/images/profit.png" alt="The profit page with a bar for each day" width="760">
<br>
<sub>The orders and profits in these pictures are made up.</sub>
</div>

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) for **Minecraft 26.2** or **26.3**.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) for the same Minecraft version.
3. Download the Flipside jar for your Minecraft version from the [latest release](https://github.com/M4vm/flipside/releases/latest). The version is at the end of its name, like `+26.2`.
4. Put both jars into your `mods` folder and start the game.

The mod runs on Minecraft 26.2 and 26.3, each with its own jar, and needs Java 25. Opening items with `/bz` needs an active Booster Cookie.

## How to use

Press **B** on SkyBlock, or type `/flips`. You can change the key under *Options > Controls > Key Binds > Flipside*.

1. Pick a flip on the left. The box below the graph shows the prices, quantity, fill time and profit. The competition is above the graph.
2. Click **Open in bazaar**. The mod searches for the item and frames it in the results. You click it and place the order yourself.
   The panel on the left has copy buttons for the price and the amount. The one the menu asks for is highlighted.
3. If you get outbid, click **Orders** in the popup or the chat line to open your bazaar orders. Click the order there, and the panel has the missing amount and the new price to copy before you cancel it.

**Price alerts:** open an item, click the `Alerts` tab, choose sell offer or buy order and type a price like `1,250` or `1.2m`. The mod compares prices every 30 seconds while the game runs and you are in a world. Each alert tells you once, `Again` in the list turns it back on. One that was reached while you were away comes when you are back, if the price is still past it.

Press **B**, **E** or **Esc** to close the terminal.

> [!TIP]
> Open your bazaar orders once in a while. The mod reads there exactly how much of each order has traded, and picks up orders it hasn't seen.

### Commands

| Command | What it does |
| --- | --- |
| `/flips` | Opens the terminal |
| `/flips 25` | Plans with 25 million coins instead of your purse, until you restart |
| `/flips purse` | Plans with your purse again |
| `/flips npc`, `/flips craft` | Opens the NPC or craft tab |
| `/flips item <name>` | Opens the terminal with that item |
| `/flips profit` | Shows what your flips really earned |
| `/flips stock` | Shows what you bought and haven't sold yet |
| `/flips alerts` | Opens your price alerts |
| `/flips orders` | Lists your watched orders, used slots and the daily limit |
| `/flips manage` | Opens your bazaar orders |
| `/flips mayor` | Shows the leading candidate and how prices moved in their past terms, during an election |
| `/flips chat` | Switches the mod's chat lines off or on |
| `/flips clear` | Forgets all watched orders |

<details>
<summary><b>What the terminal shows</b></summary>
<br>

| You see | It means |
| --- | --- |
| **Quantity** | Your purse divided by the item's price, at most what fits in one order. Check the fill time next to it: all your coins in a slow item can take days |
| **inflated?** | The price is far above normal. A warning, not proof |
| **wide gap** | The difference between buying and selling is unusually large and may shrink. Marked flips count half in the ranking |
| **24 h (80%)** | About 80% of past prices ended inside this range, and half of them in its darker part. Odds, not a promise |
| **You buy, You sell, Paid, Alert** | Your own prices and price alerts as lines in the graph |
| Bar next to an order | How much of it has traded. Exact while you are alone at your price. If others share it, at least this much, and it can lag behind. Starts about 90 seconds after you place the order |
| **Craft first** | Ingredients that are cheaper to craft than to buy. The list above it has what to buy |
| **Best, Outbid, Claim, Expired** | The state of your order |
| **Matched** | Nobody has a better price, but someone else has the same one. Point at the order in *My orders* for how many items they have |
| Three small bars, **Outbid** above the graph | The competition: how often someone beats the best price. Low is less than 15 times an hour, high (gold) is 40 or more. It starts as a guess from the coins that trade and gets better during the first 5 minutes the terminal is open |
| **Better wait, Better move** | For an outbid order. Moving means cancelling it and placing it again at the best price. It compares what that costs with what your coins could earn while you wait. The time is when about half of such orders are first again. Point at the order for the numbers |
| **2nd** | Only your own other order is better, so you are not outbid |
| Gold or white dot at **My orders** | An order is outbid or expired, or one is ready to claim |
| White dot at **Alerts** | A price alert was reached since you last looked |

- Point at a flip in the list for its competition, small graph, price change and star, at a gold warning next to the price for the reasons, and at the mayor for the election votes.
- `Next 24 h` above the graph switches to the next hour, and then turns the range off. *Settings > Look* changes how it is drawn: `Brackets`, `Bar`, `Lines` or `Shaded`.
- `On screen` in *My orders* hides or shows the order list in the top left corner while you play.
- Some icons only look right while Hypixel's resource pack is loaded.

</details>

## Settings

Click the gear in the top right of the terminal. Changes count at once.

Everything is saved in `config/flipside.properties`, created on the first start:

| Setting | Default | What it does |
| --- | --- | --- |
| `budget` | `purse` | `purse` plans with your purse, `coins` always uses the number below |
| `coins` | `10000000` | Coins to plan with when the purse isn't used |
| `keep` | `0` | Coins in your purse that the quantity leaves alone |
| `slots` | `14` | How many order slots you have |
| `tax` | `0.0125` | Your bazaar tax. The mod corrects it from your sell offers. The Derpy tax is added automatically |
| `maxHours` | `1` | The ranking counts what trades within this many hours |
| `minHourly` | `100` | Leaves out items that trade less than this per hour. Doesn't count for enchanted books in the craft tab |
| `risk` | `1.0` | How strongly jumpy prices lower an item's rank |
| `maxZ` | `3.0` | Leaves out items priced too far above their usual price. Higher allows more |
| `share` | `0.1` | The share of trades your orders are expected to get, until the mod has learned it |
| `top` | `10` | How many flips each tab lists, up to 50. More than 12 makes the first scan longer: about 70 s for 20 and 100 s for 30 |
| `minProfit`, `minPrice`, `maxPrice` | `0` | Only show flips that earn at least this with all your coins, and items in this price range. `0` is no limit |
| `hidden` | | Items that never show up in the flips |
| `alertSound`, `alertTone`, `alertVolume` | `true`, `bell`, `100` | The sound when you are outbid or a price alert is reached: `bell`, `arrow`, `pling`, `chime` or `orb`. The volume also counts for filled orders |
| `filledSound`, `filledTone` | `true`, `chime` | The sound when one of your orders is filled |
| `alertFrom` | `1` | No outbid alert while fewer items than this are at better prices |
| `chat` | `true` | The mod's own bazaar chat lines |
| `panel` | `true` | The panel next to the bazaar's menus: prices with copy buttons, your last searches, or what a craft flip needs |
| `favoritesPanel` | `true` | Your favorite items right of the bazaar's menus |
| `hud`, `hudX`, `hudY` | `true`, `4`, `4` | The order list on screen and its position |
| `firstTab` | `flips` | What the terminal opens with: `flips`, `npc`, `craft` or `favorites` |
| `windowSize` | `90` | How many percent of the game window it covers |
| `bazaarLook` | `terminal` | The look of the bazaar's menus: `terminal`, `cards`, `glass` or `minecraft` (the normal chest) |
| `accent` | `mint` | `mint`, `blue`, `purple`, `orange`, `pink` or `white` |

Your price alerts are saved in `config/flipside-alerts.json` and count for all profiles.

Your orders and profits are saved in `config/flipside-profiles`, with one file each per SkyBlock profile. `flipside-state.json` and `flipside-profit.json` in `config` are from before 0.19.0 or from before you first joined SkyBlock.

Price history and the item list are kept in the `flipside-cache` folder next to `config`, so the terminal loads faster. Old files are deleted automatically. *Settings > Reset > Delete cache* deletes all of them.

## Good to know

- This is an early release. The parts that read chat and the orders menu were mostly tested with recorded and made-up messages, so please [report](https://github.com/M4vm/flipside/issues) anything that looks wrong.
- Flipside is made with AI: most of the code, the logo and the texts were made by [Claude](https://claude.com). [M4vm](https://github.com/M4vm) decides what gets built and tries it on Hypixel.
- Profit only counts items that you both bought and sold on the bazaar while the mod was running.
- Only the orders of the profile you are playing on are watched. The others wait until you switch back.
- Craft flips don't check whether you have unlocked the recipe.
- NPC and craft flips rank lower the more items you have to carry, craft or combine. How long that takes is an estimate.
- The mod loads prices from the Hypixel API and SkyCofl. It only asks for items by their id and never sends your name, purse or orders.

## Build it yourself

You need JDK 25 and an internet connection.

```sh
git clone https://github.com/M4vm/flipside.git
cd flipside
./gradlew build        # Windows: gradlew.bat build
```

The jar ends up in `build/libs/`. The build also runs the offline tests.

`tools/` has two Python scripts that work without the game: `bazaar_flips.py` ranks flips in the terminal, and `bazaar_predict.py` studies prices around events and mayors.

## Credits

- Price history: [SkyCofl](https://sky.coflnet.com/data)
- Live prices, items and elections: [Hypixel API](https://api.hypixel.net/)
- Which enchanted books can be combined, and their names: [Hypixel SkyBlock Wiki](https://hypixelskyblock.minecraft.wiki/)
- Craft recipes and some icons: [NotEnoughUpdates-REPO](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO), MIT, see [`recipes-LICENSE.txt`](src/main/resources/recipes-LICENSE.txt)

## License

[MIT](LICENSE). You can use, change and share it, as long as you keep the copyright notice.

Made by [M4vm](https://github.com/M4vm). Not affiliated with Hypixel, Mojang or Microsoft.
