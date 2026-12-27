package dev.flipside;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What an item looks like, from Hypixel's item list. No Minecraft code.
 * item is the vanilla item, model a model from Hypixel's resource pack or null, skin the texture of a head or null.
 */
record Look(String item, String model, String skin, boolean glows) {
	static final Look BOOK = new Look("enchanted_book", null, null, false);

	// the list uses item names from 1.8. These are the ones that are called something else today, with :durability
	private static final Map<String, String> RENAMED = new HashMap<>();

	static {
		String names = """
				SKULL_ITEM:3 player_head, CARROT_ITEM carrot, POTATO_ITEM potato, EXP_BOTTLE experience_bottle, SULPHUR gunpowder,
				PORK porkchop, GRILLED_PORK cooked_porkchop, RAW_BEEF beef, RAW_CHICKEN chicken, CARROT_STICK carrot_on_a_stick,
				LOG oak_log, LOG:1 spruce_log, LOG:2 birch_log, LOG:3 jungle_log, LOG_2 acacia_log, LOG_2:1 dark_oak_log,
				WATER_LILY lily_pad, LEASH lead, MELON melon_slice, MELON_BLOCK melon, SPECKLED_MELON glistering_melon_slice,
				FIREWORK firework_rocket, TRAP_DOOR oak_trapdoor, MYCEL mycelium, NETHER_STALK nether_wart, SEEDS wheat_seeds,
				HUGE_MUSHROOM_1 brown_mushroom_block, HUGE_MUSHROOM_2 red_mushroom_block, WOOL white_wool, WEB cobweb,
				RED_ROSE poppy, RED_ROSE:1 blue_orchid, YELLOW_FLOWER dandelion, DOUBLE_PLANT sunflower, DOUBLE_PLANT:1 lilac,
				DOUBLE_PLANT:2 tall_grass, DOUBLE_PLANT:3 large_fern, DOUBLE_PLANT:4 rose_bush, DOUBLE_PLANT:5 peony,
				RAW_FISH cod, RAW_FISH:1 salmon, RAW_FISH:2 tropical_fish, RAW_FISH:3 pufferfish, COOKED_FISH cooked_cod,
				COOKED_FISH:1 cooked_salmon, SAND:1 red_sand, SPONGE:1 wet_sponge, COAL:1 charcoal, ENDER_STONE end_stone,
				SNOW_BALL snowball, REDSTONE_LAMP_OFF redstone_lamp, IRON_PLATE heavy_weighted_pressure_plate,
				COMMAND command_block, MONSTER_EGG villager_spawn_egg, EYE_OF_ENDER ender_eye, NETHER_BRICK_ITEM nether_brick,
				INK_SACK ink_sac, INK_SACK:1 red_dye, INK_SACK:2 green_dye, INK_SACK:3 cocoa_beans, INK_SACK:4 lapis_lazuli,
				INK_SACK:5 purple_dye, INK_SACK:6 cyan_dye, INK_SACK:7 light_gray_dye, INK_SACK:8 gray_dye, INK_SACK:9 pink_dye,
				INK_SACK:10 lime_dye, INK_SACK:11 yellow_dye, INK_SACK:12 light_blue_dye, INK_SACK:13 magenta_dye,
				INK_SACK:14 orange_dye, INK_SACK:15 bone_meal""";
		for (String pair : names.split(",\\s*")) RENAMED.put(pair.split(" ")[0], pair.split(" ")[1]);
	}

	/** Shards, essences and other items missing from Hypixel's list, see tools/make_icons.py. */
	static Map<String, Look> bundled() throws IOException {
		Map<String, Look> out = new HashMap<>();
		try (Reader in = new InputStreamReader(Look.class.getResourceAsStream("/flipside-icons.json"), StandardCharsets.UTF_8)) {
			for (var e : JsonParser.parseReader(in).getAsJsonObject().entrySet()) {
				String icon = e.getValue().getAsString();
				out.put(e.getKey(), icon.startsWith("minecraft:") ? new Look(icon.substring(10), null, null, false) : new Look("player_head", null, skin(icon), false));
			}
		}
		return out;
	}

	/** The form in which Minecraft keeps a head's texture. */
	private static String skin(String hash) {
		String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}";
		return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	static Look of(JsonObject item) {
		if (!item.has("material")) return null;
		String material = item.get("material").getAsString();
		int durability = item.has("durability") ? item.get("durability").getAsInt() : 0;
		String now = RENAMED.getOrDefault(material + ":" + durability, RENAMED.getOrDefault(material, material.toLowerCase(Locale.ROOT)));
		return new Look(now, item.has("item_model") ? item.get("item_model").getAsString() : null,
				item.has("skin") ? item.getAsJsonObject("skin").get("value").getAsString() : null,
				item.has("glowing") && item.get("glowing").getAsBoolean());
	}
}
