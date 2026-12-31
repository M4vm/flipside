package dev.flipside;

/** Offline logic tests. Run with: gradlew logicTests */
public class AllTests {
	public static void main(String[] args) throws Exception {
		FlipTest.main(args);
		OrderTest.main(args);
		AdviceTest.main(args);
		RivalsTest.main(args);
		MarketTest.main(args);
		DataTest.main(args);
		InflationTest.main(args);
		ForecastTest.main(args);
		LookTest.main(args);
		LedgerTest.main(args);
		ProfilesTest.main(args);
		CacheTest.main(args);
		SearchesTest.main(args);
		AlertsTest.main(args);
		MenuLookTest.main(args);
		ShoppingTest.main(args);
	}
}
