package dev.flipside;
public class ShoppingTest {
	static void check(boolean b, String m) { if (!b) throw new AssertionError(m); }
	static void say(Shopping s, Orders o, String text) { o.onChat(text, 0.01); if (o.event != null) s.seen(o.event, text); }
	public static void main(String[] a) {
		var coal = new Shopping.Item("ENCHANTED_COAL", "Enchanted Coal", 1000); var wood = new Shopping.Item("OAK_LOG", "Oak Log", 80_000);
		var s = new Shopping("Something", java.util.List.of(coal, wood)); var o = new Orders();
		check(!s.done() && s.left("ENCHANTED_COAL") == 1000 && s.left("CLAY") == 0, "start");
		say(s, o, "[Bazaar] Buy Order Setup! 600x Enchanted Coal for 600,000 coins."); check(coal.left() == 400, "ordered: " + coal.left());
		say(s, o, "[Bazaar] Sell Offer Setup! 400x Enchanted Coal for 400,000 coins."); check(coal.left() == 400, "a sell offer is no purchase");
		say(s, o, "[Bazaar] Your Buy Order for 600x Enchanted Coal was filled!");
		say(s, o, "[Bazaar] Claimed 600x Enchanted Coal worth 600,000 coins bought for 1,000 each!"); check(coal.left() == 400, "claiming doesn't count again: " + coal.left());
		say(s, o, "[Bazaar] Bought 400x Enchanted Coal for 440,000 coins!"); check(coal.left() == 0 && !s.done(), "bought at once");
		say(s, o, "[Bazaar] Buy Order Setup! 71,680x Oak Log for 71,680 coins."); check(wood.left() == 8320, "more than one order holds");
		say(s, o, "[Bazaar] Buy Order Setup! 10,000x Oak Log for 20,000 coins."); check(wood.left() == 0 && s.done(), "more than needed");
		say(s, o, "[Bazaar] Claimed 1,680x Oak Log worth 1,680 coins bought for 1 each!");
		say(s, o, "[Bazaar] Cancelled! Refunded 70,000 coins from cancelling Buy Order!"); check(wood.left() == 68_320 && !s.done(), "cancelled, 1,680 were bought: " + wood.left());
		System.out.println("all shopping tests passed");
	}
}
