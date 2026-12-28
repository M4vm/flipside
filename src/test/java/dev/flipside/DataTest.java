package dev.flipside;
import com.google.gson.*;
import java.util.*;
public class DataTest {
	static void check(boolean b,String m){ if(!b) throw new AssertionError(m); }
	public static void main(String[] a){
		var s=Data.parse(JsonParser.parseString("{\"products\":{\"X\":{\"sell_summary\":[{\"pricePerUnit\":9,\"amount\":5},{\"pricePerUnit\":10,\"amount\":1}],\"buy_summary\":[{\"pricePerUnit\":13,\"amount\":2},{\"pricePerUnit\":12,\"amount\":3}],\"quick_status\":{\"sellMovingWeek\":168,\"buyMovingWeek\":336}},\"E\":{\"sell_summary\":[],\"buy_summary\":[],\"quick_status\":{}}}}").getAsJsonObject(),false);
		check(s.prices().get("X").bid()==10&&s.prices().get("X").ask()==12&&s.books().get("X").bids().get(0).amount()==1&&!s.books().containsKey("E"),"book");
		var many=new StringBuilder(); for(int i=1;i<=30;i++) many.append(i>1?",":"").append("{\"pricePerUnit\":"+i+",\"amount\":1}");
		var deep=Data.parse(JsonParser.parseString("{\"products\":{\"X\":{\"sell_summary\":["+many+"],\"buy_summary\":["+many+"],\"quick_status\":{\"sellMovingWeek\":1,\"buyMovingWeek\":1}}}}").getAsJsonObject(),false);
		check(deep.books().get("X").bids().size()==5&&deep.books().get("X").bid()==30&&deep.deep().get("X").bids().size()==30&&deep.deep().get("X").ask()==1,"5 prices to show, all of them for your orders");
		var p=Data.points(JsonParser.parseString("[{\"timestamp\":\"2026-01-02\",\"buy\":12,\"minBuy\":8,\"maxBuy\":15,\"buyVolume\":4,\"sell\":9},{\"timestamp\":\"2026-01-01\",\"buy\":10},{\"timestamp\":\"2026-01-03\"}]").getAsJsonArray());
		check(p.size()==2&&p.get(0).price()==10&&p.get(1).high()==15&&p.get(1).low()==8&&p.get(1).bid()==9&&p.get(0).bid()==0,"points");
		var c=Data.candles(p,1); check(c.size()==1&&c.get(0).open()==10&&c.get(0).close()==12&&c.get(0).high()==15&&c.get(0).low()==8&&c.get(0).bid()==9,"candle");
		check(Data.candles(p,50).size()==2&&Data.candles(List.of(),5).isEmpty(),"count");
		check(Math.abs(Data.change(p)-0.2)<1e-9&&Data.change(null)==0,"change");
		// the last hours of the week come from the day: the first price of every 2 hours
		var short1=List.of(new Data.Point("2026-01-01T10:00:00",5,4,6,5,1,1),new Data.Point("2026-01-01T12:00:00",7,6,8,7,1,1)); var day5=new ArrayList<Data.Point>();
		for(int i=0;i<60;i++) day5.add(new Data.Point(String.format("2026-01-01T%02d:%02d:06.5",11+i/12,i%12*5),100+i,90+i,200+i,50+i,3,2));
		var full=Data.fill(short1,day5); check(full.size()==3&&full.get(1).price()==7&&full.get(2).time().equals("2026-01-01T14:00:00")&&full.get(2).price()==136&&full.get(2).high()==259&&full.get(2).low()==86,"filled week "+full);
		check(Data.fill(short1,List.of())==short1&&Data.fill(List.of(),day5).isEmpty(),"nothing to fill");
		long year=Market.EPOCH+500*Market.YEAR, spooky=year+(7*31+28)*1200;
		check(Data.nextEvent(spooky+10).equals("Spooky now"),Data.nextEvent(spooky+10));
		check(Data.nextEvent(spooky-90000).equals("Spooky 1d 01h"),Data.nextEvent(spooky-90000));
		var o=new Orders();
		o.onChat("[Bazaar] Buy Order Setup! 10x Enchanted Coal for 100.0 coins.",0.0125);
		o.onChat("[Bazaar] Sell Offer Setup! 5x Enchanted Coal for 98.8 coins.",0.0125);
		o.onChat("[Bazaar] Your Buy Order for 10x Enchanted Coal was filled!",0.0125);
		check(o.open.size()==2&&o.open.get(0).filled,"filled kept");
		o.onChat("[Bazaar] Claimed 10x Enchanted Coal worth 100 coins bought for 10 each!",0.0125);
		check(o.open.size()==1&&!o.open.get(0).buy,"buy claimed");
		o.onChat("[Bazaar] Your Sell Offer for 5x Enchanted Coal was filled!",0.0125);
		o.onChat("[Bazaar] Claimed 98.8 coins from selling 5x Enchanted Coal at 20 each!",0.0125);
		check(o.open.isEmpty(),"sell claimed");
		var m=Market.parseElection(JsonParser.parseString("{\"mayor\":{\"name\":\"Diana\",\"perks\":[],\"minister\":{\"name\":\"Cole\"}},\"current\":{\"candidates\":[{\"name\":\"A\",\"votes\":1,\"perks\":[]},{\"name\":\"B\",\"votes\":3,\"perks\":[]}]}}").getAsJsonObject());
		check(m.leader().name().equals("B")&&m.candidates().size()==2&&m.mayor().equals("Diana")&&m.minister().equals("Cole"),"election");
		var names=Map.of("Coal","COAL","Enchanted Coal","ENCHANTED_COAL","Enchanted Coal Block","ENCHANTED_COAL_BLOCK","Charcoal","CHARCOAL","Wheat","WHEAT");
		check(Data.search(names,"coal").equals(List.of("COAL","CHARCOAL","ENCHANTED_COAL","ENCHANTED_COAL_BLOCK")),"search order "+Data.search(names,"coal"));
		check(Data.search(names," BLOCK  ench ").equals(List.of("ENCHANTED_COAL_BLOCK")),"any case, any word order");
		check(Data.search(names,"ench").getFirst().equals("ENCHANTED_COAL")&&Data.search(names,"zzz").isEmpty()&&Data.search(names," ").isEmpty(),"search edges");
		var menu=List.of("","Coal","Enchanted Coal","Coal Block","Sharpness");
		check(Data.sameName(menu,"Coal").equals(List.of(1))&&Data.sameName(menu,"Wheat").isEmpty(),"exact name in a menu");
		check(Data.sameName(menu,"Sharpness VI").equals(List.of(4))&&Data.sameName(List.of("Sharpness","Sharpness VI"),"Sharpness VI").equals(List.of(1)),"enchantment levels");
		if (!Data.bare("§5✧ Fine Topaz Gemstone").equals("Fine Topaz Gemstone") || !Data.bare("§9Bobbin' Time III ").equals("Bobbin' Time III")) throw new AssertionError("names in menus");
		for (String t : new String[] {"Bazaar ➜ Mining", "Bazaar ➜ \"Sand\"", "Oddities ➜ Soulflow", "(12/12) Oddities ➜ Shards", "Woods & Fishes ➜ Raw Cod", "Co-op Bazaar Orders"}) if (!Data.bazaar(t)) throw new AssertionError(t);
		for (String t : new String[] {"Museum ➜ Weapons", "How many do you want?", "Confirm Buy Order", "Large Chest", ""}) if (Data.bazaar(t)) throw new AssertionError(t);
		System.out.println("all data tests passed");
	}
}
