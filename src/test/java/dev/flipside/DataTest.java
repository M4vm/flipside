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
		current();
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
	static final long T=Forecast.seconds("2026-01-01T00:00:00");
	static Data.Point at(long s,double p){ return new Data.Point(java.time.Instant.ofEpochSecond(T+s).toString().substring(0,19),p,p*0.9,p,p,7,3); }
	static List<Data.Point> every(long from,long to,long step,double p){ var l=new ArrayList<Data.Point>(); for(long s=from;s<=to;s+=step) l.add(at(s,p)); return l; }
	static long missing(List<Data.Candle> c){ return c.stream().filter(Data.Candle::missing).count(); }
	/** The 1D graph up to the live price: the site's day ends early, and sometimes an hour is missing. */
	static void current(){
		long day=86400, end=day-3900, hole=Data.Range.DAY.hole; var old=every(0,end,300,100); var live=new Market.Price(110,123,1,1);
		// the last hour is known
		var full=Data.join(old,every(day-3600,day-20,20,120),live,T+day);
		check(full.getLast().price()==123&&full.getLast().bid()==110&&full.getLast().volume()==7&&Math.abs(Data.change(full)-0.23)<1e-9,"ends with the live price");
		check(full.size()==old.size()+12+1&&full.get(old.size()).price()==120,"the last hour as 5 min points "+(full.size()-old.size()));
		var c=Data.candles(full,96,hole); check(missing(c)==0&&c.size()==96&&c.getLast().close()==123&&c.getLast().volume()==7,"no hole");
		for(int i=1;i<full.size();i++) check(Forecast.seconds(full.get(i).time())>Forecast.seconds(full.get(i-1).time()),"in order");
		// the hour starts late: 45 min without data
		var late=Data.join(old,every(day-1200,day-20,20,120),live,T+day); c=Data.candles(late,96,hole);
		check(missing(c)==3&&Math.abs(c.size()-96)<=1,"45 min are 3 of 96 candles: "+missing(c)+" of "+c.size());
		int gap=c.indexOf(Data.Candle.MISSING); check(c.get(gap-1).close()==100&&c.get(gap+3).open()==100&&c.get(gap+3).high()>=120&&c.getLast().close()==123,"the jump is a candle after the hole");
		// no hour at all, not loaded or failed
		for(var none:Arrays.asList(null,List.<Data.Point>of())){ var bare=Data.join(old,none,live,T+day); c=Data.candles(bare,96,hole);
			check(bare.size()==old.size()+1&&missing(c)==4&&!c.getLast().missing()&&c.getLast().open()==100&&c.getLast().close()==123,"only the live price after the hole "+missing(c)); }
		// an old hour from before, all of it already in the day
		check(Data.join(old,every(end-7200,end-3600,20,50),live,T+day).size()==old.size()+1,"an old hour adds nothing");
		// live prices that are older than the history, or not there
		check(Data.join(old,null,live,T+end-60)==old&&Data.join(old,null,live,T+end)==old&&Data.join(old,null,null,0)==old,"nothing newer");
		check(Data.join(List.of(),every(0,60,20,1),live,T+day).isEmpty(),"no history");
		// falling, and a history of one point
		check(Math.abs(Data.change(Data.join(old,null,new Market.Price(30,40,1,1),T+day))+0.6)<1e-9,"falls");
		c=Data.candles(Data.join(List.of(at(0,100)),null,live,T+day),96,hole); check(missing(c)==c.size()-2&&c.getFirst().close()==100&&c.getLast().close()==123,"one point "+c.size());
		check(Data.candles(List.of(at(0,5)),96,hole).size()==1&&Data.candles(List.of(),96,hole).isEmpty(),"one or none");
		// two holes, and the usual steps of every range are none
		var two=new ArrayList<>(every(0,3600,300,1)); two.addAll(every(9000,12600,300,2)); two.addAll(every(30000,40000,300,3)); c=Data.candles(two,50,hole); int parts=0; for(int i=1;i<c.size();i++) if(c.get(i).missing()&&!c.get(i-1).missing()) parts++;
		check(parts==2&&!c.getFirst().missing()&&!c.getLast().missing()&&Math.abs(c.size()-50)<=2,"two holes "+parts+" "+c.size());
		check(missing(Data.candles(every(0,3600,20,1),90,Data.Range.HOUR.hole))+missing(Data.candles(every(0,14*7200,7200,1),90,Data.Range.WEEK.hole))+missing(Data.candles(every(0,30*day,day,1),90,Data.Range.MONTH.hole))==0,"usual steps");
		// the week's last point is the start of its 2 h, the live price up to 4 h later
		check(missing(Data.candles(Data.join(every(0,14*7200,7200,1),null,live,T+16*7200),90,Data.Range.WEEK.hole))==0,"end of the week");
	}
}
