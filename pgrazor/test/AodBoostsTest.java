package dev.pgrazor;

public final class AodBoostsTest {
    public static void main(String[] args) {
        AodBoosts boosts = new AodBoosts();
        String ready = "3|0|4|0|1|0|1|0|0|1";
        String offMap = "Only usable from the map";
        for (int i = 0; i < 4; i++) {
            boosts.reset();
            assert !boosts.request(i, 1);
            boosts.accept(ready, 100);
            assert boosts.request(i, 101);
            assert !boosts.request((i + 1) % 4, 102);
            String request = boosts.config("B1|0|0", 103);
            assert request.startsWith("B4|" + (i + 1) + "|");
            assert request.equals(boosts.config("B1|0|0", 105));
            assert boosts.status(i, 12101, offMap).equals("Start unconfirmed");
            assert !boosts.available(i, 15100);
        }
        boosts.accept("3|0|4|0|1|0|0|0|0|0", 16000);
        assert !boosts.request(0, 16010);
        assert boosts.status(0, 16010, "Auto Gym in progress").equals("Auto Gym in progress");
        assert boosts.status(0, 16010, offMap).equals(offMap);
        assert boosts.status(3, 16010, "Auto Gym in progress").equals("None available today");
        boosts.accept(ready, 17000);
        assert boosts.status(0, 17001, "Auto Gym in progress").equals("Ready");
        assert boosts.request(1, 17001);
        assert boosts.status(0, 17001, offMap).equals("Star Piece is starting");
        boosts.accept("3|0|3|120|1|-1|1|0|1|1", 18000);
        assert boosts.config("B1|0|0", 18001).equals("B4|0|0|B1|0|0");
        assert boosts.timer(1, 19000).equals("1:59");
        assert !boosts.available(3, 19000);
        assert boosts.status(3, 19000, offMap).equals("Other incense active");
        boosts.accept(ready, 20000);
        assert !boosts.available(1, 20001);
        assert !boosts.available(3, 20001);
        boosts.accept("0|0|3|0|1|0|1|0|0|1", 21000);
        assert !boosts.available(0, 21001);
        assert boosts.status(0, 21001, offMap).equals("None in bag");
        assert boosts.available(3, 21001);

        boosts.accept("3|0|4|-2|1|0|1|0|0|1", 36100);
        assert !boosts.available(0, 36101);
        boosts.accept("3|86401|4|0|1|0|1|0|0|1", 36102);
        assert !boosts.available(1, 36103);
        boosts.accept("3|0|4|0|1|0|1|0|2|1", 36104);
        assert !boosts.available(0, 36105);
        boosts.accept(ready, 36106);
        assert boosts.available(0, 36107);
        assert boosts.stockLabel(0, 36107).equals("3 in bag");
        assert boosts.availability(0, 36107) == AodBoosts.Availability.READY;
        assert boosts.request(0, 36107);
        assert boosts.config("B1|0|0", 36108, false).startsWith("B5|1|");
        boosts.cancelRequest();
        assert boosts.config("B1|0|0", 36109, false).equals("B5|0|0|B1|0|0");
        boosts.accept("-1|0|4|0|1|0|1|0|0|1", 51000);
        assert boosts.stockLabel(0, 51106).equals("3 in bag · Last known");
        assert boosts.status(0, 51106, offMap).equals("Inventory not confirmed");
        assert boosts.status(1, 66000, offMap).equals("Inventory needs refresh");
        assert boosts.availability(0, 51106) == AodBoosts.Availability.WAITING;
    }
}
