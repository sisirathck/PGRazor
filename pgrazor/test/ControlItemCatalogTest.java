package dev.pgrazor;
public final class ControlItemCatalogTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static void flag(String name,boolean value)throws Exception{java.lang.reflect.Field f=Control.class.getDeclaredField(name);f.setAccessible(true);f.setBoolean(null,value);}
    public static void main(String[] args)throws Exception{
        SmartItems data = new SmartItems();
        check(data.boostPercent[0] == 30 && data.boostMinimum[0] == 10, "Boost reserve defaults to 3% and 10 items");
        check(data.boostReserve(0, 375) == 12 && data.boostReserve(0, 200) == 10,
            "Boost reserve uses the greater of percentage and minimum");
        check(!data.enabled && data.free(350) == 30, "Small bags retain minimum space");
        check(data.free(2000) == 60 && data.free(2001) == 61, "Reserve scales and rounds up");
        int[] counts = new int[SmartItems.IDS.length];
        counts[0] = 300;
        SmartItems.Plan plan = data.plan(1000, 470, counts);
        check(plan.available == 800 && plan.caps[0] == 280 && plan.discard == 20, "Protected stock excluded");
        check(data.plan(2000, 470, counts).caps[0] == 619, "Upgrade increases keep cap");
        check(data.plan(0, 470, counts) == null && data.plan(350, 640, counts) == null, "Unsafe budgets pause");
        for (int[] preset : SmartItems.SHARES) {
            data.shares = preset.clone();
            check(data.allocated() == 1000, "Preset allocates exactly 100%");
        }
        data.shares[0] = SmartItems.KEEP;
        data.shares[1] = -26;
        data.setRule(1301, -11);
        data.setRule(1102, -3);
        data.setRule(1302, 50); // ignored: non-core items only accept Fixed count or Keep all
        data.enabled = true;
        data.linked[0] = true;
        SmartItems restored = data.copy();
        java.util.Map<Integer, Integer> extraCounts = new java.util.HashMap<>();
        extraCounts.put(1301, 20);
        extraCounts.put(1102, 5);
        plan = restored.plan(1000, 470, counts, extraCounts);
        check(restored.enabled && restored.linked[0] && restored.ruleFor(1301) == -11 && restored.ruleFor(1102) == -3,
            "Profile retains boost link, fixed space, and extra item caps");
        check(plan.rules.startsWith("2:25;") && plan.rules.contains("1301:10;") && plan.rules.contains("1102:2;"),
            "Extra items included in plan rules");
        check(restored.ruleFor(1302) == SmartItems.KEEP, "Non-core percentage shares ignored; default Keep all");
        data.setRule(1301, SmartItems.KEEP);
        data.setRule(1102, SmartItems.KEEP);
        data.linked[0] = false;
        restored = data.copy();
        plan = restored.plan(1000, 470, counts);
        check(plan.available == 475 && plan.discard == 0, "Keep all omits items from recycling");
        Control.configureQuickSummary(true);Control.setQuickSummaryReady(true,"Ready");
        flag("foreground",true);Control.connect();Control.setItemReady(true,"Ready");
        check(Control.itemAccessAllowed(),"Shared item readiness remains available with auto-discard off");
        check(!Control.itemTransferEnabled()&&Control.itemCatalogMode()==0,"Idle disabled transfer requests no bag scan");
        Control.requestItemCatalog();check(Control.itemCatalogMode()==2,"Opening inventory settings explicitly requests catalog");
        android.os.SystemClock.now+=5001;Control.renewLease();check(Control.itemCatalogMode()==0,"Closed settings demand expires");
        Control.requestBerryCatalog();check(Control.itemCatalogMode()==1,"Buddy controls request only berry quantities");
        android.os.SystemClock.now+=5001;Control.renewLease();check(Control.itemCatalogMode()==0,"Berry UI demand expires");
        Control.setBerryReady(true);Control.setRaidPremiumCatch(true);Control.setAutoBerry(0);
        Control.setEncounterBerryEnabled(false);
        check(!Control.berriesAllowed(),"Raid premium catch respects the berry master switch");
        Control.setEncounterBerryEnabled(true);
        check(Control.berriesAllowed()&&Control.autoBerry()==0&&Control.effectiveBerryPriority().isEmpty(),
                "Premium raids can use berries without changing the empty regular priority");
        Control.setBerryReady(false);check(!Control.berriesAllowed(),"Inventory readiness still required");
        Control.setRaidPremiumCatch(false);Control.setEncounterBerry(true,false);
        check(Control.itemCatalogMode()==1,"Visible catch overlay requests only berry quantities");
        Control.setEncounterBerry(false,false);check(Control.itemCatalogMode()==0,"Leaving encounter stops berry sampling");
        Control.event("item-bag","{\"total\":327,\"max\":625}");
        Control.BagStock bag=Control.bagStock();
        check(bag.total==327&&bag.capacity==625&&bag.ageSeconds()==0&&Control.dashboardCatalogAge()==-1,
                "An exact bag reading is fresh before any catalog arrives");
        android.os.SystemClock.now+=13000;Control.renewLease();
        Control.setItemCatalog("1|Poké Ball|30");
        check(bag.ageSeconds()==13&&Control.dashboardCatalogAge()==0,
                "A fresh catalog does not make old bag totals fresh");
        Control.event("item-bag","{\"total\":0,\"max\":625}");
        check(Control.bagStock().total==0&&Control.bagStock().ageSeconds()==0,"An empty bag is a valid fresh sample");
        Control.event("item-bag","{\"total\":42}");
        check(Control.bagStock().total==0&&Control.bagStock().capacity==625,"Partial readings preserve the last complete bag");
        Control.requestItemCatalog();flag("foreground",false);check(Control.itemCatalogMode()==0,"Background cannot request a catalog");
        flag("foreground",true);check(Control.itemAccessAllowed(),"Shared availability was not tied to auto-discard");
        System.out.println("PASS: Control demand-driven inventory and berry sampling");
    }
}
