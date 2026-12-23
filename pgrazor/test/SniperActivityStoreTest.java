package dev.pgrazor;

import android.content.Context;
import java.util.Arrays;

public final class SniperActivityStoreTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        Context context = new Context();
        AccountProfiles.id = "first";
        SniperActivityStore first = new SniperActivityStore(context);
        first.record(0); first.record(1); first.record(2); first.record(3); first.record(4);
        AccountProfiles.id = "second";
        SniperActivityStore second = new SniperActivityStore(context);
        check(Arrays.equals(second.counts(), new int[5]), "second account starts empty");
        second.record(0); second.record(0);
        AccountProfiles.id = "first";
        SniperActivityStore restored = new SniperActivityStore(context);
        check(Arrays.equals(restored.counts(), new int[]{1,1,1,1,1}), "first account restored");
        restored.record(0);
        AccountProfiles.id = "second";
        check(Arrays.equals(new SniperActivityStore(context).counts(), new int[]{2,0,0,0,0}), "second account unchanged");
        AccountProfiles.id = "first";
        check(new SniperActivityStore(context).counts()[0] == 2, "first account persisted");
    }
}
