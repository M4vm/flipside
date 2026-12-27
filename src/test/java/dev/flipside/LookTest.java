package dev.flipside;
import com.google.gson.*;
public class LookTest {
	static void check(boolean b, String what) { if (!b) throw new AssertionError(what); }
	static Look look(String json) { return Look.of(JsonParser.parseString(json).getAsJsonObject()); }
	public static void main(String[] a) throws Exception {
		check(look("{\"material\":\"COAL\",\"glowing\":true}").equals(new Look("coal", null, null, true)), "same name today, glowing");
		check(look("{\"material\":\"COAL\",\"durability\":1}").item().equals("charcoal"), "durability picks the item");
		check(look("{\"material\":\"INK_SACK\",\"durability\":4}").item().equals("lapis_lazuli") && look("{\"material\":\"INK_SACK\"}").item().equals("ink_sac"), "dyes");
		check(look("{\"material\":\"PAPER\",\"durability\":1}").item().equals("paper"), "unknown durability is ignored");
		check(look("{\"material\":\"SKULL_ITEM\",\"durability\":3,\"skin\":{\"value\":\"abc\",\"signature\":\"x\"}}").equals(new Look("player_head", null, "abc", false)), "head");
		check(look("{\"material\":\"PAPER\",\"item_model\":\"hypixel_skyblock:item/x\"}").model().equals("hypixel_skyblock:item/x"), "model");
		check(look("{\"id\":\"X\"}") == null, "no material, no icon");
		check(Flips.look("ENCHANTMENT_SHARPNESS_6") == Look.BOOK && Flips.look("SHARD_ANT") == null, "books, and unknown items stay empty");
		var bundled = Look.bundled();
		String skin = new String(java.util.Base64.getDecoder().decode(bundled.get("SHARD_QUEEN_BEE").skin()));
		check(JsonParser.parseString(skin).getAsJsonObject().getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString().matches("http://textures.minecraft.net/texture/[0-9a-f]{50,64}"), skin);
		check(bundled.get("SHARD_OBSIDIAN_DEFENDER").equals(new Look("obsidian", null, null, false)) && bundled.containsKey("ESSENCE_DRAGON") && bundled.size() > 390, "shards and essences");
		System.out.println("all look tests passed");
	}
}
