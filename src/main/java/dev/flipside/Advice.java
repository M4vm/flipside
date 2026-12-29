package dev.flipside;

import java.util.Locale;

/**
 * Whether to wait or to move an order that is outbid. Moving means cancelling it and placing it again at the best price, which the player does. No Minecraft code.
 * hours is how long waiting takes, 0 if nobody knows. price is where the order would go, cost what that takes away from the profit,
 * and profit what is left of it then, for all items that haven't traded. profit is NaN if the cost of the items isn't known.
 */
record Advice(Verdict verdict, boolean buy, double hours, boolean longer, double price, double cost, double profit) {
	/** OPEN: neither is good, or there is too little to tell. */
	enum Verdict { WAIT, MOVE, OPEN }

	private static final double MEASURED = 3; // hours. Longer waits are not known well enough
	private static final double HANDS = 2 / 60.0; // hours it takes to cancel an order and place it again. A guess

	/**
	 * left is what hasn't traded yet. longer: the order book ends before the order's price, so more could be ahead. paid is per item, 0 if not known.
	 * buying and selling are the items per hour that your own orders get.
	 */
	static Advice of(Orders.Order o, int left, boolean longer, Orders.Quote quote, double paid, double tax, double buying, double selling) {
		double hours = waiting(o.buy, o.ahead, o.rate), price = o.buy ? quote.buy() : quote.sell();
		double cost = left * Math.max(0, o.buy ? price - o.price : (o.price - price) * (1 - tax));
		double flip = quote.sell() * (1 - tax) - quote.buy();
		double profit = left * (o.buy ? flip : paid > 0 ? price * (1 - tax) - paid : Double.NaN);
		// an offer that loses coins where it is now doesn't get worse for that reason
		boolean lost = !o.buy && o.price * (1 - tax) <= paid;
		if (hours <= 0 || profit <= 0 && !lost) return new Advice(Verdict.OPEN, o.buy, hours, longer, price, cost, profit);
		// the coins could do another flip of this item in that time
		double round = buying > 0 && selling > 0 ? left / buying + left / selling + Flips.HANDLING : 0;
		double perHour = round > 0 ? Math.max(0, flip) * left / round : 0;
		// a longer wait only counts if the items ahead need it even without new ones
		double sure = Math.min(hours, Math.max(MEASURED, o.ahead / o.rate));
		return new Advice(perHour * (sure - HANDS) > cost ? Verdict.MOVE : Verdict.WAIT, o.buy, hours, longer, price, cost, profit);
	}

	/**
	 * Hours until half of such orders are first in line again, 0 if nobody knows. New orders keep joining in front, so it takes much longer than
	 * the items ahead need by themselves. Measured on 606 items, see "Wait or move" in the notes.
	 */
	static double waiting(boolean buy, long ahead, double rate) {
		if (rate <= 0) return 0;
		double alone = ahead / rate * 60;
		return (buy ? 1 + 3 * alone : 2 + 5 * alone) / 60;
	}

	/** Like "about 12 min". */
	String time() {
		return hours <= 0 ? "unknown" : longer ? time(hours).replaceFirst("^(about|under) ", "over ") : time(hours);
	}

	static String time(double hours) {
		double minutes = hours * 60;
		return minutes < 1 ? "under 1 min" : minutes < 90 ? "about " + Math.round(minutes) + " min" : hours <= MEASURED ? "about " + Math.round(hours) + " h" : "over 3 h"; // not measured for longer
	}

	private String coins() {
		return Terminal.compact(cost);
	}

	/** What is better, short enough for the popup. */
	String first() {
		return switch (verdict) {
			case WAIT -> "Better wait, " + time();
			case MOVE -> "Better move, costs " + coins();
			case OPEN -> "Waiting: " + time();
		};
	}

	/** The other choice. */
	String second() {
		return switch (verdict) {
			case WAIT -> "Moving costs " + coins();
			case MOVE -> "Waiting: " + time();
			case OPEN -> profit <= 0 ? buy ? "No profit if moved" : "Moving loses " + Terminal.compact(-profit) : "Moving costs " + coins();
		};
	}

	record Row(String label, String value, boolean loss) {}

	/** The numbers behind it, for the cards. */
	java.util.List<Row> rows() {
		var out = new java.util.ArrayList<>(java.util.List.of(new Row("Waiting", time(), false), new Row("Move to", Terminal.price(price), false), new Row("Moving costs", coins(), false)));
		if (!Double.isNaN(profit)) out.add(new Row("Profit then", Terminal.signed(profit), profit < 0));
		return out;
	}

	/** One line for chat. */
	String line() {
		return first().toLowerCase(Locale.ROOT);
	}
}
